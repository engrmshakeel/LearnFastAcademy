package site.learnfastacademy.app.ui.more

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import site.learnfastacademy.app.data.repository.AuthRepository
import site.learnfastacademy.app.data.repository.Welcome
import site.learnfastacademy.app.domain.model.ProfileCompletion
import site.learnfastacademy.app.domain.model.User
import site.learnfastacademy.app.ui.academy.ActionViewModel
import site.learnfastacademy.app.ui.auth.DobField
import site.learnfastacademy.app.ui.auth.DobPickerDialog
import site.learnfastacademy.app.ui.auth.GENDERS
import site.learnfastacademy.app.ui.components.AppTopBar
import site.learnfastacademy.app.ui.components.MessageEffect
import site.learnfastacademy.app.ui.components.readableWidth
import javax.inject.Inject

// ============================================================ v2.6 My profile
@HiltViewModel
class ProfileViewModel @Inject constructor(private val auth: AuthRepository) : ActionViewModel() {
    /** Sends only the filled-in details; empty boxes are left as they are on the server. */
    fun save(values: Map<String, String>, freelance: Boolean?, done: () -> Unit) = act("Profile saved", {
        auth.updateProfile(buildJsonObject {
            values.forEach { (k, v) -> if (v.isNotBlank()) put(k, JsonPrimitive(if (k == "experience_years") v.toIntOrNull()?.toString() ?: v else v.trim())) }
            freelance?.let { put("freelance_interest", JsonPrimitive(it)) }
        })
    }) { done() }
}

/** Student and teacher details that the short sign-up no longer asks for (v2.6), plus the Freelancing Courses switch. */
@Composable
fun ProfileScreen(user: User, onBack: () -> Unit, vm: ProfileViewModel = hiltViewModel()) {
    val p = user.profile
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    val fields = remember {
        mutableStateMapOf(
            "name" to user.name, "phone" to "", "email" to user.email.orEmpty(), "whatsapp" to user.whatsapp.orEmpty(),
            "father_name" to p?.fatherName.orEmpty(), "dob" to p?.dob.orEmpty(), "gender" to p?.gender.orEmpty(), "school" to p?.school.orEmpty(),
            "area" to p?.area.orEmpty(), "parent_name" to p?.parentName.orEmpty(), "guardian_phone" to user.guardianPhone.orEmpty(),
            "guardian_whatsapp" to p?.guardianWhatsapp.orEmpty(), "preferred_timing" to p?.preferredTiming.orEmpty(),
            "class_level" to p?.classLevel.orEmpty(), "subjects" to p?.subjects.orEmpty(), "skill_interests" to p?.skillInterests.orEmpty(),
            "quran_interests" to p?.quranInterests.orEmpty(), "qualification" to p?.qualification.orEmpty(),
            "experience_years" to (p?.experienceYears?.toString() ?: ""), "skills" to p?.skills.orEmpty(), "bio" to p?.bio.orEmpty(),
        )
    }
    var freelance by rememberSaveable { mutableStateOf(p?.freelanceInterest != false) }
    var picking by remember { mutableStateOf(false) }
    val teacher = user.isTeacher

    @Composable
    fun F(key: String, label: String, type: KeyboardType = KeyboardType.Text, hint: String? = null, lines: Int = 1) =
        OutlinedTextField(fields[key].orEmpty(), { fields[key] = it }, label = { Text(label) }, singleLine = lines == 1, minLines = lines,
            keyboardOptions = KeyboardOptions(keyboardType = type), supportingText = hint?.let { { Text(it) } }, modifier = Modifier.fillMaxWidth())

    Scaffold(topBar = { AppTopBar("My profile", onBack = onBack) }, snackbarHost = { SnackbarHost(snack) }) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).readableWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            user.profileCompletion?.takeIf { it.percent < 100 }?.let { ProfileCompletionCard(it, onClick = null) }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Username", style = MaterialTheme.typography.labelMedium)
                    Text(user.username ?: "—", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text("Sign in with your username${if (user.phone != null) " or mobile number ${user.phone}" else ""}.", style = MaterialTheme.typography.bodySmall)
                }
            }
            F("name", "Full name")
            if (user.phone == null) F("phone", "Mobile number", KeyboardType.Phone, "You can then sign in with it too.")
            F("whatsapp", "WhatsApp number", KeyboardType.Phone)
            F("email", "Email", KeyboardType.Email)
            Text("Gender", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GENDERS.forEach { (label, v) -> FilterChip(fields["gender"] == v, { fields["gender"] = if (fields["gender"] == v) "" else v }, label = { Text(label) }) }
            }
            if (teacher) {
                F("qualification", "Qualification"); F("experience_years", "Experience (years)", KeyboardType.Number)
                F("subjects", "Subjects I teach"); F("skills", "Freelancing courses I can teach", hint = "Comma-separated, e.g. Web Designing, SEO")
                F("quran_interests", "Arabic and Quran I can teach"); F("preferred_timing", "Available timing"); F("area", "Area / city")
                F("bio", "Short introduction", lines = 3)
            } else {
                DobField(fields["dob"].orEmpty(), null, onPick = { picking = true }, onClear = { fields["dob"] = "" })
                F("father_name", "Father's name"); F("class_level", "Class / grade"); F("school", "School or institution")
                F("area", "Area / city"); F("parent_name", "Parent / Guardian name")
                F("guardian_phone", "Parent / Guardian mobile", KeyboardType.Phone, "Used for fee and attendance updates")
                F("guardian_whatsapp", "Parent / Guardian WhatsApp", KeyboardType.Phone)
                F("subjects", "Subjects I want to study"); F("preferred_timing", "Feasible timing")
                ListItem(headlineContent = { Text("Show me Freelancing Courses") },
                    supportingContent = { Text("Courses you already joined always stay open.") },
                    trailingContent = { Switch(freelance, { freelance = it }) }, modifier = Modifier.clickable { freelance = !freelance })
                if (freelance) F("skill_interests", "Freelancing courses I want to learn")
                F("quran_interests", "Arabic and Quran courses I want to learn")
            }
            Button({ vm.save(fields.toMap(), if (teacher) null else freelance) {} }, Modifier.fillMaxWidth()) { Text("Save profile") }
            Spacer(Modifier.height(24.dp))
        }
    }
    if (picking) DobPickerDialog(fields["dob"].orEmpty(), onDismiss = { picking = false }) { fields["dob"] = it; picking = false }
}

/** v2.6 "Complete your profile · 40%" — a reminder on the student home page; never locks anything. */
@Composable
fun ProfileCompletionCard(pc: ProfileCompletion, onClick: (() -> Unit)?, modifier: Modifier = Modifier) {
    Card(modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier), shape = MaterialTheme.shapes.large) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.AssignmentInd, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Text("Complete your profile · ${pc.percent}%", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (onClick != null) Icon(Icons.Default.ChevronRight, null)
            }
            LinearProgressIndicator(progress = { pc.percent / 100f }, modifier = Modifier.fillMaxWidth())
            if (pc.missing.isNotEmpty()) Text("Add " + pc.missing.take(3).joinToString(", ") { it.label.lowercase() } + if (pc.missing.size > 3) " and more." else ".",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** v2.6 shown once after sign-up: username and password with Copy, Send to my WhatsApp and Continue. */
@Composable
fun WelcomeDialog(w: Welcome, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val text = "Learn Fast Academy\nUsername: ${w.username.orEmpty()}\nPassword: ${w.password}\nSign in: https://learnfastacademy.site"
    var to = w.phone.orEmpty().filter(Char::isDigit)
    if (to.startsWith("0") && to.length == 11) to = "92" + to.drop(1)
    AlertDialog(onDismissRequest = {}, icon = { Icon(Icons.Default.Celebration, null) }, title = { Text("Your account is ready") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                w.pendingMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                Text("Save these details. Your username is also shown under My profile.", style = MaterialTheme.typography.bodySmall)
                listOf("Username" to (w.username ?: "—"), "Password" to w.password).forEach { (l, v) ->
                    Column {
                        Text(l, style = MaterialTheme.typography.labelMedium)
                        Text(v, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    }
                }
                FilledTonalButton({
                    ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Learn Fast Academy", text))
                    Toast.makeText(ctx, "Copied Successfully!", Toast.LENGTH_SHORT).show()
                }, Modifier.fillMaxWidth()) { Icon(Icons.Default.ContentCopy, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("Copy") }
                Button({
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$to?text=" + Uri.encode(text))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }, Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A))) {
                    Icon(Icons.AutoMirrored.Filled.Send, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("Send to my WhatsApp")
                }
            }
        }, confirmButton = { Button(onDone) { Text("Continue") } })
}
