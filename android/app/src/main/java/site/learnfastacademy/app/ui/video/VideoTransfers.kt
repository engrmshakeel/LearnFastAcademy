package site.learnfastacademy.app.ui.video

import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import site.learnfastacademy.app.core.storage.SettingsStore
import site.learnfastacademy.app.core.util.Files
import site.learnfastacademy.app.data.local.TransferStatus
import site.learnfastacademy.app.data.repository.ContentRepository
import site.learnfastacademy.app.data.repository.TransferRepository
import site.learnfastacademy.app.domain.model.Material
import site.learnfastacademy.app.core.network.getOrNull
import site.learnfastacademy.app.ui.AppViewModel
import site.learnfastacademy.app.ui.academy.ActionViewModel
import site.learnfastacademy.app.ui.components.*
import site.learnfastacademy.app.ui.navigation.PdfViewerRoute
import site.learnfastacademy.app.ui.navigation.VideoPlayerRoute
import javax.inject.Inject

data class VideoProbe(val name: String, val size: Long, val mime: String, val durationSec: Int?, val width: Int?, val height: Int?, val bitrate: Long?) {
    /** Compression / quality guidance for slow home-tuition internet. */
    val warnings: List<String> get() = buildList {
        if (mime !in listOf("video/mp4", "video/quicktime", "video/webm", "video/3gpp", "video/x-matroska")) add("Unsupported format ($mime). Please export as MP4 (H.264 + AAC).")
        if (mime != "video/mp4") add("MP4 plays on every phone; other formats may fail on older devices.")
        if ((height ?: 0) > 720) add("This is ${height}p. 720p is plenty for lessons and is 2–3× smaller for students to stream/download.")
        if ((bitrate ?: 0) > 2_500_000) add("High bitrate (${bitrate!! / 1000} kbps). Aim for ~1,000–1,500 kbps at 720p.")
        if (size > 1024L * 1024 * 1024) add("Over 1 GB — consider splitting into shorter parts (10–20 min each).")
    }
    val blocking get() = size > 2L * 1024 * 1024 * 1024 || !mime.startsWith("video/")
}

@HiltViewModel
class VideoUploadViewModel @Inject constructor(
    private val transfers: TransferRepository,
    private val content: ContentRepository,
) : ActionViewModel() {
    val materials = kotlinx.coroutines.flow.MutableStateFlow<List<Material>>(emptyList())
    fun loadMaterials(batchId: Long?) = viewModelScope.launch { materials.value = batchId?.let { content.materials(it).getOrNull()?.data }.orEmpty() }

    fun upload(uri: Uri, probe: VideoProbe, scope: Scope, title: String, description: String?, markers: List<Pair<String, Int>>,
               citeMaterial: Material?, citePage: Int?, allowDownload: Boolean, done: () -> Unit) {
        val body = buildJsonObject {
            put("batch_id", scope.batch!!.id); put("subject_id", scope.subject?.id); put("chapter_id", scope.chapter?.id)
            put("title", title); put("description", description); put("allow_download", allowDownload)
            put("duration_sec", probe.durationSec); put("width", probe.width); put("height", probe.height)
            put("markers", JsonArray(markers.map { (t, s) -> buildJsonObject { put("title", t); put("position_sec", s) } }))
            if (citeMaterial != null) put("citations", JsonArray(listOf(buildJsonObject {
                put("material_id", citeMaterial.id); put("book_title", citeMaterial.title); put("author", citeMaterial.author); put("page", citePage)
            })))
        }
        act("Upload started — you can leave this screen", { transfers.enqueueUpload(uri, "video", "videos", body) }) { done() }
    }
}

private fun parseTime(s: String): Int? {
    val parts = s.trim().split(':').map { it.toIntOrNull() ?: return null }
    return when (parts.size) { 1 -> parts[0]; 2 -> parts[0] * 60 + parts[1]; 3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]; else -> null }
}

/** Teacher: upload an MP4 lecture to learnfastacademy.site with chapters + book citation. */
@Composable
fun VideoUploadScreen(app: AppViewModel, onBack: () -> Unit, onOpenUploads: () -> Unit, vm: VideoUploadViewModel = hiltViewModel()) {
    val ctx = LocalContext.current
    val batches by app.batches.collectAsStateWithLifecycle()
    val current by app.selectedBatch.collectAsStateWithLifecycle()
    val materials by vm.materials.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    var uri by remember { mutableStateOf<Uri?>(null) }
    var probe by remember { mutableStateOf<VideoProbe?>(null) }
    var scope by remember { mutableStateOf(Scope(batch = current)) }
    var title by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    var allowDownload by remember { mutableStateOf(true) }
    val markers = remember { mutableStateListOf<Pair<String, Int>>() }
    var markerTitle by remember { mutableStateOf("") }
    var markerTime by remember { mutableStateOf("") }
    var citeMaterial by remember { mutableStateOf<Material?>(null) }
    var citePage by remember { mutableStateOf("") }
    LaunchedEffect(scope.batch?.id) { vm.loadMaterials(scope.batch?.id) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u == null) return@rememberLauncherForActivityResult
        uri = u
        val cr = ctx.contentResolver
        val name = Files.displayName(cr, u)
        val mmr = MediaMetadataRetriever()
        probe = runCatching {
            mmr.setDataSource(ctx, u)
            VideoProbe(name, Files.size(cr, u), Files.mime(cr, u, name),
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.div(1000)?.toInt(),
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull(),
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull(),
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull())
        }.getOrElse { VideoProbe(name, Files.size(cr, u), Files.mime(cr, u, name), null, null, null, null) }
        runCatching { mmr.release() }
        if (title.isBlank()) title = name.substringBeforeLast('.')
    }

    Scaffold(topBar = { AppTopBar("Upload video lesson", onBack = onBack) { IconButton(onOpenUploads) { Icon(Icons.Default.CloudUpload, "Upload queue") } } },
        snackbarHost = { SnackbarHost(snack) }) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedCard(onClick = { picker.launch(arrayOf("video/*")) }, modifier = Modifier.fillMaxWidth()) {
                ListItem(
                    headlineContent = { Text(probe?.name ?: "Choose video (MP4 recommended)") },
                    supportingContent = {
                        Text(probe?.let { p -> listOfNotNull(Files.humanBytes(p.size), p.durationSec?.let(site.learnfastacademy.app.core.util.Dates::duration),
                            if (p.width != null) "${p.width}×${p.height}" else null).joinToString(" · ") } ?: "Max 2 GB. Uploads resume automatically if the connection drops.")
                    },
                    leadingContent = { Icon(Icons.Default.VideoFile, null) },
                )
            }
            probe?.warnings?.forEach { w ->
                Row(verticalAlignment = Alignment.Top) { Icon(Icons.Default.Info, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.secondary); Spacer(Modifier.width(6.dp)); Text(w, style = MaterialTheme.typography.bodySmall) }
            }
            OutlinedTextField(title, { title = it }, label = { Text("Title *") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(desc, { desc = it }, label = { Text("Description") }, minLines = 2, modifier = Modifier.fillMaxWidth())
            ScopePicker(batches, scope, { scope = it })

            SectionHeader("Chapter markers / timestamps", Modifier.padding(0.dp))
            markers.forEachIndexed { i, (t, s) ->
                ListItem(headlineContent = { Text(t) }, leadingContent = { Text(site.learnfastacademy.app.core.util.Dates.duration(s)) },
                    trailingContent = { IconButton({ markers.removeAt(i) }) { Icon(Icons.Default.Close, "Remove") } })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(markerTime, { markerTime = it }, label = { Text("mm:ss") }, singleLine = true, modifier = Modifier.width(96.dp))
                OutlinedTextField(markerTitle, { markerTitle = it }, label = { Text("Marker title") }, singleLine = true, modifier = Modifier.weight(1f))
                IconButton({ parseTime(markerTime)?.let { markers += markerTitle.trim() to it; markers.sortBy { m -> m.second }; markerTitle = ""; markerTime = "" } },
                    enabled = markerTitle.isNotBlank() && parseTime(markerTime) != null) { Icon(Icons.Default.AddCircle, "Add marker") }
            }

            SectionHeader("Book citation (optional)", Modifier.padding(0.dp))
            DropdownField("Cited book (uploaded PDF)", materials, citeMaterial, { it.title }, { citeMaterial = it })
            if (citeMaterial != null) OutlinedTextField(citePage, { citePage = it.filter(Char::isDigit) }, label = { Text("Page number") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(allowDownload, { allowDownload = it }); Spacer(Modifier.width(8.dp)); Text("Allow students to download for offline viewing")
            }
            Button(
                onClick = { vm.upload(uri!!, probe!!, scope, title.trim(), desc.ifBlank { null }, markers.toList(), citeMaterial, citePage.toIntOrNull(), allowDownload, onOpenUploads) },
                enabled = uri != null && probe?.blocking == false && title.isNotBlank() && scope.batch != null,
                modifier = Modifier.fillMaxWidth().height(50.dp),
            ) { Icon(Icons.Default.CloudUpload, null); Spacer(Modifier.width(8.dp)); Text("Upload to learnfastacademy.site") }
        }
    }
}

// ============================================================ Offline downloads manager (students)
@HiltViewModel
class DownloadsViewModel @Inject constructor(private val transfers: TransferRepository, private val settings: SettingsStore) : ActionViewModel() {
    val items = transfers.observeDownloads().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val used = transfers.observeUsedBytes().stateIn(viewModelScope, SharingStarted.Eagerly, 0L)
    val wifiOnly = settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    fun free() = transfers.freeBytes()
    fun pause(id: Long) = viewModelScope.launch { transfers.pauseDownload(id) }
    fun resume(id: Long, mobile: Boolean = false) = viewModelScope.launch { transfers.resumeDownload(id, mobile) }
    fun delete(id: Long) = viewModelScope.launch { transfers.deleteDownload(id); say("Deleted from this phone") }
    fun setWifiOnly(v: Boolean) = viewModelScope.launch { settings.setWifiOnly(v) }
}

@Composable
fun DownloadsScreen(nav: NavHostController, vm: DownloadsViewModel = hiltViewModel()) {
    val items by vm.items.collectAsStateWithLifecycle()
    val used by vm.used.collectAsStateWithLifecycle()
    val s by vm.wifiOnly.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    var confirm by remember { mutableStateOf<Long?>(null) }
    Scaffold(topBar = { AppTopBar("Offline downloads", onBack = { nav.popBackStack() }) }, snackbarHost = { SnackbarHost(snack) }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                ElevatedCard(Modifier.fillMaxWidth().padding(16.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Storage", style = MaterialTheme.typography.titleMedium)
                        val free = vm.free()
                        Text("Used by Learn Fast Academy: ${Files.humanBytes(used)} · Free on phone: ${Files.humanBytes(free)}")
                        LinearProgressIndicator(progress = { (used.toFloat() / (used + free).coerceAtLeast(1)).coerceIn(0f, 1f) }, Modifier.fillMaxWidth().padding(top = 8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                            Text("Download on Wi-Fi only", Modifier.weight(1f))
                            Switch(s?.wifiOnlyDownloads ?: true, vm::setWifiOnly)
                        }
                    }
                }
            }
            if (items.isEmpty()) item { EmptyState(Icons.Default.DownloadForOffline, "No downloads yet", "Download videos and PDFs to study without internet.") }
            items(items, key = { it.fileId }) { d ->
                ListItem(
                    headlineContent = { Text(d.title) },
                    supportingContent = {
                        Column {
                            Text(listOfNotNull(if (d.kind == "video") "Video" else "PDF", d.subtitle?.ifBlank { null },
                                "${Files.humanBytes(d.downloadedBytes)} / ${Files.humanBytes(d.totalBytes)}").joinToString(" · "))
                            when (d.status) {
                                TransferStatus.DONE -> {}
                                TransferStatus.FAILED -> Text(d.error ?: "Failed", color = MaterialTheme.colorScheme.error)
                                else -> {
                                    LinearProgressIndicator(progress = { pct(d) / 100f }, Modifier.fillMaxWidth().padding(top = 4.dp))
                                    Text(when (d.status) {
                                        TransferStatus.PAUSED -> "Paused"
                                        TransferStatus.QUEUED -> d.error ?: if (d.wifiOnly) "Waiting for Wi-Fi…" else "Waiting for connection…"
                                        else -> "Downloading ${pct(d)}%"
                                    }, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    },
                    leadingContent = { Icon(if (d.kind == "video") Icons.Default.OndemandVideo else Icons.Default.PictureAsPdf, null) },
                    trailingContent = {
                        Row {
                            when (d.status) {
                                TransferStatus.RUNNING, TransferStatus.QUEUED -> IconButton({ vm.pause(d.fileId) }) { Icon(Icons.Default.Pause, "Pause") }
                                TransferStatus.PAUSED, TransferStatus.FAILED -> IconButton({ vm.resume(d.fileId) }) { Icon(Icons.Default.PlayArrow, "Resume") }
                                else -> {}
                            }
                            IconButton({ confirm = d.fileId }) { Icon(if (d.status == TransferStatus.DONE) Icons.Default.DeleteOutline else Icons.Default.Close, "Delete / cancel") }
                        }
                    },
                    modifier = Modifier.clickable(enabled = d.status == TransferStatus.DONE) {
                        nav.navigate(if (d.kind == "video") VideoPlayerRoute(d.refId) else PdfViewerRoute(d.refId, 0))
                    },
                )
            }
        }
    }
    confirm?.let { id -> ConfirmDialog("Remove download?", "The file will be deleted from this phone. You can download it again later.", "Remove", { vm.delete(id) }, { confirm = null }) }
}

// ============================================================ Teacher upload queue
@HiltViewModel
class UploadsViewModel @Inject constructor(private val transfers: TransferRepository) : ActionViewModel() {
    val items = transfers.observeUploads().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    fun retry(id: Long) = transfers.startUploadWork(id)
    fun cancel(id: Long) = viewModelScope.launch { transfers.cancelUpload(id) }
}

@Composable
fun UploadsScreen(onBack: () -> Unit, vm: UploadsViewModel = hiltViewModel()) {
    val items by vm.items.collectAsStateWithLifecycle()
    Scaffold(topBar = { AppTopBar("Uploads to learnfastacademy.site", onBack = onBack) }) { pad ->
        if (items.isEmpty()) Box(Modifier.padding(pad)) { EmptyState(Icons.Default.CloudUpload, "No uploads", "Videos and PDFs you upload appear here with progress.") }
        LazyColumn(Modifier.padding(pad)) {
            items(items, key = { it.id }) { t ->
                val p = if (t.sizeBytes > 0) t.uploadedBytes.toFloat() / t.sizeBytes else 0f
                ListItem(
                    headlineContent = { Text(t.fileName) },
                    supportingContent = {
                        Column {
                            Text("${t.purpose} · ${Files.humanBytes(t.uploadedBytes)} / ${Files.humanBytes(t.sizeBytes)}")
                            if (t.status != TransferStatus.DONE) LinearProgressIndicator(progress = { p }, Modifier.fillMaxWidth().padding(top = 4.dp))
                            Text(when (t.status) {
                                TransferStatus.DONE -> "✓ Uploaded and published"
                                TransferStatus.FAILED -> t.error ?: "Failed"
                                TransferStatus.RUNNING -> "Uploading ${(p * 100).toInt()}%"
                                else -> t.error ?: "Waiting for connection…"
                            }, style = MaterialTheme.typography.labelSmall,
                                color = if (t.status == TransferStatus.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    leadingContent = { Icon(if (t.purpose == "video") Icons.Default.VideoFile else Icons.Default.PictureAsPdf, null) },
                    trailingContent = {
                        Row {
                            if (t.status == TransferStatus.FAILED || t.status == TransferStatus.PAUSED) IconButton({ vm.retry(t.id) }) { Icon(Icons.Default.Refresh, "Retry") }
                            IconButton({ vm.cancel(t.id) }) { Icon(if (t.status == TransferStatus.DONE) Icons.Default.Done else Icons.Default.Close, "Dismiss") }
                        }
                    },
                )
            }
        }
    }
}
