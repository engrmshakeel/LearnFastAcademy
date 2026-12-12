package site.learnfastacademy.app.ui.video

import android.app.Activity
import android.content.pm.ActivityInfo
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import androidx.navigation.NavHostController
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import site.learnfastacademy.app.core.config.AppInfo
import site.learnfastacademy.app.core.network.AppError
import site.learnfastacademy.app.core.network.Outcome
import site.learnfastacademy.app.core.util.Dates
import site.learnfastacademy.app.core.util.Files
import site.learnfastacademy.app.data.local.OfflineDownloadEntity
import site.learnfastacademy.app.data.local.TransferStatus
import site.learnfastacademy.app.data.repository.ContentRepository
import site.learnfastacademy.app.data.repository.TransferRepository
import site.learnfastacademy.app.domain.model.VideoLesson
import site.learnfastacademy.app.domain.model.VideoMarker
import site.learnfastacademy.app.ui.academy.ActionViewModel
import site.learnfastacademy.app.ui.components.*
import site.learnfastacademy.app.ui.navigation.VideoPlayerRoute
import site.learnfastacademy.app.ui.navigation.openCitation
import javax.inject.Inject

/**
 * Shared built-in video player for teachers (preview/QA of uploads, chapter
 * markers) and students (streaming, offline playback, resume, speed control).
 */
@HiltViewModel
class VideoPlayerViewModel @OptIn(UnstableApi::class) @Inject constructor(
    handle: SavedStateHandle,
    @ApplicationContext ctx: android.content.Context,
    private val content: ContentRepository,
    private val transfers: TransferRepository,
) : ActionViewModel() {
    private val route = handle.toRoute<VideoPlayerRoute>()
    private val _video = MutableStateFlow<VideoLesson?>(null)
    val video = _video.asStateFlow()
    private val _error = MutableStateFlow<AppError?>(null)
    val error = _error.asStateFlow()
    val speed = MutableStateFlow(1f)
    private val _download = MutableStateFlow<OfflineDownloadEntity?>(null)
    val download = _download.asStateFlow()
    private val _isOffline = MutableStateFlow(false)
    val isOffline = _isOffline.asStateFlow()

    @OptIn(UnstableApi::class)
    val player: ExoPlayer = ExoPlayer.Builder(ctx)
        .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(ctx,
            DefaultHttpDataSource.Factory().setUserAgent(AppInfo.USER_AGENT).setConnectTimeoutMs(20_000).setReadTimeoutMs(30_000).setAllowCrossProtocolRedirects(false))))
        .setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000)
        .build()

    init {
        player.addListener(object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                _error.value = when (e.errorCode) {
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> AppError.NoInternet
                    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> AppError.Unauthorized("The video link expired. Tap retry to reload it.")
                    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED, PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ->
                        AppError.Unknown("This video format isn't supported on your phone. Ask your teacher to upload an MP4 (H.264).")
                    else -> AppError.Unknown("Playback failed (${e.errorCodeName}).")
                }
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) _video.value?.let { v -> viewModelScope.launch { content.savePosition(v.id, v.durationSec ?: 0, true) } }
            }
        })
        load()
        viewModelScope.launch { // save resume position every 15 s while playing
            while (isActive) { delay(15_000); if (player.isPlaying) savePosition() }
        }
    }

    fun load() = viewModelScope.launch {
        _error.value = null
        val v = when (val r = content.video(route.videoId)) {
            is Outcome.Success -> r.value
            is Outcome.Failure -> { _error.value = r.error; return@launch }
        }
        _video.value = v
        launch { transfers.observeDownload(v.fileId).collect { _download.value = it } }
        when (val u = content.playbackUri(v)) {
            is Outcome.Success -> {
                _isOffline.value = u.value.startsWith("file:")
                val start = if (route.startSec >= 0) route.startSec else content.resumePosition(v).takeIf { !v.myCompleted } ?: 0
                player.setMediaItem(MediaItem.fromUri(u.value), start * 1000L)
                player.prepare()
                player.playWhenReady = true
            }
            is Outcome.Failure -> _error.value = u.error
        }
    }

    fun setSpeed(s: Float) { speed.value = s; player.setPlaybackSpeed(s) }
    fun seekTo(sec: Int) { player.seekTo(sec * 1000L); player.play() }

    fun savePosition() {
        val v = _video.value ?: return
        val pos = (player.currentPosition / 1000).toInt()
        val dur = (player.duration.takeIf { it != C.TIME_UNSET } ?: 0L) / 1000
        viewModelScope.launch { content.savePosition(v.id, pos, dur > 0 && pos >= dur * 0.95) }
    }

    fun downloadVideo(mobileData: Boolean) {
        val v = _video.value ?: return
        act(if (mobileData) "Downloading over mobile data" else "Queued — will download on Wi-Fi", {
            transfers.enqueueDownload("video", v.id, v.fileId, v.title, v.chapterTitle, v.sizeBytes, null, null, wifiOnlyOverride = !mobileData)
        })
    }
    fun pauseDownload() = _video.value?.let { v -> viewModelScope.launch { transfers.pauseDownload(v.fileId) } }
    fun resumeDownload() = _video.value?.let { v -> viewModelScope.launch { transfers.resumeDownload(v.fileId) } }
    fun deleteDownload() = _video.value?.let { v -> viewModelScope.launch { transfers.deleteDownload(v.fileId); say("Removed from this phone") } }

    /** Teacher QA: add a chapter marker at the current playback position. */
    fun addMarker(title: String) {
        val v = _video.value ?: return
        val markers = (v.markers + VideoMarker(title, (player.currentPosition / 1000).toInt())).sortedBy { it.positionSec }
        act("Marker added", {
            content.updateVideo(v.id, buildJsonObject {
                put("markers", JsonArray(markers.map { m -> buildJsonObject { put("title", m.title); put("position_sec", m.positionSec) } }))
                if (v.durationSec == null && player.duration != C.TIME_UNSET) put("duration_sec", (player.duration / 1000).toInt())
            })
        }) { _video.value = it }
    }

    override fun onCleared() { savePosition(); player.release() }
}

@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerScreen(nav: NavHostController, isTeacher: Boolean, vm: VideoPlayerViewModel = hiltViewModel()) {
    val video by vm.video.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val speed by vm.speed.collectAsStateWithLifecycle()
    val dl by vm.download.collectAsStateWithLifecycle()
    val offline by vm.isOffline.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    MessageEffect(msg, snack, vm::clearMessage)
    val activity = LocalContext.current as Activity
    var fullscreen by rememberSaveable { mutableStateOf(false) }
    var askNetwork by remember { mutableStateOf(false) }
    var newMarker by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // Full-screen: landscape + immersive; restored when leaving
    DisposableEffect(fullscreen) {
        val ctl = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        if (fullscreen) {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            ctl.hide(WindowInsetsCompat.Type.systemBars())
            ctl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            ctl.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            ctl.show(WindowInsetsCompat.Type.systemBars())
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_PAUSE) { vm.player.pause(); vm.savePosition() } }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }

    val playerView: @Composable (Modifier) -> Unit = { mod ->
        Box(mod.background(Color.Black), contentAlignment = Alignment.Center) {
            AndroidView(factory = { c ->
                PlayerView(c).apply {
                    layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    player = vm.player
                    setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
                    setShowNextButton(false); setShowPreviousButton(false)
                    setFullscreenButtonClickListener { fullscreen = it }
                }
            }, update = { pv ->
                // chapter markers drawn on the seek bar
                video?.markers?.let { ms -> pv.setExtraAdGroupMarkers(ms.map { it.positionSec * 1000L }.toLongArray(), BooleanArray(ms.size)) }
                pv.setFullscreenButtonState(fullscreen)
            }, modifier = Modifier.fillMaxSize())
            error?.let { e ->
                Surface(color = Color.Black.copy(alpha = 0.8f), modifier = Modifier.fillMaxSize()) {
                    Column(verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(e.message, color = Color.White, modifier = Modifier.padding(24.dp))
                        Button({ vm.load() }) { Text("Retry") }
                    }
                }
            }
        }
    }

    if (fullscreen) {
        androidx.activity.compose.BackHandler { fullscreen = false }
        playerView(Modifier.fillMaxSize())
        return
    }

    Scaffold(topBar = { AppTopBar(video?.title ?: "Video lesson", if (offline) "Playing offline copy" else video?.chapterTitle, onBack = { nav.popBackStack() }) },
        snackbarHost = { SnackbarHost(snack) }) { pad ->
        Column(Modifier.padding(pad)) {
            playerView(Modifier.fillMaxWidth().aspectRatio(16f / 9f))
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                item {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        var speedMenu by remember { mutableStateOf(false) }
                        Box {
                            TextButton({ speedMenu = true }) { Icon(Icons.Default.Speed, null); Spacer(Modifier.width(4.dp)); Text("${speed}x") }
                            DropdownMenu(speedMenu, { speedMenu = false }) {
                                listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { s ->
                                    DropdownMenuItem(text = { Text("${s}x") }, onClick = { vm.setSpeed(s); speedMenu = false })
                                }
                            }
                        }
                        TextButton({ fullscreen = true }) { Icon(Icons.Default.Fullscreen, null); Text("Full screen") }
                        Spacer(Modifier.weight(1f))
                        if (isTeacher) TextButton({ newMarker = true }) { Icon(Icons.Default.AddLocation, null); Text("Marker") }
                        else if (video?.allowDownload == true) DownloadButton(dl, onDownload = { askNetwork = true }, onPause = vm::pauseDownload, onResume = vm::resumeDownload, onDelete = vm::deleteDownload)
                    }
                }
                video?.let { v ->
                    item {
                        Column(Modifier.padding(horizontal = 16.dp)) {
                            Text(v.title, style = MaterialTheme.typography.titleLarge)
                            Text(listOfNotNull(v.subjectName, v.chapterTitle, v.durationSec?.let(Dates::duration), Files.humanBytes(v.sizeBytes)).joinToString(" · "),
                                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            v.description?.let { Spacer(Modifier.height(8.dp)); Text(it) }
                            Spacer(Modifier.height(8.dp))
                            CitationList(v.citations) { c -> nav.openCitation(c) { m -> scope.launch { snack.showSnackbar(m) } } }
                        }
                    }
                    if (v.markers.isNotEmpty()) {
                        item { SectionHeader("Chapters") }
                        items(v.markers) { m ->
                            ListItem(headlineContent = { Text(m.title) }, leadingContent = { Text(Dates.duration(m.positionSec), style = MaterialTheme.typography.labelLarge) },
                                modifier = Modifier.clickable { vm.seekTo(m.positionSec) })
                        }
                    }
                }
            }
        }
    }

    if (askNetwork) {
        AlertDialog(onDismissRequest = { askNetwork = false }, title = { Text("Download for offline") }, text = {
            Text("Size: ${Files.humanBytes(video?.sizeBytes ?: 0)}. Free space: ${Files.humanBytes(Files.freeBytes(activity.filesDir))}.\nDownload only on Wi-Fi to save mobile data?")
        }, confirmButton = { TextButton({ vm.downloadVideo(false); askNetwork = false }) { Text("Wi-Fi only") } },
            dismissButton = { TextButton({ vm.downloadVideo(true); askNetwork = false }) { Text("Use mobile data") } })
    }
    if (newMarker) site.learnfastacademy.app.ui.academy.TextInputDialog("Add chapter marker", "Marker title (at current time)", onDismiss = { newMarker = false }) {
        vm.addMarker(it); newMarker = false
    }
}

@Composable
fun DownloadButton(dl: OfflineDownloadEntity?, onDownload: () -> Unit, onPause: () -> Unit, onResume: () -> Unit, onDelete: () -> Unit) {
    when (dl?.status) {
        null, TransferStatus.FAILED -> TextButton(onDownload) { Icon(Icons.Default.Download, null); Text(if (dl == null) "Download" else "Retry download") }
        TransferStatus.DONE -> TextButton(onDelete) { Icon(Icons.Default.DeleteOutline, null); Text("Remove download") }
        TransferStatus.PAUSED -> TextButton(onResume) { Icon(Icons.Default.PlayArrow, null); Text("Resume ${pct(dl)}%") }
        else -> TextButton(onPause) {
            CircularProgressIndicator(progress = { pct(dl) / 100f }, Modifier.size(18.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(6.dp)); Text(if (dl.status == TransferStatus.RUNNING) "Pause ${pct(dl)}%" else "Waiting…")
        }
    }
}

fun pct(d: OfflineDownloadEntity) = if (d.totalBytes > 0) (d.downloadedBytes * 100 / d.totalBytes).toInt() else 0
