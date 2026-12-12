package site.learnfastacademy.app.core.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.Route
import site.learnfastacademy.app.core.config.AppInfo
import site.learnfastacademy.app.core.storage.TokenStore
import site.learnfastacademy.app.domain.model.AuthTokens
import javax.inject.Inject
import javax.inject.Singleton

/** Adds the bearer token and app identification headers to every API call. */
@Singleton
class AuthInterceptor @Inject constructor(private val tokens: TokenStore) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val b = chain.request().newBuilder()
            .header("User-Agent", AppInfo.USER_AGENT)
            .header("X-App-Version", AppInfo.VERSION_NAME)
            .header("Accept", "application/json")
        if (chain.request().header("Authorization") == null) {
            tokens.accessTokenBlocking()?.let { b.header("Authorization", "Bearer $it") }
        }
        return chain.proceed(b.build())
    }
}

/** Emitted when the refresh token itself is rejected → UI navigates to sign-in. */
@Singleton
class SessionEvents @Inject constructor() {
    val loggedOut = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)
}

/**
 * On HTTP 401, rotates the refresh token once (synchronised so parallel
 * requests share one refresh) and retries the original request.
 */
@Singleton
class TokenAuthenticator @Inject constructor(
    private val tokens: TokenStore,
    private val json: Json,
    private val events: SessionEvents,
) : Authenticator {
    private val lock = Any()
    /** Separate bare client to avoid recursion through this authenticator. */
    private val bare = OkHttpClient()

    override fun authenticate(route: Route?, response: Response): Request? {
        if (response.request.url.encodedPath.contains("/auth/")) return null
        if (responseCount(response) >= 2) return null
        synchronized(lock) {
            val current = tokens.accessTokenBlocking()
            val sent = response.request.header("Authorization")?.removePrefix("Bearer ")
            if (current != null && current != sent) {
                // another thread already refreshed
                return response.request.newBuilder().header("Authorization", "Bearer $current").build()
            }
            // Signed out already (e.g. a background job finishing after logout): just fail the request.
            val refresh = tokens.refreshTokenBlocking() ?: return null
            val body = JsonObject(mapOf("refresh_token" to JsonPrimitive(refresh))).toString()
                .toRequestBody("application/json".toMediaType())
            val req = Request.Builder().url(AppInfo.API_BASE_URL + "auth/refresh")
                .header("User-Agent", AppInfo.USER_AGENT).post(body).build()
            val res = runCatching { bare.newCall(req).execute() }.getOrNull() ?: return null
            res.use {
                if (!it.isSuccessful) {
                    if (it.code == 401 && tokens.refreshTokenBlocking() == refresh) {
                        tokens.clearBlocking()
                        events.loggedOut.tryEmit(Unit)
                    }
                    return null
                }
                val t = json.decodeFromString(AuthTokens.serializer(), it.body!!.string())
                // The user may have logged out while the refresh was in flight: don't sign them back in.
                if (tokens.refreshTokenBlocking() != refresh) return null
                tokens.saveBlocking(t.accessToken, t.refreshToken, t.user)
                return response.request.newBuilder().header("Authorization", "Bearer ${t.accessToken}").build()
            }
        }
    }

    private fun responseCount(r: Response): Int {
        var n = 1
        var p = r.priorResponse
        while (p != null) { n++; p = p.priorResponse }
        return n
    }
}
