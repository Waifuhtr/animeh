package com.animeh.app.ui.screens.insights

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import com.animeh.app.core.AppResult
import com.animeh.app.core.UiState
import com.animeh.app.data.remote.dto.RecapDto
import com.animeh.app.data.repository.InsightsRepository
import com.animeh.app.ui.components.ErrorState
import com.animeh.app.ui.components.Shimmer
import com.animeh.app.ui.theme.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

/**
 * This month or this year, in numbers — and as a card to share.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecapScreen(
    onBack: () -> Unit,
    viewModel: RecapViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val period by viewModel.period.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val layer = rememberGraphicsLayer()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Özetin") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Geri") }
                },
                actions = {
                    if (state is UiState.Success) {
                        IconButton(onClick = {
                            scope.launch {
                                val bitmap = layer.toImageBitmap().asAndroidBitmap()
                                shareCard(context, bitmap)
                            }
                        }) { Icon(Icons.Filled.Share, "Paylaş") }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = period == "month", onClick = { viewModel.select("month") }, label = { Text("Bu ay") })
                FilterChip(selected = period == "year", onClick = { viewModel.select("year") }, label = { Text("Bu yıl") })
            }

            Spacer(Modifier.height(12.dp))

            when (val current = state) {
                is UiState.Loading, UiState.Empty -> Shimmer(Modifier.fillMaxWidth().height(520.dp), RoundedCornerShape(24.dp))
                is UiState.Error -> ErrorState(current.error, onRetry = viewModel::load)
                is UiState.Success -> Box(
                    // Recorded for the share button and drawn straight to the
                    // screen, rather than drawn through the layer: a software
                    // canvas (screenshots, some older phones) cannot draw one.
                    Modifier.drawWithContent {
                        layer.record { this@drawWithContent.drawContent() }
                        drawContent()
                    }
                ) {
                    RecapCard(current.data)
                }
            }
        }
    }
}

@Composable
private fun RecapCard(recap: RecapDto) {
    val accent = MaterialTheme.colorScheme.primary
    val hours = recap.secondsWatched / 3600
    val minutes = (recap.secondsWatched % 3600) / 60

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Brush.verticalGradient(listOf(accent.copy(alpha = 0.55f), SurfaceCard, SurfaceBase)))
            .padding(20.dp),
    ) {
        Text(
            "Animeh",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = Color.White,
        )
        Text(
            if (recap.period == "year") "${recap.start.take(4)} özetin" else "${monthName(recap.start)} özetin",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = Color.White,
        )

        Spacer(Modifier.height(18.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BigStat(if (hours > 0) "${hours}s ${minutes}dk" else "${minutes}dk", "izleme", Modifier.weight(1f))
            BigStat("${recap.activeDays}", "aktif gün", Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BigStat("${recap.episodes}", "anime bölümü", Modifier.weight(1f), MaterialTheme.colorScheme.primary)
            BigStat("${recap.mangaChapters}", "manga bölümü", Modifier.weight(1f), MangaAccent)
            BigStat("${recap.novelChapters}", "roman bölümü", Modifier.weight(1f), NovelAccent)
        }

        if (recap.topWorks.isNotEmpty()) {
            Spacer(Modifier.height(18.dp))
            Text("En çok", style = MaterialTheme.typography.titleSmall, color = TextSecondary)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                recap.topWorks.forEachIndexed { index, work ->
                    Column(Modifier.weight(1f)) {
                        Box {
                            AsyncImage(
                                model = work.posterUrl,
                                contentDescription = work.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(2f / 3f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(SurfaceOverlay),
                            )
                            Text(
                                "${index + 1}",
                                color = Color.White,
                                fontWeight = FontWeight.Black,
                                fontSize = 22.sp,
                                modifier = Modifier.align(Alignment.BottomStart).padding(6.dp),
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            work.title,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                repeat(3 - recap.topWorks.size) { Spacer(Modifier.weight(1f)) }
            }
        }

        if (recap.topGenres.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            Text("Türlerin", style = MaterialTheme.typography.titleSmall, color = TextSecondary)
            Spacer(Modifier.height(6.dp))
            Text(
                recap.topGenres.joinToString("  ·  ") { it.name },
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White,
            )
        }

        if (recap.works == 0) {
            Spacer(Modifier.height(16.dp))
            Text(
                "Bu dönemde henüz bir şey izlemedin ya da okumadın. Başlayınca burası dolacak.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
        }
    }
}

@Composable
private fun BigStat(value: String, label: String, modifier: Modifier, tint: Color = Color.White) {
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color.Black.copy(alpha = 0.28f))
            .padding(12.dp),
    ) {
        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = tint)
        Text(label, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
    }
}

private fun monthName(start: String): String {
    val month = start.split('-').getOrNull(1)?.toIntOrNull() ?: return "Bu ay"
    val names = listOf("Ocak", "Şubat", "Mart", "Nisan", "Mayıs", "Haziran", "Temmuz", "Ağustos", "Eylül", "Ekim", "Kasım", "Aralık")
    return names.getOrNull(month - 1)?.let { "$it ${start.take(4)}" } ?: "Bu ay"
}

private suspend fun shareCard(context: Context, bitmap: android.graphics.Bitmap) {
    val file = withContext(Dispatchers.IO) {
        File(context.cacheDir, "share").apply { mkdirs() }.resolve("animeh-ozet.png").also { file ->
            file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
    val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
    context.startActivity(
        Intent.createChooser(
            Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            },
            null,
        )
    )
}

@HiltViewModel
class RecapViewModel @Inject constructor(
    private val repository: InsightsRepository,
) : ViewModel() {

    private val _period = MutableStateFlow("month")
    val period: StateFlow<String> = _period.asStateFlow()

    private val _state = MutableStateFlow<UiState<RecapDto>>(UiState.Loading)
    val state: StateFlow<UiState<RecapDto>> = _state.asStateFlow()

    init {
        load()
    }

    fun select(period: String) {
        if (period == _period.value) return
        _period.value = period
        load()
    }

    fun load() {
        viewModelScope.launch {
            _state.value = UiState.Loading
            _state.value = when (val result = repository.recap(_period.value)) {
                is AppResult.Success -> UiState.Success(result.data)
                is AppResult.Failure -> UiState.Error(result.error)
            }
        }
    }
}
