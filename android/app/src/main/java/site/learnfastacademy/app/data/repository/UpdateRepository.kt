package site.learnfastacademy.app.data.repository

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import site.learnfastacademy.app.core.config.AppInfo
import site.learnfastacademy.app.core.network.Outcome
import site.learnfastacademy.app.core.network.safeCall
import site.learnfastacademy.app.data.remote.LfaApi
import site.learnfastacademy.app.domain.model.AppVersionInfo
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

/**
 * v1.7 in-app updates. The server says which version is the latest and where its signed APK is (GET /app/version).
 * The APK is downloaded into the app's cache, its SHA-256 is compared with the server's value, and Android's own
 * installer is opened. Android only accepts it as an update when it is signed with the same key as the installed app.
 */
@Singleton
class UpdateRepository @Inject constructor(
    @ApplicationContext private val ctx: Context,
    private val api: LfaApi,
    client: OkHttpClient,
) {
    // A plain client for the file download (no sign-in header needed for the public APK).
    private val http: OkHttpClient = client.newBuilder().apply { interceptors().clear(); authenticator(okhttp3.Authenticator.NONE) }.build()

    // ---- v1.9: one shared picture of "is there an update?" for the red notice, the More tab badge and the workers
    private val prefs = ctx.getSharedPreferences("lfa_updates", Context.MODE_PRIVATE)
    private val _available = MutableStateFlow(if (site.learnfastacademy.app.BuildConfig.SELF_UPDATE) savedInfo() else null)
    /** The newer version the server offers (null = up to date). Drives the red "Update available" notice. */
    val available = _available.asStateFlow()
    private val _readyApk = MutableStateFlow(readyFile())
    /** An update APK already downloaded and checked in the background, waiting to be installed. */
    val readyApk = _readyApk.asStateFlow()

    /** The latest version, or null when this app is already up to date. */
    /** v2.5: the Google Play edition never updates itself (Play policy) — Play delivers new versions. */
    suspend fun check(): Outcome<AppVersionInfo?> = if (!site.learnfastacademy.app.BuildConfig.SELF_UPDATE) Outcome.Success<AppVersionInfo?>(null).also { remember(null) }
    else when (val r = safeCall { api.version() }) {
        is Outcome.Success -> Outcome.Success(r.value.takeIf { it.latestVersionCode > AppInfo.VERSION_CODE && !it.downloadUrl.isNullOrBlank() }
            .also { remember(it) })
        is Outcome.Failure -> r
    }

    private fun remember(info: AppVersionInfo?) {
        _available.value = info
        prefs.edit().putString("info", info?.let { Json.encodeToString(AppVersionInfo.serializer(), it) }).apply()
        if (info == null || _readyApk.value?.name?.contains(info.latestVersionName) == false) { prefs.edit().remove("ready").apply(); _readyApk.value = readyFile() }
    }

    private fun savedInfo(): AppVersionInfo? = prefs.getString("info", null)
        ?.let { runCatching { Json { ignoreUnknownKeys = true }.decodeFromString(AppVersionInfo.serializer(), it) }.getOrNull() }
        ?.takeIf { it.latestVersionCode > AppInfo.VERSION_CODE }

    private fun readyFile(): File? = prefs.getString("ready", null)?.let(::File)?.takeIf { it.exists() }

    fun markReady(apk: File) { prefs.edit().putString("ready", apk.absolutePath).apply(); _readyApk.value = apk }

    /** True the first time it is asked for a version: the user is told about each new version once. */
    fun firstNoticeFor(code: Int): Boolean {
        if (prefs.getInt("notified_code", 0) >= code) return false
        prefs.edit().putInt("notified_code", code).apply()
        return true
    }

    /** Downloads the APK (reporting 0..1) and checks its SHA-256. Returns the file, ready to install. */
    suspend fun download(info: AppVersionInfo, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val url = info.downloadUrl!!.let { if (it.startsWith("http")) it else "https://${info.domain}/${it.trimStart('/')}" }
        require(url.startsWith("https://${info.domain}/") || url.startsWith("https://learnfastacademy.site/")) { "Unexpected download address." }
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val out = File(dir, "LearnFastAcademy-${info.latestVersionName}.apk")
        val md = MessageDigest.getInstance("SHA-256")
        http.newCall(Request.Builder().url(url).build()).execute().use { res ->
            if (!res.isSuccessful) error("Download failed (${res.code}). Please try again.")
            val body = res.body ?: error("Download failed. Please try again.")
            val total = body.contentLength().takeIf { it > 0 } ?: info.apkSize ?: -1L
            var done = 0L
            body.byteStream().use { input ->
                out.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        o.write(buf, 0, n); md.update(buf, 0, n); done += n
                        if (total > 0) onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
        }
        val sha = md.digest().joinToString("") { "%02x".format(it) }
        if (!info.apkSha256.isNullOrBlank() && !sha.equals(info.apkSha256, ignoreCase = true)) {
            out.delete(); error("The downloaded file was damaged. Please try again.")
        }
        out
    }

    /** True when Android lets this app open the installer (Android 8+ asks the user once). */
    fun canInstall(): Boolean = Build.VERSION.SDK_INT < 26 || ctx.packageManager.canRequestPackageInstalls()

    /** Opens the "Install unknown apps" setting for this app. */
    fun openInstallPermission() {
        if (Build.VERSION.SDK_INT >= 26) {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** Hands the verified APK to Android's package installer. */
    fun install(apk: File) { ctx.startActivity(installIntent(apk)) }

    fun installIntent(apk: File): Intent {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", apk)
        return Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
