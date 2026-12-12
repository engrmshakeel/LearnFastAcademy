package site.learnfastacademy.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import site.learnfastacademy.app.core.network.getOrNull
import site.learnfastacademy.app.data.repository.AcademyRepository
import site.learnfastacademy.app.domain.model.Batch
import site.learnfastacademy.app.domain.model.Chapter
import site.learnfastacademy.app.domain.model.Subject
import javax.inject.Inject

@HiltViewModel
class ScopeViewModel @Inject constructor(private val repo: AcademyRepository) : ViewModel() {
    private val _subjects = MutableStateFlow<List<Subject>>(emptyList())
    val subjects = _subjects.asStateFlow()
    private val _chapters = MutableStateFlow<List<Chapter>>(emptyList())
    val chapters = _chapters.asStateFlow()

    fun loadSubjects(batchId: Long?) = viewModelScope.launch {
        _subjects.value = batchId?.let { repo.subjects(it).getOrNull()?.data }.orEmpty()
        _chapters.value = emptyList()
    }

    fun loadChapters(subjectId: Long?) = viewModelScope.launch {
        _chapters.value = subjectId?.let { repo.chapters(it).getOrNull()?.data }.orEmpty()
    }
}

/** Batch → Subject → Chapter selection used by every teacher upload/creation form. */
data class Scope(val batch: Batch? = null, val subject: Subject? = null, val chapter: Chapter? = null)

@Composable
fun ScopePicker(batches: List<Batch>, scope: Scope, onChange: (Scope) -> Unit, vm: ScopeViewModel = hiltViewModel()) {
    val subjects by vm.subjects.collectAsStateWithLifecycle()
    val chapters by vm.chapters.collectAsStateWithLifecycle()
    LaunchedEffect(scope.batch?.id) { vm.loadSubjects(scope.batch?.id) }
    LaunchedEffect(scope.subject?.id) { vm.loadChapters(scope.subject?.id) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        DropdownField("Batch *", batches, scope.batch, { it.name }, { onChange(Scope(batch = it)) }, allowNone = false)
        DropdownField("Subject", subjects, scope.subject, { it.name }, { onChange(scope.copy(subject = it, chapter = null)) })
        DropdownField("Chapter", chapters, scope.chapter, { "${it.seq}. ${it.title}" }, { onChange(scope.copy(chapter = it)) })
    }
}
