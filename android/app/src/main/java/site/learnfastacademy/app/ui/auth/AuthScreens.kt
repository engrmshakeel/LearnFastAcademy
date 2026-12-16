package site.learnfastacademy.app.ui.auth

import androidx.compose.foundation.clickable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import site.learnfastacademy.app.core.config.AppInfo
import site.learnfastacademy.app.core.network.AppError
import site.learnfastacademy.app.core.network.Outcome
import site.learnfastacademy.app.data.repository.AuthRepository
import site.learnfastacademy.app.data.repository.SignUp
import site.learnfastacademy.app.ui.components.AnimatedLogo
import site.learnfastacademy.app.ui.components.enterAnimation
import site.learnfastacademy.app.ui.components.heroBrush
import site.learnfastacademy.app.domain.model.Lookups
import javax.inject.Inject

data class AuthUiState(
    val busy: Boolean = false,
    /** Set after a sign-up that waits for approval: the message to show. */
    val pendingMessage: String? = null,
    val error: String? = null,
    val fieldErrors: Map<String, String> = emptyMap(),
    /** v1.6 the admin's class / subject / skill lists (null until loaded or when offline). */
    val lists: Lookups? = null,
)

@HiltViewModel
class AuthViewModel @Inject constructor(private val auth: AuthRepository) : ViewModel() {
    private val _state = MutableStateFlow(AuthUiState())
    val state = _state.asStateFlow()

    init { viewModelScope.launch { auth.lookups()?.let { l -> _state.update { it.copy(lists = l) } } } }

    private fun run(block: suspend () -> Outcome<*>) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true, error = null, fieldErrors = emptyMap()) }
            when (val r = block()) {
                is Outcome.Success -> _state.update { it.copy(busy = false) }
                is Outcome.Failure -> _state.update {
                    it.copy(busy = false, error = r.error.message, fieldErrors = (r.error as? AppError.Validation)?.fields.orEmpty())
                }
            }
        }
    }

    fun login(id: String, pw: String) {
        if (id.isBlank() || pw.isBlank()) { _state.update { it.copy(error = "Enter your mobile number, username or email, and your password.") }; return }
        run { auth.login(id, pw) }
    }

    fun register(fields: Map<String, String>) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true, error = null, fieldErrors = emptyMap()) }
            when (val r = auth.register(fields)) {
                is Outcome.Success -> _state.update {
                    it.copy(busy = false, pendingMessage = (r.value as? SignUp.Pending)?.message)
                }
                is Outcome.Failure -> _state.update {
                    val fe = (r.error as? AppError.Validation)?.fields.orEmpty()
                    it.copy(busy = false, fieldErrors = fe,
                        error = if (fe.isNotEmpty()) "Please check the highlighted fields." else r.error.message)
                }
            }
        }
    }
    fun clearError() = _state.update { it.copy(error = null) }
}

/**
 * Gradient page with the animated logo on top and a white card holding the form.
 * The whole page scrolls and is padded by the keyboard (applied app-wide in MainActivity),
 * so the focused field and the main button always stay visible above the keyboard.
 */
@Composable
private fun AuthPage(onBack: (() -> Unit)?, headline: String, tagline: String, content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(heroBrush())) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.fillMaxWidth().statusBarsPadding()) {
                onBack?.let {
                    IconButton(it, Modifier.padding(4.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
                }
            }
            AnimatedLogo(size = if (onBack == null) 92.dp else 64.dp)
            Text(headline, style = MaterialTheme.typography.headlineMedium, color = Color.White, textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp).enterAnimation(1))
            Text(tagline, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.85f), textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp).enterAnimation(2))
            Spacer(Modifier.height(20.dp))
            Card(
                Modifier.padding(horizontal = 16.dp).widthIn(max = 460.dp).fillMaxWidth().enterAnimation(3),
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                elevation = CardDefaults.cardElevation(8.dp),
            ) {
                Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
            }
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 20.dp)) {
                Icon(Icons.Default.Lock, null, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
                Text("Secured over HTTPS · ${AppInfo.DOMAIN}", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.8f))
            }
        }
    }
}

@Composable
private fun ErrorBanner(error: String?) {
    AnimatedVisibility(error != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        val shake = remember { Animatable(0f) }
        LaunchedEffect(error) {
            if (error != null) for (x in listOf(10f, -10f, 6f, -6f, 0f)) shake.animateTo(x, tween(55))
        }
        Surface(
            color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().graphicsLayer { translationX = shake.value.dp.toPx() },
        ) {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.ErrorOutline, null, tint = MaterialTheme.colorScheme.error)
                Spacer(Modifier.width(8.dp))
                Text(error.orEmpty(), color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun Field(
    value: String, onChange: (String) -> Unit, label: String, icon: ImageVector,
    keyboardType: KeyboardType = KeyboardType.Text, imeAction: ImeAction = ImeAction.Next,
    onIme: () -> Unit = {}, password: Boolean = false, error: String? = null,
    supporting: String? = null, lines: Int = 1,
) {
    var show by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value, onChange, label = { Text(label) }, singleLine = lines == 1, minLines = lines,
        leadingIcon = { Icon(icon, null) },
        trailingIcon = if (password) { { IconButton({ show = !show }) { Icon(if (show) Icons.Default.VisibilityOff else Icons.Default.Visibility, if (show) "Hide password" else "Show password") } } } else null,
        visualTransformation = if (password && !show) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
        keyboardActions = KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Down) }, onDone = { focus.clearFocus(); onIme() }),
        isError = error != null, supportingText = (error ?: supporting)?.let { { Text(it) } },
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun PrimaryButton(text: String, busy: Boolean, icon: ImageVector, onClick: () -> Unit) {
    Button(
        onClick = onClick, enabled = !busy, shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().height(54.dp),
    ) {
        AnimatedContent(busy, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "busy") { b ->
            if (b) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
            else Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null); Spacer(Modifier.width(8.dp)); Text(text, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
fun LoginScreen(onRegister: () -> Unit, vm: AuthViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    LoginForm(s, vm::login, vm::clearError, onRegister)
}

@Composable
internal fun LoginForm(s: AuthUiState, onLogin: (String, String) -> Unit, onEdit: () -> Unit, onRegister: () -> Unit) {
    var id by rememberSaveable { mutableStateOf("") }
    var pw by rememberSaveable { mutableStateOf("") }
    AuthPage(onBack = null, headline = AppInfo.NAME, tagline = "Your home tuition classroom, in your pocket") {
        Text("Welcome back 👋", style = MaterialTheme.typography.titleLarge)
        Text("Sign in with your mobile number, username, email or roll number.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Field(id, { id = it; onEdit() }, "Mobile, username, email or roll no.", Icons.Default.Person, KeyboardType.Email)
        Field(pw, { pw = it; onEdit() }, "Password", Icons.Default.Lock, KeyboardType.Password, ImeAction.Done,
            onIme = { onLogin(id, pw) }, password = true)
        ErrorBanner(s.error)
        PrimaryButton("Sign in", s.busy, Icons.AutoMirrored.Filled.Login) { onLogin(id, pw) }
        HorizontalDivider()
        Text("New here? Create a student or teacher account — it takes a minute.",
            style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth())
        OutlinedButton(onClick = onRegister, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().height(50.dp)) {
            Icon(Icons.Default.PersonAdd, null); Spacer(Modifier.width(8.dp)); Text("Create an account")
        }
    }
}

// v1.6 fallbacks; the form uses the admin's lists from GET /lookups when they load.
private val SUBJECT_CHOICES = listOf(
    "General Academic Subjects" to listOf("English", "Mathematics", "Physics", "Chemistry", "Biology", "Computer Science", "Urdu", "Sindhi",
        "Pakistan Studies", "Islamiat", "General Science", "Social Studies"),
    "Arabic and Quran Education" to listOf("Arabic", "Nazra Quran", "Hifz-ul-Quran", "Tajweed", "Quran Translation", "Islamic Studies"),
)
private val TIMING_CHOICES = listOf("Morning", "Afternoon", "Evening", "Night", "Weekends")
private val CLASS_CHOICES = listOf("KG", "Nursery / Prep", "Class 1", "Class 2", "Class 3", "Class 4", "Class 5", "Class 6", "Class 7", "Class 8",
    "Class 9", "Class 10", "Class 11", "Class 12", "O Level", "A Level")
private val SKILL_CHOICES = listOf("Freelancing", "Video Generation", "AI Video Editing", "Graphic Designing", "Web Designing", "WordPress Development",
    "App Development", "Android Development", "Software Development", "IT Teacher", "Computer Science Teacher", "Digital Marketing", "SEO Expert",
    "Content Creator", "Other Skills")
private val GENDERS = listOf("Male" to "male", "Female" to "female", "Other" to "other")

/**
 * v1.3 sign-up: one short page with a Student / Teacher switch.
 * Taps instead of typing wherever possible (chips for class, subjects and timing; "same as" chips
 * for WhatsApp), so the form stays short but the academy gets everything it needs.
 */
@Composable
fun RegisterScreen(onBack: () -> Unit, vm: AuthViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val pending = s.pendingMessage
    if (pending != null) {
        PendingCard(pending, onBack)
        return
    }
    RegisterForm(s, vm::register, onBack)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RegisterForm(s: AuthUiState, onSubmit: (Map<String, String>) -> Unit, onBack: () -> Unit) {
    val classChoices = s.lists?.classLevel?.map { it.name }?.takeIf { it.isNotEmpty() } ?: CLASS_CHOICES
    val freelanceChoices = s.lists?.freelanceCategory?.map { it.name }?.takeIf { it.isNotEmpty() } ?: FREELANCE_CHOICES
    val subjectGroups = s.lists?.subject?.takeIf { it.isNotEmpty() }
        ?.groupBy { it.group ?: "Subjects" }?.map { (g, l) -> g to l.map { it.name } } ?: SUBJECT_CHOICES
    val skillChoices = s.lists?.teacherSkill?.map { it.name }?.takeIf { it.isNotEmpty() } ?: SKILL_CHOICES
    var teacher by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    // v1.6 extras
    var fatherName by rememberSaveable { mutableStateOf("") }
    var dob by rememberSaveable { mutableStateOf("") }
    var gender by rememberSaveable { mutableStateOf("") }
    var school by rememberSaveable { mutableStateOf("") }
    var guardianWa by rememberSaveable { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }
    var skills by rememberSaveable { mutableStateOf(listOf<String>()) }
    var otherSkills by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    var whatsapp by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var pw by rememberSaveable { mutableStateOf("") }
    var subjects by rememberSaveable { mutableStateOf(listOf<String>()) }
    var otherSubject by rememberSaveable { mutableStateOf("") }
    var timing by rememberSaveable { mutableStateOf(listOf<String>()) }
    var area by rememberSaveable { mutableStateOf("") }
    // student
    var classLevel by rememberSaveable { mutableStateOf("") }
    var skillInterests by rememberSaveable { mutableStateOf(listOf<String>()) } // v2.1 freelancing courses
    var parentName by rememberSaveable { mutableStateOf("") }
    var parentPhone by rememberSaveable { mutableStateOf("") }
    // teacher
    var qualification by rememberSaveable { mutableStateOf("") }
    var experience by rememberSaveable { mutableStateOf("") }
    var bio by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    var showCode by rememberSaveable { mutableStateOf(false) }
    val fe = s.fieldErrors
    if ("teacher_code" in fe) showCode = true

    val submit = {
        val subj = (subjects + otherSubject.split(',').map { it.trim() }.filter { it.isNotEmpty() }).distinct().joinToString(", ")
        val m = mutableMapOf(
            "role" to if (teacher) "teacher" else "student",
            "name" to name, "phone" to phone, "whatsapp" to whatsapp, "email" to email, "password" to pw,
            "subjects" to subj, "preferred_timing" to timing.joinToString(", "), "area" to area,
            "username" to username, "dob" to dob, "gender" to gender,
        )
        if (teacher) {
            m += mapOf("qualification" to qualification, "experience_years" to experience, "bio" to bio, "teacher_code" to code,
                "skills" to skills.joinToString(", "), "other_skills" to otherSkills)
        } else {
            m += mapOf("class_level" to classLevel, "parent_name" to parentName, "guardian_phone" to parentPhone,
                "father_name" to fatherName, "school" to school, "guardian_whatsapp" to guardianWa,
                "skill_interests" to skillInterests.joinToString(", "))
        }
        onSubmit(m)
    }

    // v2.4 friendlier sign-up: three short steps (like the website), checks before moving on, and a calendar for the date of birth.
    var step by rememberSaveable { mutableIntStateOf(1) }
    var local by remember { mutableStateOf(mapOf<String, String>()) }
    val err = { k: String -> local[k] ?: fe[k] }
    val stepOf = { k: String ->
        when (k) {
            "name", "father_name", "phone", "whatsapp", "dob", "gender" -> 1
            "class_level", "school", "skill_interests", "qualification", "experience_years", "skills", "other_skills", "subjects", "preferred_timing" -> 2
            else -> 3
        }
    }
    LaunchedEffect(fe) { fe.keys.minOfOrNull(stepOf)?.let { step = it } } // server errors: go to the step that needs fixing
    val digits = { v: String -> v.count(Char::isDigit) }
    fun check(upTo: Int): Boolean {
        val e = mutableMapOf<String, String>()
        if (name.trim().length < 2) e["name"] = "Please enter the name."
        if (digits(phone) < 10) e["phone"] = "Enter a mobile number like 0300 1234567."
        if (upTo >= 2 && teacher && qualification.isBlank()) e["qualification"] = "Please enter your qualification."
        if (upTo >= 3) {
            if (!teacher && digits(parentPhone) < 10) e["guardian_phone"] = "Enter the parent or guardian mobile number."
            if (pw.length < 8) e["password"] = "Use at least 8 characters."
        }
        local = e
        e.keys.minOfOrNull(stepOf)?.let { if (it < step) step = it }
        return e.isEmpty()
    }
    val steps = if (teacher) listOf("About you", "Teaching", "Account") else listOf("About you", "Class & subjects", "Parent & account")
    var picking by remember { mutableStateOf(false) }

    AuthPage(onBack = onBack, headline = "Create account", tagline = "Three short steps — most answers are just a tap") {
        RoleSwitch(teacher) { teacher = it; step = 1; local = emptyMap() }
        StepsBar(steps, step)

        when (step) {
            1 -> {
                Field(name, { name = it }, (if (teacher) "Full name" else "Student name") + " *", Icons.Default.Badge, error = err("name"))
                if (!teacher) Field(fatherName, { fatherName = it }, "Father's name (optional)", Icons.Default.Person, error = err("father_name"))
                Field(phone, { phone = it }, (if (teacher) "Mobile number" else "Student mobile number") + " *", Icons.Default.PhoneAndroid,
                    KeyboardType.Phone, error = err("phone"), supporting = "e.g. 0300 1234567 — you will sign in with this")
                Field(whatsapp, { whatsapp = it }, "WhatsApp number (optional)", Icons.AutoMirrored.Filled.Chat, KeyboardType.Phone, error = err("whatsapp"))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QuickChip("Same as mobile", phone.isNotBlank() && whatsapp == phone) { whatsapp = phone }
                }
                DobField(dob, err("dob"), onPick = { picking = true }, onClear = { dob = "" })
                Text("Gender (optional)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                ChoiceChips(GENDERS.map { it.first }, listOfNotNull(GENDERS.firstOrNull { it.second == gender }?.first), single = true) { sel ->
                    gender = GENDERS.firstOrNull { it.first == sel.firstOrNull() }?.second.orEmpty()
                }
            }
            2 -> {
                if (!teacher) {
                    SectionLabel("Class", Icons.Default.School)
                    ChoiceChips(classChoices, listOfNotNull(classLevel.takeIf { it.isNotBlank() }), single = true) { classLevel = it.firstOrNull().orEmpty() }
                    err("class_level")?.let { FieldError(it) }
                    Field(school, { school = it }, "School or institution (optional)", Icons.Default.AccountBalance, error = err("school"))
                    // v2.1: freelancing courses (the admin's list); with one chosen, class and subjects are optional
                    SectionLabel("Freelancing courses (optional)", Icons.Default.Work)
                    Text("Want to learn a skill? Pick any. If you only want these courses, you can skip class and subjects.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    ChoiceChips(freelanceChoices, skillInterests) { skillInterests = it }
                } else {
                    Field(qualification, { qualification = it }, "Qualification (e.g. MSc Physics) *", Icons.Default.School, error = err("qualification"))
                    Field(experience, { experience = it.filter(Char::isDigit).take(2) }, "Teaching experience in years (optional)", Icons.Default.Timeline,
                        KeyboardType.Number, error = err("experience_years"))
                    SectionLabel("Professional skills (optional)", Icons.Default.Work)
                    ChoiceChips(skillChoices, skills) { skills = it }
                    Field(otherSkills, { otherSkills = it.take(300) }, "Other skills (optional)", Icons.Default.Add, error = err("other_skills"))
                }
                SectionLabel(if (teacher) "Subjects you teach" else "Subjects you want to study", Icons.AutoMirrored.Filled.MenuBook)
                subjectGroups.forEach { (group, list) ->
                    if (subjectGroups.size > 1) Text(group, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    ChoiceChips(list, subjects.filter { it in list }) { sel -> subjects = subjects.filterNot { it in list } + sel }
                }
                Field(otherSubject, { otherSubject = it }, "Other subjects (optional)", Icons.Default.Add, error = err("subjects"))
                SectionLabel(if (teacher) "Available timing" else "Feasible timing", Icons.Default.Schedule)
                ChoiceChips(TIMING_CHOICES, timing) { timing = it }
                err("preferred_timing")?.let { FieldError(it) }
            }
            else -> {
                if (!teacher) {
                    Field(parentName, { parentName = it }, "Parent / Guardian name (optional)", Icons.Default.Person, error = err("parent_name"))
                    Field(parentPhone, { parentPhone = it }, "Parent / Guardian mobile number *", Icons.Default.Phone, KeyboardType.Phone,
                        error = err("guardian_phone"), supporting = "Used for fee and attendance updates")
                    Field(guardianWa, { guardianWa = it }, "Parent / Guardian WhatsApp (optional)", Icons.AutoMirrored.Filled.Chat, KeyboardType.Phone,
                        error = err("guardian_whatsapp"), supporting = "Teachers share reports on this number")
                    QuickChip("Same as parent / guardian mobile", parentPhone.isNotBlank() && guardianWa == parentPhone) { guardianWa = parentPhone }
                }
                Field(pw, { pw = it }, "Password (at least 8 characters) *", Icons.Default.Lock, KeyboardType.Password,
                    ImeAction.Done, onIme = { if (check(3)) submit() }, password = true, error = err("password"))
                var more by rememberSaveable { mutableStateOf(false) }
                if ("area" in fe || "email" in fe || "username" in fe || "bio" in fe) more = true
                TextButton({ more = !more }) { Text((if (more) "▾ " else "▸ ") + "More details (optional): area, email, username" + if (teacher) ", introduction" else "") }
                AnimatedVisibility(more, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Field(area, { area = it }, "Area / city", Icons.Default.LocationOn, error = err("area"))
                        Field(email, { email = it }, "Email", Icons.Default.AlternateEmail, KeyboardType.Email, error = err("email"))
                        Field(username, { username = it.trim().take(30) }, "Username", Icons.Default.AccountCircle, error = err("username"),
                            supporting = "You can also sign in with this. Letters, numbers, dot or underscore.")
                        if (teacher) Field(bio, { bio = it.take(600) }, "Short introduction", Icons.Default.Description, lines = 3, error = err("bio"))
                    }
                }
                if (teacher) {
                    if (!showCode) TextButton({ showCode = true }) { Text("I have an academy teacher code") }
                    AnimatedVisibility(showCode, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                        Field(code, { code = it }, "Academy teacher code", Icons.Default.Key, imeAction = ImeAction.Done, onIme = { if (check(3)) submit() },
                            error = err("teacher_code"))
                    }
                }
                Text(
                    if (teacher) "Teacher accounts are checked by the academy admin before first sign-in."
                    else "You go straight to your panel. Then choose your class — the academy approves it and assigns your teachers.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (local.isNotEmpty()) ErrorBanner("Please check the highlighted fields.") else ErrorBanner(s.error)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (step > 1) TextButton({ step--; local = emptyMap() }) { Text("‹ Back") }
            Box(Modifier.weight(1f)) {
                if (step < 3) PrimaryButton("Next", false, Icons.Default.ChevronRight) { if (check(step)) step++ }
                else PrimaryButton(if (teacher) "Send teacher request" else "Create account", s.busy, Icons.Default.HowToReg) { if (check(3)) submit() }
            }
        }
        val ctx = androidx.compose.ui.platform.LocalContext.current
        Text("* required · By creating an account you agree to our privacy policy (tap to read).", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary, modifier = Modifier.clickable {
                runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://learnfastacademy.site/privacy/"))) }
            })
    }
    if (picking) DobPickerDialog(dob, onDismiss = { picking = false }) { dob = it; picking = false }
}

/** v2.4: "1 About you — 2 … — 3 …" progress bar for the sign-up steps. */
@Composable
private fun StepsBar(steps: List<String>, step: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        steps.forEachIndexed { i, t ->
            val on = i + 1 <= step
            Column(Modifier.weight(1f)) {
                Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                    .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant))
                Spacer(Modifier.height(4.dp))
                Text("${i + 1}. $t", style = MaterialTheme.typography.labelSmall, maxLines = 1,
                    fontWeight = if (i + 1 == step) FontWeight.Bold else FontWeight.Normal,
                    color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private val DOB_SHOWN = java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy")

/** v2.4: date of birth with a calendar (was a typed YYYY-MM-DD box). Tapping the field opens the picker. */
@Composable
private fun DobField(dob: String, error: String?, onPick: () -> Unit, onClear: () -> Unit) {
    val shown = runCatching { java.time.LocalDate.parse(dob).format(DOB_SHOWN) }.getOrDefault("")
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    LaunchedEffect(pressed) { if (pressed) onPick() }
    OutlinedTextField(shown, {}, readOnly = true, label = { Text("Date of birth (optional)") }, placeholder = { Text("Tap to choose") },
        leadingIcon = { Icon(Icons.Default.Cake, null) },
        trailingIcon = {
            if (dob.isNotBlank()) IconButton(onClear) { Icon(Icons.Default.Close, "Clear date") }
            else IconButton(onPick) { Icon(Icons.Default.CalendarMonth, "Choose date") }
        },
        isError = error != null, supportingText = error?.let { { Text(it) } }, interactionSource = source, singleLine = true,
        modifier = Modifier.fillMaxWidth())
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DobPickerDialog(current: String, onDismiss: () -> Unit, onPicked: (String) -> Unit) {
    val utc = java.time.ZoneOffset.UTC
    val today = java.time.LocalDate.now()
    val initial = runCatching { java.time.LocalDate.parse(current) }.getOrNull() ?: today.minusYears(12)
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial.atStartOfDay(utc).toInstant().toEpochMilli(),
        yearRange = (today.year - 80)..today.year,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= today.atStartOfDay(utc).toInstant().toEpochMilli()
            override fun isSelectableYear(year: Int) = year <= today.year
        },
    )
    DatePickerDialog(onDismissRequest = onDismiss,
        confirmButton = {
            TextButton({
                state.selectedDateMillis?.let { onPicked(java.time.Instant.ofEpochMilli(it).atZone(utc).toLocalDate().toString()) } ?: onDismiss()
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } }) {
        DatePicker(state, title = { Text("Date of birth", Modifier.padding(start = 24.dp, top = 16.dp)) })
    }
}

@Composable
private fun RoleSwitch(teacher: Boolean, onChange: (Boolean) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        SegmentedButton(!teacher, { onChange(false) }, SegmentedButtonDefaults.itemShape(0, 2),
            icon = { SegmentedButtonDefaults.Icon(!teacher) { Icon(Icons.Default.School, null, Modifier.size(18.dp)) } }) { Text("Student") }
        SegmentedButton(teacher, { onChange(true) }, SegmentedButtonDefaults.itemShape(1, 2),
            icon = { SegmentedButtonDefaults.Icon(teacher) { Icon(Icons.Default.CoPresent, null, Modifier.size(18.dp)) } }) { Text("Teacher") }
    }
}

@Composable
private fun SectionLabel(text: String, icon: ImageVector) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun FieldError(text: String) =
    Text(text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)

@Composable
private fun QuickChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(selected, onClick, label = { Text(label) },
        leadingIcon = if (selected) { { Icon(Icons.Default.Check, null, Modifier.size(16.dp)) } } else null)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChoiceChips(options: List<String>, selected: List<String>, single: Boolean = false, onChange: (List<String>) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o ->
            val on = o in selected
            FilterChip(
                on, { onChange(if (single) (if (on) emptyList() else listOf(o)) else if (on) selected - o else selected + o) },
                label = { Text(o) },
                leadingIcon = if (on) { { Icon(Icons.Default.Check, null, Modifier.size(16.dp)) } } else null,
            )
        }
    }
}

/** Shown after a sign-up that needs approval. */
@Composable
private fun PendingCard(message: String, onBack: () -> Unit) {
    AuthPage(onBack = onBack, headline = "Request sent", tagline = "We will let you in as soon as it is approved") {
        val scale = remember { Animatable(0.3f) }
        LaunchedEffect(Unit) { scale.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 300f)) }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.HourglassTop, null, tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(72.dp).graphicsLayer { scaleX = scale.value; scaleY = scale.value })
        }
        Text(message, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        Text("You can close the app. Try signing in later with your mobile number and password.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        PrimaryButton("Back to sign in", false, Icons.AutoMirrored.Filled.Login, onBack)
    }
}

/** v2.1 fallback when the admin's "Freelancing categories" list has not loaded. */
private val FREELANCE_CHOICES = listOf("Graphic Design", "Web Development", "App Development", "Video Editing", "AI Tools",
    "Digital Marketing", "Content Writing", "SEO", "E-commerce", "Freelancing Basics")
