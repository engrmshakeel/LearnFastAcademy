package site.learnfastacademy.app.ui.more

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import android.content.Context
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import site.learnfastacademy.app.data.work.UpdateDownloadWorker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import site.learnfastacademy.app.core.config.AppInfo
import site.learnfastacademy.app.core.network.Outcome
import site.learnfastacademy.app.data.repository.UpdateRepository
import site.learnfastacademy.app.domain.model.AppVersionInfo
import java.io.File
import javax.inject.Inject

/** v1.7 in-app update states. */
sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val info: AppVersionInfo) : UpdateState
    data class Downloading(val info: AppVersionInfo, val progress: Float) : UpdateState
    data class Ready(val info: AppVersionInfo, val apk: File) : UpdateState
    data class Failed(val message: String, val info: AppVersionInfo? = null) : UpdateState
}

@HiltViewModel
class UpdateViewModel @Inject constructor(private val repo: UpdateRepository, @ApplicationContext private val ctx: Context) : ViewModel() {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state = _state.asStateFlow()
    /** v1.9: the newer version (for the red notice and badges) and a background-downloaded APK, if any. */
    val available = repo.available
    val readyApk = repo.readyApk
    /** Progress 0..100 of a background download, or null when none is running. */
    val backgroundProgress = WorkManager.getInstance(ctx).getWorkInfosForUniqueWorkFlow(UpdateDownloadWorker.NAME)
        .map { l -> l.firstOrNull { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED }?.progress?.getInt(UpdateDownloadWorker.KEY_PROGRESS, 0) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * [quiet] = automatic check (start-up, coming back to the app): never "up to date" or errors, and the dialog only
     * the first time a version is seen — after that the red notice stays instead of the dialog coming back again and again.
     */
    fun check(quiet: Boolean = false) {
        if (_state.value is UpdateState.Checking || _state.value is UpdateState.Downloading) return
        if (quiet) {
            viewModelScope.launch {
                val info = (repo.check() as? Outcome.Success)?.value ?: return@launch
                if (repo.firstNoticeFor(info.latestVersionCode) && _state.value == UpdateState.Idle) _state.value = UpdateState.Available(info)
            }
            return
        }
        _state.value = UpdateState.Checking
        viewModelScope.launch {
            _state.value = when (val r = repo.check()) {
                is Outcome.Success -> r.value?.let { info -> repo.firstNoticeFor(info.latestVersionCode); readyOrAvailable(info) } ?: UpdateState.UpToDate
                is Outcome.Failure -> UpdateState.Failed(r.error.message)
            }
        }
    }

    private fun readyOrAvailable(info: AppVersionInfo): UpdateState =
        repo.readyApk.value?.takeIf { it.name.contains(info.latestVersionName) }?.let { UpdateState.Ready(info, it) } ?: UpdateState.Available(info)

    /** Opens the dialog for the known update (from the red notice). */
    fun open() { repo.available.value?.let { _state.value = readyOrAvailable(it) } ?: check() }

    /** v1.9: download with a notification while the app is used; a "ready to install" notification follows. */
    fun downloadInBackground() { UpdateDownloadWorker.start(ctx); _state.value = UpdateState.Idle }

    fun download(info: AppVersionInfo) {
        _state.value = UpdateState.Downloading(info, 0f)
        viewModelScope.launch {
            _state.value = try {
                val apk = repo.download(info) { p -> _state.value = UpdateState.Downloading(info, p) }
                UpdateState.Ready(info, apk)
            } catch (e: Exception) {
                UpdateState.Failed(e.message ?: "Download failed. Please try again.", info)
            }
        }
    }

    fun canInstall() = repo.canInstall()
    fun allowInstalls() = repo.openInstallPermission()
    fun install(apk: File) = repo.install(apk)

    fun dismiss() { _state.value = UpdateState.Idle }
}

/** Shows the update dialog for the current state (nothing when idle). */
@Composable
fun UpdateDialog(vm: UpdateViewModel) {
    val s by vm.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var waitingForPermission by remember { mutableStateOf(false) }
    // Coming back from the "Install unknown apps" setting: continue installing.
    LaunchedEffect(waitingForPermission) {
        if (!waitingForPermission) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val r = vm.state.value
            if (r is UpdateState.Ready && vm.canInstall()) { waitingForPermission = false; vm.install(r.apk) }
        }
    }
    when (val st = s) {
        UpdateState.Idle -> Unit
        UpdateState.Checking -> AlertDialog(onDismissRequest = {}, icon = { Icon(Icons.Default.SystemUpdate, null) }, title = { Text("Checking for updates…") },
            text = { LinearProgressIndicator(Modifier.fillMaxWidth()) }, confirmButton = {})
        UpdateState.UpToDate -> AlertDialog(onDismissRequest = vm::dismiss, icon = { Icon(Icons.Default.SystemUpdate, null) }, title = { Text("You're up to date") },
            text = { Text("${AppInfo.NAME} ${AppInfo.VERSION_NAME} is the latest version.") }, confirmButton = { TextButton(vm::dismiss) { Text("OK") } })
        is UpdateState.Available -> AlertDialog(onDismissRequest = vm::dismiss, icon = { Icon(Icons.Default.SystemUpdate, null) },
            title = { Text("Update available: ${st.info.latestVersionName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("You have version ${AppInfo.VERSION_NAME}." + (st.info.apkSize?.let { " Download size: %.1f MB.".format(it / 1048576.0) } ?: ""))
                    st.info.releaseNotes.take(6).forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    Button({ vm.download(st.info) }) { Text("Download & install now") }
                    TextButton(vm::downloadInBackground) { Text("Download in background") }
                }
            },
            dismissButton = { TextButton(vm::dismiss) { Text("Later") } })
        is UpdateState.Downloading -> AlertDialog(onDismissRequest = {}, title = { Text("Downloading ${st.info.latestVersionName}…") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LinearProgressIndicator({ st.progress }, Modifier.fillMaxWidth())
                    Text("${(st.progress * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                }
            }, confirmButton = {})
        is UpdateState.Ready -> AlertDialog(onDismissRequest = vm::dismiss, icon = { Icon(Icons.Default.SystemUpdate, null) },
            title = { Text("Ready to install") },
            text = {
                Text(if (vm.canInstall()) "The update was downloaded and checked. Tap Install, then confirm on the next screen."
                     else "Android needs your permission once: allow \"Install unknown apps\" for ${AppInfo.NAME}, then come back.")
            },
            confirmButton = {
                Button({ if (vm.canInstall()) vm.install(st.apk) else { waitingForPermission = true; vm.allowInstalls() } }) {
                    Text(if (vm.canInstall()) "Install" else "Allow & install")
                }
            },
            dismissButton = { TextButton(vm::dismiss) { Text("Later") } })
        is UpdateState.Failed -> AlertDialog(onDismissRequest = vm::dismiss, title = { Text("Update failed") }, text = { Text(st.message) },
            confirmButton = { if (st.info != null) Button({ vm.download(st.info) }) { Text("Try again") } else TextButton(vm::dismiss) { Text("OK") } },
            dismissButton = { if (st.info != null) TextButton(vm::dismiss) { Text("Cancel") } })
    }
}

/**
 * Checks quietly when the signed-in app opens and each time it comes back to the screen (at most every 30 min).
 * v1.9: the dialog appears once per new version; afterwards [UpdateNotice] shows a red notice instead.
 */
@Composable
fun AutoUpdateCheck(vm: UpdateViewModel = hiltViewModel(key = "auto-update")) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(Unit) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val now = System.currentTimeMillis()
            if (now - lastAutoCheck > 30 * 60_000L) { lastAutoCheck = now; vm.check(quiet = true) }
        }
    }
    UpdateDialog(vm)
}
private var lastAutoCheck = 0L

/** v1.9: red "Update available" notice at the top of the app until the update is installed. */
@Composable
fun UpdateNotice(vm: UpdateViewModel = hiltViewModel(key = "auto-update")) {
    val info by vm.available.collectAsStateWithLifecycle()
    val ready by vm.readyApk.collectAsStateWithLifecycle()
    val progress by vm.backgroundProgress.collectAsStateWithLifecycle()
    val i = info ?: return
    val text = when {
        progress != null -> "Downloading update ${i.latestVersionName}… ${progress}%"
        ready != null -> "Update ${i.latestVersionName} is ready — tap to install"
        else -> "Update ${i.latestVersionName} available — tap to update"
    }
    Surface(color = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError,
        modifier = Modifier.fillMaxWidth().clickable(enabled = progress == null) { vm.open() }) {
        Row(Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.SystemUpdate, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
            Text(text, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            if (progress != null) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onError)
        }
    }
}
