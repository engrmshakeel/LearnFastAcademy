package site.learnfastacademy.app.ui.academy

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Key
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import site.learnfastacademy.app.domain.model.Batch
import site.learnfastacademy.app.domain.model.StudentDeletePreview
import site.learnfastacademy.app.domain.model.User

/** v2.1: everything the admin can set for a student (add and edit share this). */
data class StudentForm(
    val name: String = "", val phone: String = "", val email: String = "", val rollNo: String = "", val guardianPhone: String = "",
    val username: String = "", val classLevel: String = "", val subjects: String = "", val skillInterests: String = "",
    val parentName: String = "", val guardianWhatsapp: String = "", val active: Boolean = true, val batchIds: List<Long> = emptyList(),
) {
    companion object {
        fun of(u: User) = StudentForm(
            name = u.name, phone = u.phone.orEmpty(), email = u.email.orEmpty(), rollNo = u.rollNo.orEmpty(), guardianPhone = u.guardianPhone.orEmpty(),
            username = u.username.orEmpty(), classLevel = u.profile?.classLevel.orEmpty(), subjects = u.profile?.subjects.orEmpty(),
            skillInterests = u.profile?.skillInterests.orEmpty(), parentName = u.profile?.parentName.orEmpty(),
            guardianWhatsapp = u.profile?.guardianWhatsapp.orEmpty(), active = u.isActive, batchIds = u.batchIds,
        )
    }
}

@Composable
fun StudentFormDialog(title: String, initial: StudentForm, batches: List<Batch>, showBatches: Boolean, onDismiss: () -> Unit, onSave: (StudentForm) -> Unit) {
    var f by remember { mutableStateOf(initial) }
    val editing = initial.name.isNotBlank()
    @Composable fun field(label: String, value: String, kb: KeyboardType = KeyboardType.Text, hint: String? = null, set: (String) -> Unit) =
        OutlinedTextField(value, set, label = { Text(label) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = kb),
            placeholder = hint?.let { { Text(it) } }, modifier = Modifier.fillMaxWidth())
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                field("Full name", f.name) { f = f.copy(name = it) }
                field("Username", f.username, hint = if (editing) null else "Empty = made from the name") { f = f.copy(username = it.trim().lowercase()) }
                field("Mobile number", f.phone, KeyboardType.Phone) { f = f.copy(phone = it) }
                field("Email (optional)", f.email, KeyboardType.Email) { f = f.copy(email = it) }
                field("Roll no. (optional)", f.rollNo) { f = f.copy(rollNo = it) }
                field("Class", f.classLevel, hint = "e.g. Class 9") { f = f.copy(classLevel = it) }
                field("Subjects", f.subjects, hint = "e.g. Maths, Physics") { f = f.copy(subjects = it) }
                field("Freelancing & skills courses", f.skillInterests, hint = "e.g. Graphic Design") { f = f.copy(skillInterests = it) }
                field("Parent / guardian name", f.parentName) { f = f.copy(parentName = it) }
                field("Parent phone", f.guardianPhone, KeyboardType.Phone) { f = f.copy(guardianPhone = it) }
                field("Parent WhatsApp", f.guardianWhatsapp, KeyboardType.Phone) { f = f.copy(guardianWhatsapp = it) }
                if (showBatches && batches.isNotEmpty()) {
                    Text("Classes", style = MaterialTheme.typography.labelLarge)
                    batches.forEach { b ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(b.id in f.batchIds, { on -> f = f.copy(batchIds = if (on) f.batchIds + b.id else f.batchIds - b.id) })
                            Text(b.name)
                        }
                    }
                }
                if (editing) Row(verticalAlignment = Alignment.CenterVertically) { Switch(f.active, { f = f.copy(active = it) }); Spacer(Modifier.width(8.dp)); Text("Account active") }
                else Text("A username and a temporary password are created. The student chooses their own password at the first sign-in.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { Button({ onSave(f) }, enabled = f.name.trim().length >= 2) { Text(if (editing) "Save" else "Add student") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}

/** Username + temporary password, shown once, with Copy and Send on WhatsApp (free, the admin presses Send). */
@Composable
fun LoginDetailsDialog(name: String, username: String?, password: String, message: String?, phones: List<String?>, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val text = message ?: "Username: ${username.orEmpty()}\nTemporary password: $password"
    val to = phones.firstNotNullOfOrNull { waNumber(it) }
    AlertDialog(onDismissRequest = onDone, icon = { Icon(Icons.Default.Key, null) }, title = { Text("Sign-in details") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Give these to $name. They are shown only once. At the first sign-in $name chooses their own password.", style = MaterialTheme.typography.bodySmall)
                username?.let { DetailRow("Username", it, ctx) }
                DetailRow("Temporary password", password, ctx)
                FilledTonalButton({ copy(ctx, text) }, Modifier.fillMaxWidth()) { Icon(Icons.Default.ContentCopy, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("Copy message") }
                Button({
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/${to.orEmpty()}?text=" + Uri.encode(text))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }, Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A))) {
                    Icon(Icons.AutoMirrored.Filled.Send, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("Send on WhatsApp")
                }
                Text(if (to != null) "WhatsApp opens for +$to. Press Send." else "No phone number saved: choose the chat in WhatsApp.", style = MaterialTheme.typography.bodySmall)
            }
        }, confirmButton = { TextButton(onDone) { Text("Done") } })
}

@Composable
private fun DetailRow(label: String, value: String, ctx: Context) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(value, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 20.sp)
        }
        IconButton({ copy(ctx, value) }) { Icon(Icons.Default.ContentCopy, "Copy $label") }
    }
}

private fun copy(ctx: Context, text: String) {
    ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Learn Fast Academy", text))
    Toast.makeText(ctx, "Copied Successfully!", Toast.LENGTH_SHORT).show()
}

private fun waNumber(n: String?): String? {
    var d = n.orEmpty().filter(Char::isDigit)
    if (d.startsWith("0") && d.length == 11) d = "92" + d.drop(1)
    return d.takeIf { it.length >= 10 }
}

/** Delete a student for good: shows what goes, and the admin types the name. */
@Composable
fun DeleteStudentDialog(p: StudentDeletePreview, onDismiss: () -> Unit, onDelete: (String) -> Unit) {
    var typed by remember { mutableStateOf("") }
    val w = p.willDelete
    val lines = listOf("fee invoices" to w.invoices, "payments & receipts" to w.payments, "test results" to w.testAttempts,
        "attendance records" to w.attendance, "homework submissions" to w.homework, "class places" to w.classes, "uploaded files" to w.files).filter { it.second > 0 }
    AlertDialog(onDismissRequest = onDismiss, icon = { Icon(Icons.Default.DeleteForever, null, tint = MaterialTheme.colorScheme.error) },
        title = { Text("Delete ${p.name}${p.studentCode?.let { " ($it)" } ?: ""}?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("This deletes the account and everything linked to it. It cannot be undone.", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                if (lines.isEmpty()) Text("No fees, results or attendance are linked.", style = MaterialTheme.typography.bodySmall)
                else lines.forEach { (k, n) -> Text("• $n $k", style = MaterialTheme.typography.bodySmall) }
                Text("To keep the records, edit the student and switch \"Account active\" off instead.", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(typed, { typed = it }, label = { Text("Type \"${p.name}\" to confirm") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { Button({ onDelete(typed) }, enabled = typed.trim().equals(p.name.trim(), ignoreCase = true),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("Delete for good") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}
