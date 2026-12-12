package site.learnfastacademy.app.ui.teacher

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import site.learnfastacademy.app.core.network.Outcome
import site.learnfastacademy.app.core.util.Dates
import site.learnfastacademy.app.data.repository.PaymentRepository
import site.learnfastacademy.app.domain.model.DirectoryStudent
import site.learnfastacademy.app.domain.model.TeacherRequest
import site.learnfastacademy.app.domain.model.User
import site.learnfastacademy.app.ui.academy.ActionViewModel
import site.learnfastacademy.app.ui.components.*
import site.learnfastacademy.app.ui.payment.Chip
import site.learnfastacademy.app.ui.theme.LfaColors
import site.learnfastacademy.app.ui.theme.LfaGradients
import javax.inject.Inject

/*
 * v1.5: a teacher asks the admin to add a student to a class, remove one, or let them teach a subject.
 * Teachers see their own requests; the admin approves or rejects everyone's.
 */

@HiltViewModel
class TeacherRequestsViewModel @Inject constructor(private val repo: PaymentRepository) : ActionViewModel() {
    val status = MutableStateFlow<String?>("pending")
    val list = Loader(viewModelScope) { repo.teacherRequests(status.value) }
    fun setStatus(s: String?) { status.value = s; list.refresh() }
    fun cancel(r: TeacherRequest) = act("Request cancelled", { repo.cancelRequest(r.id) }) { list.refresh() }
    fun approve(r: TeacherRequest, note: String?) = act("Approved", { repo.approve(r.id, note) }) { list.refresh() }
    fun reject(r: TeacherRequest, note: String?) = act("Rejected", { repo.reject(r.id, note) }) { list.refresh() }

    fun askToTeach(batchId: Long, subjectId: Long, note: String?, done: () -> Unit) =
        act("Request sent. The admin will decide.", { repo.askToTeach(batchId, subjectId, note) }) { done() }
    fun askToAdd(batchId: Long, ids: List<Long>, done: () -> Unit) = viewModelScope.launch {
        var sent = 0; var error: String? = null
        ids.forEach { id -> when (val r = repo.askToAdd(batchId, id, null)) { is Outcome.Success -> sent++; is Outcome.Failure -> error = r.error.message } }
        say(error ?: if (sent == 1) "Request sent. The student joins after the admin approves." else "$sent requests sent. Students join after the admin approves.")
        done()
    }
    fun askToRemove(batchId: Long, studentId: Long, note: String?, done: () -> Unit = {}) =
        act("Request sent. The admin will remove the student after approval.", { repo.askToRemove(batchId, studentId, note) }) { done() }

    // directory for the student picker
    val directory = MutableStateFlow<List<DirectoryStudent>?>(null)
    private var search: Job? = null
    fun loadDirectory(batchId: Long, q: String) {
        search?.cancel()
        search = viewModelScope.launch {
            if (q.isNotBlank()) delay(300)
            when (val r = repo.directory(batchId, q)) {
                is Outcome.Success -> directory.value = r.value
                is Outcome.Failure -> { directory.value = emptyList(); say(r.error.message) }
            }
        }
    }
}

private fun statusColor(s: String) = when (s) { "pending" -> LfaColors.Warning; "approved" -> LfaColors.Success; "rejected" -> LfaColors.Danger; else -> androidx.compose.ui.graphics.Color.Gray }
private fun statusText(s: String) = when (s) { "pending" -> "Waiting"; "approved" -> "Approved"; "rejected" -> "Rejected"; else -> "Cancelled" }

@Composable
fun TeacherRequestsScreen(user: User, onBack: () -> Unit, vm: TeacherRequestsViewModel = hiltViewModel()) {
    val s by vm.list.state.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    Scaffold(topBar = { AppTopBar(if (user.admin) "Teacher requests" else "My requests",
        if (user.admin) "Students to add or remove, and subjects to teach" else "Waiting for the admin's approval", onBack = onBack) },
        snackbarHost = { SnackbarHost(snack) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf("pending" to "Waiting", "approved" to "Approved", "rejected" to "Rejected", null to "All")) { (k, l) ->
                    FilterChip(status == k, { vm.setStatus(k) }, label = { Text(l) })
                }
            }
            StateContent(s, vm.list::refresh, Modifier.weight(1f), emptyIcon = Icons.Default.Inbox,
                emptyTitle = if (status == "pending") "Nothing waiting" else "No requests",
                emptyMessage = if (user.admin) "When a teacher asks to add or remove a student, or to teach a subject, it appears here."
                else "Ask to teach a subject from Classes, or add students to your class from its members page.") { list ->
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    itemsIndexed(list, key = { _, r -> r.id }) { i, r -> RequestCard(r, i, user.admin, vm) }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RequestCard(r: TeacherRequest, index: Int, admin: Boolean, vm: TeacherRequestsViewModel) {
    var deciding by remember { mutableStateOf<Boolean?>(null) } // true = approve, false = reject
    SectionCard(Modifier.readableWidth(), index = index) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBubble(when (r.kind) { "add_student" -> Icons.Default.PersonAdd; "remove_student" -> Icons.Default.PersonRemove; else -> Icons.Default.School },
                    when (r.kind) { "add_student" -> LfaGradients.Mint; "remove_student" -> LfaGradients.Sunset; else -> LfaGradients.Royal }, size = 36.dp, iconSize = 18.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(r.title, fontWeight = FontWeight.SemiBold)
                    Text(listOfNotNull(r.teacherName?.takeIf { admin }, "asked ${Dates.pretty(r.requestedAt)}").joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Chip(statusText(r.status), statusColor(r.status))
            }
            Text(r.what, style = MaterialTheme.typography.bodyMedium)
            r.note?.let { Text("Note: $it", style = MaterialTheme.typography.bodySmall) }
            r.adminNote?.let { Text("Admin: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (r.status == "pending") FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                if (admin) {
                    TextButton({ deciding = false }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Reject") }
                    Button({ deciding = true }) { Text("Approve") }
                } else TextButton({ vm.cancel(r) }) { Text("Cancel request") }
            }
        }
    }
    deciding?.let { approve ->
        var note by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { deciding = null }, title = { Text(if (approve) "Approve?" else "Reject?") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(r.what + (r.teacherName?.let { " — asked by $it." } ?: "."))
                if (approve && r.kind == "teach_subject") Text("${r.teacherName} becomes the teacher of ${r.subjectName}. Students who had the old teacher move to them.", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(note, { note = it.take(500) }, label = { Text("Note to the teacher (optional)") }, minLines = 2)
            } },
            confirmButton = { Button({ deciding = null; if (approve) vm.approve(r, note) else vm.reject(r, note) }) { Text(if (approve) "Approve" else "Reject") } },
            dismissButton = { TextButton({ deciding = null }) { Text("Cancel") } })
    }
}

/** Teacher: choose academy students to ask the admin to add to [batchId]. */
@Composable
fun StudentPickerDialog(batchId: Long, onDismiss: () -> Unit, vm: TeacherRequestsViewModel) {
    var q by remember { mutableStateOf("") }
    val list by vm.directory.collectAsStateWithLifecycle()
    val chosen = remember { mutableStateListOf<Long>() }
    LaunchedEffect(q) { vm.loadDirectory(batchId, q) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Add students") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("The admin approves before they join your class.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(q, { q = it.take(60) }, label = { Text("Search name, roll no, class or area") }, singleLine = true,
                leadingIcon = { Icon(Icons.Default.Search, null) }, modifier = Modifier.fillMaxWidth())
            val l = list
            when {
                l == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                l.isEmpty() -> Text("No students found.", style = MaterialTheme.typography.bodyMedium)
                else -> LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(l, key = { it.id }) { st ->
                        Row(Modifier.fillMaxWidth().clickable(enabled = !st.requestPending) { if (st.id in chosen) chosen.remove(st.id) else chosen.add(st.id) }
                            .padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(st.id in chosen || st.requestPending, null, enabled = !st.requestPending)
                            Column(Modifier.weight(1f)) {
                                Text(st.name + (st.rollNo?.let { " · #$it" } ?: ""))
                                Text(listOfNotNull(st.classLevel?.let { "Class $it" }, st.area, if (st.requestPending) "request waiting" else null).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }, confirmButton = { Button({ vm.askToAdd(batchId, chosen.toList(), onDismiss) }, enabled = chosen.isNotEmpty()) { Text("Ask to add ${chosen.size}") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}

/** Teacher: ask the admin to remove a student, with a reason. */
@Composable
fun AskRemoveDialog(name: String, onDismiss: () -> Unit, onSend: (String?) -> Unit) {
    var note by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Ask to remove $name?") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("The admin removes the student after approving your request.")
            OutlinedTextField(note, { note = it.take(500) }, label = { Text("Reason (optional)") }, minLines = 2)
        } },
        confirmButton = { Button({ onSend(note) }) { Text("Send request") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}
