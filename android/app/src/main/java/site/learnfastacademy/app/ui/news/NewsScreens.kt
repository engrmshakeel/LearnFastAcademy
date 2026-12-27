package site.learnfastacademy.app.ui.news

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import androidx.navigation.toRoute
import coil.ImageLoader
import coil.compose.AsyncImage
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import site.learnfastacademy.app.core.config.AppInfo
import site.learnfastacademy.app.core.network.Outcome
import site.learnfastacademy.app.core.network.safeCall
import site.learnfastacademy.app.core.util.Dates
import site.learnfastacademy.app.core.util.Files
import site.learnfastacademy.app.data.remote.LfaApi
import site.learnfastacademy.app.domain.model.NewsMedia
import site.learnfastacademy.app.domain.model.NewsPost
import site.learnfastacademy.app.domain.model.User
import site.learnfastacademy.app.ui.academy.ActionViewModel
import site.learnfastacademy.app.ui.components.*
import site.learnfastacademy.app.ui.navigation.NewsEditorRoute
import site.learnfastacademy.app.ui.navigation.EduReviewRoute
import site.learnfastacademy.app.ui.navigation.EduSourcesRoute
import site.learnfastacademy.app.ui.navigation.NewsPostRoute
import java.io.File
import javax.inject.Inject

/*
 * v1.9 News: the academy's latest posts with pictures and videos for every signed-in user. Admins with the
 * "news.manage" permission write, publish, pin and delete posts from the app.
 */

private fun mediaUrl(fileId: Long) = "${AppInfo.API_BASE_URL}files/$fileId/content"
private fun ytThumb(id: String) = "https://i.ytimg.com/vi/$id/hqdefault.jpg"
private fun whenText(n: NewsPost) = n.publishedAt?.let { Dates.day(it) } ?: "Draft"

private fun open(ctx: Context, url: String, mime: String? = null) = runCatching {
    ctx.startActivity(Intent(Intent.ACTION_VIEW).apply { if (mime != null) setDataAndType(Uri.parse(url), mime) else data = Uri.parse(url) }
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

@HiltViewModel
class NewsViewModel @Inject constructor(private val api: LfaApi, @ApplicationContext ctx: Context, client: OkHttpClient) : ActionViewModel() {
    /** Sends the sign-in token so post pictures (which are not public) can load. */
    val imageLoader: ImageLoader = ImageLoader.Builder(ctx).okHttpClient(client).crossfade(true).build()
    var all = false
    val list = Loader(viewModelScope) { safeCall { api.news(if (all) 1 else null, 50) } }
    fun delete(id: Long, after: () -> Unit) = act("Post deleted", { safeCall { api.deleteNews(id) } }) { list.refresh(); after() }
    fun playVideo(ctx: Context, m: NewsMedia) = viewModelScope.launch {
        when (val r = safeCall { api.signedUrl(m.fileId) }) {
            is Outcome.Success -> open(ctx, r.value.url, r.value.mime)
            is Outcome.Failure -> say(r.error.message)
        }
    }
}

@Composable
fun NewsScreen(user: User, nav: NavHostController, tab: String = "academy", onBack: () -> Unit, vm: NewsViewModel = hiltViewModel()) {
    val canWrite = user.admin && user.can("news.manage")
    LaunchedEffect(canWrite) { if (canWrite != vm.all) { vm.all = canWrite; vm.list.refresh() } }
    val s by vm.list.state.collectAsStateWithLifecycle()
    // v2.0: Academy news (our own posts) and Education updates (collected from news websites, reviewed by an admin)
    var page by rememberSaveable { mutableIntStateOf(if (tab == "edu") 1 else 0) }
    Scaffold(topBar = { AppTopBar("News", if (page == 1) "Jobs, admissions, tests, scholarships, results" else "Latest from Learn Fast Academy", onBack = onBack) {
        if (page == 1 && canWrite) {
            IconButton({ nav.navigate(EduReviewRoute) }) { Icon(Icons.Default.FactCheck, "Review queue") }
            IconButton({ nav.navigate(EduSourcesRoute) }) { Icon(Icons.Default.Tune, "Sources") }
        }
    } },
        floatingActionButton = { if (canWrite && page == 0) ExtendedFloatingActionButton(onClick = { nav.navigate(NewsEditorRoute()) }, icon = { Icon(Icons.Default.Edit, null) }, text = { Text("New post") }) }) { pad ->
        Column(Modifier.padding(pad)) {
            TabRow(page) {
                Tab(page == 0, { page = 0 }, text = { Text("Academy news") }, icon = { Icon(Icons.Default.Newspaper, null) })
                Tab(page == 1, { page = 1 }, text = { Text("Education updates") }, icon = { Icon(Icons.Default.Public, null) })
            }
            if (page == 1) EduList(canWrite) else
            StateContent(s, vm.list::refresh, emptyIcon = Icons.Default.Newspaper, emptyTitle = "No news yet",
                emptyMessage = if (canWrite) "Write the first post: admissions, results, events, holidays…" else "Academy news will appear here.") { list ->
                LazyColumn(contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.readableWidth()) {
                    items(list, key = { it.id }) { n -> NewsCard(n, vm.imageLoader) { nav.navigate(NewsPostRoute(n.id)) } }
                }
            }
        }
    }
}

@Composable
fun NewsCard(n: NewsPost, loader: ImageLoader, onClick: () -> Unit) {
    val cover = n.media.firstOrNull { it.kind == "image" }
    ElevatedCard(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        when {
            cover != null -> AsyncImage(mediaUrl(cover.fileId), null, loader, Modifier.fillMaxWidth().heightIn(max = 220.dp).aspectRatio(16f / 9f), contentScale = ContentScale.Crop)
            n.youtubeId != null -> AsyncImage(ytThumb(n.youtubeId), null, Modifier.fillMaxWidth().aspectRatio(16f / 9f), contentScale = ContentScale.Crop)
        }
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text((if (n.isPinned) "📌 " else "") + whenText(n), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                if (!n.isPublished) AssistChip({}, { Text("Draft") })
            }
            Text(n.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (n.summary.isNotBlank()) Text(n.summary, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (n.videoUrl != null || n.media.any { it.kind == "video" }) Text("▶ Video", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@HiltViewModel
class NewsPostViewModel @Inject constructor(handle: SavedStateHandle, private val api: LfaApi) : ActionViewModel() {
    val id = handle.toRoute<NewsPostRoute>().id
    val post = Loader(viewModelScope) { safeCall { api.newsPost(id) } }
    fun delete(after: () -> Unit) = act("Post deleted", { safeCall { api.deleteNews(id) } }) { after() }
}

@Composable
fun NewsPostScreen(user: User, nav: NavHostController, vm: NewsPostViewModel = hiltViewModel(), media: NewsViewModel = hiltViewModel(key = "news-media")) {
    val s by vm.post.state.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    val ctx = LocalContext.current
    val openLink = site.learnfastacademy.app.ui.browser.rememberLinkOpener() // v2.2
    val canWrite = user.admin && user.can("news.manage")
    var confirm by remember { mutableStateOf(false) }
    Scaffold(topBar = { AppTopBar("News", s.data?.let { whenText(it) + (it.authorName?.let { a -> " · $a" } ?: "") }, onBack = { nav.popBackStack() }) {
        if (canWrite && s.data != null) {
            IconButton({ nav.navigate(NewsEditorRoute(vm.id)) }) { Icon(Icons.Default.Edit, "Edit") }
            IconButton({ confirm = true }) { Icon(Icons.Default.Delete, "Delete") }
        }
    } }, snackbarHost = { SnackbarHost(snack) }) { pad ->
        StateContent(s, vm.post::refresh, Modifier.padding(pad)) { n ->
            val images = n.media.filter { it.kind == "image" }
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).readableWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!n.isPublished) Text("Draft — only admins can see it. Edit it and switch on Publish to share it with everyone.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                Text(n.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                images.firstOrNull()?.let { AsyncImage(mediaUrl(it.fileId), null, media.imageLoader,
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { media.playVideo(ctx, it) }, contentScale = ContentScale.FillWidth) }
                n.body.split(Regex("\n{2,}")).filter { it.isNotBlank() }.forEach { LinkText(it.trim()) { url -> openLink(url, null) } } // v2.2: built-in browser
                n.youtubeId?.let { yt ->
                    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { open(ctx, n.videoUrl ?: "https://youtu.be/$yt") }, contentAlignment = Alignment.Center) {
                        AsyncImage(ytThumb(yt), "Video", Modifier.fillMaxWidth().aspectRatio(16f / 9f), contentScale = ContentScale.Crop)
                        Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.primary) { Icon(Icons.Default.PlayArrow, "Play", Modifier.padding(14.dp).size(36.dp)) }
                    }
                } ?: n.videoUrl?.let { url -> FilledTonalButton({ open(ctx, url) }) { Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.width(6.dp)); Text("Watch the video") } }
                n.media.filter { it.kind == "video" }.forEach { v ->
                    FilledTonalButton({ media.playVideo(ctx, v) }, Modifier.fillMaxWidth()) { Icon(Icons.Default.PlayCircle, null); Spacer(Modifier.width(6.dp)); Text("Play video" + (v.name?.let { " · $it" } ?: "")) }
                }
                images.drop(1).forEach { AsyncImage(mediaUrl(it.fileId), null, media.imageLoader, Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.FillWidth) }
            }
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("Delete this post?") }, text = { Text("The post and its pictures are removed for everyone.") },
        confirmButton = { Button({ confirm = false; vm.delete { nav.popBackStack() } }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("Delete") } },
        dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } })
}

/** Plain text with tappable http(s) links. */
@Composable
private fun LinkText(text: String, onLink: (String) -> Unit) {
    val color = MaterialTheme.colorScheme.primary
    val annotated = remember(text) {
        buildAnnotatedString {
            var last = 0
            Regex("https?://[^\\s]+").findAll(text).forEach { m ->
                append(text.substring(last, m.range.first))
                pushStringAnnotation("url", m.value); withStyle(SpanStyle(color = color, textDecoration = TextDecoration.Underline)) { append(m.value) }; pop()
                last = m.range.last + 1
            }
            append(text.substring(last))
        }
    }
    @Suppress("DEPRECATION")
    ClickableText(annotated, style = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface)) { o ->
        annotated.getStringAnnotations("url", o, o).firstOrNull()?.let { onLink(it.item) }
    }
}

// ============================================================ admin: write / edit a post
data class PendingMedia(val fileId: Long, val kind: String, val name: String)

@HiltViewModel
class NewsEditorViewModel @Inject constructor(handle: SavedStateHandle, private val api: LfaApi, @ApplicationContext private val ctx: Context) : ActionViewModel() {
    val id = handle.toRoute<NewsEditorRoute>().id.takeIf { it > 0 }
    val loaded = MutableStateFlow<NewsPost?>(null)
    val media = MutableStateFlow<List<PendingMedia>>(emptyList())
    private val _uploading = MutableStateFlow<String?>(null)
    val uploading = _uploading.asStateFlow()

    init {
        id?.let { viewModelScope.launch { (safeCall { api.newsPost(it) } as? Outcome.Success)?.value?.let { p ->
            loaded.value = p; media.value = p.media.map { m -> PendingMedia(m.fileId, m.kind, m.name ?: "file ${m.fileId}") } } } }
    }

    fun remove(m: PendingMedia) { media.value = media.value - m }

    /** Pictures are shrunk to 2000 px; videos go up in 2 MB pieces (the server's resumable upload). */
    fun add(uris: List<Uri>, video: Boolean) = viewModelScope.launch {
        for (uri in uris) {
            if (media.value.size >= 12) { say("Up to 12 pictures and videos per post."); break }
            _uploading.value = if (video) "Uploading video…" else "Uploading picture…"
            val r = withContext(Dispatchers.IO) { runCatching { if (video) uploadVideo(uri) else uploadImage(uri) } }
            r.onSuccess { media.value = media.value + it }.onFailure { say(it.message ?: "Upload failed. Please try again.") }
        }
        _uploading.value = null
    }

    private suspend fun uploadImage(uri: Uri): PendingMedia {
        val dir = Files.captureDir(ctx)
        val raw = File(dir, "news_${System.currentTimeMillis()}"); val small = File(dir, raw.name + ".jpg")
        try {
            Files.copyToFile(ctx.contentResolver, uri, raw)
            Files.compressImage(raw, small, maxSide = 2000, quality = 85)
            val f = api.uploadFile("news_image".toRequestBody("text/plain".toMediaType()),
                MultipartBody.Part.createFormData("file", small.name, small.asRequestBody("image/jpeg".toMediaType())))
            return PendingMedia(f.id, "image", f.name)
        } finally { raw.delete(); small.delete() }
    }

    private suspend fun uploadVideo(uri: Uri): PendingMedia {
        val cr = ctx.contentResolver
        val mime = cr.getType(uri) ?: "video/mp4"
        val name = cr.query(uri, null, null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(c.getColumnIndexOrThrow(android.provider.OpenableColumns.DISPLAY_NAME)) else null } ?: "video.mp4"
        val size = cr.query(uri, null, null, null, null)?.use { c -> if (c.moveToFirst()) c.getLong(c.getColumnIndexOrThrow(android.provider.OpenableColumns.SIZE)) else 0L } ?: 0L
        require(size in 1..(500L * 1024 * 1024)) { "Videos can be up to 500 MB." }
        val s = api.initUpload(buildJsonObject { put("purpose", "news_video"); put("file_name", name); put("mime", mime); put("total_bytes", size) })
        cr.openInputStream(uri)!!.use { input ->
            val buf = ByteArray(s.chunkBytes.toInt())
            for (i in 0 until s.totalChunks) {
                var n = 0
                while (n < buf.size) { val r = input.read(buf, n, buf.size - n); if (r < 0) break; n += r }
                if (i in s.missingChunks) api.putChunk(s.uploadId, i, buf.copyOf(n).toRequestBody("application/octet-stream".toMediaType()))
                _uploading.value = "Uploading video… ${(i + 1) * 100 / s.totalChunks}%"
            }
        }
        val f = api.completeUpload(s.uploadId)
        return PendingMedia(f.id, "video", name)
    }

    fun save(title: String, body: String, videoUrl: String, publish: Boolean, pin: Boolean, done: (Long) -> Unit) {
        val json = buildJsonObject {
            put("title", title.trim()); put("body", body.trim()); put("video_url", videoUrl.trim())
            put("media_file_ids", JsonArray(media.value.map { JsonPrimitive(it.fileId) }))
            put("is_published", publish); put("is_pinned", pin)
        }
        act(if (publish) "Post published" else "Draft saved", { safeCall { if (id == null) api.createNews(json) else api.updateNews(id, json) } }) { done(it.id) }
    }
}

@Composable
fun NewsEditorScreen(nav: NavHostController, vm: NewsEditorViewModel = hiltViewModel()) {
    val loaded by vm.loaded.collectAsStateWithLifecycle()
    val media by vm.media.collectAsStateWithLifecycle()
    val uploading by vm.uploading.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    if (vm.id != null && loaded == null) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }; return }
    var title by remember { mutableStateOf(loaded?.title.orEmpty()) }
    var body by remember { mutableStateOf(loaded?.body.orEmpty()) }
    var video by remember { mutableStateOf(loaded?.videoUrl.orEmpty()) }
    var publish by remember { mutableStateOf(loaded?.isPublished ?: true) }
    var pin by remember { mutableStateOf(loaded?.isPinned ?: false) }
    val pickImages = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { vm.add(it, video = false) }
    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { it?.let { u -> vm.add(listOf(u), video = true) } }
    Scaffold(topBar = { AppTopBar(if (vm.id == null) "New post" else "Edit post", onBack = { nav.popBackStack() }) }, snackbarHost = { SnackbarHost(snack) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).readableWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(title, { title = it.take(190) }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(body, { body = it }, label = { Text("Text") }, minLines = 6, modifier = Modifier.fillMaxWidth(),
                supportingText = { Text("Links (https://…) are tappable.") })
            Text("Pictures and videos (${media.size}/12)", style = MaterialTheme.typography.titleSmall)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                media.forEach { m -> InputChip(true, { vm.remove(m) }, label = { Text((if (m.kind == "video") "🎬 " else "🖼 ") + m.name, maxLines = 1) },
                    trailingIcon = { Icon(Icons.Default.Close, "Remove", Modifier.size(16.dp)) }) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton({ pickImages.launch("image/*") }, enabled = uploading == null) { Icon(Icons.Default.Image, null); Spacer(Modifier.width(6.dp)); Text("Add pictures") }
                FilledTonalButton({ pickVideo.launch("video/*") }, enabled = uploading == null) { Icon(Icons.Default.VideoFile, null); Spacer(Modifier.width(6.dp)); Text("Add video") }
            }
            uploading?.let { Text(it, style = MaterialTheme.typography.bodySmall); LinearProgressIndicator(Modifier.fillMaxWidth()) }
            OutlinedTextField(video, { video = it }, label = { Text("Video link (optional)") }, placeholder = { Text("https://youtu.be/…") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) { Switch(publish, { publish = it }); Spacer(Modifier.width(8.dp)); Text("Publish now (everyone is notified the first time)") }
            Row(verticalAlignment = Alignment.CenterVertically) { Switch(pin, { pin = it }); Spacer(Modifier.width(8.dp)); Text("📌 Pin to the top") }
            Button({ vm.save(title, body, video, publish, pin) { id -> nav.popBackStack(); if (vm.id == null) nav.navigate(NewsPostRoute(id)) } },
                enabled = title.trim().length >= 3 && uploading == null, modifier = Modifier.fillMaxWidth()) {
                Text(if (publish) "Publish" else "Save draft")
            }
        }
    }
}

/** "Latest news" card for the home screens (nothing when there is no post). */
@Composable
fun LatestNewsCard(nav: NavHostController, modifier: Modifier = Modifier, vm: NewsViewModel = hiltViewModel(key = "home-news")) {
    val s by vm.list.state.collectAsStateWithLifecycle()
    val n = s.data?.firstOrNull() ?: return
    // v2.1: the academy's own news is highlighted in the brand colours, so it never looks like the Education updates
    Box(modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(site.learnfastacademy.app.ui.components.heroBrush())
        .clickable { nav.navigate(NewsPostRoute(n.id)) }.padding(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("📢 ACADEMY NEWS" + if (n.isPinned) " · 📌 PINNED" else "", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
                color = androidx.compose.ui.graphics.Color.White.copy(alpha = .92f))
            Text(n.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold, color = androidx.compose.ui.graphics.Color.White,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (n.summary.isNotBlank()) Text(n.summary, style = MaterialTheme.typography.bodySmall, color = androidx.compose.ui.graphics.Color.White.copy(alpha = .9f),
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Text("Learn Fast Academy · " + whenText(n), style = MaterialTheme.typography.labelSmall, color = androidx.compose.ui.graphics.Color.White.copy(alpha = .85f), modifier = Modifier.weight(1f))
                Text("Read more ›", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = androidx.compose.ui.graphics.Color.White)
            }
        }
    }
}
