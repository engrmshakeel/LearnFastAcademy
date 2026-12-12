package site.learnfastacademy.app.ui.assignments

import android.content.Context
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import coil.ImageLoader
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import site.learnfastacademy.app.core.network.Outcome
import site.learnfastacademy.app.data.local.PendingSubmissionEntity
import site.learnfastacademy.app.data.repository.AssignmentRepository
import site.learnfastacademy.app.data.repository.Cached
import site.learnfastacademy.app.data.repository.ContentRepository
import site.learnfastacademy.app.domain.model.*
import site.learnfastacademy.app.ui.academy.ActionViewModel
import site.learnfastacademy.app.ui.components.CachedLoader
import site.learnfastacademy.app.ui.components.Loader
import site.learnfastacademy.app.ui.components.Scope
import site.learnfastacademy.app.ui.navigation.*
import javax.inject.Inject

@HiltViewModel
class AssignmentListViewModel @Inject constructor(private val repo: AssignmentRepository) : ActionViewModel() {
    private val batchId = MutableStateFlow<Long?>(null)
    val list = CachedLoader(viewModelScope) { batchId.value?.let { repo.list(it) } ?: Outcome.Success(Cached(emptyList(), false)) }
    fun setBatch(id: Long?) { if (id != batchId.value) { batchId.value = id; list.refresh() } }
    fun delete(a: Assignment) = act("Deleted", { repo.delete(a.id) }) { list.refresh() }
}

/** A page picked for submission: from the built-in camera or the gallery/storage. */
data class DraftPage(val uri: Uri, val mime: String, val fromCamera: Boolean)

@HiltViewModel
class AssignmentDetailViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val repo: AssignmentRepository,
) : ActionViewModel() {
    val id = handle.toRoute<AssignmentDetailRoute>().id
    val assignment = CachedLoader(viewModelScope) { repo.get(id) }
    private val _mySubmission = MutableStateFlow<Submission?>(null)
    val mySubmission = _mySubmission.asStateFlow()
    val pending: StateFlow<PendingSubmissionEntity?> = repo.pendingFor(id).stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val pages = MutableStateFlow<List<DraftPage>>(emptyList())
    val note = MutableStateFlow("")

    init {
        viewModelScope.launch {
            assignment.state.mapNotNull { it.data?.mySubmissionId }.distinctUntilChanged().collect { sid ->
                (repo.submission(sid) as? Outcome.Success)?.let { _mySubmission.value = it.value }
            }
        }
        // refresh status once the background upload completes
        viewModelScope.launch { pending.map { it == null }.distinctUntilChanged().drop(1).filter { it }.collect { assignment.refresh() } }
    }

    fun addPages(new: List<DraftPage>) = pages.update { (it + new).take(30) }
    fun remove(i: Int) = pages.update { it.toMutableList().apply { removeAt(i) } }
    fun move(i: Int, delta: Int) = pages.update { l ->
        val j = (i + delta).coerceIn(0, l.lastIndex)
        l.toMutableList().apply { add(j, removeAt(i)) }
    }
    fun replace(i: Int, uri: Uri) = pages.update { l -> l.toMutableList().apply { this[i] = this[i].copy(uri = uri, mime = "image/jpeg") } }

    fun submit() {
        val a = assignment.state.value.data ?: return
        if (pages.value.isEmpty()) { say("Add at least one page or file."); return }
        viewModelScope.launch {
            repo.submit(a, note.value, pages.value.map { it.uri to it.mime })
            pages.value = emptyList()
            say("Submission saved — uploading in the background (works even if you go offline).")
        }
    }
    fun retry(localId: Long) = repo.retry(localId)
    fun discard(localId: Long) = viewModelScope.launch { repo.discard(localId) }
}

@HiltViewModel
class AssignmentEditorViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val repo: AssignmentRepository,
    private val content: ContentRepository,
) : ActionViewModel() {
    val editId = handle.toRoute<AssignmentEditorRoute>().id.takeIf { it > 0 }
    val existing = MutableStateFlow<Assignment?>(null)
    val materials = MutableStateFlow<List<Material>>(emptyList())

    init { editId?.let { id -> viewModelScope.launch { (repo.get(id) as? Outcome.Success)?.let { existing.value = it.value.data } } } }
    fun loadMaterials(batchId: Long?) = viewModelScope.launch {
        materials.value = batchId?.let { (content.materials(it) as? Outcome.Success)?.value?.data }.orEmpty()
    }

    fun save(scope: Scope, title: String, instructions: String?, dueAt: String, maxMarks: Double?, allowLate: Boolean, cite: Material?, page: Int?, done: () -> Unit) {
        val body = buildJsonObject {
            put("batch_id", scope.batch!!.id); put("subject_id", scope.subject?.id); put("chapter_id", scope.chapter?.id)
            put("title", title); put("instructions", instructions); put("due_at", dueAt); put("max_marks", maxMarks); put("allow_late", allowLate)
            put("citations", JsonArray(listOfNotNull(cite?.let { m -> buildJsonObject { put("material_id", m.id); put("book_title", m.title); put("author", m.author); put("page", page) } })))
        }
        act(if (editId == null) "Homework posted" else "Saved", { repo.save(editId, body) }) { done() }
    }
}

@HiltViewModel
class SubmissionsViewModel @Inject constructor(handle: SavedStateHandle, repo: AssignmentRepository) : ActionViewModel() {
    val route = handle.toRoute<SubmissionsRoute>()
    val rows = Loader(viewModelScope) { repo.statusTable(route.assignmentId) }
}

@HiltViewModel
class SubmissionReviewViewModel @Inject constructor(
    handle: SavedStateHandle,
    @ApplicationContext ctx: Context,
    client: OkHttpClient,
    private val repo: AssignmentRepository,
) : ActionViewModel() {
    val id = handle.toRoute<SubmissionReviewRoute>().id
    val submission = Loader(viewModelScope) { repo.submission(id) }
    /** Coil loader that sends the bearer token so submission images load from the hosting cloud. */
    val imageLoader: ImageLoader = ImageLoader.Builder(ctx).okHttpClient(client).crossfade(true).build()
    fun review(marks: Double?, grade: String?, feedback: String?, done: () -> Unit) =
        act("Marked as reviewed", { repo.review(id, marks, grade, feedback) }) { submission.set(it); done() }
}
