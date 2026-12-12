package site.learnfastacademy.app.ui.components

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import site.learnfastacademy.app.core.network.AppError
import site.learnfastacademy.app.core.network.Outcome
import site.learnfastacademy.app.core.util.SyncBus
import site.learnfastacademy.app.data.repository.Cached

/** Loading / content / error state with an optional "showing offline copy" reason. */
data class UiState<T>(
    val loading: Boolean = true,
    val data: T? = null,
    val error: AppError? = null,
    val stale: AppError? = null,
)

/** Small reusable loader used by every list/detail ViewModel. */
class Loader<T>(
    private val scope: CoroutineScope,
    private val fetch: suspend () -> Outcome<T>,
) {
    private val _state = MutableStateFlow(UiState<T>())
    val state: StateFlow<UiState<T>> = _state.asStateFlow()

    init {
        refresh()
        scope.launch { SyncBus.events.collect { refresh() } }
    }

    fun refresh() {
        scope.launch {
            _state.update { it.copy(loading = true, error = null) }
            when (val r = fetch()) {
                is Outcome.Success -> _state.value = UiState(loading = false, data = r.value)
                is Outcome.Failure -> _state.update { it.copy(loading = false, error = r.error) }
            }
        }
    }

    fun set(value: T) = _state.update { it.copy(data = value) }
}

/** Same as [Loader] but for offline-first [Cached] reads. */
class CachedLoader<T>(
    private val scope: CoroutineScope,
    autoLoad: Boolean = true,
    private val fetch: suspend () -> Outcome<Cached<T>>,
) {
    private val _state = MutableStateFlow(UiState<T>())
    val state: StateFlow<UiState<T>> = _state.asStateFlow()

    private var started = false

    init {
        if (autoLoad) refresh()
        // "Sync now" reloads every screen that has already loaded once.
        scope.launch { SyncBus.events.collect { if (started) refresh() } }
    }

    fun refresh() {
        started = true
        scope.launch {
            _state.update { it.copy(loading = true, error = null) }
            when (val r = fetch()) {
                is Outcome.Success -> _state.value = UiState(loading = false, data = r.value.data, stale = r.value.staleReason)
                is Outcome.Failure -> _state.update { it.copy(loading = false, error = r.error) }
            }
        }
    }
}
