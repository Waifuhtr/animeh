package com.animeh.app.ui.screens.shorts.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import com.animeh.app.R
import com.animeh.app.core.AppResult
import com.animeh.app.core.DataChanges
import com.animeh.app.core.Staleness
import com.animeh.app.core.explain
import com.animeh.app.data.remote.dto.ShortCreatorDto
import com.animeh.app.data.repository.ShortsRepository
import com.animeh.app.ui.components.OnResumed
import com.animeh.app.ui.screens.shorts.TokIcons
import com.animeh.app.ui.screens.shorts.profile.TokEmptyMessage
import com.animeh.app.ui.screens.shorts.theme.TokColors
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Removes [userId] from the blocked list after a successful unblock call. */
fun removeUnblockedUser(items: List<ShortCreatorDto>, userId: Long): List<ShortCreatorDto> =
    items.filterNot { it.id == userId }

@Immutable
data class TokBlockedUsersUiState(
    val items: List<ShortCreatorDto> = emptyList(),
    val busyIds: Set<Long> = emptySet(),
    val loading: Boolean = true,
    val failed: Boolean = false,
    val unblockedEvent: Boolean = false,
    val message: String? = null,
)

@HiltViewModel
class TokBlockedUsersViewModel @Inject constructor(
    private val shortsRepository: ShortsRepository,
) : ViewModel() {

    private val staleness = Staleness(maxAgeMillis = 60_000L)
    private val _state = MutableStateFlow(TokBlockedUsersUiState())
    val state: StateFlow<TokBlockedUsersUiState> = _state.asStateFlow()

    init {
        load()
        viewModelScope.launch { DataChanges.events.collect { staleness.invalidate() } }
        viewModelScope.launch { shortsRepository.changed.collect { staleness.invalidate() } }
    }

    fun onResumed() {
        if (staleness.isStale) load(silent = true)
    }

    fun refresh() = load(silent = false)

    fun unblock(userId: Long) {
        if (userId <= 0L || userId in _state.value.busyIds) return
        _state.update { it.copy(busyIds = it.busyIds + userId) }

        viewModelScope.launch {
            when (val result = shortsRepository.setBlocked(userId, blocked = false)) {
                is AppResult.Success -> {
                    DataChanges.notify(DataChanges.Kind.LIBRARY)
                    _state.update { st ->
                        st.copy(
                            items = removeUnblockedUser(st.items, userId),
                            busyIds = st.busyIds - userId,
                            unblockedEvent = true,
                        )
                    }
                }
                is AppResult.Failure -> _state.update { st ->
                    st.copy(busyIds = st.busyIds - userId, message = result.error.explain())
                }
            }
        }
    }

    fun messageShown() = _state.update { it.copy(message = null) }
    fun unblockedShown() = _state.update { it.copy(unblockedEvent = false) }

    private fun load(silent: Boolean = false) {
        if (!silent) {
            _state.update { it.copy(loading = it.items.isEmpty(), failed = false) }
        }
        viewModelScope.launch {
            when (val result = shortsRepository.blockedUsers()) {
                is AppResult.Success -> {
                    staleness.loaded()
                    _state.update {
                        it.copy(items = result.data, loading = false, failed = false)
                    }
                }
                is AppResult.Failure -> _state.update { st ->
                    st.copy(
                        loading = false,
                        failed = st.items.isEmpty(),
                        message = if (!silent) result.error.explain() else st.message,
                    )
                }
            }
        }
    }
}

@Composable
fun TokBlockedScreen(
    onBack: () -> Unit,
    viewModel: TokBlockedUsersViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    OnResumed(viewModel::onResumed)

    val unblockedMsg = stringResource(R.string.tok_profile_unblocked_done)
    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.messageShown()
        }
    }
    LaunchedEffect(state.unblockedEvent) {
        if (state.unblockedEvent) {
            snackbar.showSnackbar(unblockedMsg)
            viewModel.unblockedShown()
        }
    }

    Scaffold(
        containerColor = Color.Black,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Black,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(TokIcons.Back, contentDescription = stringResource(R.string.tok_common_back))
                    }
                },
                title = {
                    Text(
                        text = stringResource(R.string.tok_blocked_title),
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                    )
                },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .background(Color.Black),
        ) {
            when {
                state.loading && state.items.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = TokColors.Red)
                    }
                }

                state.failed && state.items.isEmpty() -> {
                    TokEmptyMessage(
                        message = stringResource(R.string.tok_common_load_failed),
                        actionLabel = stringResource(R.string.tok_common_retry),
                        onAction = viewModel::refresh,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }

                state.items.isEmpty() -> {
                    TokEmptyMessage(
                        message = stringResource(R.string.tok_blocked_empty),
                        modifier = Modifier.align(Alignment.Center),
                    )
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(vertical = 8.dp),
                    ) {
                        items(state.items, key = { it.id }) { user ->
                            val busy = user.id in state.busyIds
                            val displayName = user.displayName.ifBlank {
                                user.username.ifBlank { stringResource(R.string.tok_blocked_unknown_user, user.id) }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (user.avatar.isNotBlank()) {
                                    AsyncImage(
                                        model = user.avatar,
                                        contentDescription = displayName,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(CircleShape)
                                            .background(TokColors.Sheet),
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(CircleShape)
                                            .background(TokColors.Sheet),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(TokIcons.Profile, null, tint = TokColors.Muted, modifier = Modifier.size(22.dp))
                                    }
                                }

                                Spacer(Modifier.width(12.dp))

                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = displayName,
                                        color = Color.White,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (user.username.isNotBlank()) {
                                        Text(
                                            text = "@${user.username}",
                                            color = TokColors.Muted,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }

                                Spacer(Modifier.width(8.dp))

                                OutlinedButton(
                                    onClick = { viewModel.unblock(user.id) },
                                    enabled = !busy,
                                    shape = RoundedCornerShape(6.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = TokColors.Sheet,
                                        contentColor = Color.White,
                                    ),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, TokColors.Divider),
                                ) {
                                    if (busy) {
                                        CircularProgressIndicator(
                                            color = TokColors.Red,
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                        )
                                    } else {
                                        Text(
                                            text = stringResource(R.string.tok_blocked_unblock),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
