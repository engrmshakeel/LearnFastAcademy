package site.learnfastacademy.app.ui.live

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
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
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import site.learnfastacademy.app.core.config.AppInfo
import site.learnfastacademy.app.domain.model.LiveEmbed
import site.learnfastacademy.app.domain.model.LiveJoin

/** The room the user just joined (handed from the live screens to [MeetScreen]). */
object MeetHolder { @Volatile var join: LiveJoin? = null }

/*
 * v1.5: live classes run inside the app. The JaaS (8x8) room is loaded with Jitsi's iframe API in a WebView, so
 * students and teachers never leave the app. Camera and microphone are asked for first and only given to the room.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MeetScreen(onLeave: () -> Unit) {
    val ctx = LocalContext.current
    val join = remember { MeetHolder.join }
    val e = join?.embed
    if (e == null || !e.scriptUrl.startsWith("https://${e.domain}/") || !e.domain.endsWith("8x8.vc")) {
        LaunchedEffect(Unit) { join?.url?.let { openRoom(ctx, it) }; onLeave() }
        return
    }
    fun granted() = listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        .all { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }
    var asked by remember { mutableStateOf(granted()) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { asked = true }
    LaunchedEffect(Unit) { if (!asked) ask.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) }

    var web by remember { mutableStateOf<WebView?>(null) }
    var confirm by remember { mutableStateOf(false) }
    val leave = rememberUpdatedState(onLeave)
    BackHandler { confirm = true }
    DisposableEffect(Unit) { onDispose { web?.run { loadUrl("about:blank"); destroy() }; MeetHolder.join = null } }

    Column(Modifier.fillMaxSize().background(Color(0xFF111111)).systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("●", color = Color(0xFFF87171)); Spacer(Modifier.width(8.dp))
            Text(join.liveClass?.title ?: e.subject.ifBlank { "Live class" }, color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1)
            Button({ confirm = true }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))) { Text("Leave") }
        }
        if (!asked) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        else AndroidView(modifier = Modifier.fillMaxSize(), factory = { c ->
            WebView(c).apply {
                keepScreenOn = true
                setBackgroundColor(android.graphics.Color.parseColor("#111111"))
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                val main = Handler(Looper.getMainLooper())
                addJavascriptInterface(object {
                    @JavascriptInterface fun leave() { main.post { leave.value() } }
                }, "LfaMeet")
                webChromeClient = object : WebChromeClient() {
                    override fun onPermissionRequest(request: PermissionRequest) {
                        val host = request.origin.host.orEmpty()
                        val ok = host == e.domain || host.endsWith(".8x8.vc") || host == AppInfo.DOMAIN
                        val allowed = request.resources.filter { it == PermissionRequest.RESOURCE_AUDIO_CAPTURE || it == PermissionRequest.RESOURCE_VIDEO_CAPTURE }
                        if (ok && allowed.isNotEmpty()) request.grant(allowed.toTypedArray()) else request.deny()
                    }
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                        val host = req.url.host.orEmpty()
                        if (host == e.domain || host.endsWith(".8x8.vc")) return false
                        if (req.isForMainFrame) runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, req.url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        return true
                    }
                }
                loadDataWithBaseURL("${AppInfo.WEBSITE}/meet/", meetPage(e), "text/html", "utf-8", null)
                web = this
            }
        })
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("Leave the class?") },
        text = { Text(if (e.isModerator) "Students stay in the room until you end the class from its page." else "You can join again while the class is live.") },
        confirmButton = { Button({ confirm = false; web?.evaluateJavascript("try{window.lfaApi&&window.lfaApi.executeCommand('hangup')}catch(e){}", null); onLeave() }) { Text("Leave") } },
        dismissButton = { TextButton({ confirm = false }) { Text("Stay") } })
}

/** A tiny page that opens the room with Jitsi's iframe API (values passed as JSON, never as raw HTML). */
private fun meetPage(e: LiveEmbed): String {
    val cfg = buildJsonObject {
        put("domain", e.domain); put("room", e.room); put("jwt", e.jwt); put("script", e.scriptUrl)
        put("name", e.displayName); put("subject", e.subject); put("moderator", e.isModerator)
    }.toString().replace("</", "<\\/")
    return """<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<style>html,body,#m{margin:0;height:100%;background:#111;color:#fff;font:16px sans-serif}p{padding:24px}</style></head>
<body><div id="m"></div><script>
var C=$cfg;
function fail(){document.getElementById('m').innerHTML='<p>Could not open the class room. Check your internet and try again.</p>';}
var s=document.createElement('script');s.src=C.script;s.onerror=fail;s.onload=function(){try{
 var api=new JitsiMeetExternalAPI(C.domain,{roomName:C.room,jwt:C.jwt,parentNode:document.getElementById('m'),width:'100%',height:'100%',
  userInfo:{displayName:C.name},
  configOverwrite:{subject:C.subject,prejoinConfig:{enabled:true},disableDeepLinking:true,startWithAudioMuted:!C.moderator},
  interfaceConfigOverwrite:{MOBILE_APP_PROMO:false,SHOW_JITSI_WATERMARK:false}});
 window.lfaApi=api;api.addListener('readyToClose',function(){LfaMeet.leave();});
}catch(x){fail();}};document.head.appendChild(s);
</script></body></html>"""
}
