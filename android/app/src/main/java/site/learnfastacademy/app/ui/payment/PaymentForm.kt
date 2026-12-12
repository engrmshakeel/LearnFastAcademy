package site.learnfastacademy.app.ui.payment

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil.ImageLoader
import coil.compose.AsyncImage
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import site.learnfastacademy.app.core.config.AppInfo
import site.learnfastacademy.app.core.network.Outcome
import site.learnfastacademy.app.core.util.Files
import site.learnfastacademy.app.data.repository.PaymentInput
import site.learnfastacademy.app.data.repository.PaymentRepository
import site.learnfastacademy.app.data.repository.ProofResult
import site.learnfastacademy.app.domain.model.Enrollment
import site.learnfastacademy.app.domain.model.PaymentChecks
import site.learnfastacademy.app.domain.model.ReceiptFields
import site.learnfastacademy.app.ui.courses.rupees
import site.learnfastacademy.app.ui.theme.LfaColors
import java.io.File
import javax.inject.Inject

/*
 * v1.5: the payment screenshot is required. The student picks it from the gallery or takes a photo; the phone reads
 * the text (ML Kit), the server picks out the amount / transaction ID / date, and the form fills itself in.
 */

val PAY_METHODS = listOf("jazzcash" to "JazzCash", "easypaisa" to "Easypaisa", "bank" to "Bank", "other" to "Other")

@HiltViewModel
class PaymentProofViewModel @Inject constructor(private val repo: PaymentRepository, @ApplicationContext ctx: Context, client: OkHttpClient) : ViewModel() {
    /** Sends the sign-in token so the admin can see private payment screenshots. */
    val imageLoader: ImageLoader = ImageLoader.Builder(ctx).okHttpClient(client).crossfade(true).build()
    fun prepare(uri: Uri, done: (Outcome<ProofResult>) -> Unit) = viewModelScope.launch { done(repo.prepare(uri)) }
}

/** The fields of a payment request; [pending] = the request being updated. */
@Stable
class PaymentFormState(pending: Enrollment?, defaultAmount: Double?) {
    var method by mutableStateOf(pending?.method?.takeIf { m -> PAY_METHODS.any { it.first == m } } ?: "jazzcash")
    var ref by mutableStateOf(pending?.txnRef.orEmpty())
    var amount by mutableStateOf((pending?.amount ?: defaultAmount)?.takeIf { it > 0 }?.toLong()?.toString().orEmpty())
    var note by mutableStateOf(pending?.note.orEmpty())
    var proof by mutableStateOf(pending?.proofFileId?.let { ProofResult(it, null, null) })
    var preview by mutableStateOf<Any?>(pending?.proofFileId?.let { "${AppInfo.API_BASE_URL}files/$it/content" })
    var reading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var freeRequest by mutableStateOf(pending?.freeRequest == true)

    val ready get() = freeRequest || (proof != null && !reading)

    fun input() = if (freeRequest) PaymentInput(note = note, freeRequest = true)
    else PaymentInput(method, ref, amount.toDoubleOrNull(), note, proof?.fileId, proof?.text)

    fun fill(f: ReceiptFields?) {
        if (f == null) return
        f.txnRef?.let { ref = it.take(80) }
        f.amount?.takeIf { it > 0 }?.let { amount = it.toLong().toString() }
        f.method?.takeIf { m -> PAY_METHODS.any { it.first == m } }?.let { method = it }
    }
}

@Composable
fun rememberPaymentForm(pending: Enrollment?, defaultAmount: Double?) = remember { PaymentFormState(pending, defaultAmount) }

/** Instructions, method, screenshot (required), transaction ID and amount. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PaymentFields(s: PaymentFormState, instructions: String?, vm: PaymentProofViewModel = hiltViewModel()) {
    val ctx = LocalContext.current
    fun picked(uri: Uri?) {
        if (uri == null) return
        s.preview = uri; s.proof = null; s.reading = true; s.error = null
        vm.prepare(uri) { r ->
            s.reading = false
            when (r) {
                is Outcome.Success -> { s.proof = r.value; s.fill(r.value.fields) }
                is Outcome.Failure -> { s.preview = null; s.error = r.error.message }
            }
        }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { picked(it) }
    var shot by remember { mutableStateOf<Uri?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) picked(shot) }
    fun openCamera() {
        val f = File(Files.captureDir(ctx), "pay_${System.currentTimeMillis()}.jpg")
        shot = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
        camera.launch(shot!!)
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) openCamera() else s.error = "Allow the camera, or choose the screenshot from your gallery." }

    Text("1. Pay the fee", style = MaterialTheme.typography.labelLarge)
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = MaterialTheme.shapes.medium) {
        Text(instructions ?: "Ask the academy for payment details on WhatsApp 0300-4097608.",
            style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, modifier = Modifier.fillMaxWidth().padding(12.dp))
    }
    Text("2. Add the payment screenshot *", style = MaterialTheme.typography.labelLarge)
    Surface(shape = MaterialTheme.shapes.medium, color = Color.Transparent,
        modifier = Modifier.fillMaxWidth().border(1.dp, if (s.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            s.preview?.let { p ->
                AsyncImage(p, "Payment screenshot", vm.imageLoader, Modifier.fillMaxWidth().heightIn(max = 220.dp), contentScale = ContentScale.Fit)
            }
            when {
                s.reading -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp))
                    Text("Reading and uploading the screenshot…", style = MaterialTheme.typography.bodySmall)
                }
                s.proof != null -> ReadChips(s.proof!!.fields, s.proof!!.text == null)
                else -> Text("A screenshot of the JazzCash / Easypaisa / bank message or receipt. We read it for you.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            s.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, enabled = !s.reading) {
                    Icon(Icons.Default.PhotoLibrary, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(if (s.proof == null) "Gallery" else "Change")
                }
                OutlinedButton({
                    if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) openCamera()
                    else permission.launch(Manifest.permission.CAMERA)
                }, enabled = !s.reading) { Icon(Icons.Default.PhotoCamera, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Camera") }
            }
        }
    }
    Text("3. Check the details", style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { PAY_METHODS.forEach { (k, l) -> FilterChip(s.method == k, { s.method = k }, label = { Text(l) }) } }
    OutlinedTextField(s.ref, { s.ref = it.take(80) }, label = { Text("Transaction ID / reference") },
        supportingText = { Text("Filled in from the screenshot when we can read it") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(s.amount, { s.amount = it.filter(Char::isDigit).take(8) }, label = { Text("Amount paid (Rs)") }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReadChips(f: ReceiptFields?, noText: Boolean) {
    if (f == null || (f.amount == null && f.txnRef == null && f.date == null)) {
        Text(if (noText) "Screenshot added ✓" else "Screenshot added ✓ — we could not read the details, please type them below.",
            style = MaterialTheme.typography.bodySmall, color = LfaColors.Success)
        return
    }
    Text("Read from your screenshot:", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        f.amount?.let { Chip(rupees(it), LfaColors.Success) }
        f.txnRef?.let { Chip("ID $it", LfaColors.Success) }
        f.date?.let { Chip(it, LfaColors.Success) }
        f.receiver?.let { Chip("To $it", Color.Gray) }
    }
}

@Composable
fun Chip(text: String, color: Color) {
    Surface(color = color.copy(alpha = 0.14f), contentColor = color, shape = MaterialTheme.shapes.small) {
        Text(text, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
    }
}

/** For the admin: the screenshot and what the server checked on it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProofReview(e: Enrollment, vm: PaymentProofViewModel = hiltViewModel()) {
    var big by remember { mutableStateOf(false) }
    e.proofFileId?.let { id ->
        val url = "${AppInfo.API_BASE_URL}files/$id/content"
        Surface(onClick = { big = !big }, shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
            AsyncImage(url, "Payment screenshot", vm.imageLoader, Modifier.fillMaxWidth().heightIn(max = if (big) 600.dp else 160.dp), contentScale = ContentScale.Fit)
        }
    }
    val c: PaymentChecks = e.checks ?: return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(vertical = 4.dp)) {
        fun ok(v: Boolean?) = when (v) { true -> LfaColors.Success; false -> LfaColors.Danger; null -> LfaColors.Warning }
        Chip(when (c.amountMatches) { true -> "✓ Amount matches"; false -> "✗ Amount ${c.amountSeen?.let { rupees(it) } ?: "?"} on receipt"; null -> "? Amount not read" }, ok(c.amountMatches))
        Chip(when (c.accountMatches) { true -> "✓ Our account"; false -> "✗ Different account"; null -> "? Account not read" }, ok(c.accountMatches))
        Chip(when (c.refOnReceipt) { true -> "✓ ID on receipt"; false -> "✗ ID not on receipt"; null -> "? ID not checked" }, ok(c.refOnReceipt))
        if (c.duplicateRef) Chip("✗ Transaction ID used before", LfaColors.Danger)
        if (c.duplicateImage) Chip("✗ Same screenshot used before", LfaColors.Danger)
    }
}
