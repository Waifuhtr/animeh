package com.animeh.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import com.animeh.app.domain.KIND_MANGA
import com.animeh.app.domain.KIND_NOVEL

/**
 * The colour of a shelf.
 *
 * Anime is the viewer's chosen accent rather than a fixed purple: it is the
 * app's main shelf, and the profile colour picker would otherwise stop at the
 * door of half the screens.
 */
@Composable
@ReadOnlyComposable
fun kindAccent(kind: String): Color = when (kind) {
    KIND_MANGA -> MangaAccent
    KIND_NOVEL -> NovelAccent
    else -> MaterialTheme.colorScheme.primary
}

/** What reads on a fill of [kindAccent]. */
@Composable
@ReadOnlyComposable
fun onKindAccent(kind: String): Color = when (kind) {
    KIND_MANGA, KIND_NOVEL -> OnKindAccent
    else -> MaterialTheme.colorScheme.onPrimary
}

/** A dark tint of the shelf colour, for a badge's ground or a track. */
@Composable
@ReadOnlyComposable
fun kindAccentContainer(kind: String): Color = when (kind) {
    KIND_MANGA -> MangaAccentDeep
    KIND_NOVEL -> NovelAccentDeep
    else -> MaterialTheme.colorScheme.primaryContainer
}

/** The shelf's name on a badge. */
fun kindLabel(kind: String): String = when (kind) {
    KIND_MANGA -> "Manga"
    KIND_NOVEL -> "Roman"
    else -> "Anime"
}
