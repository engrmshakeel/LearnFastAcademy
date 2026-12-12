package site.learnfastacademy.app.data.repository

import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import site.learnfastacademy.app.core.network.AppError
import site.learnfastacademy.app.core.network.Outcome
import site.learnfastacademy.app.core.network.safeCall
import site.learnfastacademy.app.core.storage.TokenStore
import site.learnfastacademy.app.data.local.CacheDao
import site.learnfastacademy.app.data.local.CachedResponseEntity
import javax.inject.Inject
import javax.inject.Singleton

/** Result of an offline-first read: fresh from network, or cached with the reason it is stale. */
data class Cached<T>(val data: T, val fromCache: Boolean, val staleReason: AppError? = null, val cachedAt: Long? = null)

@Singleton
class ResponseCache @Inject constructor(private val dao: CacheDao, private val json: Json, private val tokens: TokenStore) {
    /** Cache entries are per user, so a different account on the same phone never sees someone else's data. */
    private suspend fun scoped(key: String): String? = tokens.currentUserId()?.let { "u$it:$key" }

    /**
     * Network first; on success the response is stored. On a network-type failure
     * the last good copy is returned so students can keep studying offline.
     */
    suspend fun <T> fetch(key: String, serializer: KSerializer<T>, call: suspend () -> T): Outcome<Cached<T>> {
        val k = scoped(key)
        return when (val r = safeCall { call() }) {
            is Outcome.Success -> {
                // Skip the write if the user signed out (or switched) while the request was running.
                if (k != null && scoped(key) == k) runCatching { dao.put(CachedResponseEntity(k, json.encodeToString(serializer, r.value))) }
                Outcome.Success(Cached(r.value, fromCache = false))
            }
            is Outcome.Failure -> {
                val c = if (r.error.isRetryable && k != null) dao.get(k) else null
                val decoded = c?.let { runCatching { json.decodeFromString(serializer, it.json) }.getOrNull() }
                if (decoded != null) Outcome.Success(Cached(decoded, true, r.error, c.updatedAt)) else r
            }
        }
    }

    suspend fun <T> peek(key: String, serializer: KSerializer<T>): T? =
        scoped(key)?.let { dao.get(it) }?.let { runCatching { json.decodeFromString(serializer, it.json) }.getOrNull() }

    suspend fun clear() = dao.clear()
}

internal fun filters(vararg pairs: Pair<String, Any?>): Map<String, String> =
    pairs.filter { it.second != null }.associate { it.first to it.second.toString() }
