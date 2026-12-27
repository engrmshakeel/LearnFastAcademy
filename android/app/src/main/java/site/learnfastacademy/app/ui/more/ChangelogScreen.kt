package site.learnfastacademy.app.ui.more

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import site.learnfastacademy.app.core.config.AppInfo
import site.learnfastacademy.app.ui.components.*
import site.learnfastacademy.app.ui.theme.LfaGradients

/** One kind of change inside a release. */
enum class ChangeKind(val label: String, val icon: ImageVector, val colors: List<Color>) {
    NEW("New", Icons.Default.AutoAwesome, LfaGradients.Royal),
    IMPROVED("Improved", Icons.Default.Upgrade, LfaGradients.Ocean),
    FIXED("Fixed", Icons.Default.Build, LfaGradients.Mint),
    REMOVED("Removed", Icons.Default.RemoveCircleOutline, LfaGradients.Rose),
}

data class Release(val version: String, val code: Int, val title: String, val changes: List<Pair<ChangeKind, String>>)

/** In-app change log, newest first. Keep in step with CHANGELOG.md in the repository. */
object Changelog {
    val releases = listOf(
        Release("2.6", 16, "Quicker sign-up and your profile", listOf(
            ChangeKind.NEW to "Student sign-up in 2 short steps: name (your username is made for you), class and subjects, Freelancing Courses and Arabic & Quran ticks, then an optional mobile number and a password.",
            ChangeKind.NEW to "Teacher sign-up: education and experience lists, subject tick boxes, Freelancing and Arabic & Quran courses you can teach, and timing.",
            ChangeKind.NEW to "After sign-up a popup shows your username and password with Copy and Send to my WhatsApp. More → My profile shows your username any time.",
            ChangeKind.NEW to "Teachers can sign in before approval to look around and take free courses. Teacher tools open once the academy approves the account.",
            ChangeKind.NEW to "\"Complete your profile\" card on the student home page. Add school, parent, date of birth and other details in More → My profile.",
            ChangeKind.IMPROVED to "Freelancing Courses are shown to students who want them: switch \"Show me Freelancing Courses\" in My profile. Courses you joined always stay open.",
        )),
        Release("2.5", 15, "Ready for Google Play", listOf(
            ChangeKind.NEW to "Settings → Delete my account: delete your account and personal data yourself. Fee records stay with the academy without your name.",
            ChangeKind.NEW to "Discussion room: report a message or block a classmate (press and hold a message). Teachers and the admin review reports.",
            ChangeKind.NEW to "Privacy policy in Settings and at learnfastacademy.site/privacy.",
            ChangeKind.NEW to "Google Play app: buy Freelancing Courses with Google Play. The course opens as soon as the academy's server confirms the payment with Google.",
            ChangeKind.IMPROVED to "Updated for Android 16.",
        )),
        Release("2.4", 14, "Content library, easier sign-up and a tidier menu", listOf(
            ChangeKind.NEW to "Admins: Admin → Content opens the content library — every book, note, PDF and video from every class. Edit, archive (hidden from students, kept) or delete (type the title).",
            ChangeKind.IMPROVED to "Sign-up is now three short steps, with a calendar for the date of birth.",
            ChangeKind.IMPROVED to "Paid Courses is now called Freelancing Courses and opens on the Freelancing courses; academic courses are still there.",
            ChangeKind.IMPROVED to "The More menu is organised into groups: Teaching / My learning, Students & fees, Courses, Fees, News & messages.",
        )),
        Release("2.3", 13, "Easier clean-up of Education updates", listOf(
            ChangeKind.NEW to "Admins: delete all approved or all rejected Education updates at once (type DELETE to confirm). Deleted headlines are not collected again.",
            ChangeKind.NEW to "Admins choose how long approved updates are kept (1 week to 1 year, or always). Pinned updates always stay.",
            ChangeKind.IMPROVED to "New headlines are now collected automatically every 30 minutes, and the review screen shows when the last check ran.",
        )),
        Release("2.2", 12, "Read news without leaving the app", listOf(
            ChangeKind.NEW to "Built-in browser: Education updates and links in academy News now open inside the app, with back and forward, reload, share, copy link and a text-size button.",
            ChangeKind.IMPROVED to "\"Open in browser\" is always in the menu. WhatsApp, YouTube, phone and download links still open in the right app on your phone.",
        )),
        Release("2.1", 11, "Student accounts, freelancing sign-up and a new Home", listOf(
            ChangeKind.NEW to "When an admin or teacher adds a student, a username and a temporary password are made automatically. Copy them or send them to the student on WhatsApp. The student sets their own password at first sign-in.",
            ChangeKind.NEW to "Admins can edit every detail of a student (name, username, phone, class, subjects, parent) or delete a student completely after typing their name.",
            ChangeKind.NEW to "Student sign-up now lists Freelancing & Skills courses. Choosing one makes class and subjects optional.",
            ChangeKind.NEW to "The main admin can show or hide About & Credits for a single person.",
            ChangeKind.IMPROVED to "Home: Academy News is highlighted in the academy's colours, and approved Education updates slide past one at a time underneath.",
        )),
        Release("2.0", 10, "Education updates from English and Urdu news", listOf(
            ChangeKind.NEW to "News → Education updates: the latest Jobs, Admissions, Tests, Scholarships, Results, Education Policy and Tech news from Pakistani English and Urdu news websites. Filter by category or language, or search. Tap a headline to read it on its website.",
            ChangeKind.NEW to "Every headline is checked by the academy first. Admins approve or reject collected items in the review queue, change categories, pin items, and add or switch off sources.",
            ChangeKind.IMPROVED to "Newly approved updates appear as one notification inside the app (not on the phone's notification bar).",
        )),
        Release("1.9", 9, "News, notifications, teacher management and smoother updates", listOf(
            ChangeKind.NEW to "News: the academy's latest posts with pictures and videos (More → News, and the newest post on Home). Admins write, publish, pin and delete posts.",
            ChangeKind.NEW to "Phone notifications for new notices, homework, tests, courses, News and live classes — tap one to open it. The admin can make notifications required.",
            ChangeKind.NEW to "Admin → Teachers: add a teacher with a temporary password, see what each teacher teaches, or delete a teacher (their classes and lessons are kept).",
            ChangeKind.NEW to "Admins can archive or delete a class from its page (delete asks for the class name).",
            ChangeKind.NEW to "Tests → From CSV: make a test straight from a CSV file on your phone and check every question before saving.",
            ChangeKind.IMPROVED to "Updates: you are told once about a new version; then a red notice and a red dot on More stay until you update. Updates can download in the background and notify you when ready to install.",
            ChangeKind.IMPROVED to "Every main section's header slides away while you scroll, so lists use the whole screen.",
        )),
        Release("1.8", 8, "WhatsApp to parents, live class fix and Integrations", listOf(
            ChangeKind.NEW to "Send invoices, receipts and progress reports to parents on WhatsApp with one tap (free). WhatsApp opens with the parent's number and the message ready; the parent gets a link to a printable copy.",
            ChangeKind.FIXED to "Live classes no longer stay on a blank screen: the class room now opens directly, with a loading screen and an \"Open in browser\" button on slow connections.",
            ChangeKind.NEW to "Admin → Access → Integrations & API keys (main admin): paste keys for live classes, WhatsApp Business, Zoom, Google and email. They are stored encrypted and never shown again in full.",
            ChangeKind.NEW to "Admin → Access → Academy WhatsApp & payment accounts: change the WhatsApp number, JazzCash and bank details from the app.",
        )),
        Release("1.7", 7, "In-app updates and one Paid Courses section", listOf(
            ChangeKind.NEW to "Check for updates (More → App): new versions download from learnfastacademy.site, are checked, and install over this app. The app also checks when it opens.",
            ChangeKind.IMPROVED to "Freelancing & Skills is now part of Paid Courses: filter All, Academic or Freelancing & Skills, then pick a skill.",
            ChangeKind.IMPROVED to "Admin panel: the header and the numbers slide away while you scroll the list, so the list uses the whole screen.",
        )),
        Release("1.6", 6, "Paid Courses, Freelancing & Skills, payment accounts and notifications", listOf(
            ChangeKind.NEW to "Freelancing & Professional Skills: graphic design, web and app development, video editing, AI tools, digital marketing and more.",
            ChangeKind.NEW to "Fees & Payments shows the academy JazzCash and Bank Al Habib accounts with Copy buttons (\"Copied Successfully!\").",
            ChangeKind.NEW to "Notifications: approvals, rejections with the reason, live classes and requests in one inbox.",
            ChangeKind.NEW to "Sign-up asks for father's name, date of birth, gender, school, Parent / Guardian WhatsApp and teachers' professional skills. Choose a username to sign in with.",
            ChangeKind.NEW to "Your Student ID is shown on your home screen and profile.",
            ChangeKind.IMPROVED to "\"Video courses\" are now called Paid Courses, with a course type, category and duration.",
            ChangeKind.IMPROVED to "Teachers see their students' fees read-only; only the admin changes fee records.",
            ChangeKind.IMPROVED to "Official academy number: 0300-4097608.",
            ChangeKind.NEW to "Fees & Payments: see your invoices, submit a payment with the transaction ID, date and screenshot, and follow it from Pending Verification to Approved with a receipt.",
            ChangeKind.NEW to "Permissions: the main admin turns individual co-admin and teacher powers on or off (Admin → user → Permissions). Buttons you may not use are hidden.",
        )),
        Release("1.5", 5, "Payment screenshots, teacher requests & live classes inside the app", listOf(
            ChangeKind.NEW to "A payment screenshot is now required to join a paid class or course. Pick it from the gallery or take a photo: the app reads the amount, transaction ID and date for you.",
            ChangeKind.NEW to "The admin sees the screenshot with automatic checks: amount, our account number, transaction ID on the receipt, and repeated IDs or screenshots.",
            ChangeKind.NEW to "Every subject has a teacher. Teachers can ask to teach more subjects, and ask to add students from the academy list or remove them; the admin approves each request.",
            ChangeKind.NEW to "Teachers can see every class and paid course, and get access by paying or by asking the admin for free access.",
            ChangeKind.NEW to "Live classes open inside the app, without going to the browser or the Jitsi app.",
            ChangeKind.REMOVED to "Cash and Pay later are no longer offered when joining a paid class or course.",
        )),
        Release("1.4", 4, "Open sign-up, class requests, subject teachers, live classes & courses", listOf(
            ChangeKind.NEW to "New students go straight to their panel after sign-up. They see every class and course and tap Request to join (fee payment details optional); the admin approves on the Requests screen.",
            ChangeKind.NEW to "Subject teachers: each subject has a usual teacher, and the admin picks the teacher of every subject for each student when approving. Teachers see only their own classes and students.",
            ChangeKind.NEW to "Live online classes: teachers go live or schedule a video class for a batch; students tap \"Join live class\" on the home screen. Teachers see who joined.",
            ChangeKind.NEW to "Co-admins: the admin can give a teacher extended admin access (approvals, accounts and access rules). The main admin always keeps full control.",
            ChangeKind.NEW to "My teacher card for students with WhatsApp, call and email buttons — the admin can switch teacher contacts on or off.",
            ChangeKind.NEW to "Ad leads: requests from the website's Find a tutor and Become a tutor pages, with WhatsApp and call buttons, status and notes.",
            ChangeKind.NEW to "Paid courses: video lessons, books, notes and tests that unlock after enrolment. Students pay by JazzCash, Easypaisa or bank and enter the transaction ID; the admin approves. Lifetime or limited-days access with renewals.",
            ChangeKind.NEW to "New access rules: teacher contacts, live classes, paid courses and the website tutor forms.",
            ChangeKind.IMPROVED to "Admin panel shows new ad leads and classes that are live now.",
        )),
        Release("1.3", 3, "Admin panel, discussion room & better sign-up", listOf(
            ChangeKind.NEW to "Admin panel: academy summary, approve or reject sign-ups, manage every account (activate, deactivate, reset password, change role).",
            ChangeKind.NEW to "Access rules with on/off switches: student and teacher sign-up, approval before sign-in, student access, discussion room and who can post.",
            ChangeKind.NEW to "Teacher approval: new teacher accounts wait for the admin. Teachers can approve student sign-ups when that rule is on.",
            ChangeKind.NEW to "Students discussion room for every batch: chat with classmates and teachers, reply to a message, teachers can pin or remove messages.",
            ChangeKind.NEW to "Student sign-up asks for mobile number, class, subjects to study, feasible timing, parent name and phone / WhatsApp — mostly with one tap.",
            ChangeKind.NEW to "Teacher sign-up asks for qualification, subjects taught, experience, available timing, WhatsApp, area and a short introduction.",
            ChangeKind.NEW to "This change log, and a one-time \"What's new\" after every update.",
            ChangeKind.IMPROVED to "About & credits now lists the WhatsApp number 0300-4097608 (tap to open WhatsApp or copy).",
            ChangeKind.IMPROVED to "Paused or rejected accounts are signed out with a clear message.",
        )),
        Release("1.2", 2, "New look, tabs & sync button", listOf(
            ChangeKind.NEW to "Colourful redesign with gradient headers, animated cards and smooth screen and tab transitions.",
            ChangeKind.NEW to "Swipeable tabs in Library, Tasks, Content and Progress.",
            ChangeKind.NEW to "Sync button on every main tab and \"Sync now\" in More.",
            ChangeKind.FIXED to "Data now loads correctly after logging out and signing in again; each account sees only its own data.",
            ChangeKind.FIXED to "The keyboard no longer covers the sign-in fields and button.",
            ChangeKind.FIXED to "App crash when opening About & credits.",
            ChangeKind.FIXED to "Layouts on small screens, large display size and large fonts.",
            ChangeKind.REMOVED to "WhatsApp verification and SMS OTP sign-in.",
        )),
        Release("1.0", 1, "First release", listOf(
            ChangeKind.NEW to "Batches, subjects and chapters with books (PDF) and video lessons, also offline.",
            ChangeKind.NEW to "Assignments with photo submissions, tests and MCQs with instant results.",
            ChangeKind.NEW to "Scoreboards, leaderboard, improvement dashboard and class insights.",
            ChangeKind.NEW to "Attendance, fee records, notices and chapter doubts.",
        )),
    )
}

@Composable
fun ChangelogScreen(onBack: () -> Unit) {
    Scaffold(topBar = { AppTopBar("What's new", "Change log from version 1.0", onBack = onBack) }) { pad ->
        LazyColumn(
            Modifier.padding(pad).fillMaxSize(),
            contentPadding = PaddingValues(vertical = 12.dp),
        ) {
            itemsIndexed(Changelog.releases) { i, r -> ReleaseCard(r, current = r.code == AppInfo.VERSION_CODE, index = i) }
        }
    }
}

@Composable
private fun ReleaseCard(r: Release, current: Boolean, index: Int) {
    SectionCard(Modifier.readableWidth(), index = index) {
        Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.clip(RoundedCornerShape(12.dp)).background(heroBrush()).padding(horizontal = 10.dp, vertical = 4.dp),
            ) { Text("v${r.version}", color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold) }
            Spacer(Modifier.width(10.dp))
            Text(r.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (current) AssistChip({}, label = { Text("Installed") })
        }
        ChangeList(r.changes, Modifier.padding(16.dp))
    }
}

@Composable
private fun ChangeList(changes: List<Pair<ChangeKind, String>>, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        changes.forEach { (kind, text) ->
            Row {
                IconBubble(kind.icon, kind.colors, size = 26.dp, iconSize = 14.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(kind.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    Text(text, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

/** Shown once after an update (see AppViewModel.showWhatsNew). */
@Composable
fun WhatsNewDialog(onDismiss: () -> Unit, onOpenAll: () -> Unit) {
    val latest = Changelog.releases.first()
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { IconBubble(Icons.Default.NewReleases, LfaGradients.Grape, size = 48.dp, iconSize = 26.dp) },
        title = { Text("What's new in ${latest.version}") },
        text = {
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                Text(latest.title, style = MaterialTheme.typography.titleSmall)
                ChangeList(latest.changes, Modifier.padding(top = 12.dp))
            }
        },
        confirmButton = { Button(onDismiss) { Text("Got it") } },
        dismissButton = { TextButton({ onDismiss(); onOpenAll() }) { Text("Full change log") } },
    )
}
