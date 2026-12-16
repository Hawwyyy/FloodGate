package com.example.floodgate.activity

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.floodgate.fleet.model.FleetData
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ActivityFeedState(
    val loading: Boolean = true,
    val events: List<ActivityEvent> = emptyList(),
    val unread: Int = 0,
    /** The local store failed. The feed then falls back to the error state. */
    val error: String? = null
)

/** The Activity feed for the console: Room's rows as state, plus the actions the screen offers. */
class ActivityViewModel(val repository: ActivityRepository) : ViewModel() {
    val state: StateFlow<ActivityFeedState> = combine(repository.feed, repository.unread) { events, unread ->
        ActivityFeedState(loading = false, events = events, unread = unread)
    }.catch { emit(ActivityFeedState(loading = false, error = "The saved activity couldn't be read.")) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ActivityFeedState())

    val unread: StateFlow<Int> = state.map { it.unread }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    // Snapshots arrive with every telemetry tick; only the latest one matters, and they are mirrored one at a time.
    private val incoming = Channel<Pair<FleetData, Long>>(Channel.CONFLATED)

    init {
        viewModelScope.launch {
            for ((data, now) in incoming) runCatching { repository.ingest(data, now) }
        }
    }

    fun ingest(data: FleetData, now: Long) { incoming.trySend(data to now) }

    fun setRead(id: String, read: Boolean = true) = viewModelScope.launch { repository.setRead(id, read) }
    fun markAllRead() = viewModelScope.launch { repository.markAllRead() }
    fun dismiss(id: String) = viewModelScope.launch { repository.dismiss(id) }
    fun restore(id: String) = viewModelScope.launch { repository.restore(id) }

    class Factory(private val repository: ActivityRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = ActivityViewModel(repository) as T
    }
}
