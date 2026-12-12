package site.learnfastacademy.app.data.work

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first
import site.learnfastacademy.app.core.storage.TokenStore
import site.learnfastacademy.app.data.local.VideoResumeDao
import site.learnfastacademy.app.data.remote.LfaApi
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private val Context.syncState by preferencesDataStore("lfa_sync")

/** Pushes offline video resume positions and notifies about new tuition notices (hourly, and on "Sync now"). */
@HiltWorker
class SyncWorker @AssistedInject constructor(
    @Assisted ctx: Context,
    @Assisted params: WorkerParameters,
    private val api: LfaApi,
    private val resume: VideoResumeDao,
    private val tokens: TokenStore,
) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        val user = tokens.currentUser() ?: return Result.success()
        // Per account: a student signing in on a shared phone is not flooded with someone else's notices.
        val kSince = stringPreferencesKey("notices_since_${user.id}")
        return runCatching {
            pushVideoProgress(api, resume)
            val since = applicationContext.syncState.data.first()[kSince]
            val notices = api.notices(since)
            if (since != null) {
                notices.take(3).forEach { Notifications.notice(applicationContext, it.id.toInt(), it.title, it.body) }
            }
            val newest = notices.maxByOrNull { it.createdAt }?.createdAt ?: since ?: "1970-01-01 00:00:00"
            // Only record progress if the same user is still signed in.
            if (tokens.currentUserId() == user.id) applicationContext.syncState.edit { it[kSince] = newest }
            Result.success()
        }.getOrElse { Result.retry() }
    }

    companion object {
        const val NAME = "lfa-periodic-sync"
        private const val NOW = "lfa-sync-now"

        suspend fun pushVideoProgress(api: LfaApi, resume: VideoResumeDao) {
            for (r in resume.unsynced()) {
                api.saveVideoProgress(r.videoId, buildJsonObject { put("position_sec", r.positionSec); put("completed", r.completed) })
                resume.markSynced(r.videoId, r.updatedAt)
            }
        }

        fun runNow(wm: WorkManager) {
            wm.enqueueUniqueWork(
                NOW, ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<SyncWorker>()
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    .build(),
            )
        }
    }
}
