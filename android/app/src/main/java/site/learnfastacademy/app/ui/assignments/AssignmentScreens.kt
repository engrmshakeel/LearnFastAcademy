package site.learnfastacademy.app.ui.assignments

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Assignment
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import site.learnfastacademy.app.core.config.AppInfo
import site.learnfastacademy.app.core.util.Dates
import site.learnfastacademy.app.core.util.Files
import site.learnfastacademy.app.data.local.SubmissionState
import site.learnfastacademy.app.domain.model.*
import site.learnfastacademy.app.ui.AppViewModel
import site.learnfastacademy.app.ui.components.*
import site.learnfastacademy.app.ui.navigation.*
import site.learnfastacademy.app.ui.tests.TestsList
import java.io.File
import java.util.Calendar

const val CAPTURED_PAGES_KEY = "captured_pages"

// ============================================================ Tasks tab (both roles)
@Composable
fun TasksTab(app: AppViewModel, user: User, nav: NavHostController) {
    val batch by app.selectedBatch.collectAsStateWithLifecycle()
    // v1.9: the header slides away while the list scrolls, so the list gets the whole screen
    CollapsingHeaderLayout(header = {
        TabHeader("Tasks", app, subtitle = if (user.isTeacher) "Homework and tests for your class" else "Your homework and tests")
    }) {
        LfaTabs(listOf(TabSpec("Homework", Icons.AutoMirrored.Filled.Assignment), TabSpec("Tests & MCQs", Icons.Default.Quiz))) { page ->
            if (page == 0) AssignmentsList(batch?.id, user, nav) else TestsList(batch?.id, user, nav)
        }
    }
}

@Composable
fun AssignmentsList(batchId: Long?, user: User, nav: NavHostController, vm: AssignmentListViewModel = hiltViewModel()) {
    LaunchedEffect(batchId) { vm.setBatch(batchId) }
    val s by vm.list.state.collectAsStateWithLifecycle()
    Scaffold(floatingActionButton = {
        if (user.isTeacher) ExtendedFloatingActionButton(onClick = { nav.navigate(AssignmentEditorRoute()) }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("New homework") })
    }, contentWindowInsets = WindowInsets(0)) { pad ->
        StateContent(s, vm.list::refresh, Modifier.padding(pad), emptyIcon = Icons.AutoMirrored.Filled.Assignment, emptyTitle = "No homework yet") { list ->
            LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) {
                items(list, key = { it.id }) { a ->
                    ListItem(
                        headlineContent = { Text(a.title) },
                        supportingContent = {
                            Text(listOfNotNull(a.subjectName, a.chapterTitle, Dates.relativeDue(a.dueAt),
                                if (user.isTeacher) "${a.submittedCount}/${a.studentCount} submitted" else a.myMarks?.let { m -> "Marks: %.1f".format(m) + (a.maxMarks?.let { "/%.0f".format(it) } ?: "") },
                            ).joinToString(" · "))
                        },
                        leadingContent = { Icon(Icons.AutoMirrored.Filled.Assignment, null) },
                        trailingContent = {
                            if (user.isTeacher) {
                                val toReview = a.submittedCount - a.reviewedCount
                                if (toReview > 0) Badge { Text("$toReview") }
                            } else StatusChip(a.myStatus ?: "pending")
                        },
                        modifier = Modifier.clickable {
                            nav.navigate(if (user.isTeacher) SubmissionsRoute(a.id, a.title) else AssignmentDetailRoute(a.id))
                        },
                    )
                }
            }
        }
    }
}

// ============================================================ Student: assignment detail + submission
@Composable
fun AssignmentDetailScreen(nav: NavHostController, user: User, vm: AssignmentDetailViewModel = hiltViewModel()) {
    val ctx = LocalContext.current
    val s by vm.assignment.state.collectAsStateWithLifecycle()
    val pages by vm.pages.collectAsStateWithLifecycle()
    val note by vm.note.collectAsStateWithLifecycle()
    val pending by vm.pending.collectAsStateWithLifecycle()
    val mine by vm.mySubmission.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<Int?>(null) }

    // pages returned from the built-in camera
    val back = nav.currentBackStackEntry?.savedStateHandle
    LaunchedEffect(back) {
        back?.getStateFlow<ArrayList<String>?>(CAPTURED_PAGES_KEY, null)?.collect { paths ->
            if (!paths.isNullOrEmpty()) {
                vm.addPages(paths.map { DraftPage(Uri.fromFile(File(it)), "image/jpeg", fromCamera = true) })
                back[CAPTURED_PAGES_KEY] = null
            }
        }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        vm.addPages(uris.map { u -> DraftPage(u, ctx.contentResolver.getType(u) ?: "image/jpeg", fromCamera = false) })
    }

    Scaffold(topBar = { AppTopBar(s.data?.title ?: "Homework", s.data?.subjectName, onBack = { nav.popBackStack() }) }, snackbarHost = { SnackbarHost(snack) }) { pad ->
        StateContent(s, vm.assignment::refresh, Modifier.padding(pad), isEmpty = { false }) { a ->
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusChip(a.myStatus ?: "pending"); Spacer(Modifier.width(8.dp)); Text(Dates.relativeDue(a.dueAt), style = MaterialTheme.typography.labelLarge)
                }
                a.instructions?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
                a.maxMarks?.let { Text("Max marks: %.0f".format(it), style = MaterialTheme.typography.labelMedium) }
                CitationList(a.citations) { c -> nav.openCitation(c) { m -> scope.launch { snack.showSnackbar(m) } } }

                mine?.let { sub ->
                    ElevatedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Your submission", style = MaterialTheme.typography.titleMedium)
                            Text("${sub.files.size} page(s) · submitted ${Dates.pretty(sub.submittedAt)}")
                            if (sub.status == "reviewed") {
                                HorizontalDivider()
                                Text("Teacher's review", style = MaterialTheme.typography.titleSmall)
                                Text(listOfNotNull(sub.marks?.let { "Marks: %.1f".format(it) + (sub.maxMarks?.let { "/%.0f".format(it) } ?: "") }, sub.grade?.let { "Grade: $it" }).joinToString(" · "))
                                sub.feedback?.let { Text("“$it”") }
                            }
                        }
                    }
                }

                pending?.let { p ->
                    OutlinedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Text(when (p.state) {
                                SubmissionState.UPLOADING -> "Uploading… ${p.progress}%"
                                SubmissionState.FAILED -> "Upload failed"
                                else -> "Queued — will upload when online"
                            }, style = MaterialTheme.typography.titleSmall)
                            if (p.state == SubmissionState.UPLOADING) LinearProgressIndicator(progress = { p.progress / 100f }, Modifier.fillMaxWidth().padding(vertical = 6.dp))
                            p.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                            Row {
                                TextButton({ vm.retry(p.id) }) { Text("Retry now") }
                                TextButton({ vm.discard(p.id) }) { Text("Discard") }
                            }
                        }
                    }
                }

                val canSubmit = mine?.status != "reviewed" && pending == null && (a.allowLate || !Dates.isPast(a.dueAt))
                if (canSubmit) {
                    Text(if (mine == null) "Submit your work" else "Re-submit (replaces previous pages)", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton({ nav.navigate(CameraCaptureRoute(a.id)) }, Modifier.weight(1f)) { Icon(Icons.Default.PhotoCamera, null); Spacer(Modifier.width(6.dp)); Text("Camera") }
                        FilledTonalButton({ gallery.launch(arrayOf("image/*", "application/pdf")) }, Modifier.weight(1f)) { Icon(Icons.Default.PhotoLibrary, null); Spacer(Modifier.width(6.dp)); Text("Gallery / files") }
                    }
                    if (pages.isNotEmpty()) {
                        Text("${pages.size} page(s) — tap to rotate/crop, use arrows to reorder", style = MaterialTheme.typography.labelMedium)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            itemsIndexed(pages) { i, p ->
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Box(Modifier.size(96.dp, 128.dp).border(1.dp, MaterialTheme.colorScheme.outline).clickable(enabled = p.mime.startsWith("image/")) { editing = i }) {
                                        if (p.mime.startsWith("image/")) AsyncImage(p.uri, "Page ${i + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                        else Icon(Icons.Default.PictureAsPdf, null, Modifier.align(Alignment.Center).size(40.dp))
                                        Text("${i + 1}", Modifier.align(Alignment.TopStart).padding(4.dp), color = Color.White,
                                            style = MaterialTheme.typography.labelLarge)
                                    }
                                    Row {
                                        IconButton({ vm.move(i, -1) }, Modifier.size(32.dp), enabled = i > 0) { Icon(Icons.Default.ChevronLeft, "Move left") }
                                        IconButton({ vm.remove(i) }, Modifier.size(32.dp)) { Icon(Icons.Default.Close, "Remove") }
                                        IconButton({ vm.move(i, 1) }, Modifier.size(32.dp), enabled = i < pages.lastIndex) { Icon(Icons.Default.ChevronRight, "Move right") }
                                    }
                                }
                            }
                        }
                    }
                    OutlinedTextField(note, { vm.note.value = it }, label = { Text("Note for your teacher (optional)") }, modifier = Modifier.fillMaxWidth())
                    Button(vm::submit, enabled = pages.isNotEmpty(), modifier = Modifier.fillMaxWidth().height(50.dp)) {
                        Icon(Icons.Default.Send, null); Spacer(Modifier.width(8.dp)); Text("Submit ${pages.size} page(s)")
                    }
                } else if (mine == null && pending == null) {
                    Text("The due date has passed and late submissions are closed.", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
    editing?.let { i -> pages.getOrNull(i)?.let { p -> PageEditorDialog(p, onDismiss = { editing = null }) { newUri -> vm.replace(i, newUri); editing = null } } }
}

/** Rotate + crop a photographed page before upload. */
@Composable
fun PageEditorDialog(page: DraftPage, onDismiss: () -> Unit, onApply: (Uri) -> Unit) {
    val ctx = LocalContext.current
    var rotation by remember { mutableIntStateOf(0) }
    var crop by remember { mutableStateOf(listOf(0f, 0f, 0f, 0f)) } // left, top, right, bottom
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Edit page") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.fillMaxWidth().height(260.dp), contentAlignment = Alignment.Center) {
                AsyncImage(page.uri, null, Modifier.fillMaxSize().rotate(rotation.toFloat()), contentScale = ContentScale.Fit)
            }
            OutlinedButton({ rotation = (rotation + 90) % 360 }) { Icon(Icons.AutoMirrored.Filled.RotateRight, null); Text(" Rotate 90°") }
            listOf("Trim left", "Trim top", "Trim right", "Trim bottom").forEachIndexed { i, label ->
                Text("$label ${(crop[i] * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
                Slider(crop[i], { v -> crop = crop.toMutableList().also { it[i] = v } }, valueRange = 0f..0.4f)
            }
        }
    }, confirmButton = {
        TextButton({
            val src = File(Files.captureDir(ctx), "src_${System.nanoTime()}.jpg")
            Files.copyToFile(ctx.contentResolver, page.uri, src)
            val out = Files.editImage(src, File(Files.captureDir(ctx), "edit_${System.nanoTime()}.jpg"), rotation, crop[0], crop[1], crop[2], crop[3])
            src.delete()
            onApply(Uri.fromFile(out))
        }) { Text("Apply") }
    }, dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}

// ============================================================ Teacher: create / edit homework
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssignmentEditorScreen(app: AppViewModel, onBack: () -> Unit, vm: AssignmentEditorViewModel = hiltViewModel()) {
    val batches by app.batches.collectAsStateWithLifecycle()
    val current by app.selectedBatch.collectAsStateWithLifecycle()
    val existing by vm.existing.collectAsStateWithLifecycle()
    val materials by vm.materials.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    var scope by remember { mutableStateOf(Scope(batch = current)) }
    var title by remember(existing) { mutableStateOf(existing?.title.orEmpty()) }
    var instructions by remember(existing) { mutableStateOf(existing?.instructions.orEmpty()) }
    var maxMarks by remember(existing) { mutableStateOf(existing?.maxMarks?.let { "%.0f".format(it) }.orEmpty()) }
    var allowLate by remember(existing) { mutableStateOf(existing?.allowLate ?: true) }
    val cal = remember { Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 2); set(Calendar.HOUR_OF_DAY, 20); set(Calendar.MINUTE, 0) } }
    var due by remember(existing) { mutableStateOf(existing?.dueAt?.let(Dates::parse) ?: cal.time) }
    var pickDate by remember { mutableStateOf(false) }
    var cite by remember { mutableStateOf<Material?>(null) }
    var page by remember { mutableStateOf("") }
    LaunchedEffect(scope.batch?.id) { vm.loadMaterials(scope.batch?.id) }
    LaunchedEffect(existing, batches) { existing?.let { e -> batches.firstOrNull { it.id == e.batchId }?.let { scope = Scope(batch = it) } } }

    Scaffold(topBar = { AppTopBar(if (vm.editId == null) "New homework" else "Edit homework", onBack = onBack) }, snackbarHost = { SnackbarHost(snack) }) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(title, { title = it }, label = { Text("Title *") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(instructions, { instructions = it }, label = { Text("Instructions") }, minLines = 4, modifier = Modifier.fillMaxWidth())
            ScopePicker(batches, scope, { scope = it })
            OutlinedCard(onClick = { pickDate = true }, modifier = Modifier.fillMaxWidth()) {
                ListItem(headlineContent = { Text("Due: ${Dates.pretty(Dates.toServer(due))}") }, leadingContent = { Icon(Icons.Default.Event, null) })
            }
            OutlinedTextField(maxMarks, { maxMarks = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text("Max marks") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) { Switch(allowLate, { allowLate = it }); Spacer(Modifier.width(8.dp)); Text("Accept late submissions (marked Late)") }
            DropdownField("Book citation (uploaded PDF)", materials, cite, { it.title }, { cite = it })
            if (cite != null) OutlinedTextField(page, { page = it.filter(Char::isDigit) }, label = { Text("Page") }, modifier = Modifier.fillMaxWidth())
            Button({ vm.save(scope, title.trim(), instructions.ifBlank { null }, Dates.toServer(due), maxMarks.toDoubleOrNull(), allowLate, cite, page.toIntOrNull(), onBack) },
                enabled = title.isNotBlank() && scope.batch != null, modifier = Modifier.fillMaxWidth().height(50.dp)) { Text("Save & notify batch") }
        }
    }
    if (pickDate) {
        val state = rememberDatePickerState(initialSelectedDateMillis = due.time)
        DatePickerDialog(onDismissRequest = { pickDate = false }, confirmButton = {
            TextButton({
                state.selectedDateMillis?.let { ms ->
                    val c = Calendar.getInstance().apply { timeInMillis = ms; set(Calendar.HOUR_OF_DAY, 20); set(Calendar.MINUTE, 0) }
                    due = c.time
                }
                pickDate = false
            }) { Text("OK (due 8:00 PM)") }
        }) { DatePicker(state) }
    }
}

// ============================================================ Teacher: per-student status table
@Composable
fun SubmissionsScreen(nav: NavHostController, vm: SubmissionsViewModel = hiltViewModel()) {
    val s by vm.rows.state.collectAsStateWithLifecycle()
    Scaffold(topBar = { AppTopBar(vm.route.title, "Submissions", onBack = { nav.popBackStack() }) {
        IconButton({ nav.navigate(AssignmentEditorRoute(vm.route.assignmentId)) }) { Icon(Icons.Default.Edit, "Edit") }
    } }) { pad ->
        StateContent(s, vm.rows::refresh, Modifier.padding(pad), emptyTitle = "No students in this batch") { rows ->
            LazyColumn {
                item {
                    val counts = rows.groupingBy { it.status }.eachCount()
                    Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("pending", "submitted", "late", "reviewed").forEach { st -> AssistChip({}, label = { Text("${counts[st] ?: 0} ${st}") }) }
                    }
                }
                items(rows, key = { it.studentId }) { r ->
                    ListItem(
                        headlineContent = { Text(r.name) },
                        supportingContent = { Text(listOfNotNull(r.rollNo, r.submittedAt?.let { "at " + Dates.pretty(it) }, if (r.fileCount > 0) "${r.fileCount} page(s)" else null,
                            r.marks?.let { "marks %.1f".format(it) }).joinToString(" · ")) },
                        trailingContent = { StatusChip(r.status) },
                        modifier = Modifier.clickable(enabled = r.submissionId != null) { nav.navigate(SubmissionReviewRoute(r.submissionId!!)) },
                    )
                }
            }
        }
    }
}

// ============================================================ Teacher: review & grade
@Composable
fun SubmissionReviewScreen(onBack: () -> Unit, vm: SubmissionReviewViewModel = hiltViewModel()) {
    val s by vm.submission.state.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    var zoom by remember { mutableStateOf<RemoteFile?>(null) }
    Scaffold(topBar = { AppTopBar(s.data?.studentName ?: "Submission", s.data?.assignmentTitle, onBack = onBack) }, snackbarHost = { SnackbarHost(snack) }) { pad ->
        StateContent(s, vm.submission::refresh, Modifier.padding(pad), isEmpty = { false }) { sub ->
            var marks by remember(sub.id) { mutableStateOf(sub.marks?.let { "%.1f".format(it) }.orEmpty()) }
            var grade by remember(sub.id) { mutableStateOf(sub.grade.orEmpty()) }
            var feedback by remember(sub.id) { mutableStateOf(sub.feedback.orEmpty()) }
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) { StatusChip(sub.status); Spacer(Modifier.width(8.dp)); Text("Submitted ${Dates.pretty(sub.submittedAt)}") }
                    sub.note?.let { Text("Student note: “$it”", Modifier.padding(top = 8.dp)) }
                }
                itemsIndexed(sub.files) { i, f ->
                    Column {
                        Text("Page ${i + 1} · ${Files.humanBytes(f.sizeBytes)}", style = MaterialTheme.typography.labelMedium)
                        if (f.mime.startsWith("image/")) {
                            AsyncImage("${AppInfo.API_BASE_URL}files/${f.id}/content", "Page ${i + 1}", vm.imageLoader,
                                Modifier.fillMaxWidth().heightIn(min = 200.dp).clickable { zoom = f }, contentScale = ContentScale.FillWidth)
                        } else ListItem(headlineContent = { Text(f.name) }, leadingContent = { Icon(Icons.Default.PictureAsPdf, null) })
                    }
                }
                item {
                    ElevatedCard {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Grade & feedback", style = MaterialTheme.typography.titleMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(marks, { marks = it }, label = { Text("Marks" + (sub.maxMarks?.let { " / %.0f".format(it) } ?: "")) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                                OutlinedTextField(grade, { grade = it }, label = { Text("Grade") }, modifier = Modifier.weight(1f))
                            }
                            OutlinedTextField(feedback, { feedback = it }, label = { Text("Written feedback") }, minLines = 3, modifier = Modifier.fillMaxWidth())
                            Button({ vm.review(marks.toDoubleOrNull(), grade.ifBlank { null }, feedback.ifBlank { null }) {} }, Modifier.fillMaxWidth()) {
                                Icon(Icons.Default.Done, null); Spacer(Modifier.width(8.dp)); Text("Mark as reviewed")
                            }
                        }
                    }
                }
            }
        }
    }
    zoom?.let { f ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { zoom = null }) {
            var scale by remember { mutableFloatStateOf(1f) }
            Box(Modifier.fillMaxSize().clickable { zoom = null }) {
                AsyncImage("${AppInfo.API_BASE_URL}files/${f.id}/content", null, vm.imageLoader,
                    Modifier.fillMaxSize().pointerInputZoom { scale = (scale * it).coerceIn(1f, 5f) }.graphicsScale(scale), contentScale = ContentScale.Fit)
            }
        }
    }
}

private fun Modifier.pointerInputZoom(onZoom: (Float) -> Unit) = this.then(
    Modifier.pointerInput(Unit) { detectTransformGestures { _, _, z, _ -> onZoom(z) } },
)
private fun Modifier.graphicsScale(s: Float) = this.then(Modifier.graphicsLayer { scaleX = s; scaleY = s })

