package site.learnfastacademy.app.data.work

import android.content.Context
import android.net.Uri
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import site.learnfastacademy.app.core.network.AppError
import site.learnfastacademy.app.core.network.ErrorMapper
import site.learnfastacademy.app.core.storage.TokenStore
import site.learnfastacademy.app.data.local.TransferStatus
import site.learnfastacademy.app.data.local.UploadTaskDao
import site.learnfastacademy.app.data.remote.LfaApi
import java.io.InputStream

/**
 * Resumable chunked upload of teacher content (videos, books) to the
 * learnfastacademy.site hosting cloud. Each chunk is idempotent, so retries
 * and app restarts continue from the chunks the server reports as missing.
 */
@HiltWorker
class UploadWorker @AssistedInject constructor(
    @Assisted ctx: Context,
    @Assisted params: WorkerParameters,
    private val dao: UploadTaskDao,
    private val api: LfaApi,
    private val json: Json,
    private val tokens: TokenStore,
) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val id = inputData.getLong(KEY_TASK_ID, -1)
        var task = dao.get(id) ?: return@withContext Result.failure()
        if (task.status == TransferStatus.DONE) return@withContext Result.success()
        val uid = tokens.currentUserId()
        if (uid == null || (task.ownerId != 0L && task.ownerId != uid)) {
            dao.upsert(task.copy(status = TransferStatus.PAUSED, error = "Continues when the teacher who started it signs in."))
            return@withContext Result.success()
        }
        runCatching { setForeground(Notifications.progress(applicationContext, 50_000 + id.toInt(), "Uploading ${task.fileName}", -1)) }
        try {
            task = task.copy(status = TransferStatus.RUNNING, error = null).also { dao.upsert(it) }
            if (task.resultFileId == null) {
                var session = task.serverUploadId?.let { runCatching { api.uploadStatus(it) }.getOrNull() }
                if (session == null || session.status == "aborted") {
                    session = api.initUpload(buildJsonObject {
                        put("purpose", task.purpose); put("file_name", task.fileName)
                        put("mime", task.mime); put("total_bytes", task.sizeBytes)
                    })
                    task = task.copy(serverUploadId = session.uploadId, uploadedBytes = 0).also { dao.upsert(it) }
                }
                val chunk = session.chunkBytes
                val missing = session.missingChunks.toSortedSet()
                var done = (session.totalChunks - missing.size).toLong()
                val cr = applicationContext.contentResolver
                cr.openInputStream(Uri.parse(task.sourceUri))!!.use { input ->
                    var position = 0L
                    for (index in missing) {
                        val start = index * chunk
                        skipFully(input, start - position)
                        val len = minOf(chunk, task.sizeBytes - start).toInt()
                        val bytes = ByteArray(len)
                        readFully(input, bytes)
                        position = start + len
                        api.putChunk(task.serverUploadId!!, index, bytes.toRequestBody("application/octet-stream".toMediaType()))
                        done++
                        val pct = (done * 100 / session.totalChunks).toInt()
                        task = task.copy(uploadedBytes = minOf(task.sizeBytes, done * chunk)).also { dao.upsert(it) }
                        setProgress(workDataOf(KEY_PROGRESS to pct))
                        runCatching { setForeground(Notifications.progress(applicationContext, 50_000 + id.toInt(), "Uploading ${task.fileName}", pct)) }
                    }
                }
                val file = api.completeUpload(task.serverUploadId!!)
                task = task.copy(resultFileId = file.id, uploadedBytes = task.sizeBytes).also { dao.upsert(it) }
            }
            // Create the lesson/material record that points at the uploaded file.
            if (task.createEndpoint != null && task.createJson != null) {
                val body = json.parseToJsonElement(task.createJson!!).jsonObject
                val withFile = JsonObject(body + (fileKey(task.purpose) to JsonPrimitive(task.resultFileId)))
                api.postJson(task.createEndpoint!!, withFile)
            }
            dao.upsert(task.copy(status = TransferStatus.DONE, error = null))
            Result.success()
        } catch (e: kotlinx.coroutines.CancellationException) {
            dao.upsert(task.copy(status = TransferStatus.PAUSED))
            throw e
        } catch (t: Throwable) {
            val err = ErrorMapper.from(t)
            val sessionGone = err is AppError.Conflict && err.code == "upload_expired" || err is AppError.NotFound
            if (sessionGone) task = task.copy(serverUploadId = null, uploadedBytes = 0)
            if ((err.isRetryable || sessionGone) && runAttemptCount < 8) {
                dao.upsert(task.copy(status = TransferStatus.QUEUED, error = "Will retry: ${err.message}"))
                Result.retry()
            } else {
                dao.upsert(task.copy(status = TransferStatus.FAILED, error = err.message))
                Result.failure()
            }
        }
    }

    private fun fileKey(purpose: String) = when (purpose) {
        "assignment_prompt" -> "prompt_file_id"
        "thumbnail" -> "thumbnail_file_id"
        else -> "file_id"
    }

    private fun skipFully(input: InputStream, n: Long) {
        var left = n
        while (left > 0) {
            val s = input.skip(left)
            if (s <= 0) { if (input.read() < 0) error("Source file is shorter than expected"); left-- } else left -= s
        }
    }

    private fun readFully(input: InputStream, buf: ByteArray) {
        var off = 0
        while (off < buf.size) {
            val n = input.read(buf, off, buf.size - off)
            if (n < 0) error("Source file changed during upload")
            off += n
        }
    }

    companion object {
        const val KEY_TASK_ID = "task_id"
        const val KEY_PROGRESS = "progress"
        fun uniqueName(id: Long) = "upload-$id"
    }
}
