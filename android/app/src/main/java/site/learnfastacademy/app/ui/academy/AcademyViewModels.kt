package site.learnfastacademy.app.ui.academy

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import site.learnfastacademy.app.core.network.Outcome
import site.learnfastacademy.app.data.repository.AcademyRepository
import site.learnfastacademy.app.data.repository.InsightsRepository
import site.learnfastacademy.app.domain.model.*
import site.learnfastacademy.app.ui.components.CachedLoader
import site.learnfastacademy.app.ui.components.Loader
import site.learnfastacademy.app.ui.navigation.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

/** Shared helper: run an action, then refresh and surface a message. */
abstract class ActionViewModel : ViewModel() {
    private val _message = MutableStateFlow<String?>(null)
    val message = _message.asStateFlow()
    fun clearMessage() { _message.value = null }
    protected fun say(m: String) { _message.value = m }

    protected fun <T> act(ok: String?, call: suspend () -> Outcome<T>, after: (T) -> Unit = {}) = viewModelScope.launch {
        when (val r = call()) {
            is Outcome.Success -> { ok?.let(::say); after(r.value) }
            is Outcome.Failure -> say(r.error.message)
        }
    }
}

@HiltViewModel
class StructureViewModel @Inject constructor(private val repo: AcademyRepository, private val classes: site.learnfastacademy.app.data.repository.ClassRepository) : ActionViewModel() {
    /** v1.4: teachers the admin can choose as a subject's usual teacher (empty for teachers without admin access). */
    private val _teachers = MutableStateFlow<List<TeacherOption>>(emptyList())
    val teachers = _teachers.asStateFlow()
    init { viewModelScope.launch { (classes.teacherOptions() as? Outcome.Success)?.value?.let { _teachers.value = it } } }
    fun setTeacher(subjectId: Long, teacherId: Long?) = act("Teacher saved", { classes.setSubjectTeacher(subjectId, teacherId) }) { load(batchId) }
    private val _subjects = MutableStateFlow<List<Subject>>(emptyList())
    val subjects = _subjects.asStateFlow()
    private val _chapters = MutableStateFlow<Map<Long, List<Chapter>>>(emptyMap())
    val chapters = _chapters.asStateFlow()
    private var batchId: Long? = null

    fun load(batch: Long?) {
        batchId = batch ?: return
        viewModelScope.launch {
            (repo.subjects(batch) as? Outcome.Success)?.value?.data?.let { list ->
                _subjects.value = list
                list.forEach { s -> loadChapters(s.id) }
            }
        }
    }

    fun loadChapters(subjectId: Long) = viewModelScope.launch {
        (repo.chapters(subjectId) as? Outcome.Success)?.value?.data?.let { c -> _chapters.update { it + (subjectId to c) } }
    }

    fun addSubject(name: String, color: String?) = act("Subject added", { repo.createSubject(batchId!!, name, color) }) { load(batchId) }
    fun deleteSubject(id: Long) = act("Subject deleted", { repo.deleteSubject(id) }) { load(batchId) }
    fun addChapter(subjectId: Long, title: String, tags: List<String>) = act("Chapter added", { repo.createChapter(subjectId, title, tags) }) { loadChapters(subjectId) }
    fun deleteChapter(subjectId: Long, id: Long) = act("Chapter deleted", { repo.deleteChapter(id) }) { loadChapters(subjectId) }
    fun createBatch(name: String, grade: String?, slot: String?, days: String?, fee: Double?, location: String?, done: () -> Unit) =
        act("Batch created", { repo.createBatch(name, grade, slot, days, fee, location) }) { done() }
}

@HiltViewModel
class BatchDetailViewModel @Inject constructor(handle: SavedStateHandle, private val repo: AcademyRepository) : ActionViewModel() {
    val batchId = handle.toRoute<BatchDetailRoute>().batchId
    val members = Loader(viewModelScope) { repo.batchStudents(batchId) }
    val allStudents = Loader(viewModelScope) { repo.students() }
    fun add(ids: List<Long>) = act("Students added", { repo.addToBatch(batchId, ids) }) { members.set(it) }
    fun remove(id: Long) = act("Removed from batch", { repo.removeFromBatch(batchId, id) }) { members.refresh() }
}

@HiltViewModel
class ChapterViewModel @Inject constructor(handle: SavedStateHandle, repo: AcademyRepository) : ViewModel() {
    val route = handle.toRoute<ChapterRoute>()
    val content = CachedLoader(viewModelScope) { repo.chapterContent(route.chapterId) }
}

@HiltViewModel
class SessionsViewModel @Inject constructor(handle: SavedStateHandle, private val repo: AcademyRepository) : ActionViewModel() {
    val batchId = handle.toRoute<SessionsRoute>().batchId
    val sessions = CachedLoader(viewModelScope) { repo.sessions(batchId) }
    fun create(topic: String?, notes: String?, start: String?, end: String?, open: (ClassSession) -> Unit) {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        act("Session logged", { repo.createSession(batchId, today, start, end, topic, notes, null) }) { sessions.refresh(); open(it) }
    }
}

@HiltViewModel
class AttendanceViewModel @Inject constructor(handle: SavedStateHandle, private val repo: AcademyRepository) : ActionViewModel() {
    val route = handle.toRoute<AttendanceRoute>()
    val roster = Loader(viewModelScope) { repo.attendance(route.sessionId) }
    val marks = MutableStateFlow<Map<Long, String>>(emptyMap())

    init {
        viewModelScope.launch {
            roster.state.collect { s -> s.data?.let { rows -> if (marks.value.isEmpty()) marks.value = rows.associate { it.studentId to (it.status ?: "present") } } }
        }
    }

    fun set(studentId: Long, status: String) = marks.update { it + (studentId to status) }
    fun markAll(status: String) = marks.update { m -> m.mapValues { status } }
    fun save(done: () -> Unit) = act("Attendance saved", { repo.saveAttendance(route.sessionId, marks.value) }) { roster.set(it); done() }
}

@HiltViewModel
class StudentsViewModel @Inject constructor(private val repo: AcademyRepository) : ActionViewModel() {
    val students = Loader(viewModelScope) { repo.students() }
    private val _created = MutableStateFlow<User?>(null)
    val created = _created.asStateFlow()

    fun create(name: String, phone: String?, email: String?, roll: String?, guardian: String?, batchIds: List<Long>) =
        act(null, { repo.createStudent(name, phone, email, roll, guardian, batchIds) }) { _created.value = it; students.refresh() }

    // v2.1: full form, sign-in details shown once, delete for good
    fun create(f: StudentForm, after: () -> Unit) = act(null, { repo.createStudent(f) }) { _created.value = it; students.refresh(); after() }
    fun update(u: User, f: StudentForm, after: () -> Unit) = act("Saved", { repo.updateStudent(u.id, f) }) { students.refresh(); after() }

    fun resetPassword(u: User) = viewModelScope.launch {
        when (val r = repo.resetLogin(u.id)) {
            is Outcome.Success -> _created.value = u.copy(temporaryPassword = r.value.temporaryPassword, username = r.value.username ?: u.username, loginMessage = r.value.loginMessage)
            is Outcome.Failure -> say(r.error.message)
        }
    }
    fun dismissCreated() { _created.value = null }

    private val _deleting = MutableStateFlow<site.learnfastacademy.app.domain.model.StudentDeletePreview?>(null)
    val deleting = _deleting.asStateFlow()
    fun askDelete(u: User) = act(null, { repo.deletePreview(u.id) }) { _deleting.value = it }
    fun cancelDelete() { _deleting.value = null }
    fun delete(typed: String) {
        val p = _deleting.value ?: return
        act("${p.name} deleted", { repo.deleteStudent(p.id, typed) }) { _deleting.value = null; students.refresh() }
    }
}

@HiltViewModel
class FeesViewModel @Inject constructor(handle: SavedStateHandle, private val repo: InsightsRepository) : ActionViewModel() {
    val batchId = handle.toRoute<FeesRoute>().batchId
    val period = MutableStateFlow(SimpleDateFormat("yyyy-MM", Locale.US).format(Date()))
    val fees = Loader(viewModelScope) { repo.batchFees(batchId, period.value) }
    fun setPeriod(p: String) { period.value = p; fees.refresh() }
    fun mark(r: FeeRecord, status: String) =
        act("Fee marked $status", { repo.setFee(batchId, r.studentId!!, period.value, r.amount ?: r.expectedAmount ?: 0.0, status) }) { fees.refresh() }
}

@HiltViewModel
class MyRecordsViewModel @Inject constructor(academy: AcademyRepository, insights: InsightsRepository, api: site.learnfastacademy.app.data.remote.LfaApi) : ViewModel() {
    val attendance = CachedLoader(viewModelScope) { academy.myAttendance() }
    val fees = CachedLoader(viewModelScope) { insights.myFees() }
    /** v1.6 payment accounts for Fees & Payments (null while loading or offline). */
    val siteConfig = MutableStateFlow<site.learnfastacademy.app.domain.model.SiteConfig?>(null)
    init {
        viewModelScope.launch {
            (site.learnfastacademy.app.core.network.safeCall { api.siteConfig() } as? site.learnfastacademy.app.core.network.Outcome.Success)?.let { siteConfig.value = it.value }
        }
    }
}

