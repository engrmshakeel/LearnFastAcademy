package site.learnfastacademy.app.data.repository

import android.content.Context
import android.net.Uri
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.workDataOf
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.serialization.json.JsonObject
import site.learnfastacademy.app.core.network.AppError
import site.learnfastacademy.app.core.network.Outcome
import site.learnfastacademy.app.core.storage.SettingsStore
import site.learnfastacademy.app.core.storage.TokenStore
import site.learnfastacademy.app.core.util.Files
import site.learnfastacademy.app.data.local.*
import site.learnfastacademy.app.data.work.DownloadWorker
import site.learnfastacademy.app.data.work.SubmissionWorker
import site.learnfastacademy.app.data.work.UploadWorker
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Offline downloads (students) and resumable uploads (teachers + student submissions). */
@Singleton
class TransferRepository @Inject constructor(
    @ApplicationContext private val ctx: Context,
    private val wm: WorkManager,
    private val downloads: DownloadDao,
    private val uploads: UploadTaskDao,
    private val submissions: SubmissionQueueDao,
    private val settings: SettingsStore,
    private val tokens: TokenStore,
) {
    /** Id of the signed-in user, or -1 when signed out (matches no queued item). */
    private val ownerFlow = tokens.userFlow.map { it?.id ?: -1L }.distinctUntilChanged()
    private suspend fun owner(): Long = tokens.currentUserId() ?: -1L

    // ---------------------------------------------------------------- downloads
    fun observeDownloads(): Flow<List<OfflineDownloadEntity>> = downloads.observeAll()
    fun observeDownload(fileId: Long): Flow<OfflineDownloadEntity?> = downloads.observe(fileId)
    fun observeUsedBytes(): Flow<Long> = downloads.observeUsedBytes()
    fun freeBytes(): Long = Files.freeBytes(ctx.filesDir)

    suspend fun localFileIfDownloaded(fileId: Long): File? =
        downloads.get(fileId)?.takeIf { it.status == TransferStatus.DONE }?.let { File(it.localPath) }?.takeIf { it.exists() }

    suspend fun enqueueDownload(
        kind: String, refId: Long, fileId: Long, title: String, subtitle: String?,
        sizeBytes: Long, sha256: String?, metaJson: String?, wifiOnlyOverride: Boolean? = null,
    ): Outcome<Unit> {
        val dir = Files.offlineDir(ctx, if (kind == "video") "videos" else "pdfs")
        if (!Files.hasSpaceFor(dir, sizeBytes)) {
            return Outcome.Failure(AppError.Storage(
                "Not enough storage: need ${Files.humanBytes(sizeBytes)}, only ${Files.humanBytes(Files.freeBytes(dir))} free. Delete some offline downloads first.",
            ))
        }
        val wifiOnly = wifiOnlyOverride ?: settings.current().wifiOnlyDownloads
        val ext = if (kind == "video") "mp4" else "pdf"
        val existing = downloads.get(fileId)
        downloads.upsert(
            OfflineDownloadEntity(
                fileId = fileId, kind = kind, refId = refId, title = title, subtitle = subtitle,
                localPath = File(dir, "$fileId.$ext").absolutePath, totalBytes = sizeBytes,
                downloadedBytes = existing?.downloadedBytes ?: 0, status = TransferStatus.QUEUED,
                wifiOnly = wifiOnly, sha256 = sha256, metaJson = metaJson,
            ),
        )
        startDownloadWork(fileId, wifiOnly)
        return Outcome.Success(Unit)
    }

    private fun startDownloadWork(fileId: Long, wifiOnly: Boolean) {
        val req = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(workDataOf(DownloadWorker.KEY_FILE_ID to fileId))
            .setConstraints(Constraints.Builder()
                .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .setRequiresStorageNotLow(true).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 20, TimeUnit.SECONDS)
            .addTag("download")
            .build()
        wm.enqueueUniqueWork(DownloadWorker.uniqueName(fileId), ExistingWorkPolicy.KEEP, req)
    }

    suspend fun pauseDownload(fileId: Long) {
        wm.cancelUniqueWork(DownloadWorker.uniqueName(fileId))
        downloads.get(fileId)?.let { downloads.progress(fileId, it.downloadedBytes, it.totalBytes, TransferStatus.PAUSED, null) }
    }

    suspend fun resumeDownload(fileId: Long, forceMobileData: Boolean = false) {
        val e = downloads.get(fileId) ?: return
        val wifiOnly = e.wifiOnly && !forceMobileData
        downloads.upsert(e.copy(status = TransferStatus.QUEUED, error = null, wifiOnly = wifiOnly))
        wm.cancelUniqueWork(DownloadWorker.uniqueName(fileId))
        startDownloadWork(fileId, wifiOnly)
    }

    /** Cancel an in-progress download or delete a finished one (frees storage). */
    suspend fun deleteDownload(fileId: Long) {
        wm.cancelUniqueWork(DownloadWorker.uniqueName(fileId))
        downloads.get(fileId)?.let {
            File(it.localPath).delete()
            File(it.localPath + ".part").delete()
        }
        downloads.delete(fileId)
    }

    // ---------------------------------------------------------------- teacher uploads
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeUploads(): Flow<List<UploadTaskEntity>> = ownerFlow.flatMapLatest { uploads.observeAll(it) }
    fun observeUpload(id: Long): Flow<UploadTaskEntity?> = uploads.observe(id)

    /**
     * Queue a resumable upload. When [createEndpoint]/[createBody] are given the
     * worker POSTs the body (plus the new file id) after the upload finishes,
     * e.g. "videos" + {batch_id, title, markers…}.
     */
    suspend fun enqueueUpload(uri: Uri, purpose: String, createEndpoint: String?, createBody: JsonObject?): Outcome<Long> {
        val cr = ctx.contentResolver
        runCatching { cr.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val name = Files.displayName(cr, uri)
        val size = Files.size(cr, uri)
        if (size <= 0) return Outcome.Failure(AppError.Validation("Could not read the selected file.", emptyMap()))
        val mime = Files.mime(cr, uri, name)
        val maxBytes = if (purpose == "video") 2L * 1024 * 1024 * 1024 else 200L * 1024 * 1024
        if (size > maxBytes) return Outcome.Failure(AppError.Validation("File is too large (max ${Files.humanBytes(maxBytes)}).", emptyMap()))
        val id = uploads.insert(
            UploadTaskEntity(
                sourceUri = uri.toString(), fileName = name, mime = mime, sizeBytes = size, purpose = purpose,
                status = TransferStatus.QUEUED, createEndpoint = createEndpoint, createJson = createBody?.toString(),
                ownerId = owner(),
            ),
        )
        startUploadWork(id)
        return Outcome.Success(id)
    }

    fun startUploadWork(id: Long) {
        val req = OneTimeWorkRequestBuilder<UploadWorker>()
            .setInputData(workDataOf(UploadWorker.KEY_TASK_ID to id))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag("upload")
            .build()
        wm.enqueueUniqueWork(UploadWorker.uniqueName(id), ExistingWorkPolicy.REPLACE, req)
    }

    suspend fun cancelUpload(id: Long) {
        wm.cancelUniqueWork(UploadWorker.uniqueName(id))
        uploads.delete(id)
    }

    // ---------------------------------------------------------------- student submissions
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeSubmissionQueue() = ownerFlow.flatMapLatest { submissions.observeOpen(it) }
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeSubmissionFor(assignmentId: Long) = ownerFlow.flatMapLatest { submissions.observeForAssignment(assignmentId, it) }

    /** Copies pages into app storage (so gallery deletions can't break the upload), then queues them. */
    suspend fun queueSubmission(assignmentId: Long, title: String, note: String?, pages: List<Pair<Uri, String>>): Long {
        val dir = Files.submissionDir(ctx)
        val stored = pages.mapIndexed { i, (uri, mime) ->
            val ext = if (mime == "application/pdf") "pdf" else "jpg"
            val dest = File(dir, "a${assignmentId}_${System.currentTimeMillis()}_$i.$ext")
            if (uri.scheme == "file") File(uri.path!!).copyTo(dest, overwrite = true) else Files.copyToFile(ctx.contentResolver, uri, dest)
            PendingPageEntity(submissionId = 0, localPath = dest.absolutePath, mime = mime, seq = i)
        }
        val id = submissions.createQueued(
            PendingSubmissionEntity(assignmentId = assignmentId, assignmentTitle = title, note = note, state = SubmissionState.QUEUED, ownerId = owner()),
            stored,
        )
        startSubmissionWork(id)
        return id
    }

    fun startSubmissionWork(id: Long) {
        val req = OneTimeWorkRequestBuilder<SubmissionWorker>()
            .setInputData(workDataOf(SubmissionWorker.KEY_ID to id))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .addTag("submission")
            .build()
        wm.enqueueUniqueWork(SubmissionWorker.uniqueName(id), ExistingWorkPolicy.REPLACE, req)
    }

    // ---------------------------------------------------------------- session changes
    /** After sign-in (or "Sync now"): restart this user's unfinished uploads and submissions. */
    suspend fun resumeForUser(userId: Long) {
        submissions.resumableIds(userId).forEach(::startSubmissionWork)
        uploads.resumableIds(userId).forEach(::startUploadWork)
    }

    /** On logout: stop all network transfers. Queued items stay saved and continue when their owner signs in again. */
    suspend fun stopAllForLogout() {
        wm.cancelAllWorkByTag("submission")
        wm.cancelAllWorkByTag("upload")
        wm.cancelAllWorkByTag("download")
        downloads.pauseActive()
    }

    suspend fun discardSubmission(id: Long) {
        wm.cancelUniqueWork(SubmissionWorker.uniqueName(id))
        submissions.pages(id).forEach { File(it.localPath).delete() }
        submissions.delete(id)
    }
}
