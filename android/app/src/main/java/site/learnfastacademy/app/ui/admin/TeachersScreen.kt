package site.learnfastacademy.app.ui.admin

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import site.learnfastacademy.app.core.network.safeCall
import site.learnfastacademy.app.data.remote.LfaApi
import site.learnfastacademy.app.domain.model.TeacherAccount
import site.learnfastacademy.app.domain.model.User
import site.learnfastacademy.app.ui.academy.ActionViewModel
import site.learnfastacademy.app.ui.components.*
import site.learnfastacademy.app.ui.navigation.AdminUserRoute
import javax.inject.Inject

/**
 * v1.9 Teacher management: every teacher with what they teach; add a teacher (approved at once with a temporary
 * password); delete a teacher after typing the name. Deleting keeps the academy's work: the server moves the teacher's
 * classes, lessons, tests and files to the admin first.
 */
@HiltViewModel
class TeachersViewModel @Inject constructor(private val api: LfaApi) : ActionViewModel() {
    val query = MutableStateFlow("")
    val list = Loader(viewModelScope) { safeCall { api.teacherAccounts(query.value.trim().ifBlank { null }) } }
    private val _created = MutableStateFlow<User?>(null)
    val created = _created.asStateFlow()
    fun clearCreated() { _created.value = null }

    fun add(name: String, phone: String, email: String, qualification: String, subjects: String, done: () -> Unit) = act(null, {
        safeCall { api.createTeacher(buildJsonObject {
            put("name", name.trim())
            phone.trim().takeIf { it.isNotEmpty() }?.let { put("phone", it) }
            email.trim().takeIf { it.isNotEmpty() }?.let { put("email", it) }
            qualification.trim().takeIf { it.isNotEmpty() }?.let { put("qualification", it) }
            subjects.trim().takeIf { it.isNotEmpty() }?.let { put("subjects", it) }
        }) } }) { _created.value = it; list.refresh(); done() }

    fun delete(t: TeacherAccount, typed: String, done: () -> Unit) = act(null, { safeCall { api.deleteTeacher(t.id, typed.trim()) } }) {
        say("${t.name} deleted" + if (it.itemsMoved > 0) " · ${it.itemsMoved} item(s) moved to the admin" else ""); list.refresh(); done()
    }
}

@Composable
fun TeachersScreen(user: User, nav: NavHostController, vm: TeachersViewModel = hiltViewModel()) {
    val s by vm.list.state.collectAsStateWithLifecycle()
    val q by vm.query.collectAsStateWithLifecycle()
    val created by vm.created.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    val manage = user.can("users.manage")
    var adding by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<TeacherAccount?>(null) }
    LaunchedEffect(q) { kotlinx.coroutines.delay(350); vm.list.refresh() }
    Scaffold(topBar = { AppTopBar("Teachers", "Add, open or delete teacher accounts", onBack = { nav.popBackStack() }) },
        floatingActionButton = { if (manage) ExtendedFloatingActionButton(onClick = { adding = true }, icon = { Icon(Icons.Default.PersonAdd, null) }, text = { Text("Add teacher") }) },
        snackbarHost = { SnackbarHost(snack) }) { pad ->
        Column(Modifier.padding(pad)) {
            OutlinedTextField(q, { vm.query.value = it }, placeholder = { Text("Search name, phone, email") }, leadingIcon = { Icon(Icons.Default.Search, null) },
                singleLine = true, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp))
            StateContent(s, vm.list::refresh, emptyIcon = Icons.Default.CoPresent, emptyTitle = "No teachers found",
                emptyMessage = if (manage) "Add a teacher, or approve teacher sign-ups in Approvals." else null) { list ->
                LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                    items(list, key = { it.id }) { t ->
                        ListItem(
                            modifier = Modifier.clickable { nav.navigate(AdminUserRoute(t.id)) },
                            headlineContent = {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(t.name, fontWeight = FontWeight.SemiBold)
                                    if (t.isCoAdmin) Badge { Text("Co-admin") }
                                    if (!t.isActive) Badge(containerColor = MaterialTheme.colorScheme.error) { Text("Inactive") }
                                    else if (t.approvalStatus == "pending") Badge { Text("Waiting") }
                                }
                            },
                            supportingContent = {
                                Column {
                                    Text(listOfNotNull(t.phone, t.email, t.qualification).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                                    Text(if (t.classCount > 0) "Teaches ${t.subjectCount} subject(s) in ${t.classCount} class(es): ${t.classNames.orEmpty()}" else "Not teaching any class yet",
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            },
                            leadingContent = { Icon(Icons.Default.CoPresent, null) },
                            trailingContent = {
                                if (manage && (!t.isCoAdmin || user.mainAdmin)) IconButton({ deleting = t }) { Icon(Icons.Default.DeleteOutline, "Delete ${t.name}", tint = MaterialTheme.colorScheme.error) }
                            },
                        )
                    }
                }
            }
        }
    }
    if (adding) AddTeacherDialog(onDismiss = { adding = false }) { n, p, e, ql, sb -> vm.add(n, p, e, ql, sb) { adding = false } }
    created?.let { u ->
        AlertDialog(onDismissRequest = vm::clearCreated, icon = { Icon(Icons.Default.CheckCircle, null) }, title = { Text("Teacher added") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${u.name} can sign in with ${u.phone ?: u.email ?: ""} and this temporary password (shown only once):")
                    Text(u.temporaryPassword.orEmpty(), fontFamily = FontFamily.Monospace, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text("Give them classes and subjects in Classes.", style = MaterialTheme.typography.bodySmall)
                }
            }, confirmButton = { Button(vm::clearCreated) { Text("Done") } })
    }
    deleting?.let { t ->
        var typed by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { deleting = null }, icon = { Icon(Icons.Default.DeleteForever, null) }, title = { Text("Delete ${t.name}?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("The account is deleted and ${t.name} can no longer sign in.")
                    Text("Their classes, lessons, tests, homework, notices and files are kept and move to the admin. To keep the account but stop sign-in, open it and deactivate it instead.",
                        style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(typed, { typed = it }, label = { Text("Type \"${t.name}\" to confirm") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = { Button({ vm.delete(t, typed) { deleting = null } }, enabled = typed.trim().equals(t.name.trim(), ignoreCase = true),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("Delete teacher") } },
            dismissButton = { TextButton({ deleting = null }) { Text("Cancel") } })
    }
}

@Composable
private fun AddTeacherDialog(onDismiss: () -> Unit, onAdd: (String, String, String, String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var qual by remember { mutableStateOf("") }
    var subjects by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Add a teacher") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Full name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(phone, { phone = it }, label = { Text("Mobile number") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(email, { email = it }, label = { Text("Email (optional)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(qual, { qual = it }, label = { Text("Qualification (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(subjects, { subjects = it }, label = { Text("Subjects (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Approved at once, with a temporary password.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { Button({ onAdd(name, phone, email, qual, subjects) }, enabled = name.trim().length >= 2 && (phone.isNotBlank() || email.isNotBlank())) { Text("Add teacher") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}
