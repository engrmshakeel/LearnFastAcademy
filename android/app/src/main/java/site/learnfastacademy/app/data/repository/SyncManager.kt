package site.learnfastacademy.app.data.repository

import androidx.work.WorkManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import site.learnfastacademy.app.core.network.NetworkMonitor
import site.learnfastacademy.app.core.network.Outcome
import site.learnfastacademy.app.core.network.safeCall
import site.learnfastacademy.app.core.storage.TokenStore
import site.learnfastacademy.app.core.util.SyncBus
import site.learnfastacademy.app.data.local.VideoResumeDao
import site.learnfastacademy.app.data.remote.LfaApi
import site.learnfastacademy.app.data.work.SyncWorker
import javax.inject.Inject
import javax.inject.Singleton

data class SyncStatus(
    val syncing: Boolean = false,
    val lastSyncedAt: Long? = null,
    val message: String? = null,
)

/**
 * One place that brings the phone up to date with learnfastacademy.site:
 * profile, every open screen, queued uploads/submissions, video progress and notices.
 */
@Singleton
class SyncManager @Inject constructor(
    private val api: LfaApi,
    private val tokens: TokenStore,
    private val transfers: TransferRepository,
    private val resume: VideoResumeDao,
    private val network: NetworkMonitor,
    private val wm: WorkManager,
) {
    private val _status = MutableStateFlow(SyncStatus())
    val status: StateFlow<SyncStatus> = _status.asStateFlow()

    /** Called after sign-in: restart this user's queued work and load fresh data everywhere. */
    suspend fun onSignedIn(userId: Long) {
        transfers.resumeForUser(userId)
        SyncWorker.runNow(wm)
        _status.value = SyncStatus(lastSyncedAt = System.currentTimeMillis())
    }

    /** The Sync button. Returns a short message for a snackbar. */
    suspend fun syncNow(): String {
        if (_status.value.syncing) return "Already syncing…"
        val uid = tokens.currentUserId() ?: return "Please sign in first."
        if (!network.online.first()) {
            _status.update { it.copy(message = "You're offline") }
            return "You're offline. Connect to the internet and try again."
        }
        _status.update { it.copy(syncing = true, message = null) }
        val me = safeCall { api.me() }
        if (me is Outcome.Success && tokens.currentUserId() == uid) tokens.updateUser(me.value)
        safeCall { SyncWorker.pushVideoProgress(api, resume) }
        transfers.resumeForUser(uid)
        SyncWorker.runNow(wm)
        SyncBus.refreshAll()
        val ok = me is Outcome.Success
        val msg = if (ok) "Everything is up to date" else "Sync failed: ${(me as Outcome.Failure).error.message}"
        _status.value = SyncStatus(syncing = false, lastSyncedAt = if (ok) System.currentTimeMillis() else _status.value.lastSyncedAt, message = msg)
        return msg
    }

    /** Before the tokens are cleared: send what we can, then stop this user's background work. */
    suspend fun beforeLogout() {
        safeCall { SyncWorker.pushVideoProgress(api, resume) }
        transfers.stopAllForLogout()
        resume.clear()
        _status.value = SyncStatus()
    }
}
