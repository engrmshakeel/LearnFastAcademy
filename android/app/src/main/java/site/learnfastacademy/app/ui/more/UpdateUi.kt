package site.learnfastacademy.app.ui.more

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
class UpdateViewModel @Inject constructor(private val repo: UpdateRepository) : ViewModel() {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state = _state.asStateFlow()

    /** [quiet] = automatic check at start-up: only an available update is shown, never "up to date" or errors. */
    fun check(quiet: Boolean = false) {
        if (_state.value is UpdateState.Checking || _state.value is UpdateState.Downloading) return
        if (quiet && dismissedThisRun) return
        _state.value = UpdateState.Checking
        viewModelScope.launch {
            _state.value = when (val r = repo.check()) {
                is Outcome.Success -> r.value?.let { UpdateState.Available(it) } ?: if (quiet) UpdateState.Idle else UpdateState.UpToDate
                is Outcome.Failure -> if (quiet) UpdateState.Idle else UpdateState.Failed(r.error.message)
            }
        }
    }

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

    fun dismiss() { dismissedThisRun = true; _state.value = UpdateState.Idle }

    private companion object { var dismissedThisRun = false }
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
            confirmButton = { Button({ vm.download(st.info) }) { Text("Download & install") } },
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

/** Checks quietly once when the signed-in app opens; shows the dialog only when a newer version exists. */
@Composable
fun AutoUpdateCheck(vm: UpdateViewModel = hiltViewModel()) {
    LaunchedEffect(Unit) { vm.check(quiet = true) }
    UpdateDialog(vm)
}
