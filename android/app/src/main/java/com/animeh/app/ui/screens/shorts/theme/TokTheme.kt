package com.animeh.app.ui.screens.shorts.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * AnimehTok's colours. The layout and colour language follow short-video
 * apps generally; no other app's name, logo or typeface is used.
 */
object TokColors {
    val Red = Color(0xFFFE2C55)
    val Cyan = Color(0xFF25F4EE)
    val Sheet = Color(0xFF121212)
    val Muted = Color(0xFF8A8B8F)
    val Divider = Color(0xFF2A2A2D)
    val Saved = Color(0xFFFFC83D)
}

/** Sizes used across the Tok screens, in one place so they stay consistent. */
object TokDims {
    val Rail = 18.dp
    val Avatar = 48.dp
    val RailIcon = 34.dp
    val BottomBar = 50.dp
    val BottomIcon = 26.dp
    const val CaptionWidthFraction = 0.75f
    const val CommentSheetFraction = 0.70f
}

/**
 * The five places on the Tok bottom bar. [isAction] is the middle button:
 * it opens the studio rather than switching tabs.
 */
enum class TokTab(val route: String, val isAction: Boolean = false) {
    Home("tok/home"),
    Friends("tok/friends"),
    Create("tok/create", true),
    Inbox("tok/inbox"),
    Profile("tok/me"),
}
