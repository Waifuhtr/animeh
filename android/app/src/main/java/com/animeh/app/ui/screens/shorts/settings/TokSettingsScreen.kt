package com.animeh.app.ui.screens.shorts.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Drafts
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.HourglassBottom
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.animeh.app.R
import com.animeh.app.core.AppResult
import com.animeh.app.core.DataChanges
import com.animeh.app.core.Staleness
import com.animeh.app.core.explain
import com.animeh.app.data.repository.ShortsRepository
import com.animeh.app.ui.components.OnResumed
import com.animeh.app.ui.screens.shorts.TokIcons
import com.animeh.app.ui.screens.shorts.theme.TokColors
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** `/me/shorts/profile` exposes and persists `liked_public` and `profile_views`. */
const val TOK_PROFILE_PRIVACY_META_SUPPORTED = true

@Immutable
data class TokSettingsUiState(
    val bio: String = "",
    val link: String = "",
    val likedPublic: Boolean = true,
    val profileViews: Boolean = true,
    val profileLoaded: Boolean = false,
    val savingLikedPublic: Boolean = false,
    val savingProfileViews: Boolean = false,
    val resettingFeed: Boolean = false,
    val feedResetEvent: Boolean = false,
    val message: String? = null,
)

@HiltViewModel
class TokSettingsViewModel @Inject constructor(
    private val shortsRepository: ShortsRepository,
) : ViewModel() {

    private val staleness = Staleness(maxAgeMillis = 5 * 60_000L)
    private val _state = MutableStateFlow(TokSettingsUiState())
    val state: StateFlow<TokSettingsUiState> = _state.asStateFlow()

    init {
        loadProfile()
        viewModelScope.launch { DataChanges.events.collect { staleness.invalidate() } }
        viewModelScope.launch { shortsRepository.changed.collect { staleness.invalidate() } }
    }

    fun onResumed() {
        if (staleness.isStale) {
            loadProfile()
        }
    }

    private fun loadProfile() {
        viewModelScope.launch {
            when (val result = shortsRepository.profile()) {
                is AppResult.Success -> {
                    staleness.loaded()
                    val dto = result.data
                    _state.update {
                        it.copy(
                            bio = dto.bio,
                            link = dto.link,
                            likedPublic = dto.likedPublic,
                            profileViews = dto.profileViews,
                            profileLoaded = true,
                        )
                    }
                }
                is AppResult.Failure -> {
                    if (!_state.value.profileLoaded) {
                        _state.update { it.copy(message = result.error.explain()) }
                    }
                }
            }
        }
    }

    fun setLikedPublic(enabled: Boolean) {
        val current = _state.value
        if (!current.profileLoaded || current.savingLikedPublic || current.savingProfileViews) return
        val previous = current.likedPublic
        _state.update { it.copy(likedPublic = enabled, savingLikedPublic = true) }

        viewModelScope.launch {
            when (
                val result = shortsRepository.saveProfile(
                    bio = current.bio,
                    link = current.link,
                    likedPublic = enabled,
                    profileViews = current.profileViews,
                )
            ) {
                is AppResult.Success -> {
                    val dto = result.data
                    DataChanges.notify(DataChanges.Kind.LIBRARY)
                    _state.update {
                        it.copy(
                            bio = dto.bio,
                            link = dto.link,
                            likedPublic = dto.likedPublic,
                            profileViews = dto.profileViews,
                            savingLikedPublic = false,
                        )
                    }
                }
                is AppResult.Failure -> _state.update {
                    it.copy(
                        likedPublic = previous,
                        savingLikedPublic = false,
                        message = result.error.explain(),
                    )
                }
            }
        }
    }

    fun setProfileViews(enabled: Boolean) {
        val current = _state.value
        if (!current.profileLoaded || current.savingLikedPublic || current.savingProfileViews) return
        val previous = current.profileViews
        _state.update { it.copy(profileViews = enabled, savingProfileViews = true) }

        viewModelScope.launch {
            when (
                val result = shortsRepository.saveProfile(
                    bio = current.bio,
                    link = current.link,
                    likedPublic = current.likedPublic,
                    profileViews = enabled,
                )
            ) {
                is AppResult.Success -> {
                    val dto = result.data
                    DataChanges.notify(DataChanges.Kind.LIBRARY)
                    _state.update {
                        it.copy(
                            bio = dto.bio,
                            link = dto.link,
                            likedPublic = dto.likedPublic,
                            profileViews = dto.profileViews,
                            savingProfileViews = false,
                        )
                    }
                }
                is AppResult.Failure -> _state.update {
                    it.copy(
                        profileViews = previous,
                        savingProfileViews = false,
                        message = result.error.explain(),
                    )
                }
            }
        }
    }

    fun resetFeed() {
        if (_state.value.resettingFeed) return
        _state.update { it.copy(resettingFeed = true) }

        viewModelScope.launch {
            when (val result = shortsRepository.resetFeed()) {
                is AppResult.Success -> {
                    DataChanges.notify(DataChanges.Kind.LIBRARY)
                    _state.update { it.copy(resettingFeed = false, feedResetEvent = true) }
                }
                is AppResult.Failure -> _state.update {
                    it.copy(resettingFeed = false, message = result.error.explain())
                }
            }
        }
    }

    fun messageShown() = _state.update { it.copy(message = null) }
    fun feedResetShown() = _state.update { it.copy(feedResetEvent = false) }
}

@Composable
fun TokSettingsScreen(
    onBack: () -> Unit,
    onOpenBlocked: () -> Unit,
    onOpenKeywords: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenScreenTime: () -> Unit,
    onOpenDrafts: () -> Unit,
    viewModel: TokSettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var confirmResetOpen by remember { mutableStateOf(false) }

    OnResumed(viewModel::onResumed)

    val resetDoneMsg = stringResource(R.string.tok_settings_reset_feed_done)
    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.messageShown()
        }
    }
    LaunchedEffect(state.feedResetEvent) {
        if (state.feedResetEvent) {
            snackbar.showSnackbar(resetDoneMsg)
            viewModel.feedResetShown()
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
                        text = stringResource(R.string.tok_settings_title),
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                    )
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            SettingsGroup(title = stringResource(R.string.tok_settings_section_privacy)) {
                SettingsToggleRow(
                    icon = Icons.Default.FavoriteBorder,
                    title = stringResource(R.string.tok_settings_liked_public),
                    subtitle = stringResource(R.string.tok_settings_liked_public_sub),
                    checked = state.likedPublic,
                    enabled = state.profileLoaded && !state.savingLikedPublic && !state.savingProfileViews,
                    busy = state.savingLikedPublic,
                    onCheckedChange = viewModel::setLikedPublic,
                )
                HorizontalDivider(color = TokColors.Divider, modifier = Modifier.padding(horizontal = 16.dp))
                SettingsToggleRow(
                    icon = Icons.Default.Visibility,
                    title = stringResource(R.string.tok_settings_profile_views),
                    subtitle = stringResource(R.string.tok_settings_profile_views_sub),
                    checked = state.profileViews,
                    enabled = state.profileLoaded && !state.savingLikedPublic && !state.savingProfileViews,
                    busy = state.savingProfileViews,
                    onCheckedChange = viewModel::setProfileViews,
                )
                HorizontalDivider(color = TokColors.Divider, modifier = Modifier.padding(horizontal = 16.dp))
                SettingsNavRow(
                    icon = Icons.Default.Block,
                    title = stringResource(R.string.tok_settings_blocked),
                    subtitle = stringResource(R.string.tok_settings_blocked_sub),
                    onClick = onOpenBlocked,
                )
            }

            SettingsGroup(title = stringResource(R.string.tok_settings_section_content)) {
                SettingsNavRow(
                    icon = Icons.Default.FilterList,
                    title = stringResource(R.string.tok_settings_keywords),
                    subtitle = stringResource(R.string.tok_settings_keywords_sub),
                    onClick = onOpenKeywords,
                )
                HorizontalDivider(color = TokColors.Divider, modifier = Modifier.padding(horizontal = 16.dp))
                SettingsNavRow(
                    icon = Icons.Default.History,
                    title = stringResource(R.string.tok_settings_history),
                    subtitle = stringResource(R.string.tok_settings_history_sub),
                    onClick = onOpenHistory,
                )
                HorizontalDivider(color = TokColors.Divider, modifier = Modifier.padding(horizontal = 16.dp))
                SettingsNavRow(
                    icon = Icons.Default.Refresh,
                    title = stringResource(R.string.tok_settings_reset_feed),
                    subtitle = stringResource(R.string.tok_settings_reset_feed_sub),
                    accent = TokColors.Red,
                    busy = state.resettingFeed,
                    onClick = { if (!state.resettingFeed) confirmResetOpen = true },
                )
            }

            SettingsGroup(title = stringResource(R.string.tok_settings_section_wellbeing)) {
                SettingsNavRow(
                    icon = Icons.Default.HourglassBottom,
                    title = stringResource(R.string.tok_settings_screen_time),
                    subtitle = stringResource(R.string.tok_settings_screen_time_sub),
                    onClick = onOpenScreenTime,
                )
                HorizontalDivider(color = TokColors.Divider, modifier = Modifier.padding(horizontal = 16.dp))
                SettingsNavRow(
                    icon = Icons.Default.Drafts,
                    title = stringResource(R.string.tok_settings_drafts),
                    subtitle = stringResource(R.string.tok_settings_drafts_sub),
                    onClick = onOpenDrafts,
                )
            }
        }
    }

    if (confirmResetOpen) {
        AlertDialog(
            onDismissRequest = { confirmResetOpen = false },
            containerColor = TokColors.Sheet,
            title = {
                Text(
                    text = stringResource(R.string.tok_settings_reset_feed_title),
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.tok_settings_reset_feed_body),
                    color = TokColors.Muted,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmResetOpen = false
                        viewModel.resetFeed()
                    },
                ) {
                    Text(stringResource(R.string.tok_settings_reset_feed), color = TokColors.Red, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmResetOpen = false }) {
                    Text(stringResource(R.string.tok_studio_cancel), color = Color.White)
                }
            },
        )
    }
}

@Composable
private fun SettingsGroup(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            color = TokColors.Muted,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(TokColors.Sheet),
        ) {
            content()
        }
    }
}

@Composable
private fun SettingsNavRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    accent: Color = Color.White,
    busy: Boolean = false,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !busy, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color.White.copy(alpha = 0.06f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                color = if (accent == TokColors.Red) TokColors.Red else Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                color = TokColors.Muted,
                fontSize = 12.sp,
            )
        }
        if (busy) {
            CircularProgressIndicator(color = TokColors.Red, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
        } else {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = TokColors.Muted,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun SettingsToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    busy: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color.White.copy(alpha = 0.06f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                color = TokColors.Muted,
                fontSize = 12.sp,
            )
        }
        Spacer(Modifier.width(8.dp))
        if (busy) {
            CircularProgressIndicator(color = TokColors.Red, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
        } else {
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                enabled = enabled,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = TokColors.Red,
                ),
            )
        }
    }
}
