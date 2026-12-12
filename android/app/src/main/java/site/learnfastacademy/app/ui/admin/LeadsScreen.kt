package site.learnfastacademy.app.ui.admin

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import site.learnfastacademy.app.data.repository.AdminRepository
import site.learnfastacademy.app.domain.model.Lead
import site.learnfastacademy.app.ui.academy.ActionViewModel
import site.learnfastacademy.app.ui.components.*
import site.learnfastacademy.app.ui.theme.LfaGradients
import javax.inject.Inject

@OptIn(FlowPreview::class)
@HiltViewModel
class LeadsViewModel @Inject constructor(private val repo: AdminRepository) : ActionViewModel() {
    val kind = MutableStateFlow<String?>(null)
    val status = MutableStateFlow<String?>(null)
    val query = MutableStateFlow("")
    val leads = Loader(viewModelScope) { repo.leads(kind.value, status.value, query.value) }

    init { viewModelScope.launch { query.drop(1).debounce(350).collect { leads.refresh() } } }

    fun setKind(k: String?) { kind.value = k; leads.refresh() }
    fun setStatus(s: String?) { status.value = s; leads.refresh() }
    fun update(l: Lead, status: String, note: String?) = act("Lead updated", { repo.updateLead(l.id, status, note) }) { leads.refresh() }
    fun delete(l: Lead) = act("Lead deleted", { repo.deleteLead(l.id) }) { leads.refresh() }
}

private val STATUSES = listOf("new" to "New", "contacted" to "Contacted", "converted" to "Converted", "closed" to "Closed")

/** v1.4: requests from the website's "Find a tutor" / "Become a tutor" ad pages. */
@Composable
fun LeadsScreen(onBack: () -> Unit, vm: LeadsViewModel = hiltViewModel()) {
    val s by vm.leads.state.collectAsStateWithLifecycle()
    val kind by vm.kind.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val q by vm.query.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    var editing by remember { mutableStateOf<Lead?>(null) }
    var deleting by remember { mutableStateOf<Lead?>(null) }

    Scaffold(topBar = { AppTopBar("Ad leads", "Find a tutor · Become a tutor", onBack = onBack) }, snackbarHost = { SnackbarHost(snack) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            OutlinedTextField(q, { vm.query.value = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).readableWidth(),
                placeholder = { Text("Search name, phone, city, subject") }, leadingIcon = { Icon(Icons.Default.Search, null) }, singleLine = true)
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val kinds = listOf(null to "All", "find_tutor" to "Find a tutor", "become_tutor" to "Become a tutor")
                kinds.forEach { (k, l) -> item { FilterChip(kind == k, { vm.setKind(k) }, label = { Text(l) }) } }
                item { VerticalDivider(Modifier.height(32.dp)) }
                (listOf(null to "Any status") + STATUSES).forEach { (k, l) -> item { FilterChip(status == k, { vm.setStatus(k) }, label = { Text(l) }) } }
            }
            StateContent(s, vm.leads::refresh, Modifier.weight(1f)) { list ->
                if (list.isEmpty()) {
                    EmptyState(Icons.Default.Campaign, "No leads yet",
                        "Requests from learnfastacademy.site/find-tutor and /become-tutor appear here. Use these links in your TikTok ads.")
                } else LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    itemsIndexed(list, key = { _, l -> l.id }) { i, l ->
                        LeadCard(l, i, onEdit = { editing = l }, onDelete = { deleting = l })
                    }
                }
            }
        }
    }
    editing?.let { l -> LeadEditDialog(l, onDismiss = { editing = null }) { st, note -> editing = null; vm.update(l, st, note) } }
    deleting?.let { l ->
        ConfirmDialog("Delete ${l.name}'s request?", "This cannot be undone.", "Delete",
            onConfirm = { deleting = null; vm.delete(l) }, onDismiss = { deleting = null })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LeadCard(l: Lead, index: Int, onEdit: () -> Unit, onDelete: () -> Unit) {
    val ctx = LocalContext.current
    fun open(uri: String) = try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri))) } catch (_: Exception) {
        Toast.makeText(ctx, "No app found to open this", Toast.LENGTH_SHORT).show()
    }
    val wa = (l.whatsapp ?: l.phone).filter(Char::isDigit).replaceFirst(Regex("^0"), "92")
    SectionCard(Modifier.readableWidth(), index = index) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBubble(if (l.kind == "become_tutor") Icons.Default.CoPresent else Icons.Default.Search,
                    if (l.kind == "become_tutor") LfaGradients.Grape else LfaGradients.Ocean, size = 36.dp, iconSize = 18.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(l.name, fontWeight = FontWeight.SemiBold)
                    Text("${l.kindLabel} · ${l.createdAt.take(16)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                AssistChip({ onEdit() }, label = { Text(STATUSES.firstOrNull { it.first == l.status }?.second ?: l.status) },
                    trailingIcon = { Icon(Icons.Default.Edit, "Update status or note", Modifier.size(16.dp)) })
            }
            val lines = listOfNotNull(
                listOfNotNull(l.city, l.area).joinToString(", ").ifBlank { null },
                l.classLevel?.let { "Class: $it" }, l.subjects?.let { "Subjects: $it" }, l.qualification?.let { "Qualification: $it" },
                l.experienceYears?.let { "Experience: $it years" }, l.mode?.let { "Mode: $it" }, l.preferredTiming?.let { "Timing: $it" },
                l.budget?.let { "Budget: $it" }, l.message, l.adminNote?.let { "Note: $it" },
                l.utmSource?.let { "Source: $it" + (l.utmCampaign?.let { c -> " / $c" } ?: "") },
            )
            lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton({ open("https://wa.me/$wa") }, contentPadding = PaddingValues(horizontal = 14.dp)) { Icon(Icons.AutoMirrored.Filled.Chat, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("WhatsApp") }
                OutlinedButton({ open("tel:${l.phone}") }, contentPadding = PaddingValues(horizontal = 14.dp)) { Icon(Icons.Default.Call, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Call") }
            }
                IconButton(onDelete) { Icon(Icons.Default.DeleteOutline, "Delete", tint = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LeadEditDialog(l: Lead, onDismiss: () -> Unit, onSave: (String, String?) -> Unit) {
    var st by remember { mutableStateOf(l.status) }
    var note by remember { mutableStateOf(l.adminNote.orEmpty()) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Update ${l.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    STATUSES.forEach { (k, lbl) -> FilterChip(st == k, { st = k }, label = { Text(lbl) }) }
                }
                OutlinedTextField(note, { note = it.take(500) }, Modifier.fillMaxWidth(), label = { Text("Note (only admins see this)") }, minLines = 2)
            }
        },
        confirmButton = { TextButton({ onSave(st, note) }) { Text("Save") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}
