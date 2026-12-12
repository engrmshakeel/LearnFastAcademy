package site.learnfastacademy.app.data.work

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.ForegroundInfo
import site.learnfastacademy.app.MainActivity
import site.learnfastacademy.app.R

object Notifications {
    const val CH_TRANSFERS = "transfers"
    const val CH_NOTICES = "notices"
    const val CH_UPDATES = "updates" // v1.9

    /** v1.9: the app link (e.g. /app/news/12) a tapped notification should open. */
    const val EXTRA_LINK = "lfa_link"

    fun createChannels(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_TRANSFERS, ctx.getString(R.string.channel_transfers), NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_NOTICES, ctx.getString(R.string.channel_notices), NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_UPDATES, ctx.getString(R.string.channel_updates), NotificationManager.IMPORTANCE_DEFAULT))
    }

    /** v1.9: phone notifications can be shown (Android 13+ permission granted and not switched off in settings). */
    fun allowed(ctx: Context): Boolean =
        NotificationManagerCompat.from(ctx).areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    /** Opens the app (and, with a link, the matching screen) when the notification is tapped. */
    fun openApp(ctx: Context, requestCode: Int, link: String? = null): PendingIntent =
        PendingIntent.getActivity(ctx, requestCode,
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP).apply { link?.let { putExtra(EXTRA_LINK, it) } },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    fun progress(ctx: Context, id: Int, title: String, percent: Int): ForegroundInfo {
        val n = NotificationCompat.Builder(ctx, CH_TRANSFERS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(if (percent >= 0) "$percent%" else "Preparing…")
            .setProgress(100, percent.coerceAtLeast(0), percent < 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp(ctx, id))
            .build()
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(id, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else ForegroundInfo(id, n)
    }

    fun notice(ctx: Context, id: Int, title: String, body: String?, link: String? = null) {
        if (!allowed(ctx)) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.notify(id, NotificationCompat.Builder(ctx, CH_NOTICES)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title).setContentText(body.orEmpty())
            .setStyle(NotificationCompat.BigTextStyle().bigText(body.orEmpty()))
            .setContentIntent(openApp(ctx, id, link))
            .setAutoCancel(true).build())
    }

    /** v1.9: shown once per new version, and again when a background download is ready to install. */
    fun update(ctx: Context, id: Int, title: String, body: String, tap: PendingIntent) {
        if (!allowed(ctx)) return
        ctx.getSystemService(NotificationManager::class.java).notify(id, NotificationCompat.Builder(ctx, CH_UPDATES)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title).setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(tap).setAutoCancel(true).build())
    }

    const val ID_UPDATE_AVAILABLE = 70_001
    const val ID_UPDATE_READY = 70_002
}
