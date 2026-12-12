package site.learnfastacademy.app.data.repository

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import site.learnfastacademy.app.core.network.Outcome
import site.learnfastacademy.app.core.network.safeCall
import site.learnfastacademy.app.core.util.Files
import site.learnfastacademy.app.data.local.PdfBookmarkEntity
import site.learnfastacademy.app.data.local.ReaderDao
import site.learnfastacademy.app.data.local.ReadingPositionEntity
import site.learnfastacademy.app.data.local.VideoResumeDao
import site.learnfastacademy.app.data.local.VideoResumeEntity
import site.learnfastacademy.app.data.remote.LfaApi
import site.learnfastacademy.app.domain.model.Material
import site.learnfastacademy.app.domain.model.VideoLesson
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Books/notes/PDFs and video lessons. */
@Singleton
class ContentRepository @Inject constructor(
    @ApplicationContext private val ctx: Context,
    private val api: LfaApi,
    private val cache: ResponseCache,
    private val transfers: TransferRepository,
    private val reader: ReaderDao,
    private val downloads: site.learnfastacademy.app.data.local.DownloadDao,
    private val resume: VideoResumeDao,
    private val json: Json,
) {
    // ---------------------------------------------------------------- materials
    suspend fun materials(batchId: Long?, subjectId: Long? = null, chapterId: Long? = null, query: String? = null) =
        cache.fetch("materials:$batchId:$subjectId:$chapterId:$query", ListSerializer(Material.serializer())) {
            api.materials(filters("batch_id" to batchId, "subject_id" to subjectId, "chapter_id" to chapterId, "q" to query?.ifBlank { null }))
        }

    suspend fun material(id: Long): Outcome<Material> = when (val r = cache.fetch("material:$id", Material.serializer()) { api.material(id) }) {
        is Outcome.Success -> Outcome.Success(r.value.data)
        is Outcome.Failure -> downloads.byRef("pdf", id)?.metaJson?.let(::decodeOfflineMaterial)?.let { Outcome.Success(it) } ?: r
    }

    suspend fun saveMaterial(id: Long?, body: JsonObject) = safeCall { if (id == null) api.createMaterial(body) else api.updateMaterial(id, body) }
    suspend fun deleteMaterial(id: Long) = safeCall { api.deleteMaterial(id) }

    /**
     * Returns a local PDF file to render: the offline copy if downloaded,
     * otherwise a cached copy (downloaded on demand with progress).
     */
    suspend fun ensureLocalPdf(fileId: Long, expectedSize: Long, onProgress: (Float) -> Unit): Outcome<File> = withContext(Dispatchers.IO) {
        transfers.localFileIfDownloaded(fileId)?.let { return@withContext Outcome.Success(it) }
        val cached = File(Files.pdfCacheDir(ctx), "$fileId.pdf")
        if (cached.exists() && (expectedSize <= 0 || cached.length() == expectedSize)) return@withContext Outcome.Success(cached)
        safeCall {
            val tmp = File(cached.path + ".tmp")
            val body = api.download(fileId)
            val total = body.contentLength().takeIf { it > 0 } ?: expectedSize
            body.byteStream().use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var read = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        read += n
                        if (total > 0) onProgress(read.toFloat() / total)
                    }
                }
            }
            tmp.renameTo(cached)
            cached
        }
    }

    fun bookmarks(materialId: Long) = reader.bookmarks(materialId)
    suspend fun addBookmark(materialId: Long, page: Int, label: String) = reader.addBookmark(PdfBookmarkEntity(materialId = materialId, page = page, label = label))
    suspend fun removeBookmark(materialId: Long, page: Int) = reader.removeBookmark(materialId, page)
    suspend fun lastPage(materialId: Long) = reader.position(materialId)?.page
    suspend fun saveLastPage(materialId: Long, page: Int) = reader.savePosition(ReadingPositionEntity(materialId, page))

    suspend fun downloadMaterial(m: Material) = transfers.enqueueDownload(
        "pdf", m.id, m.fileId, m.title, listOfNotNull(m.subjectName, m.chapterTitle).joinToString(" · "),
        m.sizeBytes, m.sha256, json.encodeToString(Material.serializer(), m),
    )

    // ---------------------------------------------------------------- videos
    suspend fun videos(batchId: Long?, subjectId: Long? = null, chapterId: Long? = null) =
        cache.fetch("videos:$batchId:$subjectId:$chapterId", ListSerializer(VideoLesson.serializer())) {
            api.videos(filters("batch_id" to batchId, "subject_id" to subjectId, "chapter_id" to chapterId))
        }

    suspend fun video(id: Long): Outcome<VideoLesson> = when (val r = cache.fetch("video:$id", VideoLesson.serializer()) { api.video(id) }) {
        is Outcome.Success -> Outcome.Success(r.value.data)
        is Outcome.Failure -> downloads.byRef("video", id)?.metaJson?.let(::decodeOfflineVideo)?.let { Outcome.Success(it) } ?: r
    }

    suspend fun updateVideo(id: Long, body: JsonObject) = safeCall { api.updateVideo(id, body) }
    suspend fun deleteVideo(id: Long) = safeCall { api.deleteVideo(id) }

    /** URL for streaming (signed so ExoPlayer doesn't need auth headers) — or the offline file. */
    suspend fun playbackUri(v: VideoLesson): Outcome<String> {
        transfers.localFileIfDownloaded(v.fileId)?.let { return Outcome.Success(android.net.Uri.fromFile(it).toString()) }
        return when (val r = safeCall { api.signedUrl(v.fileId) }) {
            is Outcome.Success -> Outcome.Success(r.value.url)
            is Outcome.Failure -> r
        }
    }

    suspend fun downloadVideo(v: VideoLesson) = transfers.enqueueDownload(
        "video", v.id, v.fileId, v.title, listOfNotNull(v.subjectName, v.chapterTitle).joinToString(" · "),
        v.sizeBytes, null, json.encodeToString(VideoLesson.serializer(), v),
    )

    suspend fun resumePosition(v: VideoLesson): Int = maxOf(resume.get(v.id)?.positionSec ?: 0, v.myPositionSec)

    /** Saved locally first (works offline), then pushed to the server best-effort. */
    suspend fun savePosition(videoId: Long, positionSec: Int, completed: Boolean) {
        val now = System.currentTimeMillis()
        resume.upsert(VideoResumeEntity(videoId, positionSec, completed, synced = false, updatedAt = now))
        val ok = safeCall {
            api.saveVideoProgress(videoId, buildJsonObject { put("position_sec", positionSec); put("completed", completed) })
        }
        if (ok is Outcome.Success) resume.markSynced(videoId, now)
    }

    fun decodeOfflineVideo(meta: String?) = meta?.let { runCatching { json.decodeFromString(VideoLesson.serializer(), it) }.getOrNull() }
    fun decodeOfflineMaterial(meta: String?) = meta?.let { runCatching { json.decodeFromString(Material.serializer(), it) }.getOrNull() }
}
