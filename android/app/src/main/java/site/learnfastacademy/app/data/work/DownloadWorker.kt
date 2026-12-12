package site.learnfastacademy.app.data.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import site.learnfastacademy.app.core.config.AppInfo
import site.learnfastacademy.app.core.network.ErrorMapper
import site.learnfastacademy.app.core.util.Files
import site.learnfastacademy.app.data.local.DownloadDao
import site.learnfastacademy.app.data.local.TransferStatus
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

/**
 * Downloads a video/PDF from learnfastacademy.site into app-private storage.
 * Resumes with HTTP Range from the partial ".part" file after pause, app kill,
 * or network loss. Wi-Fi-only is enforced by WorkManager constraints.
 */
@HiltWorker
class DownloadWorker @AssistedInject constructor(
    @Assisted ctx: Context,
    @Assisted params: WorkerParameters,
    private val dao: DownloadDao,
    private val client: OkHttpClient,
) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val fileId = inputData.getLong(KEY_FILE_ID, -1)
        val entity = dao.get(fileId) ?: return@withContext Result.failure()
        if (entity.status == TransferStatus.DONE) return@withContext Result.success()
        val dest = File(entity.localPath)
        val part = File(entity.localPath + ".part")
        dest.parentFile?.mkdirs()

        val have = if (part.exists()) part.length() else 0L
        val remaining = (entity.totalBytes - have).coerceAtLeast(0)
        if (!Files.hasSpaceFor(dest.parentFile!!, remaining)) {
            dao.progress(fileId, have, entity.totalBytes, TransferStatus.FAILED, "Not enough free storage. Free up ${Files.humanBytes(remaining)} and retry.")
            return@withContext Result.failure()
        }
        runCatching { setForeground(Notifications.progress(applicationContext, fileId.toInt(), entity.title, -1)) }
        dao.progress(fileId, have, entity.totalBytes, TransferStatus.RUNNING, null)

        try {
            val req = Request.Builder()
                .url("${AppInfo.API_BASE_URL}files/$fileId/content")
                .apply { if (have > 0) header("Range", "bytes=$have-") }
                .build()
            client.newCall(req).execute().use { res ->
                if (res.code == 416) { part.renameTo(dest) } else {
                    if (!res.isSuccessful) throw retrofit2.HttpException(retrofit2.Response.error<Any>(res.code, res.body!!))
                    val resumed = res.code == 206
                    val total = if (resumed) have + res.body!!.contentLength() else res.body!!.contentLength()
                    var written = if (resumed) have else 0L
                    RandomAccessFile(part, "rw").use { raf ->
                        if (!resumed) raf.setLength(0)
                        raf.seek(written)
                        val buf = ByteArray(128 * 1024)
                        var lastUpdate = 0L
                        res.body!!.byteStream().use { input ->
                            while (true) {
                                ensureActive() // pause/cancel → keep partial file
                                val n = input.read(buf)
                                if (n < 0) break
                                raf.write(buf, 0, n)
                                written += n
                                val now = System.currentTimeMillis()
                                if (now - lastUpdate > 700) {
                                    lastUpdate = now
                                    val pct = if (total > 0) (written * 100 / total).toInt() else -1
                                    dao.progress(fileId, written, total, TransferStatus.RUNNING, null)
                                    setProgress(workDataOf(KEY_PROGRESS to pct))
                                    runCatching { setForeground(Notifications.progress(applicationContext, fileId.toInt(), entity.title, pct)) }
                                }
                            }
                        }
                    }
                    if (total > 0 && written < total) throw java.io.IOException("Connection lost")
                    part.renameTo(dest)
                }
            }
            if (entity.sha256 != null && dest.length() < 300L * 1024 * 1024 && sha256(dest) != entity.sha256) {
                dest.delete()
                dao.progress(fileId, 0, entity.totalBytes, TransferStatus.FAILED, "Downloaded file was corrupted. Please retry.")
                return@withContext Result.failure()
            }
            dao.progress(fileId, dest.length(), dest.length(), TransferStatus.DONE, null)
            Result.success()
        } catch (e: kotlinx.coroutines.CancellationException) {
            dao.progress(fileId, part.length(), entity.totalBytes, TransferStatus.PAUSED, null)
            throw e
        } catch (t: Throwable) {
            val err = ErrorMapper.from(t)
            val bytes = part.length()
            if (err.isRetryable && runAttemptCount < 6) {
                dao.progress(fileId, bytes, entity.totalBytes, TransferStatus.QUEUED, "Waiting for connection… (${err.message})")
                Result.retry()
            } else {
                dao.progress(fileId, bytes, entity.totalBytes, TransferStatus.FAILED, err.message)
                Result.failure()
            }
        }
    }

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { s -> val b = ByteArray(256 * 1024); while (true) { val n = s.read(b); if (n < 0) break; md.update(b, 0, n) } }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val KEY_FILE_ID = "file_id"
        const val KEY_PROGRESS = "progress"
        fun uniqueName(fileId: Long) = "download-$fileId"
    }
}
