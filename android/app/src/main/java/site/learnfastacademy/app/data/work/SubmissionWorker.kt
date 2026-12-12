package site.learnfastacademy.app.data.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import site.learnfastacademy.app.core.network.ErrorMapper
import site.learnfastacademy.app.core.util.Files
import site.learnfastacademy.app.core.storage.TokenStore
import site.learnfastacademy.app.data.local.SubmissionQueueDao
import site.learnfastacademy.app.data.local.SubmissionState
import site.learnfastacademy.app.data.remote.LfaApi
import java.io.File

/**
 * Uploads a queued assignment submission page-by-page (photos compressed
 * first), then attaches all pages in order. Already-uploaded pages are skipped
 * on retry, so a dropped connection never re-sends finished pages.
 */
@HiltWorker
class SubmissionWorker @AssistedInject constructor(
    @Assisted ctx: Context,
    @Assisted params: WorkerParameters,
    private val dao: SubmissionQueueDao,
    private val api: LfaApi,
    private val tokens: TokenStore,
) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val id = inputData.getLong(KEY_ID, -1)
        val sub = dao.get(id) ?: return@withContext Result.failure()
        if (sub.state == SubmissionState.DONE) return@withContext Result.success()
        val uid = tokens.currentUserId()
        if (uid == null || (sub.ownerId != 0L && sub.ownerId != uid)) {
            // Belongs to another account: keep it queued until that student signs in again.
            dao.setState(id, SubmissionState.QUEUED, 0, "Will upload when its owner signs in.")
            return@withContext Result.success()
        }
        val pages = dao.pages(id)
        try {
            dao.setState(id, SubmissionState.UPLOADING, 0, null)
            val fileIds = mutableListOf<Long>()
            pages.forEachIndexed { i, page ->
                val remote = page.remoteFileId ?: run {
                    val src = File(page.localPath)
                    val isImage = page.mime.startsWith("image/")
                    val toSend = if (isImage) Files.compressImage(src, File(src.parentFile, "c_${src.name}.jpg")) else src
                    val mime = if (isImage) "image/jpeg" else page.mime
                    val part = MultipartBody.Part.createFormData("file", toSend.name, toSend.asRequestBody(mime.toMediaType()))
                    val f = api.uploadFile("submission".toRequestBody("text/plain".toMediaType()), part)
                    dao.setPageRemote(page.id, f.id)
                    if (toSend != src) toSend.delete()
                    f.id
                }
                fileIds += remote
                dao.setState(id, SubmissionState.UPLOADING, ((i + 1) * 90) / pages.size, null)
            }
            api.submit(sub.assignmentId, buildJsonObject {
                put("file_ids", JsonArray(fileIds.map(::JsonPrimitive)))
                put("note", sub.note)
            })
            dao.setState(id, SubmissionState.DONE, 100, null)
            pages.forEach { File(it.localPath).delete() }
            Result.success()
        } catch (e: kotlinx.coroutines.CancellationException) {
            dao.setState(id, SubmissionState.QUEUED, 0, null)
            throw e
        } catch (t: Throwable) {
            val err = ErrorMapper.from(t)
            if (err.isRetryable && runAttemptCount < 10) {
                dao.setState(id, SubmissionState.QUEUED, 0, "Waiting for internet to upload… (${err.message})")
                Result.retry()
            } else {
                dao.setState(id, SubmissionState.FAILED, 0, err.message)
                Result.failure()
            }
        }
    }

    companion object {
        const val KEY_ID = "submission_local_id"
        fun uniqueName(id: Long) = "submission-$id"
    }
}
