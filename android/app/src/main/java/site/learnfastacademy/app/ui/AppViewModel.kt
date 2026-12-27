package site.learnfastacademy.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import site.learnfastacademy.app.core.network.NetworkMonitor
import site.learnfastacademy.app.core.network.SessionEvents
import site.learnfastacademy.app.core.storage.AppSettings
import site.learnfastacademy.app.core.storage.SettingsStore
import site.learnfastacademy.app.core.storage.ThemeMode
import site.learnfastacademy.app.data.repository.AcademyRepository
import site.learnfastacademy.app.data.repository.AuthRepository
import site.learnfastacademy.app.data.repository.SyncManager
import site.learnfastacademy.app.data.repository.SyncStatus
import site.learnfastacademy.app.core.network.Outcome
import site.learnfastacademy.app.core.network.AppError
import site.learnfastacademy.app.core.config.AppInfo
import site.learnfastacademy.app.domain.model.Batch
import site.learnfastacademy.app.domain.model.User
import javax.inject.Inject

sealed interface SessionState {
    data object Loading : SessionState
    data object SignedOut : SessionState
    data class SignedIn(val user: User) : SessionState
}

/** Activity-scoped state: session, theme, connectivity and the selected tuition batch. */
@HiltViewModel
class AppViewModel @Inject constructor(
    private val settingsStore: SettingsStore,
    private val auth: AuthRepository,
    private val academy: AcademyRepository,
    private val sync: SyncManager,
    network: NetworkMonitor,
    events: SessionEvents,
) : ViewModel() {

    val settings: StateFlow<AppSettings> = settingsStore.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    // v1.9: link from a tapped phone notification, opened once the signed-in shell is shown
    private val _pendingLink = MutableStateFlow<String?>(null)
    val pendingLink = _pendingLink.asStateFlow()
    fun openLink(link: String?) { if (!link.isNullOrBlank()) _pendingLink.value = link }
    fun linkOpened() { _pendingLink.value = null }

    val session: StateFlow<SessionState> = auth.currentUser
        .map { if (it == null) SessionState.SignedOut else SessionState.SignedIn(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, SessionState.Loading)

    /** v2.6 username + password shown once after sign-up. */
    val welcome = auth.welcome
    fun welcomeShown() = auth.welcomeShown()

    val online: StateFlow<Boolean> = network.online.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    private val _batches = MutableStateFlow<List<Batch>>(emptyList())
    val batches: StateFlow<List<Batch>> = _batches.asStateFlow()

    val selectedBatch: StateFlow<Batch?> = combine(_batches, settings) { list, s ->
        list.firstOrNull { it.id == s.selectedBatchId } ?: list.firstOrNull { !it.isArchived } ?: list.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Emitted when the server rejects our refresh token (password reset / deactivated). */
    val forcedLogout: SharedFlow<Unit> = events.loggedOut

    val syncStatus: StateFlow<SyncStatus> = sync.status

    /** True once after installing a new version: shows the "What's new" sheet. */
    val showWhatsNew: StateFlow<Boolean> = settingsStore.settings
        .map { it.seenWhatsNew < AppInfo.VERSION_CODE }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun dismissWhatsNew() = viewModelScope.launch { settingsStore.setSeenWhatsNew(AppInfo.VERSION_CODE) }

    /** One-shot messages for the shell's snackbar (sync results). */
    private val _toasts = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val toasts: SharedFlow<String> = _toasts.asSharedFlow()

    init {
        // Runs on every sign-in, including signing in again as the same user after a logout
        // (v1.0 skipped that case, so the second session never loaded its batches).
        viewModelScope.launch {
            // v2.1: also runs again once a temporary password has been replaced (the same user, now allowed to load data)
            session.map { (it as? SessionState.SignedIn)?.user?.let { u -> u.id to u.mustChangePassword } }.distinctUntilChanged().collect { key ->
                val uid = key?.first
                _batches.value = emptyList()
                if (key?.second == true) return@collect // the password screen comes first
                if (uid != null) {
                    val me = auth.refreshMe()
                    val err = (me as? Outcome.Failure)?.error
                    if (err is AppError.Forbidden) {
                        // Account paused, rejected or waiting for approval (v1.3 access rules).
                        _toasts.emit(err.message)
                        auth.logout()
                        return@collect
                    }
                    loadBatches()
                    sync.onSignedIn(uid)
                }
            }
        }
        viewModelScope.launch { forcedLogout.collect { auth.logout() } }
    }

    fun loadBatches() = viewModelScope.launch {
        (academy.batches() as? Outcome.Success)?.let { _batches.value = it.value.data }
    }

    /** "Sync now": refresh profile, batches and every open screen; restart queued uploads. */
    fun syncNow() = viewModelScope.launch {
        val msg = sync.syncNow()
        if (sync.status.value.lastSyncedAt != null) loadBatches()
        _toasts.emit(msg)
    }

    fun selectBatch(id: Long) = viewModelScope.launch { settingsStore.setSelectedBatch(id) }

    private val _tabRequest = MutableStateFlow<Int?>(null)
    /** v1.4: a screen asks the main shell to switch tab (e.g. "Open course" → Library). */
    val tabRequest: StateFlow<Int?> = _tabRequest.asStateFlow()
    fun openTab(index: Int) { _tabRequest.value = index }
    fun tabOpened() { _tabRequest.value = null }
    fun setTheme(mode: ThemeMode) = viewModelScope.launch { settingsStore.setTheme(mode) }
    fun setWifiOnly(v: Boolean) = viewModelScope.launch { settingsStore.setWifiOnly(v) }
    fun setDynamicColor(v: Boolean) = viewModelScope.launch { settingsStore.setDynamicColor(v) }
    fun logout() = viewModelScope.launch { auth.logout(); _batches.value = emptyList() }
}
