package com.animeh.app.ui.screens.insights

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.People
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import com.animeh.app.core.AppResult
import com.animeh.app.core.UiState
import com.animeh.app.data.remote.dto.ActivityItemDto
import com.animeh.app.data.repository.InsightsRepository
import com.animeh.app.domain.KIND_ANIME
import com.animeh.app.ui.components.AvatarWithFrame
import com.animeh.app.ui.components.EmptyState
import com.animeh.app.ui.components.ErrorState
import com.animeh.app.ui.components.KindBadge
import com.animeh.app.ui.components.ListSkeleton
import com.animeh.app.ui.theme.SurfaceCard
import com.animeh.app.ui.theme.SurfaceOverlay
import com.animeh.app.ui.theme.TextMuted
import com.animeh.app.ui.theme.TextSecondary
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneOffset
import javax.inject.Inject

/**
 * What friends have been watching and reading in the last two weeks.
 *
 * With the switch that decides whether this phone's owner shows up in their
 * friends' feeds — on unless turned off, and only ever shown to friends.
 */
@Composable
fun ActivityFeed(
    onOpenWork: (Long) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ActivityViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val sharing by viewModel.sharing.collectAsStateWithLifecycle()

    Column(modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("İzlediklerimi arkadaşlarım görsün", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Kapalıyken senin etkinliğin kimsenin akışında çıkmaz.",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                )
            }
            Switch(checked = sharing, onCheckedChange = viewModel::setSharing)
        }

        when (val current = state) {
            is UiState.Loading -> ListSkeleton()
            is UiState.Error -> ErrorState(current.error, onRetry = viewModel::load)
            is UiState.Empty -> EmptyState(
                "Arkadaşlarının son iki haftada izlediği bir şey yok. Arkadaş ekledikçe burası dolar.",
                Icons.Filled.People,
            )
            is UiState.Success -> LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(current.data, key = { "${it.user.id}-${it.workId}-${it.at}" }) { item ->
                    ActivityRow(item, onClick = { onOpenWork(item.workId) })
                }
            }
        }
    }
}

@Composable
private fun ActivityRow(item: ActivityItemDto, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(SurfaceCard)
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AvatarWithFrame(avatarUrl = item.user.avatar, frame = item.user.frame, size = 44.dp)

        Spacer(Modifier.width(10.dp))

        Column(Modifier.weight(1f)) {
            Text(
                item.user.name,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            val verb = when {
                item.workKind == KIND_ANIME && item.completed -> "izledi"
                item.workKind == KIND_ANIME -> "izliyor"
                item.completed -> "okudu"
                else -> "okuyor"
            }
            Text(
                "${item.workTitle} · ${item.numberLabel}. bölüm $verb",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(ago(item.at), style = MaterialTheme.typography.labelSmall, color = TextMuted)
        }

        Spacer(Modifier.width(8.dp))

        Box {
            AsyncImage(
                model = item.posterUrl,
                contentDescription = item.workTitle,
                contentScale = ContentScale.Crop,
                modifier = Modifier.width(44.dp).height(64.dp).clip(RoundedCornerShape(8.dp)).background(SurfaceOverlay),
            )
            KindBadge(item.workKind, Modifier.align(Alignment.BottomCenter).padding(2.dp))
        }
    }
}

/** "3 sa önce", from a UTC 'Y-m-d H:i:s'. */
internal fun ago(at: String, now: LocalDateTime = LocalDateTime.now(ZoneOffset.UTC)): String {
    val then = runCatching { LocalDateTime.parse(at.replace(' ', 'T')) }.getOrNull() ?: return ""
    val minutes = Duration.between(then, now).toMinutes().coerceAtLeast(0)
    return when {
        minutes < 1 -> "az önce"
        minutes < 60 -> "$minutes dk önce"
        minutes < 60 * 24 -> "${minutes / 60} sa önce"
        else -> "${minutes / (60 * 24)} gün önce"
    }
}

@HiltViewModel
class ActivityViewModel @Inject constructor(
    private val repository: InsightsRepository,
) : ViewModel() {

    private val _state = MutableStateFlow<UiState<List<ActivityItemDto>>>(UiState.Loading)
    val state: StateFlow<UiState<List<ActivityItemDto>>> = _state.asStateFlow()

    private val _sharing = MutableStateFlow(true)
    val sharing: StateFlow<Boolean> = _sharing.asStateFlow()

    init {
        load()
        viewModelScope.launch {
            (repository.shareActivity() as? AppResult.Success)?.let { _sharing.value = it.data }
        }
    }

    fun load() {
        viewModelScope.launch {
            _state.value = when (val result = repository.activity()) {
                is AppResult.Success -> if (result.data.isEmpty()) UiState.Empty else UiState.Success(result.data)
                is AppResult.Failure -> UiState.Error(result.error)
            }
        }
    }

    fun setSharing(value: Boolean) {
        _sharing.value = value
        viewModelScope.launch {
            when (val result = repository.setShareActivity(value)) {
                is AppResult.Success -> _sharing.value = result.data
                is AppResult.Failure -> _sharing.value = !value
            }
        }
    }
}
