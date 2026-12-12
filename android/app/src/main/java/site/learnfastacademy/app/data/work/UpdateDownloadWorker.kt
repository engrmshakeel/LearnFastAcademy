package site.learnfastacademy.app.data.work

import android.app.PendingIntent
import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import site.learnfastacademy.app.core.network.Outcome
import site.learnfastacademy.app.data.repository.UpdateRepository

/**
 * v1.9: "Download in background". The update APK downloads with a progress notification while the app is used (or
 * closed); its SHA-256 is checked; then a notification says it is ready. Tapping it opens Android's installer (the user
 * confirms — Android does not let an app install itself silently) or, if "Install unknown apps" is not allowed yet,
 * the app, which asks for it.
 */
@HiltWorker
class UpdateDownloadWorker @AssistedInject constructor(
    @Assisted ctx: Context,
    @Assisted params: WorkerParameters,
    private val updates: UpdateRepository,
) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        val info = (updates.check() as? Outcome.Success)?.value ?: return Result.success() // already up to date
        runCatching { setForeground(Notifications.progress(applicationContext, NOTIFY_ID, "Downloading Learn Fast Academy ${info.latestVersionName}", -1)) }
        var last = -1
        val apk = try {
            updates.download(info) { p ->
                val pct = (p * 100).toInt()
                if (pct != last && pct % 5 == 0) {
                    last = pct
                    setProgressAsync(workDataOf(KEY_PROGRESS to pct))
                    runCatching { setForegroundAsync(Notifications.progress(applicationContext, NOTIFY_ID, "Downloading Learn Fast Academy ${info.latestVersionName}", pct)) }
                }
            }
        } catch (e: Exception) {
            return if (runAttemptCount < 3) Result.retry() else Result.failure(workDataOf(KEY_ERROR to (e.message ?: "Download failed")))
        }
        updates.markReady(apk)
        val tap = if (updates.canInstall()) PendingIntent.getActivity(applicationContext, NOTIFY_ID, updates.installIntent(apk),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE) else Notifications.openApp(applicationContext, NOTIFY_ID)
        Notifications.update(applicationContext, Notifications.ID_UPDATE_READY, "Update ${info.latestVersionName} is ready",
            "Downloaded and checked. Tap to install.", tap)
        return Result.success()
    }

    companion object {
        const val NAME = "lfa-update-download"
        const val KEY_PROGRESS = "progress"
        const val KEY_ERROR = "error"
        private const val NOTIFY_ID = 70_010

        fun start(ctx: Context) {
            WorkManager.getInstance(ctx).enqueueUniqueWork(NAME, ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<UpdateDownloadWorker>()
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .build())
        }
    }
}

