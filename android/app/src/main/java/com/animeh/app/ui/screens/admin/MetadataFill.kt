package com.animeh.app.ui.screens.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.animeh.app.data.remote.dto.AdminWorkRequest
import com.animeh.app.data.remote.dto.WorkFieldsDto
import com.animeh.app.domain.KIND_ANIME
import com.animeh.app.ui.theme.AccentBright
import com.animeh.app.ui.theme.AccentPrimary
import com.animeh.app.ui.theme.StatusError
import com.animeh.app.ui.theme.SurfaceCard
import com.animeh.app.ui.theme.TextMuted
import com.animeh.app.ui.theme.TextSecondary

/** Where a work's details can be filled from. */
enum class MetadataSource(val label: String) {
    /** Manga and novels: Turkish titles, covers, authors — MangaBaka. */
    MANGABAKA("MangaBaka"),

    /** Anime, and manga or novels MangaBaka does not have. */
    MYANIMELIST("MyAnimeList"),
    ;

    companion object {
        /** The sources that have this shelf, best first. MangaBaka has no anime. */
        fun forKind(kind: String): List<MetadataSource> =
            if (kind == KIND_ANIME) listOf(MYANIMELIST) else listOf(MANGABAKA, MYANIMELIST)
    }
}

/** One search result, whichever source it came from. */
@Immutable
data class SourceHit(
    val source: MetadataSource,
    val id: Long,
    val title: String,
    val posterUrl: String,
    val type: String,
    val year: Int = 0,
    val score: Double = 0.0,
    val synopsis: String = "",
    val adult: Boolean = false,
)

@Immutable
data class FillState(
    val open: Boolean = false,
    val source: MetadataSource = MetadataSource.MANGABAKA,
    val query: String = "",
    val loading: Boolean = false,
    val results: List<SourceHit> = emptyList(),
    val applying: Boolean = false,
    val error: String? = null,
)

/**
 * A source's fields laid over a form.
 *
 * Without [overwrite] only what is empty is filled — a title somebody fixed
 * by hand is not a gap. With it, everything the source has replaces what
 * the form has. Either way the source's ids are recorded, so its import
 * screen knows this title is already here, and the adult flag can be turned
 * on by a source but never off.
 */
fun applyMetadata(form: AdminWorkRequest, fields: WorkFieldsDto, overwrite: Boolean): AdminWorkRequest {
    fun text(current: String?, incoming: String): String? =
        if (incoming.isBlank()) current else if (overwrite || current.isNullOrBlank()) incoming else current

    fun number(current: Int?, incoming: Int): Int? =
        if (incoming <= 0) current else if (overwrite || current == null || current <= 0) incoming else current

    val anime = (form.kind ?: KIND_ANIME) == KIND_ANIME
    val currentStatus = form.status?.takeUnless { it == "unknown" }

    return form.copy(
        title = text(form.title, fields.title),
        titleEnglish = text(form.titleEnglish, fields.titleEnglish),
        synopsis = text(form.synopsis, fields.synopsis),
        posterUrl = text(form.posterUrl, fields.posterUrl),
        score = if (fields.score <= 0.0) form.score
        else if (overwrite || form.score == null || form.score <= 0.0) fields.score else form.score,
        year = number(form.year, fields.year),
        season = if (anime) text(form.season, fields.season) else form.season,
        status = text(currentStatus, fields.status) ?: form.status,
        format = text(form.format, fields.format),
        studio = if (anime) text(form.studio, fields.studio) else form.studio,
        author = if (!anime) text(form.author, fields.author) else form.author,
        genres = if (fields.genres.isEmpty()) form.genres
        else if (overwrite || form.genres.isNullOrEmpty()) fields.genres else form.genres,
        totalEpisodes = number(form.totalEpisodes, fields.totalEpisodes),
        adult = if (fields.adult) true else form.adult,
        malId = fields.malId.takeIf { it > 0 } ?: form.malId,
        mangabakaId = fields.mangabakaId.takeIf { it > 0 } ?: form.mangabakaId,
    )
}

/**
 * Search a source and fill the form from one of its results.
 */
@Composable
fun FillFromSourceDialog(
    state: FillState,
    kind: String,
    onDismiss: () -> Unit,
    onSource: (MetadataSource) -> Unit,
    onQuery: (String) -> Unit,
    onSearch: () -> Unit,
    onApply: (SourceHit, overwrite: Boolean) -> Unit,
) {
    var selected by remember(state.results) { mutableStateOf<SourceHit?>(null) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onDismiss) { Text("Kapat") }
                    Text("Bilgileri doldur", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                }

                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MetadataSource.forKind(kind).forEach { source ->
                        FilterChip(
                            selected = state.source == source,
                            onClick = { onSource(source) },
                            label = { Text(source.label) },
                        )
                    }
                }

                OutlinedTextField(
                    value = state.query,
                    onValueChange = onQuery,
                    placeholder = { Text("Başlıkla ara") },
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    trailingIcon = { TextButton(onClick = onSearch) { Text("Ara") } },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                )

                state.error?.let {
                    Text(it, color = StatusError, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 16.dp))
                }

                Box(Modifier.weight(1f)) {
                    when {
                        state.loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }

                        state.results.isEmpty() -> Box(Modifier.fillMaxSize().padding(32.dp), Alignment.Center) {
                            Text("Sonuç yok. Başlığı değiştirip tekrar ara.", color = TextMuted)
                        }

                        else -> LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
                            itemsIndexed(state.results, key = { index, hit -> "${hit.source}-${hit.id}-$index" }) { _, hit ->
                                HitRow(hit, chosen = selected == hit, onClick = { selected = hit })
                                HorizontalDivider(color = TextMuted.copy(alpha = 0.12f))
                            }
                        }
                    }
                }

                val chosen = selected
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(
                        if (chosen == null) "Bir sonuç seç." else "Seçilen: ${chosen.title}",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.size(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { chosen?.let { onApply(it, false) } },
                            enabled = chosen != null && !state.applying,
                            modifier = Modifier.weight(1f),
                        ) { Text("Boşları doldur") }
                        OutlinedButton(
                            onClick = { chosen?.let { onApply(it, true) } },
                            enabled = chosen != null && !state.applying,
                            modifier = Modifier.weight(1f),
                        ) { Text("Hepsini değiştir") }
                    }
                }
            }
        }
    }
}

@Composable
private fun HitRow(hit: SourceHit, chosen: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .background(if (chosen) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else androidx.compose.ui.graphics.Color.Transparent)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = hit.posterUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.width(52.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(6.dp)).background(SurfaceCard),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(hit.title, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(
                    hit.type.ifBlank { null },
                    hit.year.takeIf { it > 0 }?.toString(),
                    hit.score.takeIf { it > 0 }?.let { "★ %.1f".format(it) },
                    if (hit.adult) "18+" else null,
                ).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            if (hit.synopsis.isNotBlank()) {
                Text(hit.synopsis, style = MaterialTheme.typography.labelSmall, color = TextMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
