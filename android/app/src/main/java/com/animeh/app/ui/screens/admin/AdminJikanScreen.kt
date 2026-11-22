package com.animeh.app.ui.screens.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.animeh.app.data.remote.dto.JikanHitDto
import com.animeh.app.domain.KIND_ANIME
import com.animeh.app.domain.KIND_MANGA
import com.animeh.app.domain.KIND_NOVEL
import com.animeh.app.ui.theme.AccentBright
import com.animeh.app.ui.theme.StatusSuccess
import com.animeh.app.ui.theme.StatusWarning
import com.animeh.app.ui.theme.SurfaceCard
import com.animeh.app.ui.theme.TextMuted
import com.animeh.app.ui.theme.TextSecondary

/**
 * Search MyAnimeList through jikan-edge and import into any of the three
 * shelves. A title already here says "Güncelle": importing it again
 * refreshes its metadata and keeps what was set by hand.
 */
@Composable
fun AdminJikanScreen(
    onBack: () -> Unit,
    onOpenWork: (workId: Long, kind: String) -> Unit,
    viewModel: AdminJikanViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        val opened = state.lastImported
        val result = snackbar.showSnackbar(message, actionLabel = if (opened != null) "Aç" else null)
        if (result == SnackbarResult.ActionPerformed && opened != null) onOpenWork(opened.first, opened.second)
        viewModel.dismissMessage()
    }

    AdminJikanContent(
        state = state,
        snackbar = snackbar,
        onBack = onBack,
        actions = JikanActions(
            setKind = viewModel::setKind,
            setQuery = viewModel::setQuery,
            setPublish = viewModel::setPublish,
            setBaseUrl = viewModel::setBaseUrl,
            setEnabled = viewModel::setEnabled,
            saveSettings = viewModel::saveSettings,
            loadMore = viewModel::loadMore,
            import = viewModel::import,
            setSource = viewModel::setSource,
        ),
    )
}

/** What the Jikan screen can ask for — apart from the view model so it can be drawn in a test. */
internal class JikanActions(
    val setKind: (String) -> Unit = {},
    val setQuery: (String) -> Unit = {},
    val setPublish: (Boolean) -> Unit = {},
    val setBaseUrl: (String) -> Unit = {},
    val setEnabled: (Boolean) -> Unit = {},
    val saveSettings: () -> Unit = {},
    val loadMore: () -> Unit = {},
    val import: (JikanHitDto) -> Unit = {},
    val setSource: (MetadataSource) -> Unit = {},
)

@Composable
internal fun AdminJikanContent(
    state: JikanState,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    actions: JikanActions,
) {
    var showSettings by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    val nearEnd by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            info.totalItemsCount > 0 && last >= info.totalItemsCount - 3
        }
    }
    LaunchedEffect(nearEnd) { if (nearEnd) actions.loadMore() }

    AdminScaffold(
        title = "Bilgi kaynağından içe aktar",
        onBack = onBack,
        snackbarHost = snackbar,
        actions = {
            // The settings are MyAnimeList's (the jikan-edge address).
            if (state.settingsLoaded && state.source == MetadataSource.MYANIMELIST) {
                IconButton(onClick = { showSettings = !showSettings }) { Icon(Icons.Filled.Settings, "Ayarlar") }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            TabRow(
                selectedTabIndex = when (state.kind) {
                    KIND_MANGA -> 1
                    KIND_NOVEL -> 2
                    else -> 0
                },
            ) {
                Tab(selected = state.kind == KIND_ANIME, onClick = { actions.setKind(KIND_ANIME) }, text = { Text("Anime") })
                Tab(selected = state.kind == KIND_MANGA, onClick = { actions.setKind(KIND_MANGA) }, text = { Text("Manga") })
                Tab(selected = state.kind == KIND_NOVEL, onClick = { actions.setKind(KIND_NOVEL) }, text = { Text("Roman") })
            }

            // Which database to search. Anime is MyAnimeList only.
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Kaynak:", style = MaterialTheme.typography.labelLarge, color = TextSecondary)
                MetadataSource.forKind(state.kind).forEach { source ->
                    androidx.compose.material3.FilterChip(
                        selected = state.source == source,
                        onClick = { actions.setSource(source) },
                        label = { Text(source.label) },
                    )
                }
            }
            if (state.source == MetadataSource.MANGABAKA) {
                Text(
                    "Türkçe başlıklar, kapaklar, yazar ve türler MangaBaka'dan gelir. Kaynak, eser sayfasında belirtilir.",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }

            if (showSettings) {
                Card(Modifier.fillMaxWidth().padding(16.dp), colors = CardDefaults.cardColors(containerColor = SurfaceCard)) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Jikan entegrasyonu açık", modifier = Modifier.weight(1f))
                            Switch(checked = state.enabled, onCheckedChange = actions.setEnabled)
                        }
                        OutlinedTextField(
                            value = state.baseUrl,
                            onValueChange = actions.setBaseUrl,
                            label = { Text("jikan-edge adresi") },
                            supportingText = { Text("Varsayılan: ${state.defaultBaseUrl}. Kendi kurulumun varsa onun adresi.") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row {
                            TextButton(onClick = { actions.setBaseUrl(state.defaultBaseUrl) }) { Text("Varsayılana dön") }
                            Spacer(Modifier.weight(1f))
                            Button(onClick = actions.saveSettings) { Text("Kaydet") }
                        }
                    }
                }
            }

            OutlinedTextField(
                value = state.query,
                onValueChange = actions.setQuery,
                placeholder = {
                    Text(
                        when (state.kind) {
                            KIND_NOVEL -> "Light novel ya da roman ara"
                            KIND_MANGA -> "Manga ara"
                            else -> "Anime ara"
                        }
                    )
                },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )

            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Eklerken hemen yayınla",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f),
                )
                Switch(checked = state.publishOnImport, onCheckedChange = actions.setPublish)
            }

            HorizontalDivider(Modifier.padding(top = 8.dp), color = TextMuted.copy(alpha = 0.15f))

            if (state.results.isEmpty() && state.loading) {
                Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                return@Column
            }

            if (state.results.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(32.dp), Alignment.Center) {
                    Text(
                        if (state.query.isBlank()) "Aramak için bir başlık yaz." else "Sonuç yok.",
                        color = TextMuted,
                    )
                }
                return@Column
            }

            LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 24.dp)) {
                // The index is part of the key as a last line of defence: a
                // duplicate that slipped through must not take the app down.
                itemsIndexed(state.results, key = { index, hit -> "${hit.kind}-${hit.malId}-$index" }) { _, hit ->
                    JikanRow(hit, importing = state.importing == hit.malId, onImport = { actions.import(hit) })
                }
                if (state.loading) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun JikanRow(hit: JikanHitDto, importing: Boolean, onImport: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        AsyncImage(
            model = hit.posterUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .width(56.dp)
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(6.dp))
                .background(SurfaceCard),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(hit.title, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(hit.type, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                if (hit.score > 0) {
                    Spacer(Modifier.width(8.dp))
                    Icon(Icons.Filled.Star, null, tint = StatusWarning, modifier = Modifier.size(12.dp))
                    Text(" %.2f".format(hit.score), style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                }
                if (hit.count > 0) {
                    Text(" · ${hit.count}", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                }
            }
            if (hit.workId > 0) {
                Text("Katalogda var", style = MaterialTheme.typography.labelSmall, color = StatusSuccess)
            }
            if (hit.synopsis.isNotBlank()) {
                Text(hit.synopsis, style = MaterialTheme.typography.labelSmall, color = TextMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.width(8.dp))
        if (importing) {
            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
        } else {
            OutlinedButton(onClick = onImport, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                Icon(Icons.Filled.CloudDownload, null, Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (hit.workId > 0) "Güncelle" else "Ekle")
            }
        }
    }
    Spacer(Modifier.height(1.dp))
}
