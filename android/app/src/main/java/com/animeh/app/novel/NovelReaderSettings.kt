package com.animeh.app.novel

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** The page colours a reader can choose. */
enum class NovelTheme(val label: String, val background: Color, val text: Color, val muted: Color) {
    DARK("Koyu", Color(0xFF14121C), Color(0xFFE8E4F2), Color(0xFF8A8499)),
    BLACK("Siyah", Color(0xFF000000), Color(0xFFD9D6E0), Color(0xFF7A7488)),
    SEPIA("Sepya", Color(0xFFF4ECD8), Color(0xFF3B2F22), Color(0xFF8A7A62)),
    LIGHT("Açık", Color(0xFFFAFAFA), Color(0xFF1E1E24), Color(0xFF6E6E78)),
}

@Immutable
data class NovelReaderSettings(
    val fontSize: Int = 18,
    val lineHeight: Float = 1.6f,
    val theme: NovelTheme = NovelTheme.DARK,
    val serif: Boolean = true,
    val justify: Boolean = false,
) {
    companion object {
        const val MIN_FONT = 13
        const val MAX_FONT = 30
    }
}

/**
 * How the reader wants the page to look, kept between chapters and launches.
 *
 * Device-local, not synced: a size that reads well on a phone is wrong on a
 * tablet, and someone reading in bed at night picks a different page from
 * someone reading on a bus at noon.
 */
@Singleton
class NovelReaderSettingsStore @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs = context.getSharedPreferences("animeh_novel_reader", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<NovelReaderSettings> = _settings.asStateFlow()

    fun update(transform: (NovelReaderSettings) -> NovelReaderSettings) {
        val next = transform(_settings.value).let {
            it.copy(
                fontSize = it.fontSize.coerceIn(NovelReaderSettings.MIN_FONT, NovelReaderSettings.MAX_FONT),
                lineHeight = it.lineHeight.coerceIn(1.2f, 2.2f),
            )
        }

        _settings.value = next

        prefs.edit()
            .putInt("font_size", next.fontSize)
            .putFloat("line_height", next.lineHeight)
            .putString("theme", next.theme.name)
            .putBoolean("serif", next.serif)
            .putBoolean("justify", next.justify)
            .apply()
    }

    private fun load(): NovelReaderSettings = NovelReaderSettings(
        fontSize = prefs.getInt("font_size", 18),
        lineHeight = prefs.getFloat("line_height", 1.6f),
        theme = runCatching { NovelTheme.valueOf(prefs.getString("theme", null) ?: "") }.getOrDefault(NovelTheme.DARK),
        serif = prefs.getBoolean("serif", true),
        justify = prefs.getBoolean("justify", false),
    )
}
