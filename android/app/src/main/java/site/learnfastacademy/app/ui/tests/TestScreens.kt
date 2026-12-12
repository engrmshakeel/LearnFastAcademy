package site.learnfastacademy.app.ui.tests

import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import kotlinx.coroutines.launch
import site.learnfastacademy.app.core.util.Dates
import site.learnfastacademy.app.domain.model.*
import site.learnfastacademy.app.ui.AppViewModel
import site.learnfastacademy.app.ui.components.*
import site.learnfastacademy.app.ui.navigation.*
import site.learnfastacademy.app.ui.theme.LfaColors
import java.util.Calendar

// ============================================================ list (both roles)
@Composable
fun TestsList(batchId: Long?, user: User, nav: NavHostController, vm: TestListViewModel = hiltViewModel()) {
    LaunchedEffect(batchId) { vm.setBatch(batchId) }
    val s by vm.list.state.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    LaunchedEffect(msg) { msg?.let { android.widget.Toast.makeText(ctx, it, android.widget.Toast.LENGTH_LONG).show(); vm.clearMessage() } }
    var fromCsv by remember { mutableStateOf(false) }
    Scaffold(floatingActionButton = {
        if (user.isTeacher) Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // v1.9: make a test straight from a CSV file on the phone
            SmallFloatingActionButton(onClick = { fromCsv = true }, containerColor = MaterialTheme.colorScheme.secondaryContainer) {
                Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.FileUpload, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("From CSV")
                }
            }
            ExtendedFloatingActionButton(onClick = { nav.navigate(TestEditorRoute()) }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("New test") })
        }
    }, contentWindowInsets = WindowInsets(0)) { pad ->
        StateContent(s, vm.list::refresh, Modifier.padding(pad), emptyIcon = Icons.Default.Quiz, emptyTitle = "No tests yet") { list ->
            LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) {
                items(list, key = { it.id }) { t ->
                    val done = t.myStatus == "submitted"
                    ListItem(
                        headlineContent = { Text(t.title) },
                        supportingContent = {
                            Text(listOfNotNull(t.subjectName, "${t.questionCount} Q · ${t.durationMin} min · %.0f marks".format(t.totalMarks),
                                t.availableFrom?.let { "opens ${Dates.pretty(it)}" }.takeIf { t.state == "upcoming" },
                                if (user.isTeacher) "${t.attemptCount} attempts" else t.myPercent?.let { "You scored %.0f%%".format(it) },
                            ).joinToString(" · "))
                        },
                        leadingContent = { Icon(if (done) Icons.Default.TaskAlt else Icons.Default.Quiz, null, tint = if (done) LfaColors.Success else MaterialTheme.colorScheme.primary) },
                        trailingContent = { StatusChip(if (done) "submitted" else t.state) },
                        modifier = Modifier.clickable {
                            when {
                                user.isTeacher -> nav.navigate(TestEditorRoute(t.id))
                                done && t.myAttemptId != null -> nav.navigate(AttemptReviewRoute(t.myAttemptId))
                                t.state == "open" -> nav.navigate(ExamRoute(t.id))
                            }
                        },
                    )
                }
            }
        }
    }
    if (fromCsv) CsvTestDialog(onDismiss = { fromCsv = false }) { title, minutes ->
        fromCsv = false
        vm.createForImport(title, minutes) { id -> nav.navigate(ImportQuestionsRoute(id)) }
    }
}

// ============================================================ teacher: test builder
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TestEditorScreen(app: AppViewModel, nav: NavHostController, vm: TestEditorViewModel = hiltViewModel()) {
    val testId by vm.testId.collectAsStateWithLifecycle()
    val test by vm.test.collectAsStateWithLifecycle()
    val questions by vm.questions.collectAsStateWithLifecycle()
    val batches by app.batches.collectAsStateWithLifecycle()
    val current by app.selectedBatch.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    LaunchedEffect(Unit) { vm.reload() }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf<Question?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var exportFmt by remember { mutableStateOf("csv") }
    var exportAnswers by remember { mutableStateOf(true) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { u -> u?.let { vm.exportQuestions(it, exportFmt, exportAnswers) } }

    Scaffold(
        topBar = { AppTopBar(test?.title ?: "New test", test?.let { "${it.questionCount} questions · ${if (it.isPublished) "Published" else "Draft"}" }, onBack = { nav.popBackStack() }) {
            if (testId != null) {
                var menu by remember { mutableStateOf(false) }
                IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "More") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text("Results & leaderboard") }, leadingIcon = { Icon(Icons.Default.Leaderboard, null) }, onClick = { menu = false; nav.navigate(TestResultsRoute(testId!!)) })
                    DropdownMenuItem(text = { Text("Import questions (CSV/JSON)") }, leadingIcon = { Icon(Icons.Default.FileUpload, null) }, onClick = { menu = false; nav.navigate(ImportQuestionsRoute(testId!!)) })
                    DropdownMenuItem(text = { Text("Export questions + answer key (CSV)") }, leadingIcon = { Icon(Icons.Default.FileDownload, null) },
                        onClick = { menu = false; exportFmt = "csv"; exportAnswers = true; exporter.launch("${test?.title ?: "test"}.csv") })
                    DropdownMenuItem(text = { Text("Export question paper only (CSV)") }, leadingIcon = { Icon(Icons.Default.FileDownload, null) },
                        onClick = { menu = false; exportFmt = "csv"; exportAnswers = false; exporter.launch("${test?.title ?: "test"}-paper.csv") })
                    DropdownMenuItem(text = { Text("Export as JSON") }, leadingIcon = { Icon(Icons.Default.DataObject, null) },
                        onClick = { menu = false; exportFmt = "json"; exportAnswers = true; exporter.launch("${test?.title ?: "test"}.json") })
                    DropdownMenuItem(text = { Text("Delete test") }, leadingIcon = { Icon(Icons.Default.DeleteForever, null) }, onClick = { menu = false; confirmDelete = true })
                }
            }
        } },
        snackbarHost = { SnackbarHost(snack) },
        floatingActionButton = { if (tab == 1 && testId != null) ExtendedFloatingActionButton(onClick = { editing = Question(body = "", options = listOf("", "", "", ""), correctIndex = 0) },
            icon = { Icon(Icons.Default.Add, null) }, text = { Text("Add question") }) },
    ) { pad ->
        Column(Modifier.padding(pad)) {
            TabRow(tab) {
                Tab(tab == 0, { tab = 0 }, text = { Text("Settings") })
                Tab(tab == 1, { if (testId != null) tab = 1 }, text = { Text("Questions (${questions.size})") }, enabled = testId != null)
            }
            if (tab == 0) TestSettingsForm(batches, current, test, onSave = vm::saveSettings, onPublish = vm::setPublished, canPublish = questions.isNotEmpty())
            else LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) {
                if (questions.isEmpty()) item { EmptyState(Icons.Default.Quiz, "No questions yet", "Add MCQs one by one, or import a whole bank from CSV/JSON.") {
                    nav.navigate(ImportQuestionsRoute(testId!!))
                } }
                itemsIndexed(questions, key = { _, q -> q.id }) { i, q ->
                    ListItem(
                        headlineContent = { Text("${i + 1}. ${q.body}", maxLines = 3) },
                        supportingContent = {
                            Text(if (q.qtype == "mcq") "Answer: ${('A' + (q.correctIndex ?: 0))}) ${q.options.getOrNull(q.correctIndex ?: 0).orEmpty()}" else "Answer: ${q.correctText}"
                                + " · %.1f mark(s)".format(q.marks) + (q.topicTag?.let { " · #$it" } ?: "") + (if (q.citations.isNotEmpty()) " · 📖 cited" else ""))
                        },
                        trailingContent = { IconButton({ vm.deleteQuestion(q.id) }) { Icon(Icons.Default.DeleteOutline, "Delete") } },
                        modifier = Modifier.clickable { editing = q },
                    )
                }
            }
        }
    }
    editing?.let { q -> QuestionEditorDialog(q, onDismiss = { editing = null }) { vm.saveQuestion(it); editing = null } }
    if (confirmDelete) ConfirmDialog("Delete this test?", "All questions and student attempts will be removed.", onConfirm = { vm.delete { nav.popBackStack() } }, onDismiss = { confirmDelete = false })
}

@Composable
private fun TestSettingsForm(
    batches: List<Batch>, current: Batch?, test: TestInfo?, canPublish: Boolean,
    onSave: (Scope, String, String?, Int, Boolean, Double, Double, String?, String?, Boolean, Boolean) -> Unit,
    onPublish: (Boolean) -> Unit,
) {
    var scope by remember(test?.id) { mutableStateOf(Scope(batch = batches.firstOrNull { it.id == test?.batchId } ?: current)) }
    var title by remember(test?.id) { mutableStateOf(test?.title.orEmpty()) }
    var instructions by remember(test?.id) { mutableStateOf(test?.instructions.orEmpty()) }
    var duration by remember(test?.id) { mutableStateOf((test?.durationMin ?: 30).toString()) }
    var negative by remember(test?.id) { mutableStateOf(test?.negativeMarking ?: false) }
    var negMarks by remember(test?.id) { mutableStateOf((test?.negativeMarks ?: 0.25).toString()) }
    var pass by remember(test?.id) { mutableStateOf((test?.passPercent ?: 40.0).toString()) }
    var from by remember(test?.id) { mutableStateOf(test?.availableFrom.orEmpty()) }
    var until by remember(test?.id) { mutableStateOf(test?.availableUntil.orEmpty()) }
    var shuffle by remember(test?.id) { mutableStateOf(test?.shuffleQuestions ?: false) }
    var showAnswers by remember(test?.id) { mutableStateOf(test?.showAnswersAfter ?: true) }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(title, { title = it }, label = { Text("Test title *") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(instructions, { instructions = it }, label = { Text("Instructions") }, minLines = 2, modifier = Modifier.fillMaxWidth())
        ScopePicker(batches, scope, { scope = it })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(duration, { duration = it.filter(Char::isDigit) }, label = { Text("Timer (minutes)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
            OutlinedTextField(pass, { pass = it }, label = { Text("Pass %") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(negative, { negative = it }); Spacer(Modifier.width(8.dp)); Text("Negative marking", Modifier.weight(1f))
            if (negative) OutlinedTextField(negMarks, { negMarks = it }, label = { Text("− per wrong") }, modifier = Modifier.width(120.dp))
        }
        DateTimeField("Opens at (optional)", from) { from = it }
        DateTimeField("Closes at (optional)", until) { until = it }
        Row(verticalAlignment = Alignment.CenterVertically) { Switch(shuffle, { shuffle = it }); Spacer(Modifier.width(8.dp)); Text("Shuffle question order per student") }
        Row(verticalAlignment = Alignment.CenterVertically) { Switch(showAnswers, { showAnswers = it }); Spacer(Modifier.width(8.dp)); Text("Show correct answers & explanations after submit") }
        Button({ onSave(scope, title.trim(), instructions.ifBlank { null }, duration.toIntOrNull() ?: 30, negative, negMarks.toDoubleOrNull() ?: 0.25,
            pass.toDoubleOrNull() ?: 40.0, from.ifBlank { null }, until.ifBlank { null }, shuffle, showAnswers) },
            enabled = title.isNotBlank() && scope.batch != null, modifier = Modifier.fillMaxWidth()) { Text(if (test == null) "Create test" else "Save settings") }
        if (test != null) {
            if (test.isPublished) OutlinedButton({ onPublish(false) }, Modifier.fillMaxWidth()) { Text("Unpublish") }
            else FilledTonalButton({ onPublish(true) }, Modifier.fillMaxWidth(), enabled = canPublish) { Icon(Icons.Default.Publish, null); Spacer(Modifier.width(6.dp)); Text("Publish to students") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DateTimeField(label: String, value: String, onChange: (String) -> Unit) {
    var pick by remember { mutableStateOf(false) }
    var time by remember { mutableStateOf(false) }
    var dateMs by remember { mutableLongStateOf(0L) }
    OutlinedCard(onClick = { pick = true }, modifier = Modifier.fillMaxWidth()) {
        ListItem(headlineContent = { Text(if (value.isBlank()) label else "$label: ${Dates.pretty(value)}") },
            leadingContent = { Icon(Icons.Default.Schedule, null) },
            trailingContent = { if (value.isNotBlank()) IconButton({ onChange("") }) { Icon(Icons.Default.Clear, "Clear") } })
    }
    if (pick) {
        val st = rememberDatePickerState()
        DatePickerDialog(onDismissRequest = { pick = false }, confirmButton = {
            TextButton({ dateMs = st.selectedDateMillis ?: return@TextButton; pick = false; time = true }) { Text("Next") }
        }) { DatePicker(st) }
    }
    if (time) {
        val ts = rememberTimePickerState(17, 0)
        AlertDialog(onDismissRequest = { time = false }, text = { TimePicker(ts) }, confirmButton = {
            TextButton({
                val c = Calendar.getInstance().apply { timeInMillis = dateMs; set(Calendar.HOUR_OF_DAY, ts.hour); set(Calendar.MINUTE, ts.minute); set(Calendar.SECOND, 0) }
                onChange(Dates.toServer(c.time)); time = false
            }) { Text("OK") }
        })
    }
}

@Composable
private fun QuestionEditorDialog(initial: Question, onDismiss: () -> Unit, onSave: (Question) -> Unit) {
    var q by remember { mutableStateOf(initial) }
    var page by remember { mutableStateOf(initial.citations.firstOrNull()?.page?.toString().orEmpty()) }
    var book by remember { mutableStateOf(initial.citations.firstOrNull()?.bookTitle.orEmpty()) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (initial.id == 0L) "New question" else "Edit question") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(q.qtype == "mcq", { q = q.copy(qtype = "mcq") }, SegmentedButtonDefaults.itemShape(0, 2)) { Text("MCQ") }
                SegmentedButton(q.qtype == "short", { q = q.copy(qtype = "short") }, SegmentedButtonDefaults.itemShape(1, 2)) { Text("Short answer") }
            }
            OutlinedTextField(q.body, { q = q.copy(body = it) }, label = { Text("Question *") }, minLines = 2)
            if (q.qtype == "mcq") {
                q.options.forEachIndexed { i, o ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(q.correctIndex == i, { q = q.copy(correctIndex = i) })
                        OutlinedTextField(o, { v -> q = q.copy(options = q.options.toMutableList().also { it[i] = v }) }, label = { Text("Option ${'A' + i}") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                }
                Row {
                    if (q.options.size < 6) TextButton({ q = q.copy(options = q.options + "") }) { Text("+ option") }
                    if (q.options.size > 2) TextButton({ q = q.copy(options = q.options.dropLast(1), correctIndex = (q.correctIndex ?: 0).coerceAtMost(q.options.size - 2)) }) { Text("− option") }
                }
                Text("Select the radio button of the correct option.", style = MaterialTheme.typography.labelSmall)
            } else {
                OutlinedTextField(q.correctText.orEmpty(), { q = q.copy(correctText = it) }, label = { Text("Accepted answer(s), separate with |") })
            }
            OutlinedTextField(q.marks.toString(), { q = q.copy(marks = it.toDoubleOrNull() ?: q.marks) }, label = { Text("Marks") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            OutlinedTextField(q.explanation.orEmpty(), { q = q.copy(explanation = it) }, label = { Text("Explanation (shown after submit)") }, minLines = 2)
            OutlinedTextField(q.topicTag.orEmpty(), { q = q.copy(topicTag = it) }, label = { Text("Topic tag (for weak-topic analysis)") }, singleLine = true)
            OutlinedTextField(book, { book = it }, label = { Text("Cited book title") }, singleLine = true)
            OutlinedTextField(page, { page = it.filter(Char::isDigit) }, label = { Text("Page") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        }
    }, confirmButton = {
        val valid = q.body.isNotBlank() && (if (q.qtype == "mcq") q.options.count { it.isNotBlank() } >= 2 && q.options.getOrNull(q.correctIndex ?: -1)?.isNotBlank() == true else !q.correctText.isNullOrBlank())
        TextButton({
            val cite = initial.citations.firstOrNull()
            val citations = if (book.isBlank()) emptyList() else listOf(Citation(materialId = cite?.materialId, bookTitle = book.trim(), page = page.toIntOrNull()))
            onSave(q.copy(options = if (q.qtype == "mcq") q.options.filter { it.isNotBlank() } else emptyList(), citations = citations))
        }, enabled = valid) { Text("Save") }
    }, dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}

/** v1.9: title and time for a test whose questions come from a CSV file. */
@Composable
private fun CsvTestDialog(onDismiss: () -> Unit, onCreate: (String, Int) -> Unit) {
    var title by remember { mutableStateOf("") }
    var minutes by remember { mutableStateOf("30") }
    AlertDialog(onDismissRequest = onDismiss, icon = { Icon(Icons.Default.FileUpload, null) }, title = { Text("New test from a CSV file") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Name the test, then choose the CSV file on this phone. You can check every question before it is saved; the test stays unpublished until you publish it.",
                    style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(title, { title = it }, label = { Text("Test title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(minutes, { minutes = it.filter(Char::isDigit).take(3) }, label = { Text("Time (minutes)") }, singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number), modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { Button({ onCreate(title, minutes.toIntOrNull()?.coerceIn(1, 600) ?: 30) }, enabled = title.trim().length >= 2) { Text("Next: choose CSV") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}

// ============================================================ bulk import
private const val CSV_TEMPLATE = "type,question,option_a,option_b,option_c,option_d,option_e,correct,marks,explanation,topic,book_title,page\n" +
    "mcq,What is the SI unit of force?,Joule,Newton,Watt,Pascal,,B,1,Force is measured in newtons (N).,units,Physics 9 (PTB),45\n" +
    "short,Chemical symbol of sodium?,,,,,,Na,1,From Latin natrium.,elements,,\n"

@Composable
fun ImportQuestionsScreen(onBack: () -> Unit, vm: ImportViewModel = hiltViewModel()) {
    val ctx = LocalContext.current
    val report by vm.report.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    var replace by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> u?.let { vm.replace = replace; vm.preview(it) } }
    val template = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { u ->
        u?.let { ctx.contentResolver.openOutputStream(it)?.use { o -> o.write(CSV_TEMPLATE.toByteArray()) } }
    }
    Scaffold(topBar = { AppTopBar("Import question bank", onBack = onBack) }, snackbarHost = { SnackbarHost(snack) }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Text("Upload a CSV (Excel → Save as CSV UTF-8) or JSON file. Columns: type, question, option_a…option_e, correct (A–E or text), marks, explanation, topic, book_title, page.",
                    style = MaterialTheme.typography.bodyMedium)
            }
            item { OutlinedButton({ template.launch("lfa-question-template.csv") }) { Icon(Icons.Default.Description, null); Spacer(Modifier.width(6.dp)); Text("Download CSV template") } }
            item { Row(verticalAlignment = Alignment.CenterVertically) { Switch(replace, { replace = it }); Spacer(Modifier.width(8.dp)); Text("Replace existing questions (otherwise append)") } }
            item {
                Button({ picker.launch(arrayOf("text/*", "application/json", "text/csv", "text/comma-separated-values", "application/csv", "application/vnd.ms-excel", "application/octet-stream")) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.FileOpen, null); Spacer(Modifier.width(6.dp)); Text("Choose file & validate")
                }
            }
            if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            report?.let { r ->
                item {
                    ElevatedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Text(if (r.imported > 0) "✓ Imported ${r.imported} questions" else "Validation preview", style = MaterialTheme.typography.titleMedium)
                            Text("${r.validCount} valid · ${r.errorCount} with errors", color = if (r.errorCount > 0) MaterialTheme.colorScheme.error else LfaColors.Success)
                            if (r.errorCount > 0) Text("Fix the rows below in your file and choose it again. Nothing is imported until all rows are valid.", style = MaterialTheme.typography.bodySmall)
                            else if (r.imported == 0) Button({ vm.replace = replace; vm.confirm() }, enabled = !busy, modifier = Modifier.padding(top = 8.dp)) { Text("Import ${r.validCount} questions") }
                        }
                    }
                }
                items(r.errors) { e -> ListItem(headlineContent = { Text("Row ${e.row}") }, supportingContent = { Text(e.message) }, leadingContent = { Icon(Icons.Default.Error, null, tint = MaterialTheme.colorScheme.error) }) }
                if (r.preview.isNotEmpty()) item { SectionHeader("Preview (first ${r.preview.size})", Modifier.padding(0.dp)) }
                items(r.preview) { q ->
                    ListItem(headlineContent = { Text(q.body) }, supportingContent = {
                        Text(if (q.qtype == "mcq") q.options.mapIndexed { i, o -> (if (i == q.correctIndex) "✓ " else "") + "${'A' + i}) $o" }.joinToString("  ") else "Answer: ${q.correctText}")
                    })
                }
            }
        }
    }
}

// ============================================================ teacher: results
@Composable
fun TestResultsScreen(nav: NavHostController, vm: TestResultsViewModel = hiltViewModel()) {
    val s by vm.results.state.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    val csv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { u -> u?.let(vm::exportCsv) }
    val pdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { u -> u?.let(vm::exportPdf) }
    Scaffold(topBar = { AppTopBar("Results", s.data?.test?.title, onBack = { nav.popBackStack() }) {
        IconButton({ csv.launch("${s.data?.test?.title ?: "results"}-results.csv") }) { Icon(Icons.Default.TableView, "Export CSV") }
        IconButton({ pdf.launch("${s.data?.test?.title ?: "results"}-report.pdf") }) { Icon(Icons.Default.PictureAsPdf, "Export PDF report") }
    } }, snackbarHost = { SnackbarHost(snack) }) { pad ->
        StateContent(s, vm.results::refresh, Modifier.padding(pad), isEmpty = { it.attempts.isEmpty() && it.notAttempted.isEmpty() }) { r ->
            LazyColumn {
                if (r.attempts.isNotEmpty()) item {
                    Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatTile("Average", "%.0f%%".format(r.attempts.map { it.percent }.average()), Modifier.weight(1f))
                        StatTile("Pass rate", "%.0f%%".format(r.attempts.count { it.passed } * 100.0 / r.attempts.size), Modifier.weight(1f))
                        StatTile("Attempted", "${r.attempts.size}/${r.attempts.size + r.notAttempted.size}", Modifier.weight(1f))
                    }
                }
                items(r.attempts, key = { it.attemptId }) { a ->
                    ListItem(
                        headlineContent = { Text("#${a.rankInTest ?: "-"}  ${a.name}") },
                        supportingContent = { Text("%.1f/%.0f · %.0f%% · ✓%d ✗%d – %d · %s".format(a.score, a.maxScore, a.percent, a.correct, a.wrong, a.skipped, Dates.duration(a.timeTakenSec))
                            + if (a.autoSubmitted) " · auto-submitted" else "") },
                        trailingContent = { StatusChip(if (a.passed) "PASS" else "FAIL") },
                        modifier = Modifier.clickable { nav.navigate(AttemptReviewRoute(a.attemptId)) },
                    )
                }
                if (r.notAttempted.isNotEmpty()) {
                    item { SectionHeader("Not attempted (${r.notAttempted.size})") }
                    items(r.notAttempted) { o -> ListItem(headlineContent = { Text(o["name"]?.toString()?.trim('"').orEmpty()) }) }
                }
            }
        }
    }
}

// ============================================================ student: exam interface
@Composable
fun ExamScreen(nav: NavHostController, vm: ExamViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    val activity = LocalContext.current as android.app.Activity
    var confirmSubmit by remember { mutableStateOf(false) }
    var confirmExit by remember { mutableStateOf(false) }
    var palette by remember { mutableStateOf(false) }

    // Distraction-free: keep screen on, block screenshots of the paper
    DisposableEffect(Unit) {
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or WindowManager.LayoutParams.FLAG_SECURE) }
    }
    LaunchedEffect(ui.result) { ui.result?.let { nav.navigate(AttemptReviewRoute(it.attemptId)) { popUpTo<ExamRoute> { inclusive = true } } } }
    BackHandler(enabled = ui.session != null && ui.result == null) { confirmExit = true }

    val s = ui.session
    when {
        ui.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        ui.error != null && s == null -> Scaffold(topBar = { AppTopBar("Test", onBack = { nav.popBackStack() }) }) { p -> Box(Modifier.padding(p)) { ErrorState(ui.error!!) { vm.start() } } }
        ui.error != null -> AlertDialog(onDismissRequest = {}, title = { Text("Test ended") }, text = { Text(ui.error!!.message) },
            confirmButton = { TextButton({ nav.popBackStack() }) { Text("OK") } })
        s != null -> {
            val q = s.questions[ui.index]
            val ans = ui.answers[q.id]
            val answered = ui.answers.values.count { it.selectedIndex != null || !it.answerText.isNullOrBlank() }
            val low = ui.remainingSec <= 60
            Scaffold(
                topBar = {
                    Surface(tonalElevation = 3.dp) {
                        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(s.test.title, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                                Text("$answered/${s.questions.size} answered" + when {
                                    ui.saveFailed -> " · saved on phone (offline)"
                                    ui.savedAt != null -> " · saved"
                                    else -> ""
                                }, style = MaterialTheme.typography.labelSmall)
                            }
                            Surface(color = if (low) LfaColors.Danger else MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.small) {
                                Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Timer, null, Modifier.size(18.dp), tint = if (low) Color.White else MaterialTheme.colorScheme.onPrimaryContainer)
                                    Spacer(Modifier.width(4.dp))
                                    Text(Dates.duration(ui.remainingSec.toInt()), fontWeight = FontWeight.Bold, color = if (low) Color.White else MaterialTheme.colorScheme.onPrimaryContainer)
                                }
                            }
                            IconButton({ palette = true }) { Icon(Icons.Default.GridView, "Question palette") }
                        }
                    }
                },
                bottomBar = {
                    Surface(tonalElevation = 3.dp) {
                        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton({ vm.goTo(ui.index - 1) }, enabled = ui.index > 0) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) }
                            Spacer(Modifier.width(8.dp))
                            FilterChip(ans?.markedReview == true, { vm.toggleReview(q.id) }, label = { Text("Review later") }, leadingIcon = { Icon(Icons.Default.Flag, null, Modifier.size(18.dp)) })
                            Spacer(Modifier.weight(1f))
                            if (ui.index < s.questions.lastIndex) Button({ vm.goTo(ui.index + 1) }) { Text("Next"); Icon(Icons.AutoMirrored.Filled.ArrowForward, null) }
                            else Button({ confirmSubmit = true }, enabled = !ui.submitting) { Text(if (ui.submitting) "Submitting…" else "Submit") }
                        }
                    }
                },
                snackbarHost = { SnackbarHost(snack) },
            ) { pad ->
                Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Question ${ui.index + 1} of ${s.questions.size} · %.1f mark(s)".format(q.marks) + if (s.test.negativeMarking && q.qtype == "mcq") " · −%.2f if wrong".format(s.test.negativeMarks) else "",
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Text(q.body, style = MaterialTheme.typography.titleMedium)
                    if (q.qtype == "mcq") q.options.forEachIndexed { i, o ->
                        val sel = ans?.selectedIndex == i
                        OutlinedCard(onClick = { vm.select(q.id, i) }, border = BorderStroke(if (sel) 2.dp else 1.dp, if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                            colors = CardDefaults.outlinedCardColors(containerColor = if (sel) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface),
                            modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("${'A' + i}", fontWeight = FontWeight.Bold, modifier = Modifier.width(28.dp)); Text(o)
                            }
                        }
                    } else OutlinedTextField(ans?.answerText.orEmpty(), { vm.text(q.id, it) }, label = { Text("Your answer") }, modifier = Modifier.fillMaxWidth())
                    if (q.qtype == "mcq" && ans?.selectedIndex != null) TextButton({ vm.select(q.id, ans.selectedIndex) }) { Text("Clear selection") }
                }
            }
            if (palette) AlertDialog(onDismissRequest = { palette = false }, title = { Text("Questions") }, text = {
                Column {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Legend(MaterialTheme.colorScheme.primary, "Answered"); Legend(LfaColors.Warning, "Review"); Legend(MaterialTheme.colorScheme.outline, "Not answered")
                    }
                    Spacer(Modifier.height(8.dp))
                    LazyVerticalGrid(GridCells.Adaptive(48.dp), Modifier.heightIn(max = 360.dp)) {
                        items(s.questions.indices.toList()) { i ->
                            val a = ui.answers[s.questions[i].id]
                            val done = a?.selectedIndex != null || !a?.answerText.isNullOrBlank()
                            val color = when { a?.markedReview == true -> LfaColors.Warning; done -> MaterialTheme.colorScheme.primary; else -> MaterialTheme.colorScheme.outline }
                            Surface(onClick = { vm.goTo(i); palette = false }, color = color.copy(alpha = if (done || a?.markedReview == true) 1f else 0.15f), shape = MaterialTheme.shapes.small,
                                modifier = Modifier.padding(4.dp).size(44.dp), border = if (i == ui.index) BorderStroke(2.dp, MaterialTheme.colorScheme.onSurface) else null) {
                                Box(contentAlignment = Alignment.Center) { Text("${i + 1}", color = if (done || a?.markedReview == true) Color.White else MaterialTheme.colorScheme.onSurface) }
                            }
                        }
                    }
                }
            }, confirmButton = { TextButton({ palette = false; confirmSubmit = true }) { Text("Submit test") } })
            if (confirmSubmit) {
                val flagged = ui.answers.values.count { it.markedReview }
                ConfirmDialog("Submit test?", "Answered $answered of ${s.questions.size}." + (if (flagged > 0) " $flagged marked for review." else "") + " You can't change answers after submitting.",
                    "Submit", { vm.submit() }, { confirmSubmit = false })
            }
            if (confirmExit) ConfirmDialog("Leave the test?", "The timer keeps running on the server. Your answers are saved — reopen the test before time runs out to continue.",
                "Leave", { nav.popBackStack() }, { confirmExit = false })
        }
    }
}

@Composable
private fun Legend(c: Color, label: String) = Row(verticalAlignment = Alignment.CenterVertically) {
    Surface(color = c, shape = MaterialTheme.shapes.extraSmall, modifier = Modifier.size(12.dp)) {}; Spacer(Modifier.width(4.dp)); Text(label, style = MaterialTheme.typography.labelSmall)
}

// ============================================================ per-question review
@Composable
fun AttemptReviewScreen(nav: NavHostController, vm: AttemptReviewViewModel = hiltViewModel()) {
    val s by vm.attempt.state.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    Scaffold(topBar = { AppTopBar(s.data?.test?.title ?: "Result", "Answer review", onBack = { nav.popBackStack() }) {
        s.data?.let { a -> IconButton({ nav.navigate(LeaderboardRoute(a.testId)) }) { Icon(Icons.Default.Leaderboard, "Test leaderboard") } }
    } }, snackbarHost = { SnackbarHost(snack) }) { pad ->
        StateContent(s, vm.attempt::refresh, Modifier.padding(pad), isEmpty = { false }) { a ->
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    ElevatedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("%.0f%%".format(a.percent), style = MaterialTheme.typography.displayMedium, color = if (a.passed) LfaColors.Success else LfaColors.Danger)
                            Text("%.1f / %.0f marks · %s".format(a.score, a.maxScore, if (a.passed) "PASSED" else "Needs improvement"))
                            Text("Rank #${a.rankInTest ?: "-"} of ${a.participants} · +${a.xp} XP · ${Dates.duration(a.timeTakenSec)}", style = MaterialTheme.typography.labelLarge)
                            Text("✓ ${a.correct} correct   ✗ ${a.wrong} wrong   – ${a.skipped} skipped" + if (a.autoSubmitted) "\nAuto-submitted when time ran out" else "",
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (!a.answersRevealed) item { Text("Your teacher will share the answer key later.", style = MaterialTheme.typography.bodyMedium) }
                itemsIndexed(a.questions) { i, q ->
                    val tint = when (q.isCorrect) { true -> LfaColors.Success; false -> LfaColors.Danger; null -> Color.Gray }
                    OutlinedCard(Modifier.fillMaxWidth(), border = BorderStroke(1.dp, tint.copy(alpha = 0.5f))) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(when (q.isCorrect) { true -> Icons.Default.CheckCircle; false -> Icons.Default.Cancel; null -> Icons.Default.RemoveCircleOutline }, null, tint = tint)
                                Spacer(Modifier.width(6.dp))
                                Text("Q${i + 1} · %+.2f".format(q.marksAwarded), style = MaterialTheme.typography.labelLarge, color = tint)
                            }
                            Text(q.body, style = MaterialTheme.typography.titleSmall)
                            if (q.qtype == "mcq") q.options.forEachIndexed { oi, o ->
                                val mark = when { oi == q.correctIndex -> "✓ "; oi == q.selectedIndex -> "✗ "; else -> "   " }
                                Text("$mark${'A' + oi}) $o", color = when { oi == q.correctIndex -> LfaColors.Success; oi == q.selectedIndex -> LfaColors.Danger; else -> MaterialTheme.colorScheme.onSurface },
                                    fontWeight = if (oi == q.correctIndex || oi == q.selectedIndex) FontWeight.SemiBold else FontWeight.Normal)
                            } else {
                                Text("Your answer: ${q.answerText ?: "—"}")
                                q.correctText?.let { Text("Accepted: ${it.replace("|", " / ")}", color = LfaColors.Success) }
                            }
                            q.explanation?.let { Text("💡 $it", style = MaterialTheme.typography.bodyMedium) }
                            CitationList(q.citations) { c -> nav.openCitation(c) { m -> scope.launch { snack.showSnackbar(m) } } }
                        }
                    }
                }
            }
        }
    }
}

