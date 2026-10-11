package com.animeh.app.ui.screens.insights

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.animeh.app.data.remote.dto.ScheduleDayDto
import com.animeh.app.data.remote.dto.ScheduleDto
import com.animeh.app.data.remote.dto.ScheduleItemDto
import com.animeh.app.data.repository.InsightsRepository
import com.animeh.app.ui.components.EmptyState
import com.animeh.app.ui.components.ErrorState
import com.animeh.app.ui.components.KindBadge
import com.animeh.app.ui.components.ListSkeleton
import com.animeh.app.ui.theme.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

/**
 * The week ahead: every series still coming out, under the day it usually
 * gets its new episode or chapter.
 *
 * The day is the server's guess from when the last few went up — nothing in
 * the catalogue records a broadcast day — so each line also says when the
 * last one came, which is the evidence for the guess.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleScreen(
    onBack: () -> Unit,
    onOpenWork: (Long) -> Unit,
    viewModel: ScheduleViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val today = remember { LocalDate.now().dayOfWeek.value }
    var selected by rememberSaveable { mutableIntStateOf(today) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Yayın takvimi") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Geri") }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items((1..7).toList()) { day ->
                    val count = (state as? UiState.Success)?.data?.days?.firstOrNull { it.weekday == day }?.items?.size ?: 0
                    FilterChip(
                        selected = selected == day,
                        onClick = { selected = day },
                        label = {
                            Text(
                                DAY_NAMES[day - 1] + (if (day == today) " · Bugün" else "") +
                                    (if (count > 0) " ($count)" else ""),
                            )
                        },
                    )
                }
            }

            when (val current = state) {
                is UiState.Loading -> ListSkeleton()
                is UiState.Error -> ErrorState(current.error, onRetry = viewModel::load)
                is UiState.Empty -> EmptyState("Şu an devam eden seri yok.", Icons.Filled.CalendarMonth)
                is UiState.Success -> {
                    val items = current.data.days.firstOrNull { it.weekday == selected }?.items.orEmpty()
                    if (items.isEmpty()) {
                        EmptyState("${DAY_NAMES[selected - 1]} günü beklenen bölüm yok.", Icons.Filled.CalendarMonth)
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(items, key = { it.workId }) { item ->
                                ScheduleRow(item, onClick = { onOpenWork(item.workId) })
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScheduleRow(item: ScheduleItemDto, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(SurfaceCard)
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            AsyncImage(
                model = item.posterUrl,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.width(54.dp).height(78.dp).clip(RoundedCornerShape(8.dp)).background(SurfaceOverlay),
            )
        }

        Spacer(Modifier.width(12.dp))

        Column(Modifier.weight(1f)) {
            KindBadge(item.kind)
            Spacer(Modifier.height(4.dp))
            Text(
                item.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "Son: ${item.lastNumber}. bölüm · ${shortDate(item.lastDate)}",
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted,
            )
        }

        Column(horizontalAlignment = Alignment.End) {
            Text("Sıradaki", style = MaterialTheme.typography.labelSmall, color = TextMuted)
            Text(
                shortDate(item.nextDate),
                style = MaterialTheme.typography.labelLarge,
                color = kindAccent(item.kind),
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/** "2026-10-14" → "14 Eki". */
private fun shortDate(date: String): String {
    val parts = date.split('-')
    if (parts.size != 3) return date
    val month = parts[1].toIntOrNull()?.takeIf { it in 1..12 } ?: return date
    return "${parts[2].trimStart('0')} ${MONTHS[month - 1]}"
}

private val DAY_NAMES = listOf("Pazartesi", "Salı", "Çarşamba", "Perşembe", "Cuma", "Cumartesi", "Pazar")
private val MONTHS = listOf("Oca", "Şub", "Mar", "Nis", "May", "Haz", "Tem", "Ağu", "Eyl", "Eki", "Kas", "Ara")

@HiltViewModel
class ScheduleViewModel @Inject constructor(
    private val repository: InsightsRepository,
) : ViewModel() {

    private val _state = MutableStateFlow<UiState<ScheduleDto>>(UiState.Loading)
    val state: StateFlow<UiState<ScheduleDto>> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            repository.cachedSchedule()?.let { if (it.days.any { day -> day.items.isNotEmpty() }) _state.value = UiState.Success(it) }

            when (val result = repository.schedule()) {
                is AppResult.Success -> _state.value =
                    if (result.data.days.all { it.items.isEmpty() }) UiState.Empty else UiState.Success(result.data)
                is AppResult.Failure -> if (_state.value !is UiState.Success) _state.value = UiState.Error(result.error)
            }
        }
    }
}
