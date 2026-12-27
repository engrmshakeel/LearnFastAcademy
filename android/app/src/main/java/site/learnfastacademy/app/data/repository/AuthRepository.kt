package site.learnfastacademy.app.data.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import site.learnfastacademy.app.core.network.Outcome
import site.learnfastacademy.app.core.network.safeCall
import site.learnfastacademy.app.core.storage.SettingsStore
import site.learnfastacademy.app.core.storage.TokenStore
import site.learnfastacademy.app.data.remote.LfaApi
import site.learnfastacademy.app.domain.model.AuthTokens
import site.learnfastacademy.app.domain.model.Lookups
import site.learnfastacademy.app.domain.model.User
import javax.inject.Inject
import javax.inject.Singleton

/** v2.6 shown once right after sign-up: username + password with Copy / Send to my WhatsApp / Continue. */
data class Welcome(val username: String?, val password: String, val phone: String?, val pendingMessage: String?)

sealed interface SignUp {
    data class SignedIn(val user: User) : SignUp
    data class Pending(val message: String) : SignUp
}

@Singleton
class AuthRepository @Inject constructor(
    private val api: LfaApi,
    private val tokens: TokenStore,
    private val cache: ResponseCache,
    private val settings: SettingsStore,
    private val sync: SyncManager,
) {
    val currentUser: Flow<User?> = tokens.userFlow

    private val _welcome = kotlinx.coroutines.flow.MutableStateFlow<Welcome?>(null)
    /** v2.6 the sign-up details to show once in the main screen (cleared by [welcomeShown]). */
    val welcome: kotlinx.coroutines.flow.StateFlow<Welcome?> = _welcome
    fun welcomeShown() { _welcome.value = null }

    suspend fun login(identifier: String, password: String): Outcome<User> =
        persist(safeCall { api.login(mapOf("identifier" to identifier.trim(), "password" to password)) })

    /**
     * v1.3 sign-up. [fields] holds the form values (snake_case keys, blanks dropped).
     * Returns the signed-in user, or [SignUp.Pending] when an admin/teacher must approve first.
     */
    suspend fun register(fields: Map<String, String>): Outcome<SignUp> {
        val body = buildJsonObject {
            fields.forEach { (k, v) -> if (v.isNotBlank()) put(k, if (k == "password") v else v.trim()) }
        }
        return when (val r = safeCall { api.register(body) }) {
            is Outcome.Failure -> r
            is Outcome.Success -> {
                val v = r.value
                // v2.6: a teacher waiting for approval is signed in too (pending = true with tokens)
                if (v.accessToken == null || v.user == null) {
                    Outcome.Success(SignUp.Pending(v.message ?: "Your request was sent. You can sign in once it is approved."))
                } else {
                    _welcome.value = Welcome(v.user.username, fields["password"].orEmpty(), v.user.whatsapp ?: v.user.phone, v.message.takeIf { v.pending })
                    when (val p = persist(Outcome.Success(AuthTokens(v.accessToken, v.refreshToken ?: "", v.expiresIn, v.user)))) {
                    is Outcome.Success -> Outcome.Success(SignUp.SignedIn(p.value))
                    is Outcome.Failure -> { _welcome.value = null; p }
                }
                }
            }
        }
    }

    /** v2.6 a free username made from the name while signing up (null when offline: the server picks one). */
    suspend fun suggestUsername(name: String): String? = (safeCall { api.suggestUsername(name) } as? Outcome.Success)?.value?.username

    /** v2.6 save the details from "My profile" (only the keys given). */
    suspend fun updateProfile(fields: kotlinx.serialization.json.JsonObject): Outcome<User> = when (val r = safeCall { api.updateMe(fields) }) {
        is Outcome.Success -> refreshMe()
        is Outcome.Failure -> r
    }

    /** v1.6 admin-managed lists for the sign-up form (null when offline: the form uses its built-in lists). */
    suspend fun lookups(): Lookups? = (safeCall { api.lookups() } as? Outcome.Success)?.value

    /** Refresh profile + batch membership from the server. */
    suspend fun refreshMe(): Outcome<User> = when (val r = safeCall { api.me() }) {
        is Outcome.Success -> { tokens.updateUser(r.value); r }
        is Outcome.Failure -> r
    }

    suspend fun updatePrivacy(handle: String?, showFullName: Boolean): Outcome<User> = safeCall {
        api.updateMe(buildJsonObject {
            put("handle", JsonPrimitive(handle))
            put("show_full_name", showFullName)
        })
    }.also { if (it is Outcome.Success) tokens.updateUser(it.value) }

    suspend fun changePassword(current: String, new: String): Outcome<Unit> =
        safeCall { api.changePassword(mapOf("current_password" to current, "new_password" to new)) }

    /** v2.1: first sign-in with a temporary password from the academy — this phone stays signed in. */
    suspend fun setOwnPassword(new: String): Outcome<User> = when (val r = safeCall {
        api.setOwnPassword(mapOf("new_password" to new, "refresh_token" to tokens.refreshToken().orEmpty()))
    }) {
        is Outcome.Success -> refreshMe()
        is Outcome.Failure -> r
    }

    /**
     * Ends the session on this phone: pushes pending progress, stops background transfers
     * (queued items wait for their owner), revokes the refresh token and wipes cached data,
     * so the next person who signs in starts from a clean, freshly synced state.
     */
    suspend fun logout() {
        if (tokens.currentUser() != null) sync.beforeLogout()
        tokens.refreshToken()?.let { rt -> safeCall { api.logout(mapOf("refresh_token" to rt)) } }
        tokens.clear()
        cache.clear()
        settings.setSelectedBatch(null)
    }

    private suspend fun persist(r: Outcome<AuthTokens>): Outcome<User> = when (r) {
        is Outcome.Success -> {
            tokens.save(r.value.accessToken, r.value.refreshToken, r.value.user)
            // fetch batch ids (not included in the login payload)
            val me = safeCall { api.me() }
            val user = (me as? Outcome.Success)?.value ?: r.value.user
            tokens.updateUser(user)
            Outcome.Success(user)
        }
        is Outcome.Failure -> r
    }
}
