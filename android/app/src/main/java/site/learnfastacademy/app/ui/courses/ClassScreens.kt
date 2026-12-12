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

/*
 * v1.4 open sign-up: a new student goes straight to their panel, sees every class and asks to join (optionally with
 * the fee payment details). The admin approves on the Requests screen and picks the teacher of each subject.
 */

private val CLASS_METHODS = listOf("later" to "Pay later", "jazzcash" to "JazzCash", "easypaisa" to "Easypaisa", "bank" to "Bank", "cash" to "Cash", "other" to "Other")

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

    fun join(method: String?, ref: String?, amount: Double?, note: String?) =
        act("Request sent — the academy will approve it soon", { repo.join(id, method, ref, amount, note) }) { klass.set(it) }
    fun cancel() = act("Request cancelled", { repo.cancel(id) }) { klass.set(it) }
    fun approve(e: Enrollment, teachers: Map<Long, Long?>) = act("${e.studentName} added to the class", { courses.approve(e.id, null, teachers) }) { requests.refresh(); klass.refresh() }
    fun reject(e: Enrollment, note: String?) = act("Request rejected", { courses.reject(e.id, note) }) { requests.refresh(); klass.refresh() }
    fun revoke(e: Enrollment) = act("Removed from the class", { courses.revoke(e.id) }) { requests.refresh(); klass.refresh() }
    suspend fun load(classId: Long) = repo.get(classId)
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
    Scaffold(topBar = {
        AppTopBar(if (user.isTeacher) "Classes" else "Join a class",
            if (user.isTeacher) (if (user.admin) "Every class and its join requests" else "The classes you teach") else "The academy approves your request", onBack = { nav.popBackStack() })
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (!user.isTeacher) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!mine, { mine = false }, label = { Text("All classes") })
                    FilterChip(mine, { mine = true }, label = { Text("My requests") })
                }
            }
            StateContent(s, vm.classes::refresh, Modifier.weight(1f), isEmpty = { l -> l.none { !mine || it.myStatus in listOf("pending", "active", "rejected") } },
                emptyIcon = Icons.Default.Groups, emptyTitle = if (mine) "No requests yet" else "No classes yet",
                emptyMessage = when {
                    mine -> "Open a class from All classes and tap Request to join."
                    user.admin -> "Create a batch for each class and add its subjects with their teachers."
                    user.isTeacher -> "The admin has not given you a class yet."
                    else -> "New classes will appear here."
                }) { list ->
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    if (!user.isTeacher && !mine) item {
                        Text("Pick a class and tap Request to join. You can add your fee payment now or later. The academy approves your request and assigns your subject teachers.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                    }
                    itemsIndexed(list.filter { !mine || it.myStatus in listOf("pending", "active", "rejected") }, key = { _, c -> c.id }) { i, c ->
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
                    if (user.isTeacher) c.pendingCount?.takeIf { it > 0 }?.let { StatusChip("$it waiting", LfaColors.Warning) }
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

    Scaffold(topBar = { AppTopBar(s.data?.name ?: "Class", s.data?.let { c -> listOfNotNull(c.grade?.let { "Class $it" }, c.timing.ifBlank { null }).joinToString(" · ") }, onBack = { nav.popBackStack() }) },
        snackbarHost = { SnackbarHost(snack) }) { pad ->
        StateContent(s, vm.klass::refresh, Modifier.padding(pad)) { c ->
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
                SectionCard(index = 0) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(feeText(c), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(c.timing.ifBlank { "Timing will be announced" }, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        c.locationNote?.let { Text("📍 $it") }
                        if (user.isTeacher) Text("${c.studentCount ?: 0} students", color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    s.data?.let { c -> if (joining) JoinClassDialog(c, onDismiss = { joining = false }) { m, ref, amt, note -> joining = false; vm.join(m, ref, amt, note) } }
    if (confirmCancel) ConfirmDialog("Cancel your request?", "You can ask to join again any time.", "Cancel request",
        onConfirm = { confirmCancel = false; vm.cancel() }, onDismiss = { confirmCancel = false })
}

@Composable
private fun Banner(text: String, error: Boolean = false) {
    Surface(color = if (error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(12.dp))
    }
}

@Composable
private fun JoinClassDialog(c: ClassInfo, onDismiss: () -> Unit, onSend: (String?, String?, Double?, String?) -> Unit) {
    val r = c.myRequest?.takeIf { c.myStatus == "pending" }
    var method by remember { mutableStateOf(r?.method ?: "later") }
    var ref by remember { mutableStateOf(r?.txnRef.orEmpty()) }
    var amount by remember { mutableStateOf((r?.amount ?: c.monthlyFee)?.toLong()?.toString().orEmpty()) }
    var note by remember { mutableStateOf(r?.note.orEmpty()) }
    val paid = method !in listOf("later", "cash")
    val ok = !paid || ref.isNotBlank()
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Join ${c.name}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Monthly fee: ${c.monthlyFee?.takeIf { it > 0 }?.let { rupees(it) } ?: "ask the academy"}", fontWeight = FontWeight.SemiBold)
                c.paymentInstructions?.let { Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.small) { Text(it, Modifier.padding(10.dp), style = MaterialTheme.typography.bodySmall) } }
                Text("Fee payment", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(CLASS_METHODS) { (k, l) -> FilterChip(method == k, { method = k }, label = { Text(l) }) }
                }
                if (paid) {
                    OutlinedTextField(amount, { amount = it.filter(Char::isDigit).take(8) }, label = { Text("Amount paid (Rs)") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(ref, { ref = it.take(80) }, label = { Text("Transaction ID / reference *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                OutlinedTextField(note, { note = it.take(500) }, label = { Text("Message (optional)") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                Text("The admin approves your request and assigns your subject teachers.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { Button({
            if (method == "later") onSend(null, null, null, note) else onSend(method, if (paid) ref else null, if (method == "cash") null else amount.toDoubleOrNull(), note)
        }, enabled = ok) { Text("Send request") } },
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
fun TeacherPicker(label: String, options: List<TeacherOption>, selected: Long?, usual: Long? = null, onPick: (Long?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val name = options.firstOrNull { it.id == selected }?.name ?: "No teacher yet"
    ExposedDropdownMenuBox(open, { open = it }) {
        OutlinedTextField(name, {}, readOnly = true, label = { Text(label) }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth())
        ExposedDropdownMenu(open, { open = false }) {
            DropdownMenuItem(text = { Text("No teacher yet") }, onClick = { onPick(null); open = false })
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
