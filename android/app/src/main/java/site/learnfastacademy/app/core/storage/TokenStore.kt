package site.learnfastacademy.app.core.storage

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import site.learnfastacademy.app.domain.model.User
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

private val Context.authStore by preferencesDataStore("lfa_auth")

/**
 * Stores access/refresh tokens encrypted with an AES-GCM key held in the
 * Android Keystore (the key never leaves secure hardware where available).
 */
@Singleton
class TokenStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val json: Json,
) {
    private val kAccess = stringPreferencesKey("access")
    private val kRefresh = stringPreferencesKey("refresh")
    private val kUser = stringPreferencesKey("user")

    @Volatile private var cachedAccess: String? = null

    val userFlow: Flow<User?> = context.authStore.data.map { prefs ->
        prefs[kUser]?.let { runCatching { json.decodeFromString(User.serializer(), it) }.getOrNull() }
    }

    suspend fun save(access: String, refresh: String, user: User) {
        cachedAccess = access
        context.authStore.edit {
            it[kAccess] = encrypt(access)
            it[kRefresh] = encrypt(refresh)
            it[kUser] = json.encodeToString(User.serializer(), user)
        }
    }

    suspend fun updateUser(user: User) {
        context.authStore.edit { it[kUser] = json.encodeToString(User.serializer(), user) }
    }

    /** Called from OkHttp threads, so it is blocking by design (cached after first read). */
    fun accessTokenBlocking(): String? = cachedAccess ?: runBlocking {
        context.authStore.data.first()[kAccess]?.let(::decrypt)
    }.also { cachedAccess = it }

    fun refreshTokenBlocking(): String? = runBlocking { context.authStore.data.first()[kRefresh]?.let(::decrypt) }

    fun saveBlocking(access: String, refresh: String, user: User) = runBlocking { save(access, refresh, user) }

    suspend fun refreshToken(): String? = context.authStore.data.first()[kRefresh]?.let(::decrypt)

    suspend fun currentUser(): User? = userFlow.first()
    suspend fun currentUserId(): Long? = currentUser()?.id

    suspend fun clear() {
        cachedAccess = null
        context.authStore.edit { it.clear() }
    }

    fun clearBlocking() = runBlocking { clear() }

    // ---- Keystore AES/GCM ------------------------------------------------
    private val alias = "lfa_token_key"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    private fun encrypt(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val out = c.iv + c.doFinal(plain.toByteArray())
        return Base64.encodeToString(out, Base64.NO_WRAP)
    }

    private fun decrypt(enc: String): String? = runCatching {
        val bytes = Base64.decode(enc, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        String(c.doFinal(bytes, 12, bytes.size - 12))
    }.getOrNull()
}
