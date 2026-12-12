package site.learnfastacademy.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {
    @Query("SELECT * FROM offline_downloads ORDER BY updatedAt DESC") fun observeAll(): Flow<List<OfflineDownloadEntity>>
    @Query("SELECT * FROM offline_downloads WHERE fileId = :fileId") fun observe(fileId: Long): Flow<OfflineDownloadEntity?>
    @Query("SELECT * FROM offline_downloads WHERE fileId = :fileId") suspend fun get(fileId: Long): OfflineDownloadEntity?
    @Query("SELECT * FROM offline_downloads WHERE kind = :kind AND refId = :refId") suspend fun byRef(kind: String, refId: Long): OfflineDownloadEntity?
    @Upsert suspend fun upsert(e: OfflineDownloadEntity)
    @Query("UPDATE offline_downloads SET downloadedBytes = :bytes, totalBytes = :total, status = :status, error = :error, updatedAt = :now WHERE fileId = :fileId")
    suspend fun progress(fileId: Long, bytes: Long, total: Long, status: TransferStatus, error: String?, now: Long = System.currentTimeMillis())
    @Query("DELETE FROM offline_downloads WHERE fileId = :fileId") suspend fun delete(fileId: Long)
    @Query("SELECT COALESCE(SUM(downloadedBytes),0) FROM offline_downloads") fun observeUsedBytes(): Flow<Long>
    @Query("UPDATE offline_downloads SET status = 'PAUSED' WHERE status IN ('QUEUED','RUNNING','WAITING_FOR_WIFI')") suspend fun pauseActive()
}

@Dao
interface ReaderDao {
    @Query("SELECT * FROM pdf_bookmarks WHERE materialId = :materialId ORDER BY page") fun bookmarks(materialId: Long): Flow<List<PdfBookmarkEntity>>
    @Insert suspend fun addBookmark(b: PdfBookmarkEntity)
    @Query("DELETE FROM pdf_bookmarks WHERE materialId = :materialId AND page = :page") suspend fun removeBookmark(materialId: Long, page: Int)
    @Query("SELECT * FROM reading_positions WHERE materialId = :materialId") suspend fun position(materialId: Long): ReadingPositionEntity?
    @Upsert suspend fun savePosition(p: ReadingPositionEntity)
}

@Dao
interface VideoResumeDao {
    @Query("SELECT * FROM video_resume WHERE videoId = :id") suspend fun get(id: Long): VideoResumeEntity?
    @Upsert suspend fun upsert(e: VideoResumeEntity)
    @Query("SELECT * FROM video_resume WHERE synced = 0") suspend fun unsynced(): List<VideoResumeEntity>
    @Query("UPDATE video_resume SET synced = 1 WHERE videoId = :id AND updatedAt <= :at") suspend fun markSynced(id: Long, at: Long)
    @Query("DELETE FROM video_resume") suspend fun clear()
}

@Dao
interface SubmissionQueueDao {
    @Query("SELECT * FROM pending_submissions WHERE state != 'DONE' AND (ownerId = :owner OR ownerId = 0) ORDER BY createdAt DESC")
    fun observeOpen(owner: Long): Flow<List<PendingSubmissionEntity>>
    @Query("SELECT * FROM pending_submissions WHERE assignmentId = :assignmentId AND state != 'DONE' AND (ownerId = :owner OR ownerId = 0) ORDER BY id DESC LIMIT 1")
    fun observeForAssignment(assignmentId: Long, owner: Long): Flow<PendingSubmissionEntity?>
    @Query("SELECT id FROM pending_submissions WHERE state IN ('QUEUED','UPLOADING') AND (ownerId = :owner OR ownerId = 0)")
    suspend fun resumableIds(owner: Long): List<Long>
    @Query("SELECT * FROM pending_submissions WHERE id = :id") suspend fun get(id: Long): PendingSubmissionEntity?
    @Query("SELECT * FROM pending_submission_pages WHERE submissionId = :id ORDER BY seq") suspend fun pages(id: Long): List<PendingPageEntity>
    @Insert suspend fun insert(s: PendingSubmissionEntity): Long
    @Insert suspend fun insertPages(p: List<PendingPageEntity>)
    @Query("UPDATE pending_submissions SET state = :state, progress = :progress, error = :error WHERE id = :id")
    suspend fun setState(id: Long, state: SubmissionState, progress: Int, error: String?)
    @Query("UPDATE pending_submission_pages SET remoteFileId = :fileId WHERE id = :pageId") suspend fun setPageRemote(pageId: Long, fileId: Long)
    @Query("DELETE FROM pending_submissions WHERE id = :id") suspend fun delete(id: Long)

    @Transaction
    suspend fun createQueued(s: PendingSubmissionEntity, pages: List<PendingPageEntity>): Long {
        val id = insert(s)
        insertPages(pages.mapIndexed { i, p -> p.copy(submissionId = id, seq = i) })
        return id
    }
}

@Dao
interface UploadTaskDao {
    @Query("SELECT * FROM upload_tasks WHERE ownerId = :owner OR ownerId = 0 ORDER BY createdAt DESC") fun observeAll(owner: Long): Flow<List<UploadTaskEntity>>
    @Query("SELECT id FROM upload_tasks WHERE status IN ('QUEUED','RUNNING','PAUSED') AND (ownerId = :owner OR ownerId = 0)")
    suspend fun resumableIds(owner: Long): List<Long>
    @Query("SELECT * FROM upload_tasks WHERE id = :id") suspend fun get(id: Long): UploadTaskEntity?
    @Query("SELECT * FROM upload_tasks WHERE id = :id") fun observe(id: Long): Flow<UploadTaskEntity?>
    @Insert suspend fun insert(t: UploadTaskEntity): Long
    @Upsert suspend fun upsert(t: UploadTaskEntity)
    @Query("DELETE FROM upload_tasks WHERE id = :id") suspend fun delete(id: Long)
}

@Dao
interface CacheDao {
    @Query("SELECT * FROM cached_responses WHERE `key` = :key") suspend fun get(key: String): CachedResponseEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(e: CachedResponseEntity)
    @Query("DELETE FROM cached_responses") suspend fun clear()
}

@Dao
interface ExamDraftDao {
    @Query("SELECT * FROM exam_drafts WHERE attemptId = :id") suspend fun get(id: Long): ExamDraftEntity?
    @Upsert suspend fun save(d: ExamDraftEntity)
    @Query("DELETE FROM exam_drafts WHERE attemptId = :id") suspend fun delete(id: Long)
}
