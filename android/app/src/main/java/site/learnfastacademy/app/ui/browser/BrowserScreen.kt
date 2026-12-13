package site.learnfastacademy.app.ui.browser

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import site.learnfastacademy.app.ui.components.heroBrush

/*
 * v2.2 Built-in browser: news links (Education updates and links in academy News posts) open inside the app, so readers
 * stay in Learn Fast Academy. It is a plain, locked-down WebView: web pages only (http/https), no access to the app's
 * files or sign-in, nothing from the app is ever sent to the page. Other links (WhatsApp, YouTube, Play Store, phone,
 * e-mail, downloads) are handed to the phone's own apps. "Open in browser" is always one tap away.
 */

/** Opens a web link in the built-in browser (set by the navigation host). Null outside the signed-in app. */
val LocalInAppBrowser = staticCompositionLocalOf<((url: String, title: String?) -> Unit)?> { null }

private val OUTSIDE_HOSTS = listOf("youtube.com", "youtu.be", "wa.me", "whatsapp.com", "play.google.com", "maps.google.", "goo.gl/maps",
    "facebook.com", "instagram.com", "t.me", "tiktok.com")

/** True for http(s) pages the built-in browser should show; false for links that belong to another app. */
fun opensInApp(url: String): Boolean {
    val u = runCatching { java.net.URI(url.trim()) }.getOrNull() ?: return false
    val host = u.host?.lowercase()?.removePrefix("www.") ?: return false
    if (u.scheme?.lowercase() !in setOf("http", "https") || host.isBlank()) return false
    val path = host + (u.rawPath ?: "")
    return OUTSIDE_HOSTS.none { h -> path.startsWith(h) || host.endsWith(".$h") }
}

fun openOutside(ctx: Context, url: String): Boolean = runCatching {
    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
}.getOrElse { Toast.makeText(ctx, "No app on this phone can open this link.", Toast.LENGTH_SHORT).show(); false }

/** The link opener every news screen uses: built-in browser for web pages, the phone's apps for everything else. */
@Composable
fun rememberLinkOpener(): (url: String, title: String?) -> Unit {
    val ctx = LocalContext.current
    val inApp = LocalInAppBrowser.current
    return remember(inApp) { { url, title -> if (inApp != null && opensInApp(url)) inApp(url.trim(), title) else openOutside(ctx, url) } }
}

private const val PREFS = "browser"
private val ZOOMS = listOf(100, 115, 130, 150, 85)

private fun hostOf(url: String?) = runCatching { Uri.parse(url).host?.removePrefix("www.") }.getOrNull().orEmpty()

@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(startUrl: String, startTitle: String, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    var web by remember { mutableStateOf<WebView?>(null) }
    var url by rememberSaveable { mutableStateOf(startUrl) }
    var title by rememberSaveable { mutableStateOf(startTitle) }
    var progress by remember { mutableIntStateOf(0) }
    var canBack by remember { mutableStateOf(false) }
    var canForward by remember { mutableStateOf(false) }
    var secure by remember { mutableStateOf(startUrl.startsWith("https://")) }
    var failed by remember { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }
    var zoom by remember { mutableIntStateOf(prefs.getInt("text_zoom", 100)) }
    var gen by remember { mutableIntStateOf(0) } // a new WebView after a crash

    fun refreshNav(v: WebView) { canBack = v.canGoBack(); canForward = v.canGoForward() }
    BackHandler { val v = web; if (v != null && v.canGoBack()) v.goBack() else onClose() }
    DisposableEffect(Unit) { onDispose { web?.apply { stopLoading(); loadUrl("about:blank"); destroy() }; web = null } }

    Scaffold(topBar = {
        Column(Modifier.background(heroBrush())) {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, titleContentColor = Color.White,
                    navigationIconContentColor = Color.White, actionIconContentColor = Color.White),
                navigationIcon = { IconButton(onClose) { Icon(Icons.Default.Close, "Close") } },
                title = {
                    Column {
                        Text(title.ifBlank { hostOf(url).ifBlank { "Loading…" } }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (secure) Icon(Icons.Default.Lock, "Secure connection", Modifier.size(12.dp))
                            Spacer(Modifier.width(3.dp))
                            Text(hostOf(url), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = .85f))
                        }
                    }
                },
                actions = {
                    IconButton({ web?.goBack() }, enabled = canBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                    IconButton({ web?.goForward() }, enabled = canForward) { Icon(Icons.AutoMirrored.Filled.ArrowForward, "Forward") }
                    Box {
                        IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "More") }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem({ Text("Reload") }, leadingIcon = { Icon(Icons.Default.Refresh, null) },
                                onClick = { menu = false; failed = null; web?.reload() })
                            DropdownMenuItem({ Text("Share link") }, leadingIcon = { Icon(Icons.Default.Share, null) }, onClick = {
                                menu = false
                                runCatching { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                                    .putExtra(Intent.EXTRA_SUBJECT, title).putExtra(Intent.EXTRA_TEXT, url), "Share link")) }
                            })
                            DropdownMenuItem({ Text("Copy link") }, leadingIcon = { Icon(Icons.Default.ContentCopy, null) }, onClick = {
                                menu = false
                                (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Link", url))
                                Toast.makeText(ctx, "Link copied", Toast.LENGTH_SHORT).show()
                            })
                            DropdownMenuItem({ Text("Text size: $zoom%") }, leadingIcon = { Icon(Icons.Default.FormatSize, null) }, onClick = {
                                zoom = ZOOMS[(ZOOMS.indexOf(zoom).coerceAtLeast(0) + 1) % ZOOMS.size]
                                prefs.edit().putInt("text_zoom", zoom).apply(); web?.settings?.textZoom = zoom
                            })
                            DropdownMenuItem({ Text("Open in browser") }, leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, null) },
                                onClick = { menu = false; openOutside(ctx, url) })
                        }
                    }
                })
            if (progress in 1..99) LinearProgressIndicator({ progress / 100f }, Modifier.fillMaxWidth().height(3.dp), color = Color.White,
                trackColor = Color.White.copy(alpha = .25f))
            else Spacer(Modifier.height(3.dp))
        }
    }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            key(gen) { AndroidView(modifier = Modifier.fillMaxSize(), factory = { c ->
                WebView(c).apply {
                    settings.apply {
                        javaScriptEnabled = true          // most news websites need it
                        domStorageEnabled = true
                        allowFileAccess = false; allowContentAccess = false
                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        setGeolocationEnabled(false)
                        setSupportMultipleWindows(false)  // "open in new tab" links load here
                        javaScriptCanOpenWindowsAutomatically = false
                        loadWithOverviewMode = true; useWideViewPort = true
                        builtInZoomControls = true; displayZoomControls = false
                        textZoom = zoom
                        mediaPlaybackRequiresUserGesture = true
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView, newProgress: Int) { progress = newProgress }
                        override fun onReceivedTitle(view: WebView, t: String?) { if (!t.isNullOrBlank() && !t.startsWith("http")) title = t }
                    }
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                            val u = req.url.toString()
                            if (opensInApp(u)) return false
                            if (req.isForMainFrame) openOutside(c, u)
                            return true
                        }
                        override fun onPageStarted(view: WebView, u: String?, favicon: Bitmap?) {
                            if (u != null && u != "about:blank") { url = u; secure = u.startsWith("https://") }
                            failed = null; refreshNav(view)
                        }
                        override fun onPageFinished(view: WebView, u: String?) { progress = 100; refreshNav(view) }
                        override fun doUpdateVisitedHistory(view: WebView, u: String?, isReload: Boolean) {
                            if (u != null && u != "about:blank") url = u
                            refreshNav(view)
                        }
                        override fun onReceivedError(view: WebView, req: WebResourceRequest, err: WebResourceError) {
                            if (req.isForMainFrame) failed = "This page could not be opened (${err.description}). Check your internet and try again."
                        }
                        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                            failed = "The page stopped working. Tap Try again."
                            if (web === view) web = null
                            view.destroy()
                            return true
                        }
                    }
                    // Downloads (PDF notices, forms…) go to the phone's browser or download app.
                    setDownloadListener { u, _, _, _, _ -> openOutside(c, u) }
                    web = this
                    if (opensInApp(url)) loadUrl(url) else failed = "This link cannot be opened inside the app."
                }
            }) }
            failed?.let { msg ->
                Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(24.dp),
                    verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.WifiOff, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(12.dp))
                    Text(msg, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (opensInApp(url)) Button({ failed = null; val v = web; if (v != null) v.reload() else gen++ }) { Text("Try again") }
                        OutlinedButton({ openOutside(ctx, url) }) { Text("Open in browser") }
                    }
                }
            }
        }
    }
}
