package com.animeh.app.ui.screens.shorts.feed

import kotlin.math.abs

/**
 * AnimehTok oynatma tercihleri (SettingsStore: `tok_speed`, `tok_auto_scroll`,
 * `tok_data_saver`). Temiz ekran sayfa başınadır, burada tutulmaz.
 */
data class TokPlaybackPrefs(
    val speed: Float = 1f,
    val autoScroll: Boolean = false,
    val dataSaver: Boolean = false,
)

/** Uzun basma menüsündeki hız seçenekleri. */
val TOK_SPEEDS = listOf(0.5f, 1f, 1.5f, 2f)

/** Veri tasarrufunda oynatıcıya verilecek en büyük video boyutu (genişlik × yükseklik). */
const val TOK_DATA_SAVER_MAX_WIDTH = 540
const val TOK_DATA_SAVER_MAX_HEIGHT = 960

/** Listede olmayan (bozuk ya da eski sürümden kalan) hız 1x'e döner. */
fun sanitizeSpeed(raw: Float): Float =
    TOK_SPEEDS.firstOrNull { abs(it - raw) < 0.001f } ?: 1f

/**
 * Video bittiğinde gidilecek sayfa.
 *
 * Otomatik kaydırma açık ve son sayfada değilsek `page + 1`, aksi hâlde null
 * (video döngüde tekrar oynar).
 */
fun nextPageOnEnded(prefs: TokPlaybackPrefs, page: Int, pageCount: Int): Int? =
    if (prefs.autoScroll && page >= 0 && page + 1 < pageCount) page + 1 else null
