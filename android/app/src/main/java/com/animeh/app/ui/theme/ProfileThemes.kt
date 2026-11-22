package com.animeh.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver

/**
 * The colour a profile is dressed in.
 *
 * The palette lives here and the *choice* lives on the server. That split is
 * deliberate in both directions: a colour is a design decision and belongs in
 * the design, so the server never stores a hex value it cannot later adjust;
 * but the choice has to be stored somewhere everyone can read, because the
 * whole point is that other people see it.
 *
 * The slugs match [Animeh\Support\ProfileTheme::THEMES] exactly. A slug the
 * app does not know falls back to the default rather than failing — an app one
 * version behind the server should show the wrong colour, not a blank screen.
 *
 * Every one of them is free. Points are for frames; charging for a colour
 * would only mean half the profiles look identical.
 */
@Immutable
data class ProfileTheme(
    val slug: String,
    val label: String,
    /** The one that carries: rings, highlights, the active tab. */
    val accent: Color,
    /** Where the banner gradient ends. */
    val deep: Color,
) {
    /**
     * The banner behind a profile header.
     *
     * One hue, deep, fading into the page — a ground for the avatar rather
     * than a light show. The old one swept the bright accent diagonally into
     * a second colour, which is the gradient every generated profile has.
     */
    val banner: Brush
        get() = Brush.verticalGradient(
            listOf(
                deep,
                deep.copy(alpha = 0.55f).compositeOver(SurfaceBase),
                SurfaceBase,
            )
        )

    /** A soft wash for a card that belongs to this profile. */
    val wash: Color get() = accent.copy(alpha = 0.12f)

    /** What is written on a fill of [accent]: ink, for every colour here. */
    val onAccent: Color get() = InkOnAccent
}

/**
 * The palette, in the order it is shown.
 *
 * Twelve, which fills three rows of four on every phone width without a row
 * that is half empty.
 */
val ProfileThemes: List<ProfileTheme> = listOf(
    // Traditional pigment colours, tuned together: similar lightness and
    // strength so no choice shouts over the rest, every one readable as text
    // on a card and with ink written on it.
    ProfileTheme("shu", "Zincifre", AccentPrimary, AccentDeep),
    ProfileTheme("sakura", "Sakura", Color(0xFFE596AC), Color(0xFF5E3F48)),
    ProfileTheme("ember", "Kor", Color(0xFFDE5A66), Color(0xFF5C262C)),
    ProfileTheme("sunset", "Hurma", Color(0xFFEB8A47), Color(0xFF603A22)),
    ProfileTheme("gold", "Altın", Color(0xFFD8A63E), Color(0xFF574520)),
    ProfileTheme("mint", "Matcha", Color(0xFF9CC46A), Color(0xFF42502F)),
    ProfileTheme("jade", "Yeşim", Color(0xFF6DB58E), Color(0xFF304A3B)),
    ProfileTheme("lagoon", "Lagün", Color(0xFF4FB3AE), Color(0xFF254A47)),
    ProfileTheme("ocean", "Çivit", Color(0xFF6F9FD8), Color(0xFF304357)),
    ProfileTheme("midnight", "Lacivert", Color(0xFF8E9AE6), Color(0xFF3C405C)),
    ProfileTheme("amethyst", "Mor salkım", Color(0xFFA88BE8), Color(0xFF463B5D)),
    ProfileTheme("rose", "Gül kurusu", Color(0xFFC9849C), Color(0xFF533941)),
)

/**
 * Colours that are still drawn but no longer offered.
 *
 * "violet" sat next to "amethyst" as nearly the same purple; profiles that
 * chose it keep a colour of their own rather than falling back to the
 * default, and nobody new picks it.
 */
private val RetiredThemes: List<ProfileTheme> = listOf(
    ProfileTheme("violet", "Menekşe", Color(0xFFBE8FDB), Color(0xFF503D59)),
)

/** The palette as a map, built once rather than searched on every recomposition. */
private val byslug: Map<String, ProfileTheme> = (ProfileThemes + RetiredThemes).associateBy { it.slug }

/**
 * The theme for a stored slug, or the default for anything unrecognised.
 *
 * Never throws and never returns null: this runs while drawing somebody's
 * profile, and a colour is not worth a crash.
 */
fun profileTheme(slug: String?): ProfileTheme =
    byslug[slug.orEmpty()] ?: ProfileThemes.first()

/** The colours a rarity paints a shop card's edge. */
fun rarityColor(rarity: String): Color = when (rarity) {
    "legendary" -> Color(0xFFD8A63E)
    "epic" -> Color(0xFFA88BE8)
    "rare" -> Color(0xFF6F9FD8)
    else -> TextMuted
}

/** What a rarity is called on screen. */
fun rarityLabel(rarity: String): String = when (rarity) {
    "legendary" -> "Efsanevi"
    "epic" -> "Destansı"
    "rare" -> "Nadir"
    else -> "Standart"
}
