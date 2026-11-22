package com.animeh.app.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Sumi & zincifre: ink-black grounds, washi-white text, one vermilion that
 * carries everything interactive.
 *
 * The earlier palette was the Tailwind 400/500 row — violet, teal, amber,
 * emerald, sky — on purple-tinted black. Every one of those is a default, and
 * a screen built from defaults reads as generated rather than drawn. This
 * one comes from print: the grounds are warm sumi ink rather than tinted
 * black, the text is paper, and the accent is the red of a seal stamp.
 *
 * Rules the values below keep, so a new screen keeps them too:
 * - **One accent.** Colour means "you can act on this" or "this is yours".
 *   Decoration does not get it.
 * - **Ink on pigment.** Every accent is light enough that ink-black text on a
 *   filled accent clears 4.5:1, and every accent as text on a card clears it
 *   too. Nothing is written in white on a colour.
 * - **No glow, no gradient for its own sake.** Depth is the step between
 *   grounds; a gradient only where it does a job (a scrim over artwork).
 *
 * Named by role rather than by hue, so a later change is one edit here.
 */

// Grounds, darkest to lightest. Warm and close together: a card lifts off the
// page by being one step lighter, not by having an outline or a shadow.
val SurfaceBase = Color(0xFF0F0E0D)
val SurfaceRaised = Color(0xFF171513)
val SurfaceCard = Color(0xFF1F1C19)
val SurfaceOverlay = Color(0xFF292522)
val SurfaceScrim = Color(0xCC0A0908)

// The accent: vermilion. `Bright` is for small accent text on the darkest
// grounds, `Deep` is the accent mixed into ink (a track, a selected chip's
// ground), `Container` the quietest step of it.
val AccentPrimary = Color(0xFFE85D33)
val AccentBright = Color(0xFFF08A63)
val AccentDeep = Color(0xFF62291A)
val AccentContainer = Color(0xFF3A1F16)

// Text is paper, not white. `Muted` is the lowest step that still clears
// 4.5:1 on SurfaceOverlay; anything dimmer is decoration, never content.
val TextPrimary = Color(0xFFF2EDE6)
val TextSecondary = Color(0xFFB9B0A5)
val TextMuted = Color(0xFF968C80)

// What is written on any filled accent: ink.
val InkOnAccent = Color(0xFF0F0E0D)

// Status. Pulled into the same muted, pigment-like family as the accent so a
// success message does not look borrowed from another app.
val StatusSuccess = Color(0xFF7DB37A)
val StatusWarning = Color(0xFFD9A441)
val StatusError = Color(0xFFEB6A6E)
val StatusInfo = Color(0xFF7FA6C9)

// Where a series stands, as the dot on its cover: ochre while it is still
// coming out, green once it is finished, blue before it has started.
val BadgeAiring = StatusWarning
val BadgeFinished = StatusSuccess
val BadgeUpcoming = StatusInfo

// Dividers, kept low enough to read as a seam rather than a line.
val DividerSubtle = Color(0x1FF2EDE6)

// One colour per shelf, so a card, a tab or a button says which of the three
// it belongs to before its label is read. Anime keeps the viewer's own accent
// (see [kindAccent]); the other two are fixed: manga is the blue-grey of
// printed screentone, the novel is the ochre of old paper.
val MangaAccent = Color(0xFF7FA6C9)
val MangaAccentDeep = Color(0xFF2E3D4B)
val NovelAccent = Color(0xFFD3A13F)
val NovelAccentDeep = Color(0xFF4A3A1B)

// What is written on a filled manga or novel colour.
val OnKindAccent = InkOnAccent
