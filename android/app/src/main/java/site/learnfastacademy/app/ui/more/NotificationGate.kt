package site.learnfastacademy.app.ui.more

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import site.learnfastacademy.app.data.work.Notifications
import site.learnfastacademy.app.domain.model.User

/**
 * v1.9 phone notifications (new notices, homework, tests, courses, News, live classes, approvals, updates).
 *  - The admin's "Notifications are required" switch on: a full-screen notice that cannot be closed until
 *    notifications are allowed (Android 13+ permission, or switched back on in the phone's settings).
 *  - Switch off: the user is asked once; they can say "Not now".
 */
@Composable
fun NotificationGate(user: User) {
    val ctx = LocalContext.current
    val required = user.settings?.notificationsRequired == true
    var allowed by remember { mutableStateOf(Notifications.allowed(ctx)) }
    val prefs = remember { ctx.getSharedPreferences("lfa_notify", Context.MODE_PRIVATE) }
    var askedBefore by remember { mutableStateOf(prefs.getBoolean("asked", false)) }
    var denials by remember { mutableIntStateOf(prefs.getInt("denials", 0)) }
    // Coming back from the phone's settings: check again.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(Unit) { lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { allowed = Notifications.allowed(ctx) } }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        allowed = Notifications.allowed(ctx)
        if (!ok) { denials++; prefs.edit().putInt("denials", denials).apply() }
    }
    fun ask() {
        prefs.edit().putBoolean("asked", true).apply(); askedBefore = true
        val activity = ctx.findActivity()
        val canPrompt = Build.VERSION.SDK_INT >= 33 && (denials == 0 || (activity != null && ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS)))
        if (canPrompt) launcher.launch(Manifest.permission.POST_NOTIFICATIONS) else openSettings(ctx)
    }
    if (allowed) return
    if (required) {
        Dialog(onDismissRequest = {}, properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false, usePlatformDefaultWidth = false)) {
            BackHandler { ctx.findActivity()?.moveTaskToBack(true) }
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(24.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.widthIn(max = 480.dp)) {
                    Icon(Icons.Default.NotificationsActive, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
                    Text("Turn on notifications", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    Text("Learn Fast Academy needs notifications to tell you about new notices, homework, tests, courses, live classes and news. " +
                        "The academy has made them required, so the app opens once they are on.", textAlign = TextAlign.Center)
                    Button(::ask, Modifier.fillMaxWidth()) { Text(if (Build.VERSION.SDK_INT >= 33 && denials == 0) "Allow notifications" else "Open notification settings") }
                    if (denials > 0 || Build.VERSION.SDK_INT < 33) Text("In the settings, switch on “Show notifications” for Learn Fast Academy, then come back.",
                        style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                }
            }
        }
    } else if (!askedBefore) {
        AlertDialog(onDismissRequest = { prefs.edit().putBoolean("asked", true).apply(); askedBefore = true },
            icon = { Icon(Icons.Default.NotificationsActive, null) }, title = { Text("Get notified?") },
            text = { Text("Allow notifications to hear about new notices, homework, tests, courses, live classes and news even when the app is closed.") },
            confirmButton = { Button(::ask) { Text("Allow") } },
            dismissButton = { TextButton({ prefs.edit().putBoolean("asked", true).apply(); askedBefore = true }) { Text("Not now") } })
    }
}

private fun openSettings(ctx: Context) {
    val i = if (Build.VERSION.SDK_INT >= 26) Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
        else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
    runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
