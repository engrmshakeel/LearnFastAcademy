package site.learnfastacademy.app.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import site.learnfastacademy.app.core.network.Outcome
import site.learnfastacademy.app.core.util.Dates
import site.learnfastacademy.app.core.util.Files
import site.learnfastacademy.app.data.local.TransferStatus
import site.learnfastacademy.app.data.repository.ContentRepository
import site.learnfastacademy.app.data.repository.TransferRepository
import site.learnfastacademy.app.domain.model.Material
import site.learnfastacademy.app.domain.model.VideoLesson
import site.learnfastacademy.app.ui.AppViewModel
import site.learnfastacademy.app.ui.academy.ActionViewModel
import site.learnfastacademy.app.ui.components.*
import site.learnfastacademy.app.ui.navigation.*
import site.learnfastacademy.app.ui.theme.LfaColors
import javax.inject.Inject

@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val content: ContentRepository,
    transfers: TransferRepository,
) : ActionViewModel() {
    private val batchId = MutableStateFlow<Long?>(null)
    val query = MutableStateFlow("")
    val materials = CachedLoader(viewModelScope) { batchId.value?.let { content.materials(it, query = query.value) } ?: Outcome.Success(site.learnfastacademy.app.data.repository.Cached(emptyList(), false)) }
    val videos = CachedLoader(viewModelScope) { batchId.value?.let { content.videos(it) } ?: Outcome.Success(site.learnfastacademy.app.data.repository.Cached(emptyList(), false)) }
    /** fileId → download status, for the offline badges */
    val downloaded = transfers.observeDownloads().map { l -> l.associate { it.fileId to it.status } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    fun setBatch(id: Long?) { if (batchId.value != id) { batchId.value = id; materials.refresh(); videos.refresh() } }
    fun search(q: String) { query.value = q; materials.refresh() }
    fun download(m: Material) = act("Saving “${m.title}” for offline reading", { content.downloadMaterial(m) })
    fun download(v: VideoLesson) = act("Download queued — see Offline downloads", { content.downloadVideo(v) })
    fun deleteMaterial(m: Material) = act("Deleted", { content.deleteMaterial(m.id) }) { materials.refresh() }
    fun deleteVideo(v: VideoLesson) = act("Deleted", { content.deleteVideo(v.id) }) { videos.refresh() }
}

@Composable
fun StudentLibraryTab(app: AppViewModel, nav: NavHostController) {
    val batch by app.selectedBatch.collectAsStateWithLifecycle()
    // v1.9: the header slides away while the list scrolls, so the list gets the whole screen
    CollapsingHeaderLayout(header = {
        TabHeader("Library", app, subtitle = "Books, notes and video lessons") {
            IconButton({ nav.navigate(DownloadsRoute) }) { Icon(Icons.Default.DownloadForOffline, "Offline downloads") }
        }
    }) {
        LfaTabs(listOf(TabSpec("Books", Icons.AutoMirrored.Filled.MenuBook), TabSpec("Videos", Icons.Default.OndemandVideo))) { page ->
            if (page == 0) MaterialsList(batch?.id, nav, isTeacher = false) else VideosList(batch?.id, nav, isTeacher = false)
        }
    }
}

@Composable
fun MaterialsList(batchId: Long?, nav: NavHostController, isTeacher: Boolean, onAdd: (() -> Unit)? = null, vm: LibraryViewModel = hiltViewModel()) {
    LaunchedEffect(batchId) { vm.setBatch(batchId) }
    val s by vm.materials.state.collectAsStateWithLifecycle()
    val dl by vm.downloaded.collectAsStateWithLifecycle()
    val q by vm.query.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    var confirm by remember { mutableStateOf<Material?>(null) }

    Scaffold(
        floatingActionButton = { onAdd?.let { ExtendedFloatingActionButton(onClick = it, icon = { Icon(Icons.Default.UploadFile, null) }, text = { Text("Upload PDF") }) } },
        snackbarHost = { SnackbarHost(snack) }, contentWindowInsets = WindowInsets(0),
    ) { pad ->
        Column(Modifier.padding(pad)) {
            OutlinedTextField(q, vm::search, placeholder = { Text("Search books & notes") }, leadingIcon = { Icon(Icons.Default.Search, null) },
                singleLine = true, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp))
            StateContent(s, vm.materials::refresh, emptyIcon = Icons.AutoMirrored.Filled.MenuBook, emptyTitle = "No books or notes yet",
                emptyMessage = if (isTeacher) "Upload PDFs of books and notes for this batch." else "Your teacher hasn't uploaded study material for this batch yet.") { list ->
                LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) {
                    list.groupBy { it.subjectName ?: "General" }.forEach { (subject, items) ->
                        item(key = "h$subject") { SectionHeader(subject) }
                        items(items, key = { it.id }) { m ->
                            val status = dl[m.fileId]
                            ListItem(
                                headlineContent = { Text(m.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                                supportingContent = {
                                    Text(listOfNotNull(
                                        m.kind.replaceFirstChar { it.uppercase() }, m.author, m.chapterTitle,
                                        m.pageCount?.let { "$it pages" }, Files.humanBytes(m.sizeBytes),
                                    ).joinToString(" · "), maxLines = 2)
                                },
                                leadingContent = { Icon(Icons.Default.PictureAsPdf, null, tint = LfaColors.Danger) },
                                trailingContent = {
                                    Row {
                                        when (status) {
                                            TransferStatus.DONE -> Icon(Icons.Default.OfflinePin, "Available offline", tint = LfaColors.Success)
                                            TransferStatus.RUNNING, TransferStatus.QUEUED -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                            else -> IconButton({ vm.download(m) }) { Icon(Icons.Default.Download, "Save offline") }
                                        }
                                        if (isTeacher) IconButton({ confirm = m }) { Icon(Icons.Default.DeleteOutline, "Delete") }
                                    }
                                },
                                modifier = Modifier.clickable { nav.navigate(PdfViewerRoute(m.id, 0)) },
                            )
                        }
                    }
                }
            }
        }
    }
    confirm?.let { m -> ConfirmDialog("Delete “${m.title}”?", "Students will lose access to this PDF. This cannot be undone.", onConfirm = { vm.deleteMaterial(m) }, onDismiss = { confirm = null }) }
}

@Composable
fun VideosList(batchId: Long?, nav: NavHostController, isTeacher: Boolean, onAdd: (() -> Unit)? = null, vm: LibraryViewModel = hiltViewModel()) {
    LaunchedEffect(batchId) { vm.setBatch(batchId) }
    val s by vm.videos.state.collectAsStateWithLifecycle()
    val dl by vm.downloaded.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    var confirm by remember { mutableStateOf<VideoLesson?>(null) }
    Scaffold(
        floatingActionButton = { onAdd?.let { ExtendedFloatingActionButton(onClick = it, icon = { Icon(Icons.Default.VideoCall, null) }, text = { Text("Upload video") }) } },
        snackbarHost = { SnackbarHost(snack) }, contentWindowInsets = WindowInsets(0),
    ) { pad ->
        StateContent(s, vm.videos::refresh, Modifier.padding(pad), emptyIcon = Icons.Default.OndemandVideo, emptyTitle = "No video lessons yet") { list ->
            LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) {
                list.groupBy { it.subjectName ?: "General" }.forEach { (subject, items) ->
                    item(key = "h$subject") { SectionHeader(subject) }
                    items(items, key = { it.id }) { v ->
                        val status = dl[v.fileId]
                        val progress = v.durationSec?.takeIf { it > 0 }?.let { v.myPositionSec.toFloat() / it }
                        ListItem(
                            headlineContent = { Text(v.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                            supportingContent = {
                                Column {
                                    Text(listOfNotNull(v.chapterTitle, v.durationSec?.let(Dates::duration), Files.humanBytes(v.sizeBytes),
                                        if (v.myCompleted) "✓ watched" else null).joinToString(" · "))
                                    if (progress != null && progress > 0.02f && !v.myCompleted) LinearProgressIndicator(progress = { progress }, Modifier.fillMaxWidth().padding(top = 4.dp))
                                }
                            },
                            leadingContent = { Icon(Icons.Default.PlayCircle, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary) },
                            trailingContent = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (!isTeacher && v.allowDownload) when (status) {
                                        TransferStatus.DONE -> Icon(Icons.Default.OfflinePin, "Downloaded", tint = LfaColors.Success)
                                        TransferStatus.RUNNING, TransferStatus.QUEUED, TransferStatus.WAITING_FOR_WIFI -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                        TransferStatus.PAUSED -> Icon(Icons.Default.PauseCircle, "Paused")
                                        else -> IconButton({ vm.download(v) }) { Icon(Icons.Default.Download, "Download") }
                                    }
                                    if (isTeacher) IconButton({ confirm = v }) { Icon(Icons.Default.DeleteOutline, "Delete") }
                                }
                            },
                            modifier = Modifier.clickable { nav.navigate(VideoPlayerRoute(v.id)) },
                        )
                    }
                }
            }
        }
    }
    confirm?.let { v -> ConfirmDialog("Delete “${v.title}”?", "The video file will be removed from learnfastacademy.site.", onConfirm = { vm.deleteVideo(v) }, onDismiss = { confirm = null }) }
}
