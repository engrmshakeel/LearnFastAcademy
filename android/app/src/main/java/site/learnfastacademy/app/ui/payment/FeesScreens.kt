package site.learnfastacademy.app.ui.payment

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import site.learnfastacademy.app.core.config.AppInfo
import site.learnfastacademy.app.core.network.Outcome
import site.learnfastacademy.app.core.network.safeCall
import site.learnfastacademy.app.data.remote.LfaApi
import site.learnfastacademy.app.domain.model.FeeOverview
import site.learnfastacademy.app.domain.model.FeePayment
import site.learnfastacademy.app.domain.model.Invoice
import site.learnfastacademy.app.domain.model.SiteConfig
import site.learnfastacademy.app.ui.academy.ActionViewModel
import site.learnfastacademy.app.ui.components.*
import site.learnfastacademy.app.ui.courses.rupees
import site.learnfastacademy.app.ui.theme.LfaColors
import javax.inject.Inject

/*
 * v1.6 stage 3: Fees & Payments. Students see their invoices, pay by JazzCash or Bank Al Habib and submit the
 * transaction ID, date and screenshot; the payment stays "Pending Verification" until the admin approves it.
 */

private fun statusColor(s: String) = when (s) { "approved", "paid" -> LfaColors.Success; "rejected", "due" -> LfaColors.Danger; else -> LfaColors.Warning }
private fun invoiceLabel(s: String) = when (s) { "paid" -> "Paid"; "waived" -> "Waived"; else -> "Unpaid" }

@HiltViewModel
class StudentFeesViewModel @Inject constructor(private val api: LfaApi) : ActionViewModel() {
    val overview = Loader(viewModelScope) { safeCall { api.myFeeOverview() } }
    val site = MutableStateFlow<SiteConfig?>(null)
    init { viewModelScope.launch { (safeCall { api.siteConfig() } as? Outcome.Success)?.let { site.value = it.value } } }

    fun submit(invoice: Invoice?, form: PaymentFormState, done: () -> Unit) = act(null, {
        safeCall {
            api.submitPayment(buildJsonObject {
                invoice?.let { put("fee_id", it.id) }
                put("amount", form.amount.toDoubleOrNull() ?: 0.0); put("method", form.method); put("txn_ref", form.ref.trim())
                put("paid_on", form.paidOn); form.proof?.fileId?.let { put("proof_file_id", it) }
                form.proof?.text?.takeIf { it.isNotBlank() }?.let { put("ocr_text", it.take(6000)) }
                form.note.trim().takeIf { it.isNotEmpty() }?.let { put("note", it) }
            })
        }
    }) { p -> say("Payment submitted — reference ${p.ref}. Waiting for verification."); overview.refresh(); done() }
}

@Composable
fun StudentFeesScreen(onBack: () -> Unit, vm: StudentFeesViewModel = hiltViewModel()) {
    val s by vm.overview.state.collectAsStateWithLifecycle()
    val cfg by vm.site.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    var paying by remember { mutableStateOf<Pair<FeeOverview, Invoice?>?>(null) }
    Scaffold(topBar = { AppTopBar("Fees & Payments", "Invoices, payment options and history", onBack = onBack) }, snackbarHost = { SnackbarHost(snack) },
        floatingActionButton = { s.data?.let { o -> ExtendedFloatingActionButton(onClick = { paying = o to o.invoices.firstOrNull { it.status == "due" } },
            icon = { Icon(Icons.Default.Add, null) }, text = { Text("Submit a payment") }) } }) { pad ->
        StateContent(s, vm.overview::refresh, Modifier.padding(pad), isEmpty = { false }) { o ->
            LazyColumn(contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatTile("Pending fee", rupees(o.outstanding).let { if (o.outstanding <= 0) "Rs 0" else it }, Modifier.weight(1f), Icons.Default.Payments)
                        StatTile("Waiting", o.payments.count { it.status == "pending" }.toString(), Modifier.weight(1f), Icons.Default.HourglassTop)
                    }
                }
                item { Text("Invoices", style = MaterialTheme.typography.titleMedium) }
                if (o.invoices.isEmpty()) item { Text("No invoices yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(o.invoices, key = { "i${it.id}" }) { i ->
                    OutlinedCard(Modifier.fillMaxWidth()) {
                        ListItem(
                            headlineContent = { Text("${i.period} · ${i.batchName ?: ""}", fontWeight = FontWeight.SemiBold) },
                            supportingContent = { Text(listOfNotNull(i.invoiceNo, rupees(i.amount), i.paidAmount.takeIf { it > 0 && i.status == "due" }?.let { "paid ${rupees(it)} · balance ${rupees(i.balance)}" },
                                i.dueDate?.takeIf { i.status == "due" }?.let { "due $it" }, if (i.pendingPayment) "payment waiting for verification" else null).joinToString(" · ")) },
                            trailingContent = {
                                Column(horizontalAlignment = androidx.compose.ui.Alignment.End) {
                                    Chip(invoiceLabel(i.status), statusColor(i.status))
                                    if (i.status == "due") TextButton({ paying = o to i }) { Text("Pay") }
                                }
                            },
                        )
                    }
                }
                item { Text("Payment options", style = MaterialTheme.typography.titleMedium) }
                item { PaymentAccounts(cfg?.paymentAccounts.orEmpty(), cfg?.paymentInstructions, whatsapp = cfg?.academyWhatsapp) }
                item { Text("My payments", style = MaterialTheme.typography.titleMedium) }
                if (o.payments.isEmpty()) item { Text("No payments yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(o.payments, key = { "p${it.id}" }) { p -> PaymentCard(p) }
            }
        }
    }
    paying?.let { (o, inv) -> PayDialog(o, inv, cfg, onDismiss = { paying = null }) { invoice, form -> vm.submit(invoice, form) { paying = null } } }
}

@Composable
private fun PaymentCard(p: FeePayment, admin: Boolean = false, onApprove: (() -> Unit)? = null, onReject: (() -> Unit)? = null, onWhatsApp: (() -> Unit)? = null) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row {
                Text((if (admin) "${p.studentName} · " else "") + "${rupees(p.amount)} · ${p.methodLabel ?: p.method}", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Chip(p.statusLabel ?: p.status, statusColor(p.status))
            }
            Text(listOfNotNull("Ref ${p.ref}", "TID ${p.txnRef}", p.paidOn?.let { "paid $it" }, p.invoiceNo).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
            p.receiptNo?.let { Text("Receipt $it", style = MaterialTheme.typography.bodySmall, color = LfaColors.Success) }
            if (p.status == "rejected" && p.adminNote != null) Text("Reason: ${p.adminNote}" + if (admin) "" else " — you can send a corrected payment.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            if (admin) {
                p.invoiceBalance?.let { Text("Invoice balance ${rupees(it)}", style = MaterialTheme.typography.bodySmall) }
                p.checks?.let { c ->
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (c.duplicateImage) Chip("Same screenshot used before", LfaColors.Danger)
                        if (c.duplicateRef) Chip("Transaction ID used before", LfaColors.Danger)
                        c.amountMatches?.let { Chip(if (it) "Amount = invoice balance" else "Amount differs from balance", if (it) LfaColors.Success else LfaColors.Warning) }
                        c.accountMatches?.let { Chip(if (it) "Paid to academy account" else "Academy account not found", if (it) LfaColors.Success else LfaColors.Warning) }
                        c.refOnReceipt?.let { Chip(if (it) "TID on screenshot" else "TID not on screenshot", if (it) LfaColors.Success else LfaColors.Warning) }
                    }
                }
                p.proofFileId?.let { id ->
                    val pv: PaymentProofViewModel = hiltViewModel()
                    AsyncImage("${AppInfo.API_BASE_URL}files/$id/content", "Payment screenshot", pv.imageLoader, Modifier.fillMaxWidth().heightIn(max = 220.dp))
                }
                // v1.8: send the receipt to the parent on WhatsApp
                if (admin && p.status == "approved" && onWhatsApp != null) Row {
                    Spacer(Modifier.weight(1f)); site.learnfastacademy.app.ui.admin.WhatsAppButton("Send receipt on WhatsApp", onWhatsApp)
                }
                if (p.status == "pending") Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Spacer(Modifier.weight(1f))
                    TextButton({ onReject?.invoke() }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Reject") }
                    Button({ onApprove?.invoke() }) { Text("Verify & approve") }
                }
            }
        }
    }
}

@Composable
private fun PayDialog(o: FeeOverview, initial: Invoice?, cfg: SiteConfig?, onDismiss: () -> Unit, onSend: (Invoice?, PaymentFormState) -> Unit) {
    val open = o.invoices.filter { it.status == "due" }
    var invoice by remember { mutableStateOf(initial) }
    val form = rememberPaymentForm(null, initial?.balance)
    val st = o.student
    val ok = form.proof != null && !form.reading && (form.amount.toDoubleOrNull() ?: 0.0) > 0 && form.ref.trim().length >= 5 && form.paidOn.matches(Regex("\\d{4}-\\d{2}-\\d{2}"))
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Submit a payment") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Text(st.name ?: "", fontWeight = FontWeight.SemiBold)
                        Text(listOfNotNull(st.studentCode?.let { "ID $it" }, st.rollNo?.let { "Roll $it" }, st.`class`?.let { "Class $it" }, st.batch).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall)
                        st.parentName?.let { Text("Parent / Guardian: $it", style = MaterialTheme.typography.bodySmall) }
                    }
                }
                Text("Invoice", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item { FilterChip(invoice == null, { invoice = null }, label = { Text("General payment") }) }
                    items(open, key = { it.id }) { i -> FilterChip(invoice?.id == i.id, { invoice = i; form.amount = i.balance.toLong().toString() }, label = { Text("${i.period} · ${rupees(i.balance)}") }) }
                }
                PaymentFields(form, cfg?.paymentInstructions, cfg?.paymentAccounts.orEmpty())
                OutlinedTextField(form.paidOn, { form.paidOn = it.filter { c -> c.isDigit() || c == '-' }.take(10) }, label = { Text("Payment date (YYYY-MM-DD)") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(form.note, { form.note = it.take(500) }, label = { Text("Message (optional)") }, modifier = Modifier.fillMaxWidth())
                Text("Your payment stays Pending Verification until the academy checks it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { Button({ onSend(invoice, form) }, enabled = ok) { Text(if (form.proof == null) "Add the screenshot first" else "Submit payment") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}

// ============================================================ admin: verify payments
@HiltViewModel
class AdminPaymentsViewModel @Inject constructor(private val api: LfaApi) : ActionViewModel() {
    val status = MutableStateFlow("pending")
    val list = Loader(viewModelScope) { safeCall { api.feePayments(status.value.takeIf { it != "all" }) } }
    fun setStatus(s: String) { status.value = s; list.refresh() }
    fun approve(p: FeePayment, note: String?) = act("Payment approved — receipt issued", {
        safeCall { api.approvePayment(p.id, buildJsonObject { note?.takeIf { it.isNotBlank() }?.let { put("admin_note", it) } }) } }) { list.refresh() }
    fun reject(p: FeePayment, reason: String) = act("Payment rejected", { safeCall { api.rejectPayment(p.id, buildJsonObject { put("admin_note", reason) }) } }) { list.refresh() }
}

@Composable
fun AdminPaymentsScreen(onBack: () -> Unit, vm: AdminPaymentsViewModel = hiltViewModel()) {
    val s by vm.list.state.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    var approving by remember { mutableStateOf<FeePayment?>(null) }
    var rejecting by remember { mutableStateOf<FeePayment?>(null) }
    val sendWhatsApp = site.learnfastacademy.app.ui.admin.rememberWhatsAppSender("payments")
    Scaffold(topBar = { AppTopBar("Fee payments", "Verify student payments", onBack = onBack) }, snackbarHost = { SnackbarHost(snack) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf("pending" to "Pending Verification", "approved" to "Approved", "rejected" to "Rejected", "all" to "All")) { (k, l) ->
                    FilterChip(status == k, { vm.setStatus(k) }, label = { Text(l) })
                }
            }
            StateContent(s, vm.list::refresh, emptyIcon = Icons.Default.Payments, emptyTitle = "No payments here",
                emptyMessage = "Fee payments students submit appear here for you to verify.") { list ->
                LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(list, key = { it.id }) { p -> PaymentCard(p, admin = true, onApprove = { approving = p }, onReject = { rejecting = p }, onWhatsApp = { sendWhatsApp("receipt", p.id) }) }
                }
            }
        }
    }
    approving?.let { p ->
        var note by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { approving = null }, title = { Text("Approve ${rupees(p.amount)}?") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Check that ${rupees(p.amount)} (TID ${p.txnRef}) reached the academy ${p.methodLabel ?: p.method} account. Approving updates the invoice and issues a receipt.")
                OutlinedTextField(note, { note = it.take(500) }, label = { Text("Note (optional)") }, modifier = Modifier.fillMaxWidth())
            } },
            confirmButton = { Button({ vm.approve(p, note); approving = null }) { Text("Approve") } },
            dismissButton = { TextButton({ approving = null }) { Text("Cancel") } })
    }
    rejecting?.let { p ->
        var reason by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { rejecting = null }, title = { Text("Reject this payment?") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(reason, { reason = it.take(500) }, label = { Text("Reason shown to the student *") }, modifier = Modifier.fillMaxWidth())
                Text("The payment and screenshot are kept. The student can send a corrected payment.", style = MaterialTheme.typography.bodySmall)
            } },
            confirmButton = { Button({ vm.reject(p, reason.trim()); rejecting = null }, enabled = reason.trim().length >= 3,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = Color.White)) { Text("Reject") } },
            dismissButton = { TextButton({ rejecting = null }) { Text("Cancel") } })
    }
}
