package site.learnfastacademy.app.ui.more

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import site.learnfastacademy.app.ui.theme.LfaGradients
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import dagger.hilt.android.lifecycle.HiltViewModel
import site.learnfastacademy.app.core.config.AppInfo
import site.learnfastacademy.app.core.config.Credits
import site.learnfastacademy.app.core.storage.ThemeMode
import site.learnfastacademy.app.data.repository.AuthRepository
import site.learnfastacademy.app.domain.model.User
import site.learnfastacademy.app.ui.AppViewModel
import site.learnfastacademy.app.ui.academy.ActionViewModel
import site.learnfastacademy.app.ui.components.*
import site.learnfastacademy.app.ui.navigation.*
import javax.inject.Inject

// ============================================================ More tab
@Composable
fun MoreTab(app: AppViewModel, user: User, nav: NavHostController, updates: UpdateViewModel = androidx.hilt.navigation.compose.hiltViewModel(key = "more-updates")) {
    var confirmLogout by remember { mutableStateOf(false) }
    UpdateDialog(updates) // v1.7
    val batch by app.selectedBatch.collectAsStateWithLifecycle()
    val sync by app.syncStatus.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ProfileHeader(user, app)
        Column(Modifier.readableWidth()) {
            // v2.4: grouped menu in a fixed order (was one long "Academy" list), same groups as the website side menu
            val live = user.isTeacher || user.settings?.liveClassesEnabled != false
            val chat = user.isTeacher || user.settings?.discussionEnabled != false
            val courses = user.isTeacher || user.settings?.coursesEnabled != false
            if (user.isPendingTeacher) { // v2.6: waiting for approval — teacher tools open after approval
                SectionHeader("Teaching")
                SectionCard(index = 1) {
                    MoreItem(Icons.Default.HourglassTop, "Waiting for approval", "Classes, students, content, tests, attendance and live classes open after the academy approves you", LfaGradients.Sunset) {}
                }
            } else if (user.isTeacher) {
                SectionHeader("Teaching")
                SectionCard(index = 1) {
                    MoreItem(Icons.Default.Groups, "Classes", if (user.admin) "Every class and its join requests" else "Your classes, and ask to teach a subject", LfaGradients.Ocean) { nav.navigate(ClassesRoute) }
                    if (live) MoreItem(Icons.Default.Videocam, "Live classes", "Go live or schedule an online class", LfaGradients.Rose) { nav.navigate(LiveClassesRoute) }
                    batch?.let { b ->
                        MoreItem(Icons.Default.EventNote, "Class sessions & attendance", b.name, LfaGradients.Mint) { nav.navigate(SessionsRoute(b.id)) }
                        MoreItem(Icons.Default.Insights, "Class insights", b.name, LfaGradients.Ocean) { nav.navigate(InsightsRoute(b.id)) }
                    }
                    MoreItem(Icons.Default.Leaderboard, "Leaderboard", "See how your class is doing", LfaGradients.Grape) { nav.navigate(LeaderboardRoute()) }
                    MoreItem(Icons.Default.CloudUpload, "Video uploads", "Progress of lessons being uploaded", LfaGradients.Royal) { nav.navigate(UploadsRoute) }
                    MoreItem(Icons.Default.DownloadForOffline, "Offline downloads", "Videos & books saved on this phone", LfaGradients.Royal) { nav.navigate(DownloadsRoute) }
                }
                SectionHeader("Students & fees")
                SectionCard(index = 2) {
                    MoreItem(Icons.Default.Groups, if (user.admin) "Students" else "My students", if (user.admin) "Add students, batches & passwords" else "Students assigned to you", LfaGradients.Mint) { nav.navigate(StudentsRoute) }
                    batch?.let { b -> MoreItem(Icons.Default.Payments, "Fee records", b.name, LfaGradients.Rose) { nav.navigate(FeesRoute(b.id)) } }
                    MoreItem(Icons.Default.Inbox, if (user.admin) "Teacher requests" else "My requests",
                        if (user.admin) "Approve students to add or remove, and subjects to teach" else "Students to add or remove, subjects to teach", LfaGradients.Grape) {
                        nav.navigate(site.learnfastacademy.app.ui.navigation.TeacherRequestsRoute)
                    }
                    if (user.admin) {
                        MoreItem(Icons.Default.ReceiptLong, "Join & course requests", "Approve class join requests and course payments", LfaGradients.Mint) { nav.navigate(EnrollmentsRoute) }
                        if (user.can("fees.manage")) MoreItem(Icons.Default.Payments, "Fee payments", "Verify payments students submitted", LfaGradients.Rose) {
                            nav.navigate(site.learnfastacademy.app.ui.navigation.AdminPaymentsRoute)
                        }
                        MoreItem(Icons.Default.Campaign, "Ad leads", "Find a tutor / become a tutor requests", LfaGradients.Sunset) { nav.navigate(LeadsRoute) }
                    }
                }
            } else {
                SectionHeader("My learning")
                SectionCard(index = 1) {
                    MoreItem(Icons.Default.Groups, "Join a class", "See every class and ask to join", LfaGradients.Ocean) { nav.navigate(ClassesRoute) }
                    if (live) MoreItem(Icons.Default.Videocam, "Live classes", "Join your online classes", LfaGradients.Rose) { nav.navigate(LiveClassesRoute) }
                    MoreItem(Icons.Default.EventAvailable, "My attendance", null, LfaGradients.Mint) { nav.navigate(MyAttendanceRoute) }
                    MoreItem(Icons.Default.TrendingUp, "Improvement dashboard", null, LfaGradients.Ocean) { nav.navigate(ImprovementRoute(user.id)) }
                    MoreItem(Icons.Default.Leaderboard, "Leaderboard", "See how your class is doing", LfaGradients.Grape) { nav.navigate(LeaderboardRoute()) }
                    MoreItem(Icons.Default.DownloadForOffline, "Offline downloads", "Videos & books saved on this phone", LfaGradients.Royal) { nav.navigate(DownloadsRoute) }
                }
            }
            if (courses) {
                SectionHeader("Courses")
                SectionCard(index = 3) {
                    MoreItem(Icons.Default.Work, "Freelancing Courses", "Design, development, AI tools, marketing — plus academic courses", LfaGradients.Grape) { nav.navigate(CoursesRoute) }
                }
            }
            if (!user.isTeacher) {
                SectionHeader("Fees")
                SectionCard(index = 4) {
                    MoreItem(Icons.Default.Payments, "Fees & Payments", "JazzCash, Bank Al Habib and your fee history", LfaGradients.Rose) { nav.navigate(MyFeesRoute) }
                }
            }
            SectionHeader("News & messages")
            SectionCard(index = 5) {
                MoreItem(Icons.Default.Newspaper, "News", "Academy news and education updates", LfaGradients.Grape) { nav.navigate(site.learnfastacademy.app.ui.navigation.NewsRoute()) }
                MoreItem(Icons.Default.Campaign, "Tuition notices", "Timings, holidays, homework, fee reminders", LfaGradients.Sunset) { nav.navigate(NoticesRoute) }
                MoreItem(Icons.Default.Notifications, "Notifications", "Approvals, live classes and updates", LfaGradients.Royal) { nav.navigate(site.learnfastacademy.app.ui.navigation.NotificationsRoute) }
                if (chat) MoreItem(Icons.Default.Forum, "Discussion room", "Chat with your class and teachers", LfaGradients.Ocean) { nav.navigate(DiscussionRoute) }
            }
            SectionHeader("App")
            SectionCard(index = 6) {
                MoreItem(
                    Icons.Default.Sync, if (sync.syncing) "Syncing…" else "Sync now",
                    sync.lastSyncedAt?.let { "Last synced ${DateUtils.getRelativeTimeSpanString(it)}" } ?: "Refresh everything from ${AppInfo.DOMAIN}",
                    LfaGradients.Mint,
                ) { app.syncNow() }
                MoreItem(Icons.Default.AccountCircle, "My profile", user.profileCompletion?.takeIf { it.percent < 100 }?.let { "${it.percent}% complete — add your details" }
                    ?: "Username ${user.username ?: "—"} · your details", LfaGradients.Grape) { nav.navigate(ProfileRoute) } // v2.6
                MoreItem(Icons.Default.Settings, "Settings", "Theme, downloads, privacy, password", LfaGradients.Ocean) { nav.navigate(SettingsRoute) }
                val newer by updates.available.collectAsStateWithLifecycle()
                if (site.learnfastacademy.app.BuildConfig.SELF_UPDATE) MoreItem(Icons.Default.SystemUpdate, "Check for updates",
                    newer?.let { "🔴 New version ${it.latestVersionName} is available — tap to update" } ?: "You have version ${AppInfo.VERSION_NAME}", LfaGradients.Royal) { updates.open() }
                else { // v2.5 Google Play edition: updates come from the Play Store
                    val ctx = androidx.compose.ui.platform.LocalContext.current
                    MoreItem(Icons.Default.SystemUpdate, "Updates", "Version ${AppInfo.VERSION_NAME} · updates come from Google Play", LfaGradients.Royal) {
                        open(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=" + ctx.packageName)))
                    }
                }
                MoreItem(Icons.Default.NewReleases, "What's new", "Change log from version 1.0", LfaGradients.Sunset) { nav.navigate(ChangelogRoute) }
                // v2.1: the main admin can hide About & Credits for this person
                if (user.showCredits) MoreItem(Icons.Default.Info, "About & credits", "${AppInfo.NAME} (Version ${AppInfo.VERSION_NAME})", LfaGradients.Grape) { nav.navigate(CreditsRoute) }
                MoreItem(Icons.AutoMirrored.Filled.Logout, "Log out", null, LfaGradients.Rose) { confirmLogout = true }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
    if (confirmLogout) ConfirmDialog("Log out?", "Offline downloads stay on this phone. Unsent submissions and uploads stay saved and continue when you sign in again.", "Log out",
        onConfirm = { confirmLogout = false; app.logout() }, onDismiss = { confirmLogout = false })
}

@Composable
private fun ProfileHeader(user: User, app: AppViewModel) {
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)).background(heroBrush()),
    ) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 8.dp, top = 18.dp, bottom = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(64.dp).enterAnimation().clip(CircleShape).background(Color.White.copy(alpha = 0.25f)).padding(3.dp)
                    .clip(CircleShape).background(Color.White),
                contentAlignment = Alignment.Center,
            ) {
                Text(user.name.take(1).uppercase(), style = MaterialTheme.typography.headlineSmall, color = Color(0xFF4F46E5))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f).enterAnimation(1)) {
                Text(user.name, style = MaterialTheme.typography.titleLarge, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(user.roleLabel, user.studentCode?.takeIf { !user.isTeacher }?.let { "ID $it" }, user.rollNo?.let { "Roll $it" }, user.email ?: user.phone).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.85f), maxLines = 2,
                )
            }
            CompositionLocalProvider(LocalContentColor provides Color.White) { SyncButton(app) }
        }
    }
}

@Composable
private fun MoreItem(icon: ImageVector, title: String, subtitle: String? = null, colors: List<Color>, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title, fontWeight = FontWeight.SemiBold) },
        supportingContent = subtitle?.let { { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) } },
        leadingContent = { IconBubble(icon, colors) },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    )
}

// ============================================================ settings
@HiltViewModel
class SettingsViewModel @Inject constructor(private val auth: AuthRepository, private val api: site.learnfastacademy.app.data.remote.LfaApi) : ActionViewModel() {
    /** v2.5: delete my own account (Google Play rule). The server checks the password and the typed DELETE. */
    fun deleteAccount(password: String, confirm: String, done: () -> Unit) = act(null, {
        site.learnfastacademy.app.core.network.safeCall { api.deleteMe(kotlinx.serialization.json.buildJsonObject {
            put("password", kotlinx.serialization.json.JsonPrimitive(password)); put("confirm", kotlinx.serialization.json.JsonPrimitive(confirm.trim()))
        }) }
    }) { done() }
    fun savePrivacy(handle: String?, showFullName: Boolean) = act("Leaderboard privacy saved", { auth.updatePrivacy(handle, showFullName) })
    fun changePassword(current: String, new: String, done: () -> Unit) = act("Password changed", { auth.changePassword(current, new) }) { done() }
}

@Composable
fun SettingsScreen(app: AppViewModel, user: User, onBack: () -> Unit, vm: SettingsViewModel = hiltViewModel()) {
    val settings by app.settings.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    var showPassword by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    if (deleting) {
        var pw by remember { mutableStateOf("") }
        var word by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { deleting = false }, title = { Text("Delete your account?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (user.isTeacher) "Your teacher account is deleted and you are signed out everywhere. Your classes, lessons and tests stay with the academy."
                        else "Your profile, photo, homework, test results, attendance, messages and files are deleted, and you are signed out everywhere. Fee and payment records stay with the academy without your name or phone number.")
                    Text("This cannot be undone.", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(pw, { pw = it }, label = { Text("Your password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(word, { word = it }, label = { Text("Type DELETE to confirm") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = { Button({ vm.deleteAccount(pw, word) { deleting = false; app.logout() } }, enabled = pw.isNotEmpty() && word.trim() == "DELETE",
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("Delete for good") } },
            dismissButton = { TextButton({ deleting = false }) { Text("Cancel") } })
    }
    Scaffold(topBar = { AppTopBar("Settings", onBack = onBack) }, snackbarHost = { SnackbarHost(snack) }) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState())) {
            SectionHeader("Appearance")
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(ThemeMode.SYSTEM to "System", ThemeMode.LIGHT to "Light", ThemeMode.DARK to "Dark").forEach { (m, l) ->
                    FilterChip(settings.themeMode == m, { app.setTheme(m) }, label = { Text(l) })
                }
            }
            SwitchRow("Dynamic colours (Android 12+)", "Use colours from your wallpaper", settings.dynamicColor, app::setDynamicColor)
            SectionHeader("Downloads")
            SwitchRow("Download on Wi-Fi only", "Saves mobile data; downloads wait until Wi-Fi is available", settings.wifiOnlyDownloads, app::setWifiOnly)
            if (!user.isTeacher) {
                SectionHeader("Leaderboard privacy")
                var handle by remember { mutableStateOf(user.handle.orEmpty()) }
                var showName by remember { mutableStateOf(user.showFullName) }
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Show my full name to classmates", Modifier.weight(1f)); Switch(showName, { showName = it })
                    }
                    if (!showName) OutlinedTextField(handle, { handle = it.take(30) }, label = { Text("Nickname shown instead") },
                        supportingText = { Text("Leave empty to appear as initials + roll number.") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Button({ vm.savePrivacy(handle.trim().ifBlank { null }, showName) }) { Text("Save privacy") }
                }
            }
            SectionHeader("Account")
            ListItem(headlineContent = { Text("Change password") }, leadingContent = { Icon(Icons.Default.Password, null) }, modifier = Modifier.clickable { showPassword = true })
            // v2.5 Google Play: privacy policy and account deletion
            val openLink = site.learnfastacademy.app.ui.browser.rememberLinkOpener()
            ListItem(headlineContent = { Text("Privacy policy") }, supportingContent = { Text("What we collect and how to delete it") },
                leadingContent = { Icon(Icons.Default.PrivacyTip, null) }, modifier = Modifier.clickable { openLink("https://${AppInfo.DOMAIN}/privacy/", "Privacy policy") })
            if (user.role != site.learnfastacademy.app.domain.model.Role.admin) ListItem(headlineContent = { Text("Delete my account", color = MaterialTheme.colorScheme.error) },
                supportingContent = { Text(if (user.isTeacher) "Your classes and lessons stay with the academy" else "Removes your personal data; fee records stay without your name") },
                leadingContent = { Icon(Icons.Default.DeleteForever, null, tint = MaterialTheme.colorScheme.error) }, modifier = Modifier.clickable { deleting = true })
            SectionHeader("About")
            ListItem(headlineContent = { Text("${AppInfo.NAME} (Version ${AppInfo.VERSION_NAME})") }, supportingContent = { Text("Build ${AppInfo.VERSION_CODE} · ${AppInfo.DOMAIN}") },
                leadingContent = { Icon(Icons.Default.Info, null) })
        }
    }
    if (showPassword) {
        var cur by remember { mutableStateOf("") }
        var new by remember { mutableStateOf("") }
        var confirm by remember { mutableStateOf("") }
        val mismatch = confirm.isNotEmpty() && confirm != new
        AlertDialog(onDismissRequest = { showPassword = false }, title = { Text("Change password") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(Triple("Current password", cur) { v: String -> cur = v }, Triple("New password (min 8)", new) { v: String -> new = v },
                    Triple("Confirm new password", confirm) { v: String -> confirm = v }).forEach { (l, v, set) ->
                    OutlinedTextField(v, set, label = { Text(l) }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), isError = l.startsWith("Confirm") && mismatch)
                }
            }
        }, confirmButton = {
            TextButton({ vm.changePassword(cur, new) { showPassword = false } }, enabled = cur.isNotEmpty() && new.length >= 8 && new == confirm) { Text("Change") }
        }, dismissButton = { TextButton({ showPassword = false }) { Text("Cancel") } })
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(headlineContent = { Text(title) }, supportingContent = subtitle?.let { { Text(it) } },
        trailingContent = { Switch(checked, onChange) }, modifier = Modifier.clickable { onChange(!checked) })
}

// ============================================================ credits
/**
 * v1.0 crashed here: the logo was drawn with painterResource() from the launcher background,
 * which is a <shape> drawable that Compose cannot load. The logo is now drawn in Compose.
 */
@Composable
fun CreditsScreen(onBack: () -> Unit, onWhatsNew: () -> Unit) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(bottomStart = 32.dp, bottomEnd = 32.dp)).background(heroBrush())) {
            Column(Modifier.fillMaxWidth().statusBarsPadding().padding(bottom = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
                    Text("About & credits", style = MaterialTheme.typography.titleLarge, color = Color.White)
                }
                AnimatedLogo(84.dp)
                Text("${AppInfo.NAME} (Version ${AppInfo.VERSION_NAME})", style = MaterialTheme.typography.headlineSmall, color = Color.White,
                    textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp).enterAnimation(1))
                Surface(
                    onClick = { open(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(AppInfo.WEBSITE))) },
                    shape = RoundedCornerShape(50), color = Color.White.copy(alpha = 0.2f), contentColor = Color.White,
                    modifier = Modifier.padding(top = 8.dp).enterAnimation(2),
                ) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Language, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
                        Text(AppInfo.DOMAIN, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
        Column(Modifier.readableWidth(560.dp).padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Home tuition, made smarter: study materials, video lessons, assignments, tests, scoreboards and progress tracking.",
                style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp).enterAnimation(3))
            SectionCard(index = 4) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text("Design and Coded By", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Text(Credits.DESIGNED_AND_CODED_BY, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                }
                ContactRow(Icons.Default.Phone, "Phone", Credits.PHONE_DISPLAY,
                    copy = { copy(ctx, "Phone", Credits.PHONE_DISPLAY) }, actionIcon = Icons.Default.Call, actionLabel = "Call",
                    action = { open(ctx, Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Credits.PHONE_DIAL}"))) })
                ContactRow(Icons.AutoMirrored.Filled.Chat, "WhatsApp", Credits.WHATSAPP_DISPLAY,
                    copy = { copy(ctx, "WhatsApp number", Credits.WHATSAPP_DISPLAY) }, actionIcon = Icons.AutoMirrored.Filled.OpenInNew, actionLabel = "Open WhatsApp",
                    action = { open(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/${Credits.WHATSAPP_INTL}"))) })
                ContactRow(Icons.Default.Email, "Email", Credits.EMAIL,
                    copy = { copy(ctx, "Email", Credits.EMAIL) }, actionIcon = Icons.AutoMirrored.Filled.Send, actionLabel = "Compose email",
                    action = {
                        open(ctx, Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).apply {
                            putExtra(Intent.EXTRA_EMAIL, arrayOf(Credits.EMAIL))
                            putExtra(Intent.EXTRA_SUBJECT, "${AppInfo.NAME} v${AppInfo.VERSION_NAME}")
                        })
                    })
            }
            OutlinedButton(onWhatsNew, Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp)) {
                Icon(Icons.Default.NewReleases, null); Spacer(Modifier.width(8.dp)); Text("What's new · change log")
            }
            Text("Version ${AppInfo.VERSION_NAME} (build ${AppInfo.VERSION_CODE})", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp))
        }
    }
}

@Composable
private fun ContactRow(icon: ImageVector, label: String, value: String, copy: () -> Unit, actionIcon: ImageVector, actionLabel: String, action: () -> Unit) {
    ListItem(
        headlineContent = { FitText(value, MaterialTheme.typography.titleMedium, MaterialTheme.colorScheme.onSurface) },
        overlineContent = { Text(label) },
        leadingContent = { IconBubble(icon, LfaGradients.Royal, size = 36.dp, iconSize = 18.dp) },
        trailingContent = {
            Row {
                IconButton(copy) { Icon(Icons.Default.ContentCopy, "Copy $label") }
                IconButton(action) { Icon(actionIcon, actionLabel) }
            }
        },
        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
        modifier = Modifier.clickable(onClick = action),
    )
}

private fun copy(ctx: Context, label: String, text: String) {
    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(ctx, "$label copied", Toast.LENGTH_SHORT).show()
}

private fun open(ctx: Context, intent: Intent) {
    try { ctx.startActivity(intent) } catch (_: ActivityNotFoundException) { Toast.makeText(ctx, "No app found to handle this", Toast.LENGTH_SHORT).show() }
    catch (_: SecurityException) { Toast.makeText(ctx, "Couldn't open this", Toast.LENGTH_SHORT).show() }
}
