package com.animeh.app.ui.screens.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.animeh.app.core.AppResult
import com.animeh.app.core.DataChanges
import com.animeh.app.core.Staleness
import com.animeh.app.core.LaunchGate
import com.animeh.app.core.UiState
import com.animeh.app.data.repository.CatalogRepository
import com.animeh.app.data.repository.CommunityRepository
import com.animeh.app.data.repository.LibraryRepository
import com.animeh.app.domain.Announcement
import com.animeh.app.domain.HomeFeed
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val repository: CatalogRepository,
    private val community: CommunityRepository,
    private val launchGate: LaunchGate,
    private val library: LibraryRepository,
) : ViewModel() {

    private val _state = MutableStateFlow<UiState<HomeFeed>>(UiState.Loading)
    val state: StateFlow<UiState<HomeFeed>> = _state.asStateFlow()

    /** Display names for genres and the rest, applied wherever one is drawn. */
    val labels = community.terms

    private val _announcements = MutableStateFlow<List<Announcement>>(emptyList())
    val announcements: StateFlow<List<Announcement>> = _announcements.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    /** Two minutes: long enough not to refetch on every tab switch. */
    private val staleness = Staleness(maxAgeMillis = 2 * 60 * 1000L)

    init {
        load()

        // Anything that changes what home shows marks it stale; it is fetched
        // again the next time it is on screen, not while it is hidden.
        viewModelScope.launch {
            DataChanges.events.collect { staleness.invalidate() }
        }
    }

    /** The screen came back into view. */
    fun onResumed() {
        if (staleness.isStale && !_refreshing.value) refresh(silent = true)
    }

    fun load() {
        viewModelScope.launch {
            // The stored copy first, drawn before anything is asked of the
            // network. What follows below replaces it; until then the screen
            // is the one the viewer saw last time rather than a spinner, and
            // on a good connection the swap happens before they finish
            // reading the first row.
            //
            // Only when there is nothing on screen yet: a pull-to-refresh
            // must not throw away live rails and put yesterday's back for a
            // second.
            if (_state.value !is UiState.Success) {
                val stored = repository.cachedHome()

                if (!stored.isEmpty) {
                    _state.value = UiState.Success(stored, fromCache = true)

                    // The launch screen has no reason to wait either. There
                    // is a page underneath now.
                    launchGate.markReady()
                }
            }

            when (val result = repository.home()) {
                is AppResult.Success -> {
                    val feed = result.data.value
                    if (!result.data.fromCache) staleness.loaded()
                    _state.value = if (feed.isEmpty) {
                        UiState.Empty
                    } else {
                        UiState.Success(feed, fromCache = result.data.fromCache)
                    }
                }
                is AppResult.Failure -> _state.value = UiState.Error(result.error)
            }

            // Whatever came back, the launch screen has waited long enough:
            // the page underneath now has either content or something to say.
            launchGate.markReady()
        }

        viewModelScope.launch {
            // Best-effort: a failed announcements call must not stop the home
            // screen from drawing.
            (repository.announcements() as? AppResult.Success)?.let {
                _announcements.value = it.data
            }
        }

        viewModelScope.launch { community.refreshTerms() }
    }

    /**
     * Fetch again over what is on screen.
     *
     * @param silent No pull-to-refresh spinner: a refresh the app started by
     *   itself should not look like one the user asked for.
     */
    fun refresh(silent: Boolean = false) {
        viewModelScope.launch {
            if (!silent) _refreshing.value = true

            // A screen that failed or came up empty has nothing worth keeping.
            if (_state.value !is UiState.Success) {
                _refreshing.value = false
                load()
                return@launch
            }

            launch {
                (repository.announcements() as? AppResult.Success)?.let { _announcements.value = it.data }
            }

            // The player's last position report may not have reached the
            // server yet — it is sent as the player closes, and the player's
            // scope closes with it. Pushed first, so the server's "continue
            // watching" already includes the episode just left.
            runCatching { library.syncPending() }

            when (val result = repository.home()) {
                is AppResult.Success -> {
                    val feed = result.data.value
                    if (!result.data.fromCache) staleness.loaded()
                    if (!feed.isEmpty) {
                        _state.value = UiState.Success(feed, fromCache = result.data.fromCache)
                    }
                }
                // A failed refresh keeps what is on screen: replacing content
                // the user is looking at with an error is worse than a silent
                // no-op.
                is AppResult.Failure -> Unit
            }
            _refreshing.value = false
        }
    }
}
