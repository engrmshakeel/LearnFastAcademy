package site.learnfastacademy.app.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        OfflineDownloadEntity::class, PdfBookmarkEntity::class, ReadingPositionEntity::class,
        VideoResumeEntity::class, PendingSubmissionEntity::class, PendingPageEntity::class,
        UploadTaskEntity::class, CachedResponseEntity::class, ExamDraftEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class LfaDatabase : RoomDatabase() {
    abstract fun downloads(): DownloadDao
    abstract fun reader(): ReaderDao
    abstract fun videoResume(): VideoResumeDao
    abstract fun submissions(): SubmissionQueueDao
    abstract fun uploads(): UploadTaskDao
    abstract fun cache(): CacheDao
    abstract fun examDrafts(): ExamDraftDao

    companion object {
        /** v1.2: queued submissions/uploads remember which user created them. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE pending_submissions ADD COLUMN ownerId INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE upload_tasks ADD COLUMN ownerId INTEGER NOT NULL DEFAULT 0")
            }
        }
    }
}
