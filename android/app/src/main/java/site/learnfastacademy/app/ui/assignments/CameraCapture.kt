package site.learnfastacademy.app.ui.assignments

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavHostController
import coil.compose.AsyncImage
import site.learnfastacademy.app.core.util.Files
import java.io.File

/**
 * Built-in camera for photographing handwritten notebook pages. Multiple pages
 * per assignment, preview strip with retake/delete, flash toggle; returns the
 * captured file paths to the assignment screen.
 */
@Composable
fun CameraCaptureScreen(nav: NavHostController) {
    val ctx = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var askedOnce by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it; askedOnce = true }
    LaunchedEffect(Unit) { if (!granted) permission.launch(Manifest.permission.CAMERA) }

    val shots = remember { mutableStateListOf<String>() }
    var flash by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val imageCapture = remember { ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).build() }
    LaunchedEffect(flash) { imageCapture.flashMode = if (flash) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF }

    fun finish() {
        nav.previousBackStackEntry?.savedStateHandle?.set(CAPTURED_PAGES_KEY, ArrayList(shots))
        nav.popBackStack()
    }

    if (!granted) {
        Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.NoPhotography, null, Modifier.size(56.dp))
            Spacer(Modifier.height(12.dp))
            Text("Camera permission is needed to photograph your notebook pages.", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(16.dp))
            Button({ permission.launch(Manifest.permission.CAMERA) }) { Text("Allow camera") }
            if (askedOnce) TextButton({
                ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null)))
            }) { Text("Open app settings") }
            TextButton({ nav.popBackStack() }) { Text("Use gallery instead") }
        }
        return
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory = { c ->
            PreviewView(c).also { view ->
                val future = ProcessCameraProvider.getInstance(c)
                future.addListener({
                    runCatching {
                        val provider = future.get()
                        val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
                        provider.unbindAll()
                        provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture)
                    }.onFailure { error = "Could not start the camera: ${it.message}" }
                }, ContextCompat.getMainExecutor(c))
            }
        }, modifier = Modifier.fillMaxSize())

        // top bar
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ nav.popBackStack() }) { Icon(Icons.Default.Close, "Close", tint = Color.White) }
            Text("Page ${shots.size + 1}", color = Color.White, modifier = Modifier.weight(1f))
            IconButton({ flash = !flash }) { Icon(if (flash) Icons.Default.FlashOn else Icons.Default.FlashOff, "Flash", tint = Color.White) }
        }
        error?.let { Text(it, color = Color.White, modifier = Modifier.align(Alignment.Center).padding(24.dp)) }

        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.5f)).navigationBarsPadding().padding(12.dp)) {
            if (shots.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(shots) { i, path ->
                        Box(Modifier.size(56.dp, 72.dp).border(1.dp, Color.White)) {
                            AsyncImage(File(path), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            Icon(Icons.Default.Close, "Delete page", tint = Color.White,
                                modifier = Modifier.align(Alignment.TopEnd).size(18.dp).background(Color.Black.copy(alpha = 0.6f)).clickable { File(path).delete(); shots.removeAt(i) })
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                TextButton({ shots.removeLastOrNull()?.let { File(it).delete() } }, enabled = shots.isNotEmpty()) { Text("Retake", color = Color.White) }
                Box(
                    Modifier.size(72.dp).border(4.dp, Color.White, CircleShape).padding(6.dp).background(if (busy) Color.Gray else Color.White, CircleShape)
                        .clickable(enabled = !busy) {
                            busy = true
                            val file = File(Files.captureDir(ctx), "page_${System.currentTimeMillis()}.jpg")
                            imageCapture.takePicture(ImageCapture.OutputFileOptions.Builder(file).build(), ContextCompat.getMainExecutor(ctx),
                                object : ImageCapture.OnImageSavedCallback {
                                    override fun onImageSaved(r: ImageCapture.OutputFileResults) { shots += file.absolutePath; busy = false }
                                    override fun onError(e: ImageCaptureException) { error = "Capture failed: ${e.message}"; busy = false }
                                })
                        },
                )
                Button({ finish() }, enabled = shots.isNotEmpty()) { Text("Done (${shots.size})") }
            }
        }
    }
}
