package site.learnfastacademy.app.ui.admin

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import site.learnfastacademy.app.core.network.Outcome
import site.learnfastacademy.app.core.network.safeCall
import site.learnfastacademy.app.data.remote.LfaApi
import site.learnfastacademy.app.domain.model.Integration
import site.learnfastacademy.app.domain.model.IntegrationField
import site.learnfastacademy.app.domain.model.WhatsAppShare
import site.learnfastacademy.app.ui.academy.ActionViewModel
import site.learnfastacademy.app.ui.components.*
import site.learnfastacademy.app.ui.theme.LfaColors
import javax.inject.Inject

// ============================================================ v1.8 WhatsApp to parents (free, one tap)
/**
 * Asks the server for the parent's number and the message (with a link to a printable copy), then opens WhatsApp with
 * the chat and text ready. The admin presses Send in WhatsApp; nothing is sent automatically and no API is used.
 */
@HiltViewModel
class WhatsAppViewModel @Inject constructor(private val api: LfaApi) : ActionViewModel() {
    private val _share = MutableSharedFlow<WhatsAppShare>(extraBufferCapacity = 1)
    val share = _share.asSharedFlow()
    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()

    fun send(kind: String, id: Long) {
        if (_busy.value) return
        _busy.value = true
        viewModelScope.launch {
            when (val r = safeCall { api.prepareWhatsApp(buildJsonObject { put("kind", kind); put("id", id) }) }) {
                is Outcome.Success -> _share.emit(r.value)
                is Outcome.Failure -> say(r.error.message)
            }
            _busy.value = false
        }
    }
}

/** Returns a function that sends an invoice / receipt / report to the parent on WhatsApp. */
@Composable
fun rememberWhatsAppSender(key: String = "wa"): (kind: String, id: Long) -> Unit {
    val vm: WhatsAppViewModel = hiltViewModel(key = "whatsapp-$key")
    val ctx = LocalContext.current
    val msg by vm.message.collectAsStateWithLifecycle()
    LaunchedEffect(msg) { msg?.let { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show(); vm.clearMessage() } }
    LaunchedEffect(vm) { vm.share.collect { openWhatsApp(ctx, it) } }
    return remember(vm) { { kind, id -> vm.send(kind, id) } }
}

fun openWhatsApp(ctx: Context, s: WhatsAppShare) {
    val opened = listOf(s.appUrl, s.waUrl).filter { it.isNotBlank() }.any { url ->
        try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }
        catch (_: ActivityNotFoundException) { false }
    }
    val text = when {
        !opened -> "WhatsApp is not installed on this phone."
        s.to != null -> "WhatsApp opened for ${s.toLabel?.lowercase() ?: "the parent"} +${s.to}. Press Send."
        else -> "No parent number saved for ${s.studentName ?: "this student"}. Choose the chat in WhatsApp."
    }
    Toast.makeText(ctx, text, Toast.LENGTH_LONG).show()
}

/** Green "WhatsApp" button used next to invoices, receipts and students. */
@Composable
fun WhatsAppButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    FilledTonalButton(onClick, modifier, colors = ButtonDefaults.filledTonalButtonColors(containerColor = Color(0xFFDCFCE7), contentColor = Color(0xFF166534))) {
        Icon(Icons.AutoMirrored.Filled.Send, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text(label)
    }
}

// ============================================================ v1.8 academy contact & payment accounts
@HiltViewModel
class AcademyContactViewModel @Inject constructor(private val api: LfaApi) : ActionViewModel() {
    val values = Loader(viewModelScope) { safeCall { api.siteSettings() } }
    fun save(v: Map<String, String>, after: () -> Unit) = act("Saved — the website and app use the new details now", {
        safeCall { api.saveSiteSettings(buildJsonObject { v.forEach { (k, x) -> put(k, x.trim()) } }) } }) { values.set(it); after() }
}

private val CONTACT_FIELDS = listOf(
    Triple("academy_whatsapp", "Academy WhatsApp number", KeyboardType.Phone),
    Triple("academy_phone", "Official contact number", KeyboardType.Phone),
    Triple("jazzcash_number", "JazzCash account / mobile number", KeyboardType.Phone),
    Triple("jazzcash_title", "JazzCash account holder", KeyboardType.Text),
    Triple("bank_name", "Bank name", KeyboardType.Text),
    Triple("bank_title", "Bank account title", KeyboardType.Text),
    Triple("bank_account", "Bank account number", KeyboardType.Number),
)

@Composable
fun AcademyContactScreen(onBack: () -> Unit, vm: AcademyContactViewModel = hiltViewModel()) {
    val s by vm.values.state.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    Scaffold(topBar = { AppTopBar("Academy contact", "WhatsApp number & payment accounts", onBack = onBack) }, snackbarHost = { SnackbarHost(snack) }) { pad ->
        Box(Modifier.padding(pad)) {
            StateContent(s, vm.values::refresh) { saved ->
                val edits = remember(saved) { mutableStateMapOf<String, String>().apply { CONTACT_FIELDS.forEach { (k) -> put(k, saved[k].orEmpty()) } } }
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).readableWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("The WhatsApp number is shown on the website and in the app, and is added to the messages sent to parents. " +
                        "The payment accounts appear on Fees & Payments with Copy buttons; leave a number empty to hide that method.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    CONTACT_FIELDS.forEach { (k, label, kb) ->
                        OutlinedTextField(edits[k].orEmpty(), { edits[k] = it }, label = { Text(label) }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = kb), modifier = Modifier.fillMaxWidth())
                    }
                    val changed = CONTACT_FIELDS.any { (k) -> edits[k].orEmpty().trim() != saved[k].orEmpty() }
                    Button({ vm.save(CONTACT_FIELDS.associate { (k) -> k to edits[k].orEmpty() }) {} }, enabled = changed, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Save, null); Spacer(Modifier.width(8.dp)); Text("Save")
                    }
                }
            }
        }
    }
}

// ============================================================ v1.8 integrations (API keys) — main admin only
@HiltViewModel
class IntegrationsViewModel @Inject constructor(private val api: LfaApi) : ActionViewModel() {
    val list = Loader(viewModelScope) { safeCall { api.integrations().integrations } }
    fun save(name: String, values: Map<String, String>, after: () -> Unit) = act(null, {
        safeCall { api.saveIntegration(name, buildJsonObject { values.forEach { (k, v) -> if (v.isNotBlank()) put(k, v) } }) } }) {
        list.set(it.integrations); say(if (it.changed.isEmpty()) "Nothing changed" else "Saved: ${it.changed.joinToString()}"); after()
    }
    fun clear(name: String) = act("Saved keys removed", { safeCall { api.clearIntegration(name) } }) { list.set(it.integrations) }
    fun test(name: String) = viewModelScope.launch {
        when (val r = safeCall { api.testIntegration(name) }) {
            is Outcome.Success -> say(r.value.message)
            is Outcome.Failure -> say(r.error.message)
        }
    }
}

@Composable
fun IntegrationsScreen(onBack: () -> Unit, vm: IntegrationsViewModel = hiltViewModel()) {
    val s by vm.list.state.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    var editing by remember { mutableStateOf<Integration?>(null) }
    var removing by remember { mutableStateOf<Integration?>(null) }
    Scaffold(topBar = { AppTopBar("Integrations", "API keys of other services", onBack = onBack) }, snackbarHost = { SnackbarHost(snack) }) { pad ->
        Box(Modifier.padding(pad)) {
            StateContent(s, vm.list::refresh, emptyIcon = Icons.Default.Key, emptyTitle = "Nothing here") { list ->
                LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.readableWidth()) {
                    item {
                        Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Lock, null); Spacer(Modifier.width(10.dp))
                                Text("Only you (the main admin) can see this. Keys are stored encrypted on the server and never shown again in full.",
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    items(list, key = { it.name }) { it -> IntegrationCard(it, onEdit = { editing = it }, onTest = { vm.test(it.name) }, onRemove = { removing = it }) }
                }
            }
        }
    }
    editing?.let { it -> IntegrationDialog(it, onDismiss = { editing = null }) { values -> vm.save(it.name, values) { editing = null } } }
    removing?.let { it ->
        AlertDialog(onDismissRequest = { removing = null }, title = { Text("Remove the saved ${it.label} keys?") },
            text = { Text(if (it.name == "jaas") "Live classes go back to the keys on the server (if any)." else "The service stops working until keys are saved again.") },
            confirmButton = { Button({ vm.clear(it.name); removing = null }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("Remove") } },
            dismissButton = { TextButton({ removing = null }) { Text("Cancel") } })
    }
}

@Composable
private fun IntegrationCard(it: Integration, onEdit: () -> Unit, onTest: () -> Unit, onRemove: () -> Unit) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(it.label, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Surface(color = if (it.configured) LfaColors.Success.copy(alpha = .15f) else MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.small) {
                    Text(if (it.configured) "Connected" else "Not set up", style = MaterialTheme.typography.labelSmall,
                        color = if (it.configured) LfaColors.Success else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                }
            }
            if (it.hint.isNotBlank()) Text(it.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            it.fields.forEach { f ->
                Row {
                    Text(f.label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    Text(fieldStatus(f), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace,
                        color = if (f.isSet) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
            }
            it.updatedAt?.let { u -> Text("Last changed $u" + (it.updatedByName?.let { " by $it" } ?: ""), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onEdit) { Icon(Icons.Default.Key, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text(if (it.configured) "Change keys" else "Add keys") }
                if (it.testable && it.configured) OutlinedButton(onTest) { Text("Test") }
                if (it.fields.any { f -> f.source == "admin" }) TextButton(onRemove, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Remove") }
            }
        }
    }
}

private fun fieldStatus(f: IntegrationField): String = when {
    !f.isSet -> "Not set"
    f.secret -> (f.masked ?: "Saved") + if (f.source == "server") " (server)" else ""
    else -> (f.value ?: "Saved").let { if (it.length > 28) it.take(25) + "…" else it } + if (f.source == "server") " (server)" else ""
}

@Composable
private fun IntegrationDialog(it: Integration, onDismiss: () -> Unit, onSave: (Map<String, String>) -> Unit) {
    val values = remember { mutableStateMapOf<String, String>() }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(it.label) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Paste the new values. A box left empty keeps what is saved.", style = MaterialTheme.typography.bodySmall)
                it.fields.forEach { f ->
                    OutlinedTextField(values[f.key].orEmpty(), { v -> values[f.key] = v },
                        label = { Text(f.label) },
                        placeholder = { Text(if (f.isSet) (if (f.secret) "Saved — paste to replace" else f.value ?: "Saved") else f.placeholder, maxLines = 1) },
                        singleLine = !f.multiline, minLines = if (f.multiline) 4 else 1, maxLines = if (f.multiline) 8 else 1,
                        visualTransformation = if (f.secret && !f.multiline) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
                        textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = { Button({ onSave(values.toMap()) }, enabled = values.values.any { v -> v.isNotBlank() }) { Text("Save keys") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}
