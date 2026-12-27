package site.learnfastacademy.app.ui.academy

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Assignment
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import site.learnfastacademy.app.core.util.Dates
import site.learnfastacademy.app.domain.model.*
import site.learnfastacademy.app.ui.AppViewModel
import site.learnfastacademy.app.ui.components.*
import site.learnfastacademy.app.ui.library.MaterialsList
import site.learnfastacademy.app.ui.library.VideosList
import site.learnfastacademy.app.ui.navigation.*
import site.learnfastacademy.app.ui.theme.LfaColors

// ============================================================ Teacher "Content" tab
@Composable
fun TeacherContentTab(app: AppViewModel, nav: NavHostController) {
    val batch by app.selectedBatch.collectAsStateWithLifecycle()
    // v1.9: the header slides away while the list scrolls, so the list gets the whole screen
    CollapsingHeaderLayout(header = {
        TabHeader("Content", app, subtitle = "Syllabus, books and video lessons") {
            IconButton({ nav.navigate(UploadsRoute) }) { Icon(Icons.Default.CloudUpload, "Upload queue") }
        }
    }) {
        LfaTabs(listOf(
            TabSpec("Syllabus", Icons.Default.AccountTree),
            TabSpec("Books", Icons.AutoMirrored.Filled.MenuBook),
            TabSpec("Videos", Icons.Default.OndemandVideo),
        )) { page ->
            when (page) {
                0 -> SyllabusPane(app, nav)
                1 -> MaterialsList(batch?.id, nav, isTeacher = true, onAdd = { nav.navigate(MaterialEditorRoute()) })
                else -> VideosList(batch?.id, nav, isTeacher = true, onAdd = { nav.navigate(VideoUploadRoute) })
            }
        }
    }
}

@Composable
private fun SyllabusPane(app: AppViewModel, nav: NavHostController, vm: StructureViewModel = hiltViewModel()) {
    val batch by app.selectedBatch.collectAsStateWithLifecycle()
    val subjects by vm.subjects.collectAsStateWithLifecycle()
    val chapters by vm.chapters.collectAsStateWithLifecycle()
    val teachers by vm.teachers.collectAsStateWithLifecycle()
    var teacherFor by remember { mutableStateOf<Subject?>(null) }
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    LaunchedEffect(batch?.id) { vm.load(batch?.id) }
    var newBatch by remember { mutableStateOf(false) }
    var newSubject by remember { mutableStateOf(false) }
    var newChapterFor by remember { mutableStateOf<Subject?>(null) }
    var confirm by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }

    Scaffold(snackbarHost = { SnackbarHost(snack) }, contentWindowInsets = WindowInsets(0)) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(bottom = 80.dp)) {
            item {
                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // v1.6: co-admins need academics.manage, other teachers teacher.create_classes (main admin: always)
                    val me = (app.session.collectAsStateWithLifecycle().value as? site.learnfastacademy.app.ui.SessionState.SignedIn)?.user
                    if (me == null || me.can(if (me.isCoAdmin) "academics.manage" else "teacher.create_classes")) {
                        OutlinedButton({ newBatch = true }) { Icon(Icons.Default.GroupAdd, null); Spacer(Modifier.width(6.dp)); Text("New batch") }
                    }
                    batch?.let { b -> OutlinedButton({ nav.navigate(BatchDetailRoute(b.id)) }) { Icon(Icons.Default.Groups, null); Spacer(Modifier.width(6.dp)); Text("Members") } }
                }
            }
            if (batch == null) item { EmptyState(Icons.Default.Groups, "Create your first tuition batch", "Group students by grade and time slot, e.g. “Grade 9 – Evening”.") }
            items(subjects, key = { it.id }) { s ->
                ElevatedCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.AutoMirrored.Filled.MenuBook, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(s.name, style = MaterialTheme.typography.titleMedium)
                                Text(s.teacherName?.let { "Teacher: $it" } ?: "No teacher yet", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (teachers.isNotEmpty()) IconButton({ teacherFor = s }) { Icon(Icons.Default.PersonAdd, "Choose teacher") }
                            IconButton({ newChapterFor = s }) { Icon(Icons.Default.Add, "Add chapter") }
                            IconButton({ confirm = "Delete subject “${s.name}” and all its chapters?" to { vm.deleteSubject(s.id) } }) { Icon(Icons.Default.DeleteOutline, "Delete") }
                        }
                        chapters[s.id].orEmpty().forEach { c ->
                            ListItem(
                                headlineContent = { Text("${c.seq}. ${c.title}") },
                                supportingContent = {
                                    Text(listOfNotNull(
                                        "${c.materialCount} PDFs · ${c.videoCount} videos",
                                        c.tags.takeIf { it.isNotEmpty() }?.joinToString(prefix = "#", separator = " #"),
                                    ).joinToString(" · "))
                                },
                                trailingContent = { IconButton({ confirm = "Delete chapter “${c.title}”?" to { vm.deleteChapter(s.id, c.id) } }) { Icon(Icons.Default.Close, "Delete") } },
                                modifier = Modifier.clickable { nav.navigate(ChapterRoute(c.id, c.title)) },
                            )
                        }
                    }
                }
            }
            if (batch != null) item {
                TextButton({ newSubject = true }, Modifier.padding(16.dp)) { Icon(Icons.Default.Add, null); Text("Add subject") }
            }
        }
    }

    if (newBatch) NewBatchDialog(onDismiss = { newBatch = false }) { n, g, slot, days, fee, loc ->
        vm.createBatch(n, g, slot, days, fee, loc) { app.loadBatches(); newBatch = false }
    }
    teacherFor?.let { s ->
        var pick by remember(s.id) { mutableStateOf(s.teacherId) }
        AlertDialog(onDismissRequest = { teacherFor = null }, title = { Text("${s.name} teacher") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                site.learnfastacademy.app.ui.courses.TeacherPicker("Teacher *", teachers, pick, usual = s.teacherId, allowNone = false) { pick = it }
                Text("Every subject has a teacher. A teacher can teach more than one subject. New students get this teacher. Students who already joined keep their own teacher; change those on the student's page.", style = MaterialTheme.typography.bodySmall)
            } },
            confirmButton = { Button({ vm.setTeacher(s.id, pick); teacherFor = null }, enabled = pick != null) { Text("Save") } },
            dismissButton = { TextButton({ teacherFor = null }) { Text("Cancel") } })
    }
    if (newSubject) TextInputDialog("New subject", "Subject name (e.g. Physics)", onDismiss = { newSubject = false }) { vm.addSubject(it, null); newSubject = false }
    newChapterFor?.let { s ->
        TextInputDialog("New chapter in ${s.name}", "Chapter title", secondLabel = "Topic tags (comma separated)", onDismiss = { newChapterFor = null }) { t, tags ->
            vm.addChapter(s.id, t, tags.split(',').map(String::trim).filter(String::isNotEmpty)); newChapterFor = null
        }
    }
    confirm?.let { (text, action) -> ConfirmDialog("Are you sure?", text, onConfirm = action, onDismiss = { confirm = null }) }
}

@Composable
fun TextInputDialog(title: String, label: String, secondLabel: String? = null, onDismiss: () -> Unit, onDone: (String, String) -> Unit) {
    var a by remember { mutableStateOf("") }
    var b by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(a, { a = it }, label = { Text(label) }, singleLine = true)
            secondLabel?.let { OutlinedTextField(b, { b = it }, label = { Text(it) }, singleLine = true) }
        }
    }, confirmButton = { TextButton({ onDone(a.trim(), b.trim()) }, enabled = a.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}

@Composable
fun TextInputDialog(title: String, label: String, onDismiss: () -> Unit, onDone: (String) -> Unit) =
    TextInputDialog(title, label, null, onDismiss) { a, _ -> onDone(a) }

@Composable
private fun NewBatchDialog(onDismiss: () -> Unit, onCreate: (String, String?, String?, String?, Double?, String?) -> Unit) {
    var name by remember { mutableStateOf("") }
    var grade by remember { mutableStateOf("") }
    var slot by remember { mutableStateOf("") }
    var days by remember { mutableStateOf("") }
    var fee by remember { mutableStateOf("") }
    var loc by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("New tuition batch") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(name, { name = it }, label = { Text("Batch name *") }, singleLine = true)
            OutlinedTextField(grade, { grade = it }, label = { Text("Grade / class") }, singleLine = true)
            OutlinedTextField(slot, { slot = it }, label = { Text("Time slot (e.g. 5:00–6:30 PM)") }, singleLine = true)
            OutlinedTextField(days, { days = it }, label = { Text("Days (e.g. Mon, Wed, Fri)") }, singleLine = true)
            OutlinedTextField(fee, { fee = it }, label = { Text("Monthly fee (PKR)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            OutlinedTextField(loc, { loc = it }, label = { Text("Location note (teacher's home)") })
        }
    }, confirmButton = {
        TextButton({ onCreate(name.trim(), grade.ifBlank { null }, slot.ifBlank { null }, days.ifBlank { null }, fee.toDoubleOrNull(), loc.ifBlank { null }) }, enabled = name.isNotBlank()) { Text("Create") }
    }, dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}

// ============================================================ Batch members
@Composable
fun BatchDetailScreen(nav: NavHostController, user: User, vm: BatchDetailViewModel = hiltViewModel(),
                      requests: site.learnfastacademy.app.ui.teacher.TeacherRequestsViewModel = hiltViewModel()) {
    val reqMsg by requests.message.collectAsStateWithLifecycle()
    var removing by remember { mutableStateOf<User?>(null) }
    val members by vm.members.state.collectAsStateWithLifecycle()
    val all by vm.allStudents.state.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    MessageEffect(reqMsg, snack, requests::clearMessage)
    var picking by remember { mutableStateOf(false) }
    Scaffold(
        topBar = { AppTopBar("Batch members", if (user.admin) null else "Adding or removing a student needs the admin's approval", onBack = { nav.popBackStack() }) {
            IconButton({ nav.navigate(FeesRoute(vm.batchId)) }) { Icon(Icons.Default.Payments, "Fees") }
            IconButton({ nav.navigate(SessionsRoute(vm.batchId)) }) { Icon(Icons.Default.HowToReg, "Attendance") }
        } },
        floatingActionButton = { ExtendedFloatingActionButton(onClick = { picking = true }, icon = { Icon(Icons.Default.PersonAdd, null) }, text = { Text("Add students") }) },
        snackbarHost = { SnackbarHost(snack) },
    ) { pad ->
        StateContent(members, vm.members::refresh, Modifier.padding(pad), emptyTitle = "No students in this batch") { list ->
            LazyColumn {
                items(list, key = { it.id }) { u ->
                    ListItem(
                        headlineContent = { Text(u.name) },
                        supportingContent = { Text(listOfNotNull(u.rollNo?.let { "Roll $it" }, u.phone).joinToString(" · ")) },
                        trailingContent = { IconButton({ if (user.admin) vm.remove(u.id) else removing = u }) { Icon(Icons.Default.PersonRemove, if (user.admin) "Remove" else "Ask to remove") } },
                        modifier = Modifier.clickable { nav.navigate(ScoreboardRoute(u.id, u.name)) },
                    )
                }
            }
        }
    }
    removing?.let { u -> site.learnfastacademy.app.ui.teacher.AskRemoveDialog(u.name, onDismiss = { removing = null }) { note -> removing = null; requests.askToRemove(vm.batchId, u.id, note) } }
    if (picking && !user.admin) site.learnfastacademy.app.ui.teacher.StudentPickerDialog(vm.batchId, onDismiss = { picking = false }, vm = requests)
    else if (picking) {
        val existing = members.data.orEmpty().map { it.id }.toSet()
        val candidates = all.data.orEmpty().filter { it.id !in existing && it.isActive }
        val chosen = remember { mutableStateListOf<Long>() }
        AlertDialog(onDismissRequest = { picking = false }, title = { Text("Add to batch") }, text = {
            if (candidates.isEmpty()) Text("All students are already in this batch. Create new students from the Students tab.")
            LazyColumn(Modifier.heightIn(max = 400.dp)) {
                items(candidates, key = { it.id }) { u ->
                    Row(Modifier.fillMaxWidth().clickable { if (u.id in chosen) chosen.remove(u.id) else chosen.add(u.id) }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(u.id in chosen, null); Text(u.name)
                    }
                }
            }
        }, confirmButton = { TextButton({ vm.add(chosen.toList()); picking = false }, enabled = chosen.isNotEmpty()) { Text("Add ${chosen.size}") } },
            dismissButton = { TextButton({ picking = false }) { Text("Cancel") } })
    }
}

// ============================================================ Chapter content (lesson sequence)
@Composable
fun ChapterScreen(nav: NavHostController, user: User, vm: ChapterViewModel = hiltViewModel()) {
    val s by vm.content.state.collectAsStateWithLifecycle()
    Scaffold(topBar = { AppTopBar(vm.route.title, "Chapter lessons", onBack = { nav.popBackStack() }) {
        IconButton({ nav.navigate(DoubtsRoute(vm.route.chapterId, vm.route.title)) }) { Icon(Icons.Default.QuestionAnswer, "Doubt corner") }
    } }) { pad ->
        StateContent(s, vm.content::refresh, Modifier.padding(pad), isEmpty = { false }) { c ->
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                item { SectionHeader("Books & notes") }
                if (c.materials.isEmpty()) item { Text("No PDFs yet.", Modifier.padding(horizontal = 16.dp)) }
                items(c.materials, key = { "m${it.id}" }) { m ->
                    ListItem(headlineContent = { Text(m.title) }, leadingContent = { Icon(Icons.Default.PictureAsPdf, null, tint = LfaColors.Danger) },
                        modifier = Modifier.clickable { nav.navigate(PdfViewerRoute(m.id, 0)) })
                }
                item { SectionHeader("Video lessons") }
                if (c.videos.isEmpty()) item { Text("No videos yet.", Modifier.padding(horizontal = 16.dp)) }
                items(c.videos, key = { "v${it.id}" }) { v ->
                    ListItem(headlineContent = { Text(v.title) }, leadingContent = { Icon(Icons.Default.PlayCircle, null, tint = MaterialTheme.colorScheme.primary) },
                        modifier = Modifier.clickable { nav.navigate(VideoPlayerRoute(v.id)) })
                }
                item { SectionHeader("Homework & tests") }
                items(c.assignments) { a ->
                    val id = a["id"]?.jsonPrimitive?.longOrNull ?: 0
                    ListItem(headlineContent = { Text(a["title"]?.jsonPrimitive?.content.orEmpty()) },
                        supportingContent = { Text(Dates.relativeDue(a["due_at"]?.jsonPrimitive?.content)) },
                        leadingContent = { Icon(Icons.AutoMirrored.Filled.Assignment, null) },
                        modifier = Modifier.clickable { nav.navigate(AssignmentDetailRoute(id)) })
                }
                items(c.tests) { t ->
                    val id = t["id"]?.jsonPrimitive?.longOrNull ?: 0
                    ListItem(headlineContent = { Text(t["title"]?.jsonPrimitive?.content.orEmpty()) },
                        leadingContent = { Icon(Icons.Default.Quiz, null) },
                        modifier = Modifier.clickable { nav.navigate(if (user.isTeacher) TestEditorRoute(id) else ExamRoute(id)) })
                }
                item {
                    OutlinedButton({ nav.navigate(DoubtsRoute(vm.route.chapterId, vm.route.title)) }, Modifier.padding(16.dp).fillMaxWidth()) {
                        Icon(Icons.Default.QuestionAnswer, null); Spacer(Modifier.width(8.dp)); Text("Doubt corner for this chapter")
                    }
                }
            }
        }
    }
}

// ============================================================ In-person sessions & attendance
@Composable
fun SessionsScreen(nav: NavHostController, vm: SessionsViewModel = hiltViewModel()) {
    val s by vm.sessions.state.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    var creating by remember { mutableStateOf(false) }
    Scaffold(
        topBar = { AppTopBar("Home classes", "Sessions & attendance", onBack = { nav.popBackStack() }) },
        floatingActionButton = { ExtendedFloatingActionButton(onClick = { creating = true }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("Today's class") }) },
        snackbarHost = { SnackbarHost(snack) },
    ) { pad ->
        StateContent(s, vm.sessions::refresh, Modifier.padding(pad), emptyTitle = "No classes logged", emptyMessage = "Log each in-person class to take attendance and keep session notes.") { list ->
            LazyColumn {
                items(list, key = { it.id }) { c ->
                    ListItem(
                        headlineContent = { Text(c.topic ?: "Class") },
                        supportingContent = { Text(listOfNotNull(c.sessionDate, c.startTime?.take(5), c.subjectName, c.notes).joinToString(" · "), maxLines = 2) },
                        trailingContent = { Text("${c.presentCount}/${c.markedCount}") },
                        leadingContent = { Icon(Icons.Default.EventAvailable, null) },
                        modifier = Modifier.clickable { nav.navigate(AttendanceRoute(c.id, c.topic ?: c.sessionDate)) },
                    )
                }
            }
        }
    }
    if (creating) {
        var topic by remember { mutableStateOf("") }
        var notes by remember { mutableStateOf("") }
        var start by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { creating = false }, title = { Text("Log today's class") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(topic, { topic = it }, label = { Text("Topic covered") })
                OutlinedTextField(start, { start = it }, label = { Text("Start time (HH:MM)") }, singleLine = true)
                OutlinedTextField(notes, { notes = it }, label = { Text("Session notes") }, minLines = 3)
            }
        }, confirmButton = {
            TextButton({ creating = false; vm.create(topic.ifBlank { null }, notes.ifBlank { null }, start.ifBlank { null }, null) { nav.navigate(AttendanceRoute(it.id, it.topic ?: "Class")) } }) { Text("Save & take attendance") }
        }, dismissButton = { TextButton({ creating = false }) { Text("Cancel") } })
    }
}

@Composable
fun AttendanceScreen(onBack: () -> Unit, vm: AttendanceViewModel = hiltViewModel()) {
    val roster by vm.roster.state.collectAsStateWithLifecycle()
    val marks by vm.marks.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    Scaffold(
        topBar = { AppTopBar("Attendance", vm.route.title, onBack = onBack) {
            TextButton({ vm.markAll("present") }) { Text("All present") }
        } },
        bottomBar = { Button({ vm.save {} }, Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) { Text("Save attendance") } },
        snackbarHost = { SnackbarHost(snack) },
    ) { pad ->
        StateContent(roster, vm.roster::refresh, Modifier.padding(pad), emptyTitle = "No students in this batch") { rows ->
            LazyColumn {
                items(rows, key = { it.studentId }) { r ->
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        Text(r.name + (r.rollNo?.let { " · $it" } ?: ""), style = MaterialTheme.typography.titleSmall)
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            val opts = listOf("present" to "P", "late" to "L", "absent" to "A", "excused" to "E")
                            opts.forEachIndexed { i, (v, label) ->
                                SegmentedButton(
                                    selected = marks[r.studentId] == v, onClick = { vm.set(r.studentId, v) },
                                    shape = SegmentedButtonDefaults.itemShape(i, opts.size),
                                ) { Text(label) }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ============================================================ Students (teacher tab)
@Composable
fun TeacherStudentsTab(app: AppViewModel, nav: NavHostController) = StudentsScreen(app, nav, asTab = true)

@Composable
fun StudentsScreen(app: AppViewModel, nav: NavHostController, asTab: Boolean = false, vm: StudentsViewModel = hiltViewModel()) {
    val batch by app.selectedBatch.collectAsStateWithLifecycle()
    val studentsHeader: @Composable () -> Unit = { TabHeader("Students", app) { batch?.let { b ->
        IconButton({ nav.navigate(SessionsRoute(b.id)) }) { Icon(Icons.Default.HowToReg, "Attendance") }
        IconButton({ nav.navigate(FeesRoute(b.id)) }) { Icon(Icons.Default.Payments, "Fees") }
        IconButton({ nav.navigate(LeaderboardRoute()) }) { Icon(Icons.Default.Leaderboard, "Leaderboard") }
    } } }
    // v1.9: as a main tab the header slides away while the list scrolls
    if (asTab) CollapsingHeaderLayout(header = { studentsHeader() }) { StudentsBody(app, nav, false, vm) }
    else StudentsBody(app, nav, true, vm)
}

@Composable
private fun StudentsBody(app: AppViewModel, nav: NavHostController, withTopBar: Boolean, vm: StudentsViewModel) {
    val s by vm.students.state.collectAsStateWithLifecycle()
    val created by vm.created.collectAsStateWithLifecycle()
    val batches by app.batches.collectAsStateWithLifecycle()
    val batch by app.selectedBatch.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<User?>(null) }
    val deleting by vm.deleting.collectAsStateWithLifecycle()
    val session by app.session.collectAsStateWithLifecycle()
    val me = (session as? site.learnfastacademy.app.ui.SessionState.SignedIn)?.user
    val canDelete = me?.admin == true && me.can("users.manage")
    var query by rememberSaveable { mutableStateOf("") }
    Scaffold(
        topBar = { if (withTopBar) AppTopBar("Students", onBack = { nav.popBackStack() }) },
        floatingActionButton = { ExtendedFloatingActionButton(onClick = { adding = true }, icon = { Icon(Icons.Default.PersonAdd, null) }, text = { Text("New student") }) },
        snackbarHost = { SnackbarHost(snack) },
        contentWindowInsets = WindowInsets(0),
    ) { pad ->
        Column(Modifier.padding(pad)) {
            OutlinedTextField(query, { query = it }, placeholder = { Text("Search name, roll no, phone") }, leadingIcon = { Icon(Icons.Default.Search, null) },
                singleLine = true, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp))
            StateContent(s, vm.students::refresh, emptyTitle = "No students yet", emptyMessage = "Add your home-tuition students; they'll get a temporary password to sign in.") { list ->
                val filtered = list.filter { query.isBlank() || listOfNotNull(it.name, it.rollNo, it.phone, it.username).any { f -> f.contains(query, true) } }
                LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) {
                    items(filtered, key = { it.id }) { u ->
                        var menu by remember { mutableStateOf(false) }
                        ListItem(
                            headlineContent = { Text(u.name) },
                            supportingContent = {
                                Text(listOfNotNull(u.username?.let { "@$it" }, u.rollNo?.let { "Roll $it" }, u.phone,
                                    u.batchIds.mapNotNull { id -> batches.firstOrNull { it.id == id }?.name }.joinToString().ifBlank { "No batch" },
                                ).joinToString(" · "))
                            },
                            leadingContent = { Icon(if (u.isActive) Icons.Default.Person else Icons.Default.PersonOff, null) },
                            trailingContent = {
                                Box {
                                    IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "More") }
                                    DropdownMenu(menu, { menu = false }) {
                                        DropdownMenuItem(text = { Text("Scoreboard") }, onClick = { menu = false; nav.navigate(ScoreboardRoute(u.id, u.name)) })
                                        DropdownMenuItem(text = { Text("Improvement") }, onClick = { menu = false; nav.navigate(ImprovementRoute(u.id)) })
                                        DropdownMenuItem(text = { Text("Edit details") }, onClick = { menu = false; editing = u }) // v2.1
                                        DropdownMenuItem(text = { Text("Reset password") }, onClick = { menu = false; vm.resetPassword(u) })
                                        if (canDelete) DropdownMenuItem(text = { Text("Delete student…", color = MaterialTheme.colorScheme.error) }, onClick = { menu = false; vm.askDelete(u) })
                                    }
                                }
                            },
                            modifier = Modifier.clickable { nav.navigate(ScoreboardRoute(u.id, u.name)) },
                        )
                    }
                }
            }
        }
    }
    // v2.1: full form; sign-in details (username + temporary password) shown once; delete for good
    if (adding) StudentFormDialog("New student", StudentForm(batchIds = listOfNotNull(batch?.id)), batches, showBatches = true, onDismiss = { adding = false }) { f ->
        vm.create(f) { adding = false }
    }
    editing?.let { u -> StudentFormDialog("Edit ${u.name}", StudentForm.of(u), batches, showBatches = false, onDismiss = { editing = null }) { f -> vm.update(u, f) { editing = null } } }
    created?.let { u ->
        LoginDetailsDialog(u.name, u.username, u.temporaryPassword.orEmpty(), u.loginMessage, listOf(u.phone, u.profile?.guardianWhatsapp, u.guardianPhone), onDone = vm::dismissCreated)
    }
    deleting?.let { p -> DeleteStudentDialog(p, onDismiss = vm::cancelDelete) { typed -> vm.delete(typed) } }
}

@Composable
private fun NewStudentDialog(batches: List<Batch>, current: Batch?, onDismiss: () -> Unit, onCreate: (String, String?, String?, String?, String?, List<Long>) -> Unit) {
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var roll by remember { mutableStateOf("") }
    var guardian by remember { mutableStateOf("") }
    var batch by remember { mutableStateOf(current) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("New student") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(name, { name = it }, label = { Text("Full name *") }, singleLine = true)
            OutlinedTextField(phone, { phone = it }, label = { Text("Mobile number") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
            OutlinedTextField(email, { email = it }, label = { Text("Email (optional)") }, singleLine = true)
            OutlinedTextField(roll, { roll = it }, label = { Text("Roll no.") }, singleLine = true)
            OutlinedTextField(guardian, { guardian = it }, label = { Text("Parent/guardian phone") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
            DropdownField("Batch", batches, batch, { it.name }, { batch = it })
        }
    }, confirmButton = {
        TextButton({ onCreate(name.trim(), phone.ifBlank { null }, email.ifBlank { null }, roll.ifBlank { null }, guardian.ifBlank { null }, listOfNotNull(batch?.id)) },
            enabled = name.isNotBlank()) { Text("Create") }
    }, dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}

// ============================================================ Fees
@Composable
fun FeesScreen(user: site.learnfastacademy.app.domain.model.User, onBack: () -> Unit, vm: FeesViewModel = hiltViewModel()) {
    val s by vm.fees.state.collectAsStateWithLifecycle()
    val period by vm.period.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    val sendWhatsApp = site.learnfastacademy.app.ui.admin.rememberWhatsAppSender("fees")
    Scaffold(topBar = { AppTopBar("Tuition fees", period, onBack = onBack) {
        IconButton({ vm.setPeriod(shiftMonth(period, -1)) }) { Icon(Icons.Default.ChevronLeft, "Previous month") }
        IconButton({ vm.setPeriod(shiftMonth(period, 1)) }) { Icon(Icons.Default.ChevronRight, "Next month") }
    } }, snackbarHost = { SnackbarHost(snack) }) { pad ->
        StateContent(s, vm.fees::refresh, Modifier.padding(pad)) { rows ->
            val paid = rows.count { it.status == "paid" }
            LazyColumn {
                item { Text("$paid of ${rows.size} paid", Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium) }
                // v1.6 teachers see fees read-only; only the admin changes them
                if (!user.admin || !user.can("fees.manage")) item {
                    Text("You can see your students' fees. Only the academy admin can change them.", Modifier.padding(horizontal = 16.dp),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(rows, key = { it.studentId ?: 0 }) { r ->
                    ListItem(
                        headlineContent = { Text(r.name.orEmpty()) },
                        supportingContent = { Text("PKR %.0f".format(r.amount ?: r.expectedAmount ?: 0.0) + (r.paidAt?.let { " · paid ${Dates.day(it)}" } ?: "")) },
                        trailingContent = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                // v1.8: send the invoice to the parent on WhatsApp (opens WhatsApp with the message ready)
                                if (user.admin && user.can("fees.manage") && r.id != null && r.invoiceNo != null)
                                    IconButton({ sendWhatsApp("invoice", r.id) }) { Icon(Icons.AutoMirrored.Filled.Send, "Send invoice to parent on WhatsApp", tint = androidx.compose.ui.graphics.Color(0xFF16A34A)) }
                                if (r.status == "paid" || !user.admin || !user.can("fees.manage")) StatusChip(r.status ?: "due")
                                else FilledTonalButton({ vm.mark(r, "paid") }) { Text("Mark paid") }
                            }
                        },
                    )
                }
            }
        }
    }
}

private fun shiftMonth(p: String, d: Int): String {
    val (y, m) = p.split('-').map(String::toInt)
    val total = y * 12 + (m - 1) + d
    return "%04d-%02d".format(total / 12, total % 12 + 1)
}

// ============================================================ Student: my attendance & fees
@Composable
fun MyAttendanceScreen(onBack: () -> Unit, vm: MyRecordsViewModel = hiltViewModel()) {
    val s by vm.attendance.state.collectAsStateWithLifecycle()
    Scaffold(topBar = { AppTopBar("My attendance", onBack = onBack) }) { pad ->
        StateContent(s, vm.attendance::refresh, Modifier.padding(pad), isEmpty = { it.sessions.isEmpty() }, emptyTitle = "No classes recorded yet") { a ->
            LazyColumn {
                item { StatTile("Attendance", a.attendancePercent?.let { "%.0f%%".format(it) } ?: "—", Modifier.fillMaxWidth().padding(16.dp), Icons.Default.HowToReg) }
                items(a.sessions, key = { it.sessionId }) { r ->
                    ListItem(headlineContent = { Text(r.topic ?: "Class") }, supportingContent = { Text(r.sessionDate) },
                        trailingContent = { StatusChip(r.status ?: "not marked") })
                }
            }
        }
    }
}

@Composable
fun MyFeesScreen(onBack: () -> Unit, vm: MyRecordsViewModel = hiltViewModel()) {
    val s by vm.fees.state.collectAsStateWithLifecycle()
    val cfg by vm.siteConfig.collectAsStateWithLifecycle()
    Scaffold(topBar = { AppTopBar("Fees & Payments", onBack = onBack) }) { pad ->
        StateContent(s, vm.fees::refresh, Modifier.padding(pad), isEmpty = { false }) { list ->
            LazyColumn {
                // v1.6 how to pay: JazzCash and Bank Al Habib with copy buttons
                item {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val due = list.filter { it.status == "due" }
                        if (due.isNotEmpty()) Text("${due.size} unpaid month(s) · PKR %.0f pending".format(due.sumOf { it.amount ?: 0.0 }),
                            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleSmall)
                        Text("How to pay", style = MaterialTheme.typography.titleMedium)
                        site.learnfastacademy.app.ui.payment.PaymentAccounts(cfg?.paymentAccounts.orEmpty(), cfg?.paymentInstructions, formBelow = false, whatsapp = cfg?.academyWhatsapp)
                        Text("Payment history", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                        if (list.isEmpty()) Text("No fee records yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                items(list, key = { "${it.batchId}-${it.period}" }) { f ->
                    ListItem(headlineContent = { Text("${f.period} · ${f.batchName ?: ""}") },
                        supportingContent = { Text("PKR %.0f".format(f.amount ?: 0.0) + (f.dueDate?.let { " · due $it" } ?: "")) },
                        trailingContent = { StatusChip(f.status ?: "due") })
                }
            }
        }
    }
}
