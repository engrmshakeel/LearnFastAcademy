package site.learnfastacademy.app.ui.admin

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import site.learnfastacademy.app.core.network.Outcome
import site.learnfastacademy.app.data.repository.AdminRepository
import site.learnfastacademy.app.domain.model.*
import site.learnfastacademy.app.ui.AppViewModel
import site.learnfastacademy.app.ui.academy.ActionViewModel
import site.learnfastacademy.app.ui.components.*
import site.learnfastacademy.app.ui.navigation.AdminUserRoute
import site.learnfastacademy.app.ui.navigation.LeadsRoute
import site.learnfastacademy.app.ui.navigation.EnrollmentsRoute
import site.learnfastacademy.app.ui.theme.LfaGradients
import javax.inject.Inject

// ============================================================ view models
@HiltViewModel
class ApprovalsViewModel @Inject constructor(private val repo: AdminRepository) : ActionViewModel() {
    val list = Loader(viewModelScope) { repo.approvals() }
    fun approve(u: User, after: () -> Unit = {}) = act("${u.name} approved — they can sign in now", { repo.approve(u.id) }) { list.refresh(); after() }
    fun reject(u: User, after: () -> Unit = {}) = act("${u.name}'s request was rejected", { repo.reject(u.id) }) { list.refresh(); after() }
}

@OptIn(FlowPreview::class)
@HiltViewModel
class AdminViewModel @Inject constructor(private val repo: AdminRepository) : ActionViewModel() {
    val summary = Loader(viewModelScope) { repo.summary() }

    val role = MutableStateFlow<String?>(null)
    val query = MutableStateFlow("")
    val users = Loader(viewModelScope) { repo.users(role.value, null, query.value) }

    private val _settings = MutableStateFlow<AccessSettings?>(null)
    val settings = _settings.asStateFlow()

    init {
        viewModelScope.launch { query.drop(1).debounce(350).collect { users.refresh() } }
        loadSettings()
    }

    fun setRole(r: String?) { role.value = r; users.refresh() }
    fun loadSettings() = viewModelScope.launch { (repo.settings() as? Outcome.Success)?.let { _settings.value = it.value } }

    fun toggle(key: String, on: Boolean) {
        val before = _settings.value
        _settings.value = before?.let { applyLocal(it, key, on) }   // instant feedback
        viewModelScope.launch {
            when (val r = repo.setSetting(key, on)) {
                is Outcome.Success -> { _settings.value = r.value; summary.refresh(); say(if (on) "Turned on" else "Turned off") }
                is Outcome.Failure -> { _settings.value = before; say(r.error.message) }
            }
        }
    }

    private fun applyLocal(s: AccessSettings, key: String, on: Boolean) = when (key) {
        "student_signup_enabled" -> s.copy(studentSignupEnabled = on)
        "teacher_signup_enabled" -> s.copy(teacherSignupEnabled = on)
        "student_approval_required" -> s.copy(studentApprovalRequired = on)
        "teacher_approval_required" -> s.copy(teacherApprovalRequired = on)
        "students_access_enabled" -> s.copy(studentsAccessEnabled = on)
        "discussion_enabled" -> s.copy(discussionEnabled = on)
        "discussion_students_can_post" -> s.copy(discussionStudentsCanPost = on)
        "teacher_contact_visible" -> s.copy(teacherContactVisible = on)
        "live_classes_enabled" -> s.copy(liveClassesEnabled = on)
        "lead_forms_enabled" -> s.copy(leadFormsEnabled = on)
        "courses_enabled" -> s.copy(coursesEnabled = on)
        "notifications_required" -> s.copy(notificationsRequired = on)
        else -> s
    }
}

@HiltViewModel
class AdminUserViewModel @Inject constructor(handle: SavedStateHandle, private val repo: AdminRepository) : ActionViewModel() {
    private val id = handle.toRoute<AdminUserRoute>().userId
    val user = Loader(viewModelScope) { repo.user(id) }
    private val _temp = MutableStateFlow<site.learnfastacademy.app.domain.model.TempLogin?>(null)
    val tempPassword = _temp.asStateFlow()
    fun clearTemp() { _temp.value = null }

    fun approve() = act("Approved", { repo.approve(id) }) { user.set(it) }
    fun reject() = act("Rejected", { repo.reject(id) }) { user.set(it) }
    fun setActive(on: Boolean) = act(if (on) "Account activated" else "Account deactivated", { repo.setActive(id, on) }) { user.set(it) }
    fun setRole(role: String) = act("Role changed to $role", { repo.setRole(id, role) }) { user.set(it) }
    fun resetPassword() = act(null, { repo.resetLogin(id) }) { _temp.value = it }
    fun setShowCredits(on: Boolean) = act(if (on) "About & Credits shown" else "About & Credits hidden for this person", { repo.setShowCredits(id, on) }) { user.set(it) } // v2.1
    fun setCoAdmin(on: Boolean) = act(if (on) "Co-admin access turned on" else "Co-admin access turned off", { repo.setExtendedAccess(id, on) }) { user.set(it); loadPerms() }
    // v1.6 stage 2: per-user permissions (main admin)
    private val _perms = MutableStateFlow<site.learnfastacademy.app.domain.model.UserPermissions?>(null)
    val perms = _perms.asStateFlow()
    fun loadPerms() = viewModelScope.launch { (repo.permissions(id) as? Outcome.Success)?.let { _perms.value = it.value } }
    fun setPermission(key: String, on: Boolean) = act(if (on) "Allowed" else "Not allowed", { repo.setPermission(id, key, on) }) { _perms.value = it }
}

// ============================================================ admin tab
/** Admin panel (v1.3): summary, sign-up approvals, every account and the access rules. */
@Composable
fun AdminTab(app: AppViewModel, nav: NavHostController, vm: AdminViewModel = hiltViewModel(), approvals: ApprovalsViewModel = hiltViewModel()) {
    val summary by vm.summary.state.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val msg2 by approvals.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    MessageEffect(msg2, snack, approvals::clearMessage)
    Scaffold(
        snackbarHost = { SnackbarHost(snack) },
        contentWindowInsets = WindowInsets(0),
    ) { pad ->
        // v1.7: the header and the stat tiles slide away while the list below is scrolled, and come back at its top
        CollapsingHeaderLayout(modifier = Modifier.padding(pad), header = {
            GradientHeader("Admin panel", app, subtitle = "Approvals, accounts & access rules", showBatch = false) // the class picker has no use here
            summary.data?.let { s ->
                StatGrid(Modifier.padding(horizontal = 16.dp, vertical = 10.dp).readableWidth(), minItemWidth = 80.dp) { m ->
                    GradientStat("Students", s.students.toString(), Icons.Default.School, LfaGradients.Ocean, m, 0)
                    GradientStat("Teachers", s.teachers.toString(), Icons.Default.CoPresent, LfaGradients.Grape, m, 1)
                    GradientStat("Waiting", s.pending.toString(), Icons.Default.HourglassTop, LfaGradients.Sunset, m, 2)
                    GradientStat("Ad leads", s.leadsNew.toString(), Icons.Default.Campaign, LfaGradients.Rose, m.clickable { nav.navigate(LeadsRoute) }, 3)
                    GradientStat("Payments", s.enrollmentsPending.toString(), Icons.Default.School, LfaGradients.Royal, m.clickable { nav.navigate(EnrollmentsRoute) }, 4)
                    GradientStat("Teacher requests", s.teacherRequestsPending.toString(), Icons.Default.Inbox, LfaGradients.Grape,
                        m.clickable { nav.navigate(site.learnfastacademy.app.ui.navigation.TeacherRequestsRoute) }, 5)
                    if (s.liveNow > 0) GradientStat("Live now", s.liveNow.toString(), Icons.Default.Videocam, LfaGradients.Mint, m, 6)
                    // v2.0 Education updates waiting for review
                    GradientStat("News to review", s.eduPending.toString(), Icons.Default.Newspaper, LfaGradients.Royal,
                        m.clickable { nav.navigate(site.learnfastacademy.app.ui.navigation.EduReviewRoute) }, 7)
                }
            }
        }) {
            LfaTabs(listOf(TabSpec("Approvals", Icons.Default.HowToReg), TabSpec("Users", Icons.Default.Groups), TabSpec("Teachers", Icons.Default.CoPresent), TabSpec("Content", Icons.Default.LibraryBooks), TabSpec("Access", Icons.Default.ToggleOn))) { p ->
                when (p) {
                    0 -> ApprovalsList(approvals, onChanged = { vm.summary.refresh(); vm.users.refresh() }) { nav.navigate(AdminUserRoute(it.id)) }
                    1 -> UsersPage(vm) { nav.navigate(AdminUserRoute(it.id)) }
                    2 -> TeachersTabPage { nav.navigate(site.learnfastacademy.app.ui.navigation.TeachersRoute) }
                    3 -> { // v2.4
                        val session by app.session.collectAsStateWithLifecycle()
                        val me = (session as? site.learnfastacademy.app.ui.SessionState.SignedIn)?.user
                        ContentTabPage(allowed = me?.can("academics.manage") != false) { nav.navigate(site.learnfastacademy.app.ui.navigation.ContentLibraryRoute) }
                    }
                    else -> {
                        val session by app.session.collectAsStateWithLifecycle()
                        val me = (session as? site.learnfastacademy.app.ui.SessionState.SignedIn)?.user
                        AccessRulesPage(vm, onLeads = { nav.navigate(LeadsRoute) },
                            onContact = if (me?.can("settings.manage") != false) ({ nav.navigate(site.learnfastacademy.app.ui.navigation.AcademyContactRoute) }) else null,
                            onKeys = if (me?.mainAdmin == true) ({ nav.navigate(site.learnfastacademy.app.ui.navigation.IntegrationsRoute) }) else null,
                            onTeachers = { nav.navigate(site.learnfastacademy.app.ui.navigation.TeachersRoute) })
                    }
                }
            }
        }
    }
}

@Composable
private fun UsersPage(vm: AdminViewModel, onOpen: (User) -> Unit) {
    val s by vm.users.state.collectAsStateWithLifecycle()
    val role by vm.role.collectAsStateWithLifecycle()
    val q by vm.query.collectAsStateWithLifecycle()
    Column {
        OutlinedTextField(q, { vm.query.value = it }, placeholder = { Text("Search name, phone, email, roll no") },
            leadingIcon = { Icon(Icons.Default.Search, null) }, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp))
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(null to "All", "student" to "Students", "teacher" to "Teachers").forEach { (r, l) ->
                FilterChip(role == r, { vm.setRole(r) }, label = { Text(l) })
            }
        }
        StateContent(s, vm.users::refresh, emptyIcon = Icons.Default.PersonSearch, emptyTitle = "No accounts found") { list ->
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                items(list, key = { it.id }) { u -> UserRow(u) { onOpen(u) } }
            }
        }
    }
}

@Composable
fun UserRow(u: User, trailing: @Composable (() -> Unit)? = null, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(u.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Text(listOfNotNull(u.roleLabel, u.profile?.classLevel?.let { "Class $it" }, u.phone ?: u.email, u.rollNo?.let { "Roll $it" }).joinToString(" · "),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        leadingContent = {
            IconBubble(
                when (u.role) { Role.admin -> Icons.Default.Shield; Role.teacher -> Icons.Default.CoPresent; Role.student -> Icons.Default.School },
                when (u.role) { Role.admin -> LfaGradients.Royal; Role.teacher -> LfaGradients.Grape; Role.student -> LfaGradients.Ocean },
            )
        },
        trailingContent = trailing ?: {
            Row(verticalAlignment = Alignment.CenterVertically) {
                when {
                    u.approvalStatus == "pending" -> StatusPill("Waiting", MaterialTheme.colorScheme.tertiary)
                    u.approvalStatus == "rejected" -> StatusPill("Rejected", MaterialTheme.colorScheme.error)
                    !u.isActive -> StatusPill("Off", MaterialTheme.colorScheme.outline)
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
private fun StatusPill(text: String, color: Color) {
    Surface(color = color.copy(alpha = 0.14f), contentColor = color, shape = MaterialTheme.shapes.small) {
        Text(text, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
    }
}

// ============================================================ approvals (admin + teacher)
@Composable
fun ApprovalsList(vm: ApprovalsViewModel, onChanged: () -> Unit = {}, onOpen: ((User) -> Unit)? = null) {
    val s by vm.list.state.collectAsStateWithLifecycle()
    StateContent(s, vm.list::refresh, emptyIcon = Icons.Default.TaskAlt, emptyTitle = "No sign-ups waiting",
        emptyMessage = "New requests appear here when approval is switched on in Access rules.") { list ->
        LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
            items(list, key = { it.id }) { u ->
                SectionCard(Modifier.animateContentSize()) {
                    UserRow(u, trailing = {}) { onOpen?.invoke(u) }
                    ProfileLines(u, Modifier.padding(horizontal = 16.dp))
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                        OutlinedButton({ vm.reject(u, onChanged) }) { Icon(Icons.Default.Close, null); Spacer(Modifier.width(4.dp)); Text("Reject") }
                        Button({ vm.approve(u, onChanged) }) { Icon(Icons.Default.Check, null); Spacer(Modifier.width(4.dp)); Text("Approve") }
                    }
                }
            }
        }
    }
}

/** Teacher screen: student sign-ups waiting for approval. */
@Composable
fun ApprovalsScreen(onBack: () -> Unit, vm: ApprovalsViewModel = hiltViewModel()) {
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    Scaffold(topBar = { AppTopBar("Sign-up requests", "Approve new students", onBack = onBack) }, snackbarHost = { SnackbarHost(snack) }) { pad ->
        Box(Modifier.padding(pad)) { ApprovalsList(vm) }
    }
}

@Composable
private fun ProfileLines(u: User, modifier: Modifier = Modifier) {
    val p = u.profile
    val lines = listOfNotNull(
        p?.subjects?.let { Icons.AutoMirrored.Filled.MenuBook to it },
        p?.preferredTiming?.let { Icons.Default.Schedule to it },
        p?.qualification?.let { Icons.Default.WorkspacePremium to (it + (p.experienceYears?.let { y -> " · $y yrs" } ?: "")) },
        (u.guardianPhone)?.let { Icons.Default.FamilyRestroom to listOfNotNull(p?.parentName, it).joinToString(" · ") },
        u.whatsapp?.let { Icons.AutoMirrored.Filled.Chat to "WhatsApp $it" },
        p?.area?.let { Icons.Default.LocationOn to it },
        p?.bio?.let { Icons.Default.Description to it },
    )
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        lines.forEach { (icon, text) -> InfoLine(icon, text) }
    }
}

@Composable
private fun InfoLine(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(icon, null, Modifier.size(16.dp).padding(top = 2.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

// ============================================================ access rules
private data class Rule(val key: String, val title: String, val subtitle: String, val icon: ImageVector, val colors: List<Color>, val get: (AccessSettings) -> Boolean)

private val RULES = listOf(
    "Sign-up" to listOf(
        Rule("student_signup_enabled", "Student sign-up", "Students can create their own account in the app", Icons.Default.School, LfaGradients.Ocean) { it.studentSignupEnabled },
        Rule("teacher_signup_enabled", "Teacher sign-up", "Teachers can request an account in the app", Icons.Default.CoPresent, LfaGradients.Grape) { it.teacherSignupEnabled },
    ),
    "Approval" to listOf(
        Rule("teacher_approval_required", "Approve teachers first", "New teachers wait for the admin before signing in", Icons.Default.VerifiedUser, LfaGradients.Royal) { it.teacherApprovalRequired },
    ),
    "Access" to listOf(
        Rule("students_access_enabled", "Students can use the app", "Turn off to pause every student account (e.g. during holidays)", Icons.Default.LockOpen, LfaGradients.Sunset) { it.studentsAccessEnabled },
        Rule("discussion_enabled", "Discussion room", "Batch chat rooms are open to students", Icons.Default.Forum, LfaGradients.Rose) { it.discussionEnabled },
        Rule("discussion_students_can_post", "Students can post", "Off = students can read the room but only teachers write", Icons.AutoMirrored.Filled.Chat, LfaGradients.Ocean) { it.discussionStudentsCanPost },
    ),
    "Teachers & classes" to listOf(
        Rule("teacher_contact_visible", "Show teacher contacts to students", "Students see their teachers' phone, WhatsApp and email", Icons.Default.ContactPhone, LfaGradients.Grape) { it.teacherContactVisible },
        Rule("live_classes_enabled", "Live online classes", "Students can join live video classes their teacher starts", Icons.Default.Videocam, LfaGradients.Rose) { it.liveClassesEnabled },
        Rule("courses_enabled", "Freelancing Courses", "Students see the course catalog and can send enrolment requests", Icons.Default.School, LfaGradients.Royal) { it.coursesEnabled },
    ),
    "Phone notifications" to listOf( // v1.9
        Rule("notifications_required", "Notifications are required", "On: everyone must allow notifications before using the app. Off: each user chooses", Icons.Default.NotificationsActive, LfaGradients.Mint) { it.notificationsRequired },
    ),
    "Website" to listOf(
        Rule("lead_forms_enabled", "Find / become a tutor forms", "The ad pages on the website accept new requests", Icons.Default.Campaign, LfaGradients.Sunset) { it.leadFormsEnabled },
    ),
)

@Composable
private fun AccessRulesPage(vm: AdminViewModel, onLeads: () -> Unit, onContact: (() -> Unit)? = null, onKeys: (() -> Unit)? = null, onTeachers: (() -> Unit)? = null) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val settings = s
    if (settings == null) { LoadingSkeleton(4); return }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).readableWidth()) {
        RULES.forEachIndexed { i, (group, rules) ->
            SectionHeader(group)
            SectionCard(index = i) {
                rules.forEach { r ->
                    val on = r.get(settings)
                    ListItem(
                        headlineContent = { Text(r.title, fontWeight = FontWeight.SemiBold) },
                        supportingContent = { Text(r.subtitle) },
                        leadingContent = { IconBubble(r.icon, r.colors, size = 36.dp, iconSize = 18.dp) },
                        trailingContent = { Switch(on, { vm.toggle(r.key, it) }) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable { vm.toggle(r.key, !on) },
                    )
                }
            }
        }
        ActionRow(Icons.Default.Campaign, "Ad leads", "Find a tutor / become a tutor requests from the website", LfaGradients.Sunset) { onLeads() }
        // v1.8
        onContact?.let { ActionRow(Icons.Default.Phone, "Academy WhatsApp & payment accounts", "Change the WhatsApp number, JazzCash and bank details", LfaGradients.Mint) { it() } }
        onTeachers?.let { ActionRow(Icons.Default.CoPresent, "Teachers", "Add, open or delete teacher accounts", LfaGradients.Grape) { it() } } // v1.9
        onKeys?.let { ActionRow(Icons.Default.Key, "Integrations & API keys", "Live classes (JaaS), WhatsApp Business, Zoom, Google, email", LfaGradients.Royal) { it() } }
        Text("Changes apply immediately for everyone. The admin account always keeps full access. " +
            "The TikTok Pixel ID and extra payment instructions are set on the website admin panel (Admin → Access rules).",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(16.dp))
    }
}

/** v2.4: entry to the content library (all books, notes and videos). */
@Composable
private fun ContentTabPage(allowed: Boolean, onOpen: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).readableWidth()) {
        if (allowed) ActionRow(Icons.Default.LibraryBooks, "Content library", "Every book, note, PDF and video from every class: edit, archive or delete", LfaGradients.Ocean) { onOpen() }
        Text(if (allowed) "Archived items are hidden from students but kept; teachers and admins can still see and restore them. Deleting removes the file from the server."
            else "You need the \"Create and edit batches, classes and subjects\" permission to manage content.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
    }
}

/** v1.9: short entry to Teacher management from the admin panel. */
@Composable
private fun TeachersTabPage(onOpen: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).readableWidth()) {
        ActionRow(Icons.Default.CoPresent, "Manage teachers", "See every teacher and what they teach, add a teacher or delete one", LfaGradients.Grape) { onOpen() }
        Text("Deleting a teacher keeps their classes, lessons, tests and files: they move to the admin. To pause a teacher, open the account and deactivate it.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
    }
}

// ============================================================ user detail
@Composable
fun AdminUserScreen(me: User, onBack: () -> Unit, vm: AdminUserViewModel = hiltViewModel()) {
    val s by vm.user.state.collectAsStateWithLifecycle()
    val temp by vm.tempPassword.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    var confirm by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    val ctx = LocalContext.current
    val sendWhatsApp = rememberWhatsAppSender("user")

    Scaffold(topBar = { AppTopBar(s.data?.name ?: "Account", s.data?.roleLabel, onBack = onBack) }, snackbarHost = { SnackbarHost(snack) }) { pad ->
        StateContent(s, vm.user::refresh, Modifier.padding(pad)) { u ->
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
                SectionCard(index = 0) {
                    UserRow(u, trailing = {}) {}
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        u.phone?.let { InfoLine(Icons.Default.PhoneAndroid, it) }
                        u.email?.let { InfoLine(Icons.Default.AlternateEmail, it) }
                        u.profile?.classLevel?.let { InfoLine(Icons.Default.School, "Class $it") }
                        InfoLine(Icons.Default.Info, "Status: " + when {
                            u.approvalStatus == "pending" -> "waiting for approval"
                            u.approvalStatus == "rejected" -> "rejected"
                            !u.isActive -> "deactivated"
                            else -> "active"
                        } + (u.createdAt?.let { " · joined ${it.take(10)}" } ?: ""))
                    }
                    ProfileLines(u, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                    // v1.8: progress report (attendance, tests, fees) to the parent on WhatsApp
                    if (u.role == Role.student) WhatsAppButton("Send progress report to parent", { sendWhatsApp("report", u.id) },
                        Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                }
                if (u.role == Role.admin) {
                    Text("This is the academy admin account. Change its password from Settings.",
                        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(16.dp))
                    return@Column
                }
                // v1.4: co-admins cannot manage other co-admins or themselves; only the main admin can.
                if (!me.mainAdmin && (u.extendedAccess || u.id == me.id)) {
                    Text(if (u.id == me.id) "This is your own account. Ask the main admin to change it."
                        else "${u.name} is a co-admin. Only the main admin can change this account.",
                        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(16.dp))
                    return@Column
                }
                // v2.1: only the main admin decides who sees About & Credits
                if (me.mainAdmin && u.role != Role.admin) {
                    SectionHeader("What ${u.name} sees")
                    SectionCard(index = 1) {
                        ListItem(
                            headlineContent = { Text("Show \"About & Credits\"", fontWeight = FontWeight.SemiBold) },
                            supportingContent = { Text("Off: the About & Credits page is hidden for ${u.name} in the app and on the website.") },
                            leadingContent = { IconBubble(Icons.Default.Info, LfaGradients.Grape, size = 36.dp, iconSize = 18.dp) },
                            trailingContent = { Switch(u.showCredits, { on -> vm.setShowCredits(on) }) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        )
                    }
                }
                if (me.mainAdmin && u.role == Role.teacher) {
                    SectionHeader("Admin access")
                    SectionCard(index = 1) {
                        ListItem(
                            headlineContent = { Text("Co-admin (extended access)", fontWeight = FontWeight.SemiBold) },
                            supportingContent = { Text("${u.name} can approve sign-ups, manage accounts and change access rules. You always keep full control.") },
                            leadingContent = { IconBubble(Icons.Default.AdminPanelSettings, LfaGradients.Royal, size = 36.dp, iconSize = 18.dp) },
                            trailingContent = { Switch(u.extendedAccess, { on -> if (on) confirm = "Make ${u.name} a co-admin?" to { vm.setCoAdmin(true); Unit } else vm.setCoAdmin(false) }) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        )
                    }
                }
                if (me.mainAdmin && u.role == Role.teacher) {
                    val p by vm.perms.collectAsStateWithLifecycle()
                    LaunchedEffect(u.id, u.extendedAccess) { vm.loadPerms() }
                    p?.let { perms ->
                        SectionHeader("Permissions")
                        SectionCard(index = 1) {
                            perms.permissions.forEach { x ->
                                ListItem(
                                    headlineContent = { Text(x.label, fontWeight = FontWeight.SemiBold) },
                                    supportingContent = { Text((if (x.group == "admin") "Admin panel · " else "Teaching · ") + (x.hint ?: "")) },
                                    trailingContent = { Switch(x.allowed, { on -> vm.setPermission(x.key, on) }, enabled = perms.editable) },
                                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                )
                            }
                        }
                    }
                }
                if (u.role == Role.student) site.learnfastacademy.app.ui.courses.StudentTeachersSection(u.id)
                SectionHeader("Actions")
                SectionCard(index = 2) {
                    if (u.approvalStatus != "approved") {
                        ActionRow(Icons.Default.Check, "Approve", "Let ${u.name} sign in", LfaGradients.Mint) { vm.approve() }
                    }
                    if (u.approvalStatus != "rejected") {
                        ActionRow(Icons.Default.Block, "Reject request", "Blocks sign-in for this account", LfaGradients.Rose) {
                            confirm = "Reject ${u.name}?" to { vm.reject(); Unit }
                        }
                    }
                    if (u.isActive) ActionRow(Icons.Default.PauseCircle, "Deactivate", "Signs the user out on every phone", LfaGradients.Sunset) {
                        confirm = "Deactivate ${u.name}?" to { vm.setActive(false); Unit }
                    } else ActionRow(Icons.Default.PlayCircle, "Activate", "Allow sign-in again", LfaGradients.Mint) { vm.setActive(true) }
                    ActionRow(Icons.Default.Password, "Reset password", "Creates a temporary password", LfaGradients.Royal) {
                        confirm = "Reset ${u.name}'s password?" to { vm.resetPassword(); Unit }
                    }
                    val other = if (u.role == Role.teacher) "student" else "teacher"
                    ActionRow(Icons.Default.SwapHoriz, "Make $other", "Change this account's role", LfaGradients.Grape) {
                        confirm = "Change ${u.name} to $other?" to { vm.setRole(other); Unit }
                    }
                }
            }
        }
    }
    confirm?.let { (title, action) ->
        ConfirmDialog(title, "You can change this again later.", "Yes", onConfirm = { confirm = null; action() }, onDismiss = { confirm = null })
    }
    temp?.let { t -> // v2.1: username + temporary password, copy and WhatsApp
        val u = s.data
        site.learnfastacademy.app.ui.academy.LoginDetailsDialog(u?.name.orEmpty(), t.username, t.temporaryPassword, t.loginMessage,
            listOf(u?.phone, u?.profile?.guardianWhatsapp, u?.guardianPhone), onDone = vm::clearTemp)
    }
}

@Composable
internal fun ActionRow(icon: ImageVector, title: String, subtitle: String, colors: List<Color>, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title, fontWeight = FontWeight.SemiBold) },
        supportingContent = { Text(subtitle) },
        leadingContent = { IconBubble(icon, colors, size = 36.dp, iconSize = 18.dp) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    )
}
