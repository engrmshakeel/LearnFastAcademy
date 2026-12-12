package site.learnfastacademy.app.ui.live

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import kotlinx.serialization.json.JsonPrimitive
import site.learnfastacademy.app.domain.model.LiveEmbed
import site.learnfastacademy.app.domain.model.LiveJoin

/** The room the user just joined (handed from the live screens to [MeetScreen]). */
object MeetHolder { @Volatile var join: LiveJoin? = null }

/*
 * v1.5: live classes run inside the app. v1.8: the JaaS (8x8) room is now opened directly as the WebView's own page
 * instead of inside an iframe on a learnfastacademy.site page. The iframe needed third-party cookies and storage, which
 * Android's WebView blocks by default, so on many phones the room stayed blank. A loading screen, a "still loading"
 * hint and an "Open in browser" fallback make sure the user is never left looking at an empty screen.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MeetScreen(onLeave: () -> Unit) {
    val ctx = LocalContext.current
    val join = remember { MeetHolder.join }
    val e = join?.embed
    if (e == null || !e.domain.endsWith("8x8.vc") || e.jwt.isBlank()) {
        LaunchedEffect(Unit) { join?.url?.let { openRoom(ctx, it) }; onLeave() }
        return
    }
    val roomUrl = remember { meetUrl(e) }
    fun granted() = listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        .all { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }
    var asked by remember { mutableStateOf(granted()) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { asked = true }
    LaunchedEffect(Unit) { if (!asked) ask.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) }

    var web by remember { mutableStateOf<WebView?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(0) }
    var loaded by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf<String?>(null) }
    var slow by remember { mutableStateOf(false) }
    val onLeaveNow = rememberUpdatedState(onLeave)
    var left by remember { mutableStateOf(false) }
    // Leaving can be triggered from several WebView callbacks; only pop the screen once.
    val leave = remember { object { fun value() { if (!left) { left = true; onLeaveNow.value() } } } }
    BackHandler { confirm = true }
    DisposableEffect(Unit) { onDispose { web?.run { stopLoading(); loadUrl("about:blank"); destroy() }; MeetHolder.join = null } }
    LaunchedEffect(asked, loaded, failed) { if (asked && !loaded && failed == null) { kotlinx.coroutines.delay(20_000); slow = !loaded } }

    Column(Modifier.fillMaxSize().background(Color(0xFF111111)).systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("●", color = Color(0xFFF87171)); Spacer(Modifier.width(8.dp))
            Text(join.liveClass?.title ?: e.subject.ifBlank { "Live class" }, color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1)
            Button({ confirm = true }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))) { Text("Leave") }
        }
        if (!loaded && failed == null && progress in 1..99) LinearProgressIndicator(progress = { progress / 100f }, Modifier.fillMaxWidth())
        Box(Modifier.fillMaxSize()) {
            if (asked) AndroidView(modifier = Modifier.fillMaxSize(), factory = { c ->
                WebView(c).apply {
                    keepScreenOn = true
                    setBackgroundColor(android.graphics.Color.parseColor("#111111"))
                    with(settings) {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        databaseEnabled = true
                        mediaPlaybackRequiresUserGesture = false
                        javaScriptCanOpenWindowsAutomatically = false
                        setSupportMultipleWindows(false)
                        loadWithOverviewMode = true
                        useWideViewPort = true
                        // Jitsi treats Android's WebView marker ("; wv") as an unsupported browser; present as Chrome.
                        userAgentString = userAgentString.replace("; wv)", ")").replace(Regex("Version/\\d+(\\.\\d+)* "), "")
                    }
                    val wv = this
                    CookieManager.getInstance().apply { setAcceptCookie(true); setAcceptThirdPartyCookies(wv, true) }
                    webChromeClient = object : WebChromeClient() {
                        override fun onPermissionRequest(request: PermissionRequest) {
                            val host = request.origin.host.orEmpty()
                            val ok = host == e.domain || host.endsWith(".8x8.vc")
                            val allowed = request.resources.filter { it == PermissionRequest.RESOURCE_AUDIO_CAPTURE || it == PermissionRequest.RESOURCE_VIDEO_CAPTURE }
                            if (ok && allowed.isNotEmpty()) request.grant(allowed.toTypedArray()) else request.deny()
                        }
                        override fun onProgressChanged(view: WebView, newProgress: Int) {
                            progress = newProgress
                            if (newProgress >= 100) loaded = true
                        }
                        override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                            if (m.messageLevel() == ConsoleMessage.MessageLevel.ERROR) Log.w("LfaMeet", "${m.message()} (${m.sourceId()}:${m.lineNumber()})")
                            return true
                        }
                    }
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                            val host = req.url.host.orEmpty()
                            if (host == e.domain || host.endsWith(".8x8.vc")) {
                                // After "hang up" Jitsi moves to its close page: go back to the app instead.
                                if (req.isForMainFrame && req.url.path.orEmpty().contains("/static/close")) { leave.value(); return true }
                                return false
                            }
                            if (req.isForMainFrame) runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, req.url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            return true
                        }
                        override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                            if (url.orEmpty().contains("/static/close")) leave.value()
                        }
                        override fun onPageFinished(view: WebView, url: String?) { loaded = true }
                        override fun onReceivedError(view: WebView, req: WebResourceRequest, err: WebResourceError) {
                            if (req.isForMainFrame) failed = "Could not open the class room (${err.description}). Check your internet and try again."
                        }
                        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                            failed = "The class room stopped. Tap Try again to rejoin."
                            web = null
                            runCatching { (view.parent as? android.view.ViewGroup)?.removeView(view); view.destroy() }
                            return true
                        }
                    }
                    loadUrl(roomUrl)
                    web = this
                }
            })
            if (!asked || (!loaded && failed == null)) Column(Modifier.fillMaxSize().background(Color(0xFF111111)).padding(24.dp),
                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = Color.White)
                Spacer(Modifier.height(16.dp))
                Text(if (!asked) "Allow camera and microphone to join the class…" else "Opening the class room…", color = Color.White)
                if (slow) {
                    Spacer(Modifier.height(12.dp))
                    Text("This is taking longer than usual.", color = Color(0xFFBBBBBB))
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton({ openRoom(ctx, e.url.ifBlank { roomUrl }) }) { Text("Open in browser", color = Color.White) }
                }
            }
            failed?.let { msg ->
                Column(Modifier.fillMaxSize().background(Color(0xFF111111)).padding(24.dp),
                    verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(msg, color = Color.White)
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button({ failed = null; loaded = false; slow = false; progress = 0; web?.loadUrl(roomUrl) ?: leave.value() }) { Text("Try again") }
                        OutlinedButton({ openRoom(ctx, e.url.ifBlank { roomUrl }) }) { Text("Open in browser", color = Color.White) }
                    }
                }
            }
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("Leave the class?") },
        text = { Text(if (e.isModerator) "Students stay in the room until you end the class from its page." else "You can join again while the class is live.") },
        confirmButton = { Button({ confirm = false; web?.run { stopLoading(); loadUrl("about:blank") }; leave.value() }) { Text("Leave") } },
        dismissButton = { TextButton({ confirm = false }) { Text("Stay") } })
}

/**
 * The room's own address on 8x8.vc with the sign-in token, plus Jitsi's URL-hash settings
 * (values are JSON, URL-encoded, so names with quotes or spaces are safe).
 */
internal fun meetUrl(e: LiveEmbed): String {
    val base = e.url.substringBefore('#').ifBlank {
        "https://${e.domain}/${e.room.split('/').joinToString("/") { Uri.encode(it) }}?jwt=${Uri.encode(e.jwt)}"
    }
    fun j(v: String) = Uri.encode(JsonPrimitive(v).toString())
    val hash = listOf(
        "config.prejoinConfig.enabled=true",
        "config.disableDeepLinking=true",
        "config.startWithAudioMuted=${!e.isModerator}",
        "interfaceConfig.MOBILE_APP_PROMO=false",
        "interfaceConfig.SHOW_JITSI_WATERMARK=false",
    ) + listOfNotNull(
        e.displayName.takeIf { it.isNotBlank() }?.let { "userInfo.displayName=${j(it)}" },
        e.subject.takeIf { it.isNotBlank() }?.let { "config.subject=${j(it)}" },
    )
    return base + "#" + hash.joinToString("&")
}
