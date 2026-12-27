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

/** Pushes offline video resume positions, shows new inbox notifications on the phone and checks for app updates (every 30 min, and on "Sync now"). */
@HiltWorker
class SyncWorker @AssistedInject constructor(
    @Assisted ctx: Context,
    @Assisted params: WorkerParameters,
    private val api: LfaApi,
    private val resume: VideoResumeDao,
    private val tokens: TokenStore,
    private val updates: site.learnfastacademy.app.data.repository.UpdateRepository,
) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        checkForUpdate()
        val user = tokens.currentUser() ?: return Result.success()
        // Per account: a student signing in on a shared phone is not flooded with someone else's notifications.
        val kSeen = stringPreferencesKey("inbox_seen_${user.id}")
        return runCatching {
            pushVideoProgress(api, resume)
            // v1.9: every inbox notification (notices, homework, tests, new courses, News, live classes, approvals,
            // payments …) is shown on the phone once. The first run only remembers where the inbox is.
            val seen = applicationContext.syncState.data.first()[kSeen]?.toLongOrNull()
            val items = api.notifications(30).items
            if (seen != null) {
                // v2.0: Education updates are in-app only — never a phone notification
                items.filter { it.id > seen && !it.read && it.kind != "edu_updates" }.sortedBy { it.id }.takeLast(5).forEach {
                    Notifications.notice(applicationContext, 60_000 + (it.id % 9_000).toInt(), it.title, it.body, it.link)
                }
            }
            val newest = items.maxOfOrNull { it.id } ?: seen ?: 0L
            if (tokens.currentUserId() == user.id) applicationContext.syncState.edit { it[kSeen] = newest.toString() }
            Result.success()
        }.getOrElse { Result.retry() }
    }

    /** v1.9: a new app version is announced on the phone once; after that the app shows a red "Update" notice. */
    private suspend fun checkForUpdate() {
        val info = (updates.check() as? site.learnfastacademy.app.core.network.Outcome.Success)?.value ?: return
        if (updates.firstNoticeFor(info.latestVersionCode)) {
            Notifications.update(applicationContext, Notifications.ID_UPDATE_AVAILABLE, "Update available: ${info.latestVersionName}",
                info.releaseNotes.take(2).joinToString(" ").ifBlank { "Open the app to update." }, Notifications.openApp(applicationContext, Notifications.ID_UPDATE_AVAILABLE))
        }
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
