package site.learnfastacademy.app.ui.notices

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import site.learnfastacademy.app.core.util.Dates
import site.learnfastacademy.app.data.repository.InsightsRepository
import site.learnfastacademy.app.domain.model.*
import site.learnfastacademy.app.ui.AppViewModel
import site.learnfastacademy.app.ui.academy.ActionViewModel
import site.learnfastacademy.app.ui.components.*
import site.learnfastacademy.app.ui.home.NoticeCard
import site.learnfastacademy.app.ui.navigation.*
import site.learnfastacademy.app.ui.theme.LfaColors
import java.util.Calendar
import javax.inject.Inject

private val CATEGORIES = listOf(
    "general" to "General", "schedule" to "Class timing", "holiday" to "Holiday", "reschedule" to "Rescheduled class",
    "homework" to "Homework", "test" to "Test", "fee" to "Fee reminder",
)

@HiltViewModel
class NoticesViewModel @Inject constructor(private val repo: InsightsRepository) : ActionViewModel() {
    val list = CachedLoader(viewModelScope) { repo.notices() }
    fun post(batchId: Long?, category: String, title: String, body: String, eventAt: String?, pinned: Boolean, done: () -> Unit) =
        act("Notice posted", { repo.postNotice(batchId, category, title, body, eventAt, pinned) }) { done(); list.refresh() }
    fun delete(id: Long) = act("Notice deleted", { repo.deleteNotice(id) }) { list.refresh() }
}

@Composable
fun NoticesScreen(app: AppViewModel, user: User, onBack: () -> Unit, vm: NoticesViewModel = hiltViewModel()) {
    val s by vm.list.state.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    var composing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Notice?>(null) }
    Scaffold(
        topBar = { AppTopBar("Tuition notices", onBack = onBack) },
        snackbarHost = { SnackbarHost(snack) },
        floatingActionButton = { if (user.isTeacher) ExtendedFloatingActionButton(onClick = { composing = true }, icon = { Icon(Icons.Default.Campaign, null) }, text = { Text("Post notice") }) },
    ) { pad ->
        Column(Modifier.padding(pad)) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(filter == null, { filter = null }, label = { Text("All") })
                CATEGORIES.forEach { (k, l) -> FilterChip(filter == k, { filter = if (filter == k) null else k }, label = { Text(l) }) }
            }
            StateContent(s, vm.list::refresh, isEmpty = { l -> l.none { filter == null || it.category == filter } }, emptyIcon = Icons.Default.Campaign, emptyTitle = "No notices") { list ->
                LazyColumn(contentPadding = PaddingValues(12.dp, 4.dp, 12.dp, 88.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(list.filter { filter == null || it.category == filter }.sortedByDescending { it.isPinned }, key = { it.id }) { n ->
                        NoticeCard(n, onDelete = if (user.isTeacher) ({ deleting = n }) else null)
                    }
                }
            }
        }
    }
    if (composing) {
        val batches by app.batches.collectAsStateWithLifecycle()
        val current by app.selectedBatch.collectAsStateWithLifecycle()
        NoticeComposer(batches, current, onDismiss = { composing = false }) { b, c, t, body, at, pin -> vm.post(b, c, t, body, at, pin) { composing = false } }
    }
    deleting?.let { n -> ConfirmDialog("Delete notice?", n.title, onConfirm = { vm.delete(n.id); deleting = null }, onDismiss = { deleting = null }) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NoticeComposer(batches: List<Batch>, current: Batch?, onDismiss: () -> Unit, onPost: (Long?, String, String, String, String?, Boolean) -> Unit) {
    var batch by remember { mutableStateOf(current) }
    var category by remember { mutableStateOf(CATEGORIES.first()) }
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var pinned by remember { mutableStateOf(false) }
    var eventAt by remember { mutableStateOf<String?>(null) }
    var pickDate by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("New notice") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DropdownField("Batch (none = all students)", batches, batch, { it.name }, { batch = it })
            DropdownField("Type", CATEGORIES, category, { it.second }, { category = it ?: CATEGORIES.first() }, allowNone = false)
            OutlinedTextField(title, { title = it }, label = { Text("Title *") }, singleLine = true)
            OutlinedTextField(body, { body = it }, label = { Text("Message *") }, minLines = 3)
            OutlinedButton({ pickDate = true }) { Icon(Icons.Default.Event, null); Spacer(Modifier.width(6.dp)); Text(eventAt?.let { "Date: ${Dates.day(it)}" } ?: "Add date (holiday/class/due)") }
            Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(pinned, { pinned = it }); Text("Pin to top") }
        }
    }, confirmButton = {
        TextButton({ onPost(batch?.id, category.first, title.trim(), body.trim(), eventAt, pinned) }, enabled = title.isNotBlank() && body.isNotBlank()) { Text("Post") }
    }, dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
    if (pickDate) {
        val st = rememberDatePickerState()
        DatePickerDialog(onDismissRequest = { pickDate = false }, confirmButton = {
            TextButton({
                st.selectedDateMillis?.let { ms -> eventAt = Dates.toServer(Calendar.getInstance().apply { timeInMillis = ms; set(Calendar.HOUR_OF_DAY, 9) }.time) }
                pickDate = false
            }) { Text("OK") }
        }) { DatePicker(st) }
    }
}

// ============================================================ doubt corner
@HiltViewModel
class DoubtsViewModel @Inject constructor(handle: SavedStateHandle, private val repo: InsightsRepository) : ActionViewModel() {
    val route = handle.toRoute<DoubtsRoute>()
    val list = Loader(viewModelScope) { repo.doubts(route.chapterId) }
    fun ask(title: String, body: String, done: () -> Unit) = act("Question posted", { repo.ask(route.chapterId, title, body) }) { done(); list.refresh() }
}

@Composable
fun DoubtsScreen(nav: NavHostController, vm: DoubtsViewModel = hiltViewModel()) {
    val s by vm.list.state.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    var asking by remember { mutableStateOf(false) }
    Scaffold(
        topBar = { AppTopBar("Doubt corner", vm.route.title, onBack = { nav.popBackStack() }) },
        snackbarHost = { SnackbarHost(snack) },
        floatingActionButton = { ExtendedFloatingActionButton(onClick = { asking = true }, icon = { Icon(Icons.Default.HelpOutline, null) }, text = { Text("Ask a doubt") }) },
    ) { pad ->
        StateContent(s, vm.list::refresh, Modifier.padding(pad), emptyIcon = Icons.Default.Forum, emptyTitle = "No doubts yet", emptyMessage = "Stuck on something in this chapter? Ask here.") { list ->
            LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) {
                items(list, key = { it.id }) { d ->
                    ListItem(
                        headlineContent = { Text(d.title) },
                        supportingContent = { Text("${d.authorName} · ${Dates.pretty(d.createdAt)} · ${d.replyCount} repl${if (d.replyCount == 1) "y" else "ies"}") },
                        leadingContent = { Icon(if (d.isResolved) Icons.Default.CheckCircle else Icons.Default.HelpOutline, null, tint = if (d.isResolved) LfaColors.Success else MaterialTheme.colorScheme.primary) },
                        modifier = Modifier.clickable { nav.navigate(DoubtThreadRoute(d.id)) },
                    )
                }
            }
        }
    }
    if (asking) {
        var title by remember { mutableStateOf("") }
        var body by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { asking = false }, title = { Text("Ask a doubt") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("Short title *") }, singleLine = true)
                OutlinedTextField(body, { body = it }, label = { Text("Describe your doubt *") }, minLines = 3)
            }
        }, confirmButton = { TextButton({ vm.ask(title.trim(), body.trim()) { asking = false } }, enabled = title.isNotBlank() && body.isNotBlank()) { Text("Post") } },
            dismissButton = { TextButton({ asking = false }) { Text("Cancel") } })
    }
}

@HiltViewModel
class DoubtThreadViewModel @Inject constructor(handle: SavedStateHandle, private val repo: InsightsRepository) : ActionViewModel() {
    val id = handle.toRoute<DoubtThreadRoute>().id
    val doubt = Loader(viewModelScope) { repo.doubt(id) }
    fun reply(body: String, done: () -> Unit) = act(null, { repo.reply(id, body) }) { doubt.set(it); done() }
    fun resolve(v: Boolean) = act(if (v) "Marked resolved" else "Reopened", { repo.resolve(id, v) }) { doubt.set(it) }
}

@Composable
fun DoubtThreadScreen(user: User, onBack: () -> Unit, vm: DoubtThreadViewModel = hiltViewModel()) {
    val s by vm.doubt.state.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    var reply by rememberSaveable { mutableStateOf("") }
    Scaffold(
        topBar = { AppTopBar("Doubt", onBack = onBack) {
            s.data?.let { d -> TextButton({ vm.resolve(!d.isResolved) }) { Text(if (d.isResolved) "Reopen" else "Resolve") } }
        } },
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Row(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(reply, { reply = it }, placeholder = { Text(if (user.isTeacher) "Answer this doubt…" else "Add a reply…") }, modifier = Modifier.weight(1f), maxLines = 4)
                    IconButton({ vm.reply(reply.trim()) { reply = "" } }, enabled = reply.isNotBlank()) { Icon(Icons.AutoMirrored.Filled.Send, "Send") }
                }
            }
        },
    ) { pad ->
        StateContent(s, vm.doubt::refresh, Modifier.padding(pad), isEmpty = { false }) { d ->
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    Text(d.title, style = MaterialTheme.typography.titleLarge)
                    Text("${d.authorName} · ${Dates.pretty(d.createdAt)}" + if (d.isResolved) " · ✓ resolved" else "", style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.height(6.dp)); Text(d.body)
                }
                items(d.replies, key = { it.id }) { r ->
                    val teacher = r.authorRole == "teacher"
                    Card(colors = CardDefaults.cardColors(containerColor = if (teacher) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text(r.authorName + if (teacher) " · Teacher" else "", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
                            Text(r.body)
                            Text(Dates.pretty(r.createdAt), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}

