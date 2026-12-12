package site.learnfastacademy.app.ui.tests

import android.content.Context
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import site.learnfastacademy.app.core.network.AppError
import site.learnfastacademy.app.core.network.Outcome
import site.learnfastacademy.app.data.repository.Cached
import site.learnfastacademy.app.data.repository.TestRepository
import site.learnfastacademy.app.domain.model.*
import site.learnfastacademy.app.domain.usecase.ResultsPdfReport
import site.learnfastacademy.app.ui.academy.ActionViewModel
import site.learnfastacademy.app.ui.components.CachedLoader
import site.learnfastacademy.app.ui.components.Loader
import site.learnfastacademy.app.ui.components.Scope
import site.learnfastacademy.app.ui.navigation.*
import javax.inject.Inject

@HiltViewModel
class TestListViewModel @Inject constructor(private val repo: TestRepository) : ActionViewModel() {
    private val batchId = MutableStateFlow<Long?>(null)
    val list = CachedLoader(viewModelScope) { batchId.value?.let { repo.list(it) } ?: Outcome.Success(Cached(emptyList(), false)) }
    fun setBatch(id: Long?) { if (id != batchId.value) { batchId.value = id; list.refresh() } }

    /** v1.9: a new (unpublished) test for the class, then the CSV import screen opens for it. */
    fun createForImport(title: String, minutes: Int, open: (Long) -> Unit) {
        val b = batchId.value ?: return say("Choose a class first.")
        act(null, { repo.save(null, kotlinx.serialization.json.buildJsonObject {
            put("batch_id", kotlinx.serialization.json.JsonPrimitive(b)); put("title", kotlinx.serialization.json.JsonPrimitive(title.trim()))
            put("duration_min", kotlinx.serialization.json.JsonPrimitive(minutes))
        }) }) { list.refresh(); open(it.id) }
    }
}

@HiltViewModel
class TestEditorViewModel @Inject constructor(handle: SavedStateHandle, private val repo: TestRepository) : ActionViewModel() {
    private val _testId = MutableStateFlow(handle.toRoute<TestEditorRoute>().id.takeIf { it > 0 })
    val testId = _testId.asStateFlow()
    val test = MutableStateFlow<TestInfo?>(null)
    val questions = MutableStateFlow<List<Question>>(emptyList())

    init { reload() }

    fun reload() = viewModelScope.launch {
        val id = _testId.value ?: return@launch
        (repo.get(id) as? Outcome.Success)?.let { test.value = it.value }
        when (val q = repo.questions(id)) { is Outcome.Success -> questions.value = q.value; is Outcome.Failure -> say(q.error.message) }
    }

    fun saveSettings(scope: Scope, title: String, instructions: String?, duration: Int, negative: Boolean, negMarks: Double, pass: Double,
                     from: String?, until: String?, shuffle: Boolean, showAnswers: Boolean) {
        val body = buildJsonObject {
            put("batch_id", scope.batch!!.id); put("subject_id", scope.subject?.id); put("chapter_id", scope.chapter?.id)
            put("title", title); put("instructions", instructions); put("duration_min", duration)
            put("negative_marking", negative); put("negative_marks", negMarks); put("pass_percent", pass)
            put("available_from", from); put("available_until", until); put("shuffle_questions", shuffle); put("show_answers_after", showAnswers)
        }
        act("Test saved", { repo.save(_testId.value, body) }) { t -> _testId.value = t.id; test.value = t }
    }

    fun saveQuestion(q: Question) = act("Question saved", { repo.saveQuestion(_testId.value!!, q) }) { reload() }
    fun deleteQuestion(id: Long) = act("Question deleted", { repo.deleteQuestion(id) }) { reload() }
    fun setPublished(p: Boolean) = act(if (p) "Published — students can now see this test" else "Unpublished", { repo.setPublished(_testId.value!!, p) }) { test.value = it }
    fun exportQuestions(uri: Uri, format: String, answers: Boolean) = act("Exported", { repo.exportQuestions(_testId.value!!, format, answers, uri) })
    fun delete(done: () -> Unit) = act("Test deleted", { repo.delete(_testId.value!!) }) { done() }
}

@HiltViewModel
class ImportViewModel @Inject constructor(handle: SavedStateHandle, private val repo: TestRepository) : ActionViewModel() {
    val testId = handle.toRoute<ImportQuestionsRoute>().testId
    val report = MutableStateFlow<ImportReport?>(null)
    val busy = MutableStateFlow(false)
    var file: Uri? = null; private set
    var replace = false

    fun preview(uri: Uri) { file = uri; run(dryRun = true) }
    fun confirm() = run(dryRun = false)

    private fun run(dryRun: Boolean) = viewModelScope.launch {
        val f = file ?: return@launch
        busy.value = true
        when (val r = repo.importBank(testId, f, replace, dryRun)) {
            is Outcome.Success -> { report.value = r.value; if (!dryRun && r.value.imported > 0) say("Imported ${r.value.imported} questions") }
            is Outcome.Failure -> say(r.error.message)
        }
        busy.value = false
    }
}

@HiltViewModel
class TestResultsViewModel @Inject constructor(
    handle: SavedStateHandle,
    @ApplicationContext private val ctx: Context,
    private val repo: TestRepository,
    private val pdf: ResultsPdfReport,
) : ActionViewModel() {
    val testId = handle.toRoute<TestResultsRoute>().testId
    val results = Loader(viewModelScope) { repo.results(testId) }
    fun exportCsv(uri: Uri) = act("Results exported (CSV)", { repo.exportResultsCsv(testId, uri) })
    fun exportPdf(uri: Uri) = viewModelScope.launch {
        val r = results.state.value.data ?: return@launch
        runCatching { pdf.write(ctx, r, uri) }.onSuccess { say("PDF report saved") }.onFailure { say("Could not write PDF: ${it.message}") }
    }
}

/** Live exam state; the server's deadline is authoritative, the countdown is display only. */
data class ExamUi(
    val loading: Boolean = true,
    val error: AppError? = null,
    val session: AttemptSession? = null,
    val answers: Map<Long, SavedAnswer> = emptyMap(),
    val index: Int = 0,
    val remainingSec: Long = 0,
    val submitting: Boolean = false,
    val savedAt: Long? = null,
    val saveFailed: Boolean = false,
    val result: AttemptResult? = null,
)

@HiltViewModel
class ExamViewModel @Inject constructor(handle: SavedStateHandle, private val repo: TestRepository) : ActionViewModel() {
    private val testId = handle.toRoute<ExamRoute>().testId
    private val _ui = MutableStateFlow(ExamUi())
    val ui = _ui.asStateFlow()
    private var timer: Job? = null
    private var dirty = false
    private var deadlineElapsed = 0L // SystemClock-based, immune to phone clock changes

    init { start() }

    fun start() = viewModelScope.launch {
        _ui.update { it.copy(loading = true, error = null) }
        when (val r = repo.start(testId)) {
            is Outcome.Success -> {
                val s = r.value
                val local = repo.localDraft(s.attemptId).orEmpty().associateBy { it.questionId }
                val server = s.savedAnswers.associateBy { it.questionId }
                deadlineElapsed = android.os.SystemClock.elapsedRealtime() + s.remainingSec * 1000
                _ui.value = ExamUi(loading = false, session = s, answers = server + local, remainingSec = s.remainingSec)
                startTimer()
            }
            is Outcome.Failure -> _ui.update { it.copy(loading = false, error = r.error) }
        }
    }

    private fun startTimer() {
        timer?.cancel()
        timer = viewModelScope.launch {
            var tick = 0
            while (isActive) {
                val left = ((deadlineElapsed - android.os.SystemClock.elapsedRealtime()) / 1000).coerceAtLeast(0)
                _ui.update { it.copy(remainingSec = left) }
                if (left <= 0L) { submit(auto = true); break }
                if (++tick % 20 == 0 && dirty) autosave()   // autosave every ~20 s
                delay(1000)
            }
        }
    }

    private fun update(qid: Long, f: (SavedAnswer) -> SavedAnswer) {
        dirty = true
        _ui.update { s -> s.copy(answers = s.answers + (qid to f(s.answers[qid] ?: SavedAnswer(qid)))) }
    }
    fun select(qid: Long, option: Int) = update(qid) { it.copy(selectedIndex = if (it.selectedIndex == option) null else option) }
    fun text(qid: Long, t: String) = update(qid) { it.copy(answerText = t) }
    fun toggleReview(qid: Long) = update(qid) { it.copy(markedReview = !it.markedReview) }
    fun goTo(i: Int) { _ui.update { it.copy(index = i.coerceIn(0, (it.session?.questions?.size ?: 1) - 1)) }; if (dirty) autosave() }

    private fun autosave() = viewModelScope.launch {
        val s = _ui.value.session ?: return@launch
        dirty = false
        when (val r = repo.autosave(s.attemptId, _ui.value.answers.values.toList())) {
            is Outcome.Success -> _ui.update { it.copy(savedAt = System.currentTimeMillis(), saveFailed = false) }
            is Outcome.Failure -> {
                dirty = true
                if (r.error is AppError.Conflict) { timer?.cancel(); _ui.update { it.copy(error = r.error) } }
                else _ui.update { it.copy(saveFailed = true) } // offline: answers are safe locally, will retry
            }
        }
    }

    fun submit(auto: Boolean = false) = viewModelScope.launch {
        val s = _ui.value.session ?: return@launch
        if (_ui.value.submitting || _ui.value.result != null) return@launch
        _ui.update { it.copy(submitting = true) }
        when (val r = repo.submit(s.attemptId, _ui.value.answers.values.toList(), auto)) {
            is Outcome.Success -> { timer?.cancel(); _ui.update { it.copy(submitting = false, result = r.value) } }
            is Outcome.Failure -> {
                _ui.update { it.copy(submitting = false) }
                say(if (r.error.isRetryable) "Couldn't reach the server. Your answers are saved on this phone — tap Submit again when online." else r.error.message)
            }
        }
    }
}

@HiltViewModel
class AttemptReviewViewModel @Inject constructor(handle: SavedStateHandle, repo: TestRepository) : ActionViewModel() {
    val attemptId = handle.toRoute<AttemptReviewRoute>().attemptId
    val attempt = CachedLoader(viewModelScope) { repo.review(attemptId) }
}
