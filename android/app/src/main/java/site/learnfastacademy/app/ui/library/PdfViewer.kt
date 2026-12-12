package site.learnfastacademy.app.ui.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import site.learnfastacademy.app.core.network.AppError
import site.learnfastacademy.app.core.network.Outcome
import site.learnfastacademy.app.data.local.PdfBookmarkEntity
import site.learnfastacademy.app.data.repository.ContentRepository
import site.learnfastacademy.app.domain.model.Material
import site.learnfastacademy.app.ui.components.AppTopBar
import site.learnfastacademy.app.ui.components.ErrorState
import site.learnfastacademy.app.ui.navigation.PdfViewerRoute
import java.io.File
import javax.inject.Inject

data class SearchHit(val page: Int, val snippet: String)

sealed interface PdfLoad {
    data class Downloading(val progress: Float) : PdfLoad
    data class Ready(val pageCount: Int) : PdfLoad
    data class Failed(val error: AppError) : PdfLoad
}

/**
 * Built-in PDF reader: Android PdfRenderer for fast page rendering, PdfBox for
 * text search, Room for bookmarks + last read page, local caching for offline.
 */
@HiltViewModel
class PdfViewModel @Inject constructor(
    handle: SavedStateHandle,
    @ApplicationContext private val ctx: Context,
    private val content: ContentRepository,
) : ViewModel() {
    private val route = handle.toRoute<PdfViewerRoute>()
    val materialId = route.materialId
    private val _material = MutableStateFlow<Material?>(null)
    val material = _material.asStateFlow()
    private val _load = MutableStateFlow<PdfLoad>(PdfLoad.Downloading(0f))
    val load = _load.asStateFlow()
    val initialPage = MutableStateFlow(route.page)
    val bookmarks: StateFlow<List<PdfBookmarkEntity>> = content.bookmarks(materialId).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private val _hits = MutableStateFlow<List<SearchHit>?>(null)
    val hits = _hits.asStateFlow()
    val searching = MutableStateFlow(false)

    private var file: File? = null
    private var renderer: PdfRenderer? = null
    private var pfd: ParcelFileDescriptor? = null
    private val renderLock = Mutex()
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 6).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private var pageTexts: Array<String?>? = null

    init { open() }

    fun open() = viewModelScope.launch {
        _load.value = PdfLoad.Downloading(0f)
        val m = when (val r = content.material(materialId)) {
            is Outcome.Success -> r.value
            is Outcome.Failure -> { _load.value = PdfLoad.Failed(r.error); return@launch }
        }
        _material.value = m
        when (val f = content.ensureLocalPdf(m.fileId, m.sizeBytes) { p -> _load.value = PdfLoad.Downloading(p) }) {
            is Outcome.Success -> withContext(Dispatchers.IO) {
                runCatching {
                    file = f.value
                    pfd = ParcelFileDescriptor.open(f.value, ParcelFileDescriptor.MODE_READ_ONLY)
                    renderer = PdfRenderer(pfd!!)
                }.onSuccess {
                    val count = renderer!!.pageCount
                    if (initialPage.value <= 0) initialPage.value = content.lastPage(materialId) ?: 1
                    _load.value = PdfLoad.Ready(count)
                }.onFailure {
                    f.value.delete()
                    _load.value = PdfLoad.Failed(AppError.Storage("This PDF could not be opened. It may be damaged — tap retry to download it again."))
                }
            }
            is Outcome.Failure -> _load.value = PdfLoad.Failed(f.error)
        }
    }

    /** Renders page (0-based) at the given pixel width; cached. */
    suspend fun render(index: Int, widthPx: Int): Bitmap? = withContext(Dispatchers.IO) {
        val key = "$index@$widthPx"
        cache.get(key)?.let { return@withContext it }
        renderLock.withLock {
            val r = renderer ?: return@withContext null
            r.openPage(index).use { page ->
                val h = (widthPx.toFloat() * page.height / page.width).toInt()
                val bmp = Bitmap.createBitmap(widthPx, h, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                cache.put(key, bmp)
                bmp
            }
        }
    }

    fun search(query: String) {
        val q = query.trim()
        if (q.length < 2) { _hits.value = null; return }
        viewModelScope.launch(Dispatchers.IO) {
            searching.value = true
            runCatching {
                val texts = pageTexts ?: run {
                    PDFBoxResourceLoader.init(ctx)
                    PDDocument.load(file!!).use { doc ->
                        val stripper = PDFTextStripper()
                        Array<String?>(doc.numberOfPages) { i ->
                            stripper.startPage = i + 1; stripper.endPage = i + 1
                            stripper.getText(doc)
                        }
                    }
                }.also { pageTexts = it }
                _hits.value = texts.mapIndexedNotNull { i, t ->
                    val idx = t?.indexOf(q, ignoreCase = true) ?: -1
                    if (idx < 0) null else SearchHit(i + 1, "…" + t!!.substring((idx - 40).coerceAtLeast(0), (idx + q.length + 60).coerceAtMost(t.length)).replace('\n', ' ') + "…")
                }
            }.onFailure { _hits.value = emptyList() }
            searching.value = false
        }
    }

    fun clearSearch() { _hits.value = null }

    fun toggleBookmark(page: Int) = viewModelScope.launch {
        if (bookmarks.value.any { it.page == page }) content.removeBookmark(materialId, page)
        else content.addBookmark(materialId, page, "Page $page")
    }

    fun savePage(page: Int) = viewModelScope.launch { content.saveLastPage(materialId, page) }
    fun saveOffline() = viewModelScope.launch { _material.value?.let { content.downloadMaterial(it) } }

    override fun onCleared() {
        runCatching { renderer?.close(); pfd?.close() }
        cache.evictAll()
    }
}

@Composable
fun PdfViewerScreen(onBack: () -> Unit, vm: PdfViewModel = hiltViewModel()) {
    val load by vm.load.collectAsStateWithLifecycle()
    val material by vm.material.collectAsStateWithLifecycle()
    val bookmarks by vm.bookmarks.collectAsStateWithLifecycle()
    val hits by vm.hits.collectAsStateWithLifecycle()
    val searching by vm.searching.collectAsStateWithLifecycle()
    val initialPage by vm.initialPage.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var showJump by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var showBookmarks by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val currentPage by remember { derivedStateOf { listState.firstVisibleItemIndex + 1 } }

    val ready = load as? PdfLoad.Ready
    LaunchedEffect(ready, initialPage) {
        if (ready != null && initialPage > 1) listState.scrollToItem((initialPage - 1).coerceIn(0, ready.pageCount - 1))
    }
    LaunchedEffect(currentPage) { if (ready != null) vm.savePage(currentPage) }

    Scaffold(topBar = {
        AppTopBar(material?.title ?: "Book", ready?.let { "Page $currentPage of ${it.pageCount}" }, onBack = onBack) {
            if (ready != null) {
                IconButton({ showSearch = !showSearch }) { Icon(Icons.Default.Search, "Search in document") }
                IconButton({ vm.toggleBookmark(currentPage) }) {
                    Icon(if (bookmarks.any { it.page == currentPage }) Icons.Default.Bookmark else Icons.Default.BookmarkBorder, "Bookmark page")
                }
                var menu by remember { mutableStateOf(false) }
                IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "More") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text("Go to page…") }, leadingIcon = { Icon(Icons.Default.Pin, null) }, onClick = { menu = false; showJump = true })
                    DropdownMenuItem(text = { Text("Bookmarks (${bookmarks.size})") }, leadingIcon = { Icon(Icons.Default.Bookmarks, null) }, onClick = { menu = false; showBookmarks = true })
                    DropdownMenuItem(text = { Text("Save for offline") }, leadingIcon = { Icon(Icons.Default.DownloadForOffline, null) }, onClick = { menu = false; vm.saveOffline() })
                    DropdownMenuItem(text = { Text("Reset zoom") }, leadingIcon = { Icon(Icons.Default.ZoomOutMap, null) }, onClick = { menu = false; scale = 1f; offsetX = 0f })
                }
            }
        }
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (showSearch && ready != null) {
                OutlinedTextField(query, { query = it }, placeholder = { Text("Search words in this PDF") }, singleLine = true,
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    trailingIcon = { if (searching) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else IconButton({ query = ""; vm.clearSearch() }) { Icon(Icons.Default.Close, "Clear") } },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { vm.search(query) }),
                    modifier = Modifier.fillMaxWidth().padding(8.dp))
                hits?.let { list ->
                    Surface(tonalElevation = 2.dp) {
                        LazyColumn(Modifier.heightIn(max = 220.dp)) {
                            if (list.isEmpty()) item { Text("No matches (scanned pages without text can't be searched).", Modifier.padding(12.dp)) }
                            items(list) { h ->
                                ListItem(headlineContent = { Text("Page ${h.page}") }, supportingContent = { Text(h.snippet, maxLines = 2) },
                                    modifier = Modifier.clickable { scope.launch { listState.scrollToItem(h.page - 1) } })
                            }
                        }
                    }
                }
            }
            when (val l = load) {
                is PdfLoad.Downloading -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(progress = { l.progress })
                    Spacer(Modifier.height(12.dp))
                    Text(if (l.progress > 0f) "Downloading from learnfastacademy.site… ${(l.progress * 100).toInt()}%" else "Opening…")
                }
                is PdfLoad.Failed -> ErrorState(l.error) { vm.open() }
                is PdfLoad.Ready -> {
                    val widthPx = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.toPx() }.toInt()
                    // render at up to 2× for sharp zoom, capped to keep memory reasonable on mid-range phones
                    val renderWidth = (widthPx * scale.coerceAtMost(2f)).toInt().coerceAtMost(2400)
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant)
                            .pointerInput(Unit) {
                                detectTransformGestures { _, pan, zoom, _ ->
                                    scale = (scale * zoom).coerceIn(1f, 4f)
                                    val maxX = (scale - 1f) * size.width / 2
                                    offsetX = (offsetX + pan.x).coerceIn(-maxX, maxX)
                                    if (scale == 1f) offsetX = 0f
                                }
                            }
                            .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offsetX },
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(vertical = 6.dp),
                    ) {
                        items(l.pageCount, key = { it }) { index ->
                            PdfPage(vm, index, renderWidth)
                        }
                    }
                }
            }
        }
    }

    if (showJump && ready != null) {
        var text by remember { mutableStateOf("$currentPage") }
        AlertDialog(onDismissRequest = { showJump = false }, title = { Text("Go to page") }, text = {
            OutlinedTextField(text, { text = it.filter(Char::isDigit) }, label = { Text("1 – ${ready.pageCount}") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        }, confirmButton = {
            TextButton({ text.toIntOrNull()?.let { p -> scope.launch { listState.scrollToItem((p - 1).coerceIn(0, ready.pageCount - 1)) } }; showJump = false }) { Text("Go") }
        }, dismissButton = { TextButton({ showJump = false }) { Text("Cancel") } })
    }
    if (showBookmarks) {
        AlertDialog(onDismissRequest = { showBookmarks = false }, title = { Text("Bookmarks") }, text = {
            if (bookmarks.isEmpty()) Text("Tap the bookmark icon to save the current page.")
            LazyColumn { items(bookmarks) { b ->
                ListItem(headlineContent = { Text(b.label) }, leadingContent = { Icon(Icons.Default.Bookmark, null) },
                    modifier = Modifier.clickable { scope.launch { listState.scrollToItem(b.page - 1) }; showBookmarks = false })
            } }
        }, confirmButton = { TextButton({ showBookmarks = false }) { Text("Close") } })
    }
}

@Composable
private fun PdfPage(vm: PdfViewModel, index: Int, widthPx: Int) {
    var bmp by remember(index, widthPx) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(index, widthPx) { bmp = vm.render(index, widthPx) }
    val b = bmp
    if (b == null) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.707f).background(androidx.compose.ui.graphics.Color.White), contentAlignment = Alignment.Center) {
            Text("${index + 1}", color = androidx.compose.ui.graphics.Color.LightGray, style = MaterialTheme.typography.displaySmall)
        }
    } else {
        Image(b.asImageBitmap(), "Page ${index + 1}", Modifier.fillMaxWidth().aspectRatio(b.width.toFloat() / b.height), contentScale = ContentScale.FillWidth)
    }
}
