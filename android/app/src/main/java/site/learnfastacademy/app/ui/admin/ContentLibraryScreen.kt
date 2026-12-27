package site.learnfastacademy.app.ui.admin

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import site.learnfastacademy.app.core.network.Outcome
import site.learnfastacademy.app.core.network.safeCall
import site.learnfastacademy.app.core.util.Dates
import site.learnfastacademy.app.data.remote.LfaApi
import site.learnfastacademy.app.domain.model.ContentItem
import site.learnfastacademy.app.domain.model.ContentPage
import site.learnfastacademy.app.ui.academy.ActionViewModel
import site.learnfastacademy.app.ui.components.*
import site.learnfastacademy.app.ui.navigation.PdfViewerRoute
import site.learnfastacademy.app.ui.navigation.VideoPlayerRoute
import javax.inject.Inject

/*
 * v2.4 Admin → Content library: every book, note, PDF and video uploaded by any teacher, across all classes.
 * Search and filter, open, edit the details, archive (hidden from students, kept) or restore, delete after typing the title.
 */

fun bytesText(b: Long): String = when {
    b <= 0 -> ""
    b >= 1_073_741_824 -> "%.1f GB".format(b / 1_073_741_824.0)
    b >= 1_048_576 -> "%.1f MB".format(b / 1_048_576.0)
    else -> "${maxOf(1, b / 1024)} KB"
}

@HiltViewModel
class ContentLibraryViewModel @Inject constructor(private val api: LfaApi) : ActionViewModel() {
    var type by mutableStateOf<String?>(null)
    var status by mutableStateOf<String?>(null)
    var batchId by mutableStateOf<Long?>(null)
    var teacherId by mutableStateOf<Long?>(null)
    var query by mutableStateOf("")
    private val _data = MutableStateFlow<ContentPage?>(null)
    val data = _data.asStateFlow()
    var loading by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    private var page = 1

    init { load(true) }

    fun load(reset: Boolean) {
        if (reset) page = 1
        loading = true; error = null
        viewModelScope.launch {
            when (val r = safeCall { api.adminContent(type, status, batchId, teacherId, query.trim().ifBlank { null }, page) }) {
                is Outcome.Success -> _data.value = if (reset || _data.value == null) r.value else r.value.copy(items = _data.value!!.items + r.value.items)
                is Outcome.Failure -> error = r.error.message
            }
            loading = false
        }
    }
    fun more() { page++; load(false) }

    fun archive(c: ContentItem) = act(if (c.isArchived) "Restored — students can see it again" else "Archived — hidden from students",
        { safeCall { api.updateContent(c.type, c.id, buildJsonObject { put("is_archived", !c.isArchived) }) } }) { load(true) }

    fun edit(c: ContentItem, title: String, author: String, description: String, done: () -> Unit) = act("Saved", {
        safeCall { api.updateContent(c.type, c.id, buildJsonObject {
            put("title", title.trim()); put("description", description.trim()); if (c.type == "material") put("author", author.trim())
        }) }
    }) { load(true); done() }

    fun delete(c: ContentItem, typed: String, done: () -> Unit) = act("Deleted", { safeCall { api.deleteContent(c.type, c.id, typed.trim()) } }) { load(true); done() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContentLibraryScreen(nav: NavHostController, vm: ContentLibraryViewModel = hiltViewModel()) {
    val d by vm.data.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    var editing by remember { mutableStateOf<ContentItem?>(null) }
    var deleting by remember { mutableStateOf<ContentItem?>(null) }
    Scaffold(topBar = { AppTopBar("Content library", "Books, notes and videos from every class", onBack = { nav.popBackStack() }) },
        snackbarHost = { SnackbarHost(snack) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            OutlinedTextField(vm.query, { vm.query = it }, placeholder = { Text("Search titles") }, singleLine = true,
                leadingIcon = { Icon(Icons.Default.Search, null) },
                trailingIcon = { if (vm.query.isNotEmpty()) IconButton({ vm.query = ""; vm.load(true) }) { Icon(Icons.Default.Close, "Clear") } },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { vm.load(true) }),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(null to "All", "material" to "Books & PDFs", "video" to "Videos").forEach { (k, l) ->
                    FilterChip(vm.type == k, { vm.type = k; vm.load(true) }, label = { Text(l) })
                }
                listOf("active" to "Active", "archived" to "Archived").forEach { (k, l) ->
                    FilterChip(vm.status == k, { vm.status = if (vm.status == k) null else k; vm.load(true) }, label = { Text(l) })
                }
                d?.let { p ->
                    PickChip("Class", p.batches.firstOrNull { it.id == vm.batchId }?.name, p.batches.map { it.id to it.name }) { vm.batchId = it; vm.load(true) }
                    PickChip("Teacher", p.teachers.firstOrNull { it.id == vm.teacherId }?.name, p.teachers.map { it.id to it.name }) { vm.teacherId = it; vm.load(true) }
                }
            }
            if (vm.loading && d == null) LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp))
            vm.error?.let { e -> Text(e, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp)); TextButton({ vm.load(true) }) { Text("Try again") } }
            d?.let { p ->
                Text("${p.total} item(s) · ${bytesText(p.totalBytes).ifBlank { "0 KB" }} on the server" + if (p.archived > 0) " · ${p.archived} archived" else "",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                if (p.items.isEmpty() && !vm.loading) EmptyState(Icons.Default.LibraryBooks, "No content found", "Books, notes and videos uploaded by teachers appear here.")
                LazyColumn(contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.readableWidth()) {
                    items(p.items, key = { "${it.type}:${it.id}" }) { c ->
                        ContentCard(c,
                            onOpen = { if (c.type == "video") nav.navigate(VideoPlayerRoute(c.id)) else nav.navigate(PdfViewerRoute(c.id)) },
                            onEdit = { editing = c }, onArchive = { vm.archive(c) }, onDelete = { deleting = c })
                    }
                    if (p.hasMore) item { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { FilledTonalButton(vm::more, enabled = !vm.loading) { Text("More") } } }
                }
            }
        }
    }
    editing?.let { c -> EditContentDialog(c, onDismiss = { editing = null }) { t, a, ds -> vm.edit(c, t, a, ds) { editing = null } } }
    deleting?.let { c ->
        var typed by remember(c) { mutableStateOf("") }
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("Delete \"${c.title}\"?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("It is removed from the server for everyone and cannot be recovered. To hide it but keep it, use Archive instead.")
                    OutlinedTextField(typed, { typed = it }, label = { Text("Type the title to confirm") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = { Button({ vm.delete(c, typed) { deleting = null } }, enabled = typed.trim() == c.title.trim(),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("Delete") } },
            dismissButton = { TextButton({ deleting = null }) { Text("Cancel") } })
    }
}

@Composable
private fun PickChip(label: String, current: String?, options: List<Pair<Long, String>>, onPick: (Long?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(current != null, { open = true }, label = { Text(current ?: label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            trailingIcon = { Icon(Icons.Default.ArrowDropDown, null) })
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem({ Text("All") }, onClick = { open = false; onPick(null) })
            options.forEach { (id, name) -> DropdownMenuItem({ Text(name) }, onClick = { open = false; onPick(id) }) }
        }
    }
}

@Composable
private fun ContentCard(c: ContentItem, onOpen: () -> Unit, onEdit: () -> Unit, onArchive: () -> Unit, onDelete: () -> Unit) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (c.type == "video") Icons.Default.Movie else Icons.Default.Description, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(c.title, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (c.isArchived) AssistChip({}, { Text("Archived") })
            }
            Text(listOfNotNull(c.batchName, c.subjectName, c.chapterTitle).joinToString(" › "), style = MaterialTheme.typography.bodySmall)
            Text(listOfNotNull(c.teacherName?.let { "by $it" }, c.createdAt?.let { Dates.day(it) }, bytesText(c.sizeBytes).ifBlank { null },
                c.durationSec?.takeIf { it > 0 }?.let { Dates.duration(it) }).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row {
                TextButton(onOpen) { Text("Open") }
                TextButton(onEdit) { Text("Edit") }
                TextButton(onArchive) { Text(if (c.isArchived) "Restore" else "Archive") }
                TextButton(onDelete) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

@Composable
private fun EditContentDialog(c: ContentItem, onDismiss: () -> Unit, onSave: (title: String, author: String, description: String) -> Unit) {
    var title by remember { mutableStateOf(c.title) }
    var author by remember { mutableStateOf(c.author.orEmpty()) }
    var desc by remember { mutableStateOf(c.description.orEmpty()) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (c.type == "video") "Edit video" else "Edit book / PDF") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (c.type == "material") OutlinedTextField(author, { author = it }, label = { Text("Author") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(desc, { desc = it }, label = { Text("Description") }, minLines = 3, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { Button({ onSave(title, author, desc) }, enabled = title.trim().length >= 2) { Text("Save") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}
