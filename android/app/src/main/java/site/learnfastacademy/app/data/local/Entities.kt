package site.learnfastacademy.app.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class TransferStatus { QUEUED, RUNNING, PAUSED, DONE, FAILED, WAITING_FOR_WIFI }

/** A video or PDF downloaded from learnfastacademy.site for offline use. */
@Entity(tableName = "offline_downloads")
data class OfflineDownloadEntity(
    @PrimaryKey val fileId: Long,
    val kind: String,              // "video" | "pdf"
    val refId: Long,               // video id or material id
    val title: String,
    val subtitle: String?,
    val localPath: String,
    val totalBytes: Long,
    val downloadedBytes: Long,
    val status: TransferStatus,
    val error: String? = null,
    val wifiOnly: Boolean = true,
    val sha256: String? = null,
    val metaJson: String? = null,  // serialized VideoLesson / Material for offline detail screens
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "pdf_bookmarks", indices = [Index("materialId")])
data class PdfBookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val materialId: Long,
    val page: Int,          // 1-based
    val label: String,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "reading_positions")
data class ReadingPositionEntity(
    @PrimaryKey val materialId: Long,
    val page: Int,
    val updatedAt: Long = System.currentTimeMillis(),
)

/** Local resume position; synced to the server when online. */
@Entity(tableName = "video_resume")
data class VideoResumeEntity(
    @PrimaryKey val videoId: Long,
    val positionSec: Int,
    val completed: Boolean,
    val synced: Boolean,
    val updatedAt: Long = System.currentTimeMillis(),
)

enum class SubmissionState { DRAFT, QUEUED, UPLOADING, FAILED, DONE }

/** Assignment submission drafted offline and queued for upload. */
@Entity(tableName = "pending_submissions", indices = [Index("assignmentId")])
data class PendingSubmissionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val assignmentId: Long,
    val assignmentTitle: String,
    val note: String?,
    val state: SubmissionState,
    val progress: Int = 0,
    val error: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    /** Signed-in user who queued it (0 = queued by v1.0, before owners were tracked). */
    @ColumnInfo(defaultValue = "0") val ownerId: Long = 0,
)

@Entity(
    tableName = "pending_submission_pages",
    foreignKeys = [ForeignKey(
        entity = PendingSubmissionEntity::class, parentColumns = ["id"], childColumns = ["submissionId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("submissionId")],
)
data class PendingPageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val submissionId: Long,
    val localPath: String,        // copied into app storage so the gallery item can't disappear
    val mime: String,
    val seq: Int,
    val remoteFileId: Long? = null, // set once this page is uploaded (resume-safe)
)

/** Teacher upload (video lesson / book PDF) using the chunked, resumable upload API. */
@Entity(tableName = "upload_tasks")
data class UploadTaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceUri: String,
    val fileName: String,
    val mime: String,
    val sizeBytes: Long,
    val purpose: String,          // video | material | thumbnail | assignment_prompt
    val serverUploadId: String? = null,
    val uploadedBytes: Long = 0,
    val status: TransferStatus,
    val resultFileId: Long? = null,
    val createJson: String? = null,  // body to POST after upload (videos / materials) — file_id is filled in
    val createEndpoint: String? = null,
    val error: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    /** Teacher who queued it (0 = queued by v1.0). Uploads only run while this user is signed in. */
    @ColumnInfo(defaultValue = "0") val ownerId: Long = 0,
)

/** Generic last-known-good cache for list endpoints (offline-first reads). */
@Entity(tableName = "cached_responses")
data class CachedResponseEntity(
    @PrimaryKey val key: String,
    val json: String,
    val updatedAt: Long = System.currentTimeMillis(),
)

/** Exam answers mirrored locally every change so a crash or kill never loses work. */
@Entity(tableName = "exam_drafts")
data class ExamDraftEntity(
    @PrimaryKey val attemptId: Long,
    val answersJson: String,
    val updatedAt: Long = System.currentTimeMillis(),
)
