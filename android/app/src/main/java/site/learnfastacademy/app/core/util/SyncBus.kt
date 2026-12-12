package site.learnfastacademy.app.core.util

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * App-wide "reload now" signal. Fired by the Sync button and after sign-in;
 * every screen loader listens and re-fetches its data from the server.
 */
object SyncBus {
    private val _events = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val events: SharedFlow<Unit> = _events.asSharedFlow()
    fun refreshAll() { _events.tryEmit(Unit) }
}
