package site.learnfastacademy.app.ui.courses

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import site.learnfastacademy.app.core.network.Outcome
import site.learnfastacademy.app.core.util.Dates
import site.learnfastacademy.app.data.repository.ClassRepository
import site.learnfastacademy.app.data.repository.CourseRepository
import site.learnfastacademy.app.domain.model.*
import site.learnfastacademy.app.ui.AppViewModel
import site.learnfastacademy.app.ui.academy.ActionViewModel
import site.learnfastacademy.app.ui.components.*
import site.learnfastacademy.app.ui.navigation.ClassRoute
import site.learnfastacademy.app.ui.navigation.MainRoute
import site.learnfastacademy.app.ui.theme.LfaColors
import site.learnfastacademy.app.ui.theme.LfaGradients
import javax.inject.Inject
import site.learnfastacademy.app.data.repository.PaymentInput
import site.learnfastacademy.app.ui.navigation.TeacherRequestsRoute
import site.learnfastacademy.app.ui.payment.PaymentFields
import site.learnfastacademy.app.ui.payment.rememberPaymentForm

/*
 * v1.4 open sign-up: a new student goes straight to their panel, sees every class and asks to join (optionally with
 * the fee payment details). The admin approves on the Requests screen and picks the teacher of each subject.
 */


private fun classStatus(s: String?): Pair<String, Color>? = when (s) {
    "pending" -> "Request sent" to LfaColors.Warning
    "active" -> "Joined" to LfaColors.Success
    "rejected" -> "Not approved" to LfaColors.Danger
    else -> null
}

private fun feeText(c: ClassInfo) = c.monthlyFee?.takeIf { it > 0 }?.let { "${rupees(it)} / month" } ?: "Fee on request"

// ============================================================ view models
@HiltViewModel
class ClassesViewModel @Inject constructor(private val repo: ClassRepository) : ActionViewModel() {
    val classes = Loader(viewModelScope) { repo.list() }
}

@HiltViewModel
class ClassViewModel @Inject constructor(handle: SavedStateHandle, private val repo: ClassRepository, private val courses: CourseRepository) : ActionViewModel() {
    val id = handle.toRoute<ClassRoute>().classId
    val klass = Loader(viewModelScope) { repo.get(id) }
    val requests = Loader(viewModelScope) { courses.enrollments(null, id) }

    fun join(p: PaymentInput) =
        act("Request sent — the academy will approve it soon", { repo.join(id, p) }) { klass.set(it) }
    fun cancel() = act("Request cancelled", { repo.cancel(id) }) { klass.set(it) }
    fun approve(e: Enrollment, teachers: Map<Long, Long?>) = act("${e.studentName} added to the class", { courses.approve(e.id, null, teachers) }) { requests.refresh(); klass.refresh() }
    fun reject(e: Enrollment, note: String?) = act("Request rejected", { courses.reject(e.id, note) }) { requests.refresh(); klass.refresh() }
    fun revoke(e: Enrollment) = act("Removed from the class", { courses.revoke(e.id) }) { requests.refresh(); klass.refresh() }
    suspend fun load(classId: Long) = repo.get(classId)
    fun setArchived(on: Boolean) = act(if (on) "Class archived — hidden from students, nothing deleted" else "Class open again", { repo.setArchived(id, on) }) { klass.refresh() }
    fun delete(typed: String, after: () -> Unit) = act("Class deleted", { repo.delete(id, typed.trim()) }) { after() }
}

@HiltViewModel
class StudentTeachersViewModel @Inject constructor(private val repo: ClassRepository) : ActionViewModel() {
    private val studentId = MutableStateFlow(0L)
    val data = Loader(viewModelScope) { if (studentId.value == 0L) Outcome.Success(StudentTeachers()) else repo.studentTeachers(studentId.value) }
    fun load(id: Long) { if (studentId.value != id) { studentId.value = id; data.refresh() } }
    fun save(batchId: Long, teachers: Map<Long, Long?>) = act("Teachers saved", { repo.saveStudentTeachers(studentId.value, batchId, teachers) }) { data.set(it) }
}

// ============================================================ catalog
@Composable
fun ClassesScreen(user: User, nav: NavHostController, vm: ClassesViewModel = hiltViewModel()) {
    val s by vm.classes.state.collectAsStateWithLifecycle()
    var mine by remember { mutableStateOf(false) }
    val scoped = user.isTeacher && !user.admin
    Scaffold(topBar = {
        AppTopBar(if (user.isTeacher) "Classes" else "Join a class",
            if (user.isTeacher) (if (user.admin) "Every class and its join requests" else "Ask the admin to teach a subject") else "The academy approves your request", onBack = { nav.popBackStack() }) {
            if (scoped) IconButton({ nav.navigate(TeacherRequestsRoute) }) { Icon(Icons.Default.Inbox, "My requests", tint = Color.White) }
        }
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (scoped) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!mine, { mine = false }, label = { Text("All classes") })
                    FilterChip(mine, { mine = true }, label = { Text("I teach") })
                }
            }
            if (!user.isTeacher) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!mine, { mine = false }, label = { Text("All classes") })
                    FilterChip(mine, { mine = true }, label = { Text("My requests") })
                }
            }
            val keep: (ClassInfo) -> Boolean = { !mine || (if (scoped) it.iTeach else it.myStatus in listOf("pending", "active", "rejected")) }
            StateContent(s, vm.classes::refresh, Modifier.weight(1f), isEmpty = { l -> l.none(keep) },
                emptyIcon = Icons.Default.Groups, emptyTitle = if (mine) "No requests yet" else "No classes yet",
                emptyMessage = when {
                    mine && scoped -> "Open a class from All classes and tap Ask to teach on a subject."
                    mine -> "Open a class from All classes and tap Request to join."
                    user.admin -> "Create a batch for each class and add its subjects with their teachers."
                    user.isTeacher -> "No classes are open yet."
                    else -> "New classes will appear here."
                }) { list ->
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    if (!user.isTeacher && !mine) item {
                        Text("Pick a class and tap Request to join. You can add your fee payment now or later. The academy approves your request and assigns your subject teachers.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                    }
                    itemsIndexed(list.filter(keep), key = { _, c -> c.id }) { i, c ->
                        ClassCard(c, i, user) { nav.navigate(ClassRoute(c.id)) }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClassCard(c: ClassInfo, index: Int, user: User, onClick: () -> Unit) {
    SectionCard(Modifier.readableWidth(), index = index) {
        Surface(onClick = onClick, color = Color.Transparent) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBubble(Icons.Default.Groups, listOf(LfaGradients.Ocean, LfaGradients.Grape, LfaGradients.Mint, LfaGradients.Sunset)[(c.id % 4).toInt()], size = 40.dp, iconSize = 20.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(c.name, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
                        Text(listOfNotNull(c.grade?.let { "Class $it" }, c.timing.ifBlank { null }, feeText(c)).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (user.isTeacher && !user.admin && c.iTeach) StatusChip("I teach", LfaColors.Success)
                    else if (user.isTeacher) c.pendingCount?.takeIf { it > 0 }?.let { StatusChip("$it waiting", LfaColors.Warning) }
                    else classStatus(c.myStatus)?.let { (l, col) -> StatusChip(l, col) }
                }
                if (c.subjects.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 4.dp)) {
                    c.subjects.forEach { sub -> AssistChip({}, label = { Text(sub.name + (sub.teacherName?.let { " · $it" } ?: "")) }) }
                }
                if (user.isTeacher) Text("${c.studentCount ?: 0} students", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun StatusChip(text: String, color: Color) {
    Surface(color = color.copy(alpha = 0.15f), contentColor = color, shape = MaterialTheme.shapes.small) {
        Text(text, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
    }
}

// ============================================================ class page
@Composable
fun ClassScreen(app: AppViewModel, user: User, nav: NavHostController, vm: ClassViewModel = hiltViewModel()) {
    val s by vm.klass.state.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    var joining by remember { mutableStateOf(false) }
    var confirmCancel by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf<ClassSubject?>(null) }
    val requests: site.learnfastacademy.app.ui.teacher.TeacherRequestsViewModel = hiltViewModel()
    val reqMsg by requests.message.collectAsStateWithLifecycle()
    MessageEffect(reqMsg, snack, requests::clearMessage)
    val scoped = user.isTeacher && !user.admin

    var menu by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    Scaffold(topBar = { AppTopBar(s.data?.name ?: "Class", s.data?.let { c -> listOfNotNull(c.grade?.let { "Class $it" }, c.timing.ifBlank { null }).joinToString(" · ") }, onBack = { nav.popBackStack() }) {
        // v1.9: archive or delete the class (admin)
        if (user.admin && s.data != null) Box {
            IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "More") }
            DropdownMenu(menu, { menu = false }) {
                val archived = s.data?.isArchived == true
                DropdownMenuItem(text = { Text(if (archived) "Open the class again" else "Archive class") }, leadingIcon = { Icon(Icons.Default.Archive, null) },
                    onClick = { menu = false; vm.setArchived(!archived) })
                DropdownMenuItem(text = { Text("Delete class…", color = MaterialTheme.colorScheme.error) }, leadingIcon = { Icon(Icons.Default.DeleteForever, null, tint = MaterialTheme.colorScheme.error) },
                    onClick = { menu = false; deleting = true })
            }
        }
    } },
        snackbarHost = { SnackbarHost(snack) }) { pad ->
        StateContent(s, vm.klass::refresh, Modifier.padding(pad)) { c ->
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
                SectionCard(index = 0) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(feeText(c), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(c.timing.ifBlank { "Timing will be announced" }, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        c.locationNote?.let { Text("📍 $it") }
                        if (user.isTeacher) Text("${c.studentCount ?: 0} students", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (scoped && c.iTeach) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            FilledTonalButton({ nav.navigate(site.learnfastacademy.app.ui.navigation.BatchDetailRoute(c.id)) }) {
                                Icon(Icons.Default.Groups, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Students")
                            }
                        }
                        if (!user.isTeacher) Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                            when {
                                c.hasAccess -> Button({
                                    app.loadBatches(); app.selectBatch(c.id); app.openTab(0)
                                    nav.popBackStack(MainRoute, inclusive = false)
                                }) { Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.width(4.dp)); Text("Open my class") }
                                c.isArchived -> Text("This class is closed for new students.", style = MaterialTheme.typography.bodySmall)
                                c.myStatus == "pending" -> {
                                    TextButton({ confirmCancel = true }) { Text("Cancel request") }
                                    FilledTonalButton({ joining = true }) { Text("Add payment") }
                                }
                                else -> Button({ joining = true }) { Icon(Icons.Default.PanTool, null); Spacer(Modifier.width(6.dp)); Text("Request to join") }
                            }
                        }
                    }
                }
                if (!user.isTeacher) {
                    val r = c.myRequest
                    when (c.myStatus) {
                        "pending" -> Banner("⏳ Your request was sent ${r?.let { Dates.pretty(it.requestedAt) } ?: ""}${r?.txnRef?.let { " with payment ref $it" } ?: ""}. The class opens as soon as the academy approves it.")
                        "rejected" -> Banner("⚠️ Your request was not approved${r?.adminNote?.let { ": $it" } ?: "."} You can send it again.", error = true)
                        "active" -> Banner("✅ You are in this class. Your teachers are shown below.")
                    }
                }
                SectionHeader("Subjects & teachers")
                SectionCard(index = 1) {
                    if (c.subjects.isEmpty()) Text("Subjects will be added soon.", Modifier.padding(16.dp))
                    c.subjects.forEach { sub ->
                        ListItem(headlineContent = { Text(sub.name, fontWeight = FontWeight.SemiBold) },
                            supportingContent = { Text(sub.teacherName?.let { "Teacher: $it" } ?: "Teacher to be assigned") },
                            trailingContent = if (!scoped) null else ({
                                when {
                                    sub.iTeach -> StatusChip("You teach", LfaColors.Success)
                                    sub.myTeachRequest == "pending" -> StatusChip("Requested", LfaColors.Warning)
                                    else -> TextButton({ asking = sub }) { Text("Ask to teach") }
                                }
                            }),
                            leadingContent = { IconBubble(Icons.AutoMirrored.Filled.MenuBook, LfaGradients.Royal, size = 34.dp, iconSize = 18.dp) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent))
                    }
                }
                if (!user.isTeacher && c.myStatus != "active") Text("These are the usual teachers. The academy confirms your teachers when it approves your request.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                if (user.admin) {
                    val rq by vm.requests.state.collectAsStateWithLifecycle()
                    SectionHeader("Join requests")
                    val list = rq.data.orEmpty().distinctBy { it.studentId }
                    if (list.isEmpty()) Text(if (rq.loading) "Loading…" else "No requests yet.", Modifier.padding(horizontal = 16.dp))
                    list.forEachIndexed { i, e ->
                        EnrollmentCard(e, i, showCourse = false, onApprove = { _, _ -> }, onReject = vm::reject, onRevoke = vm::revoke,
                            loadClass = vm::load, onApproveClass = vm::approve)
                    }
                }
            }
        }
    }
    s.data?.let { c -> if (joining) JoinClassDialog(c, onDismiss = { joining = false }) { p -> joining = false; vm.join(p) } }
    asking?.let { sub ->
        var note by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { asking = null }, title = { Text("Teach ${sub.name}?") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(sub.teacherName?.let { "$it teaches it now. " }.orEmpty() + "The admin decides who teaches each subject. You can teach more than one subject.")
                OutlinedTextField(note, { note = it.take(500) }, label = { Text("Message to the admin (optional)") }, minLines = 2)
            } },
            confirmButton = { Button({ val id = sub.id; asking = null; requests.askToTeach(s.data!!.id, id, note) { vm.klass.refresh() } }) { Text("Send request") } },
            dismissButton = { TextButton({ asking = null }) { Text("Cancel") } })
    }
    if (confirmCancel) ConfirmDialog("Cancel your request?", "You can ask to join again any time.", "Cancel request",
        onConfirm = { confirmCancel = false; vm.cancel() }, onDismiss = { confirmCancel = false })
    if (deleting) s.data?.let { c ->
        var typed by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { deleting = false }, icon = { Icon(Icons.Default.DeleteForever, null) }, title = { Text("Delete ${c.name}?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("This removes the class with all its lessons, tests, homework, fees and attendance. It cannot be undone. Archive it instead to hide it and keep the records.")
                    OutlinedTextField(typed, { typed = it }, label = { Text("Type \"${c.name}\" to confirm") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = { Button({ deleting = false; vm.delete(typed) { app.loadBatches(); nav.popBackStack() } }, enabled = typed.trim().equals(c.name.trim(), ignoreCase = true),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("Delete for good") } },
            dismissButton = { TextButton({ deleting = false }) { Text("Cancel") } })
    }
}

@Composable
private fun Banner(text: String, error: Boolean = false) {
    Surface(color = if (error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(12.dp))
    }
}

@Composable
private fun JoinClassDialog(c: ClassInfo, onDismiss: () -> Unit, onSend: (PaymentInput) -> Unit) {
    val fee = c.monthlyFee?.takeIf { it > 0 }
    val form = rememberPaymentForm(c.myRequest?.takeIf { c.myStatus == "pending" }, fee)
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Join ${c.name}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Monthly fee: ${fee?.let { rupees(it) } ?: "no fee"}", fontWeight = FontWeight.SemiBold)
                if (fee != null) PaymentFields(form, c.paymentInstructions, c.paymentAccounts)
                OutlinedTextField(form.note, { form.note = it.take(500) }, label = { Text("Message (optional)") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                Text("The admin approves your request and assigns your subject teachers.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { Button({ onSend(if (fee != null) form.input() else PaymentInput(note = form.note)) }, enabled = fee == null || form.ready) {
            Text(if (fee != null && form.proof == null) "Add the screenshot first" else "Send request") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}

// ============================================================ admin: approve a class request with teachers
@Composable
fun ApproveClassDialog(e: Enrollment, load: suspend (Long) -> Outcome<ClassInfo>, onDismiss: () -> Unit, onApprove: (Map<Long, Long?>) -> Unit) {
    var info by remember { mutableStateOf<ClassInfo?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val picks = remember { mutableStateMapOf<Long, Long?>() }
    LaunchedEffect(e.courseId) {
        when (val r = load(e.courseId)) {
            is Outcome.Success -> { info = r.value; r.value.subjects.forEach { picks[it.id] = it.teacherId } }
            is Outcome.Failure -> error = r.error.message
        }
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Approve ${e.studentName}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val c = info
                when {
                    error != null -> Text(error!!, color = MaterialTheme.colorScheme.error)
                    c == null -> CircularProgressIndicator()
                    else -> {
                        Text("${e.studentName} joins ${c.name}." + (e.amount?.let { " Check that ${rupees(it)}${e.txnRef?.let { r -> " (ref $r)" } ?: ""} reached your account." } ?: " No payment was sent with this request."))
                        if (e.proofFileId != null) site.learnfastacademy.app.ui.payment.ProofReview(e)
                        Text("Teacher for each subject", fontWeight = FontWeight.SemiBold)
                        if (c.subjects.isEmpty()) Text("This class has no subjects yet.", style = MaterialTheme.typography.bodySmall)
                        c.subjects.forEach { sub ->
                            TeacherPicker(sub.name, c.teacherOptions.orEmpty(), picks[sub.id], usual = sub.teacherId) { picks[sub.id] = it }
                        }
                        Text("Only the chosen teachers see this student. You can change them later on the student's page.", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        confirmButton = { Button({ onApprove(picks.toMap()) }, enabled = info != null) { Text("Approve & assign") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}

/** Drop-down to choose a teacher (or none) for one subject. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TeacherPicker(label: String, options: List<TeacherOption>, selected: Long?, usual: Long? = null, allowNone: Boolean = true, onPick: (Long?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val name = options.firstOrNull { it.id == selected }?.name ?: if (allowNone) "No teacher yet" else "Choose a teacher"
    ExposedDropdownMenuBox(open, { open = it }) {
        OutlinedTextField(name, {}, readOnly = true, label = { Text(label) }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth())
        ExposedDropdownMenu(open, { open = false }) {
            if (allowNone) DropdownMenuItem(text = { Text("No teacher yet") }, onClick = { onPick(null); open = false })
            options.forEach { o ->
                DropdownMenuItem(text = { Text(o.name + (if (o.isAdmin) " (admin)" else "") + (if (o.id == usual) " · usual teacher" else "")) }, onClick = { onPick(o.id); open = false })
            }
        }
    }
}

// ============================================================ admin: a student's subject teachers
@Composable
fun StudentTeachersSection(studentId: Long, vm: StudentTeachersViewModel = hiltViewModel()) {
    LaunchedEffect(studentId) { vm.load(studentId) }
    val s by vm.data.state.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    SectionHeader("Classes & subject teachers")
    val data = s.data
    val classes = data?.classes.orEmpty().filter { !it.isCourse }
    SectionCard(index = 1) {
        if (classes.isEmpty()) Text(if (s.loading) "Loading…" else "Not in a class yet. Approve their join request in Requests and choose their teachers.",
            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(16.dp))
        classes.forEach { c ->
            val picks = remember(c) { mutableStateMapOf<Long, Long?>().apply { c.subjects.forEach { put(it.id, it.myTeacherId) } } }
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(c.name, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
                if (c.subjects.isEmpty()) Text("This class has no subjects yet.", style = MaterialTheme.typography.bodySmall)
                c.subjects.forEach { sub -> TeacherPicker(sub.name, data?.teacherOptions.orEmpty(), picks[sub.id], usual = sub.teacherId) { picks[sub.id] = it } }
                if (c.subjects.isNotEmpty()) FilledTonalButton({ vm.save(c.id, picks.toMap()) }, Modifier.align(Alignment.End)) { Text("Save teachers") }
                msg?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
            }
        }
    }
}
