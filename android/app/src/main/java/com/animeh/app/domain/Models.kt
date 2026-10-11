package com.animeh.app.domain

import androidx.compose.runtime.Immutable

/**
 * What the UI actually renders.
 *
 * Separate from the DTOs on purpose: a screen should not have to know whether a
 * field arrived from the network or from Room, and a wire-format change should
 * not ripple into Compose. The mapping in each direction lives in [Mappers.kt].
 *
 * Every one of them is `@Immutable`, and every one of them earns it: nothing
 * here has a `var`, and the lists are built once by the mappers and never
 * touched again. Compose cannot work that out on its own — `List` is an
 * interface, so a class holding one is unstable as far as the compiler knows,
 * and an unstable parameter is a card that redraws whenever anything above it
 * does. Saying so out loud is what lets a rail of covers sit still while the
 * screen around it changes.
 */

@Immutable
data class Work(
    val id: Long,
    val slug: String,
    /** "anime", "manga" or "novel". */
    val kind: String = KIND_ANIME,
    val title: String,
    val titleEnglish: String = "",
    val synopsis: String = "",
    val posterUrl: String = "",
    val bannerUrl: String = "",
    val score: Double = 0.0,
    val year: Int = 0,
    val season: String = "",
    val status: WorkStatus = WorkStatus.UNKNOWN,
    val format: String = "",
    val studio: String = "",
    /** Who drew it, on a manga. An anime credits its studio instead. */
    val author: String = "",
    val genres: List<String> = emptyList(),
    val totalEpisodes: Int = 0,
    val durationSeconds: Int = 0,
    val published: Boolean = true,
    /**
     * Whether to ask before playing.
     *
     * Not a rating and not a filter: the work stays in every list it would
     * otherwise be in, and the flag only puts a question in front of playback.
     */
    val adult: Boolean = false,
    val seasons: List<Season> = emptyList(),
    val isFavorite: Boolean = false,
    val inWatchlist: Boolean = false,
    val following: Boolean = false,
    /** Non-zero when the details came from MangaBaka; its licence asks for a credit. */
    val mangabakaId: Long = 0,
) {
    /** The title to show, preferring English when the site's language is not
     *  the romanised original. */
    val displayTitle: String get() = title.ifBlank { titleEnglish }

    /**
     * Whether this is read rather than watched.
     *
     * The one question every screen that handles both has to answer, and the
     * only thing that separates them: a manga is a work with chapters instead
     * of episodes and a reader instead of a player.
     */
    val isManga: Boolean get() = kind == KIND_MANGA

    /** Whether this is a novel: chapters of text, read in the novel reader. */
    val isNovel: Boolean get() = kind == KIND_NOVEL

    val hasScore: Boolean get() = score > 0.0
}

enum class WorkStatus {
    AIRING, FINISHED, UPCOMING, UNKNOWN;

    companion object {
        fun from(value: String): WorkStatus = when (value.lowercase()) {
            "airing" -> AIRING
            "finished" -> FINISHED
            "upcoming" -> UPCOMING
            else -> UNKNOWN
        }
    }
}

@Immutable
data class Season(
    val number: Int,
    val title: String = "",
    val episodeCount: Int = 0,
)

/** The three things a work can be. */
const val KIND_ANIME = "anime"
const val KIND_MANGA = "manga"
const val KIND_NOVEL = "novel"

/**
 * Where tapping an episode or chapter goes, from the kind of its work.
 *
 * Every rail, list and history row ends in one of three places — the player,
 * the manga reader or the novel reader — and this is the one rule for which.
 *
 * The work's kind decides whenever it is known. The page count is only a
 * guess for a row that arrived without it: an anime episode that had manga
 * pages attached to it by mistake used to open in the reader, so "devam et"
 * on an anime dropped the viewer into somebody else's manga chapter.
 */
fun opensAs(workKind: String, pageCount: Int = 0): String = when (workKind) {
    KIND_NOVEL -> KIND_NOVEL
    KIND_MANGA -> KIND_MANGA
    KIND_ANIME -> KIND_ANIME
    else -> if (pageCount > 0) KIND_MANGA else KIND_ANIME
}

/**
 * What a work is, within its kind — the value stored in `works.format`.
 *
 * The wire value on the left is matched exactly by the server's filter, so the
 * discover screen's chips and the admin form's picker have to agree on the
 * spelling to the letter. They live here rather than in either screen for that
 * reason: two lists that must match are one list.
 *
 * The labels are Turkish where Turkish is what people say — "Dizi", "Film" —
 * and left alone where the English word is what everyone uses anyway.
 */
val ANIME_FORMATS = listOf(
    "TV" to "Dizi",
    "Movie" to "Film",
    "OVA" to "OVA",
    "ONA" to "ONA",
    "Special" to "Special",
)

/** As [ANIME_FORMATS], for the other shelf. */
val MANGA_FORMATS = listOf(
    "Manga" to "Manga",
    "Manhwa" to "Manhwa",
    "Manhua" to "Manhua",
    "Doujinshi" to "Doujinshi",
    "One-shot" to "Tek Bölüm",
)

/** As [ANIME_FORMATS], for novels. */
val NOVEL_FORMATS = listOf(
    "Light Novel" to "Light Novel",
    "Web Novel" to "Web Novel",
    "Novel" to "Roman",
)

/** The formats offered for one kind of work. */
fun formatsFor(kind: String): List<Pair<String, String>> = when (kind) {
    KIND_MANGA -> MANGA_FORMATS
    KIND_NOVEL -> NOVEL_FORMATS
    else -> ANIME_FORMATS
}

@Immutable
data class Episode(
    val id: Long,
    val workId: Long,
    val seasonNumber: Int,
    val number: Int,
    /**
     * The exact number, written out: "10" or "10.5".
     *
     * [number] is the whole part and always has been. Manga numbering has
     * halves in it and 10.5 is a different chapter from 10, so anything shown
     * to a person uses this.
     */
    val numberLabel: String = "",
    val title: String = "",
    val synopsis: String = "",
    val thumbnailUrl: String = "",
    val durationSeconds: Int = 0,
    val filler: Boolean = false,
    val published: Boolean = true,
    val publishedAt: String = "",
    val progress: Progress? = null,
    // Set only on the "new episodes" rail, where the work is joined in.
    val workTitle: String = "",
    val workPoster: String = "",
    val videoSourceCount: Int = 0,
    val subtitleSourceCount: Int = 0,
    /** Non-zero on a manga chapter. */
    val pageCount: Int = 0,
    /** "manga" or "novel" where the row was joined to its work. */
    val workKind: String = "",
    /** Non-zero on a novel chapter: how many words it has. */
    val wordCount: Int = 0,
) {
    /** The number as written, falling back to the whole part. */
    val displayNumber: String get() = numberLabel.ifBlank { number.toString() }

    val label: String get() = title.ifBlank { "$displayNumber. Bölüm" }

    /** Whether this one opens a reader rather than the player. */
    val isChapter: Boolean get() = opensAs != KIND_ANIME

    /** Which of the three places a tap on this one goes. */
    val opensAs: String get() = opensAs(workKind, pageCount)

    /** Minutes to read, on a novel chapter; zero where unknown. */
    val readingMinutes: Int get() = if (durationSeconds > 0) (durationSeconds + 59) / 60 else 0
}

@Immutable
data class Progress(
    val positionSeconds: Int,
    val durationSeconds: Int,
    /** Seconds genuinely played, which is what decides completion. */
    val watchedSeconds: Int = 0,
    val completed: Boolean,
) {
    /** 0f..1f, or 0f when the length is unknown. */
    val fraction: Float
        get() = if (durationSeconds <= 0) 0f
        else (positionSeconds.toFloat() / durationSeconds).coerceIn(0f, 1f)

    /**
     * Whether resuming is worth offering rather than starting over.
     *
     * `completed` deliberately does not veto this. It now means "watched
     * enough of it to count", which happens at seventy percent — someone who
     * stopped at minute eighteen of twenty-four has passed that mark and still
     * has six minutes left, and starting them over was the bug. What does veto
     * it is being at the very end, where "continue" would just roll credits.
     *
     * Both margins are a share of the episode, not fixed seconds. Fixed ones
     * were the second bug: thirty seconds in and forty-five off the end leaves
     * a ninety-second clip resumable for thirteen of its ninety seconds, so a
     * short episode looked like the feature simply did not work.
     */
    val isResumable: Boolean
        get() {
            if (positionSeconds < startThreshold(durationSeconds)) return false
            if (durationSeconds <= 0) return true
            return positionSeconds < durationSeconds - endMargin(durationSeconds)
        }

    companion object {
        /** Below this, "continue" would drop the viewer back at the start anyway. */
        const val MIN_RESUME_SECONDS = 10

        /** Never ask for more than this before offering to continue. */
        const val MAX_RESUME_SECONDS = 30

        /** This close to the end there is nothing left to continue into. */
        const val MIN_END_MARGIN_SECONDS = 5
        const val MAX_END_MARGIN_SECONDS = 45

        /** Five percent of the episode, at each end. */
        const val MARGIN_PERCENT = 5

        /** How far in the playhead must be before continuing is worth offering. */
        fun startThreshold(durationSeconds: Int): Int =
            if (durationSeconds <= 0) MIN_RESUME_SECONDS
            else (durationSeconds * MARGIN_PERCENT / 100)
                .coerceIn(MIN_RESUME_SECONDS, MAX_RESUME_SECONDS)

        /** How much of the tail counts as "already finished". */
        fun endMargin(durationSeconds: Int): Int =
            if (durationSeconds <= 0) MIN_END_MARGIN_SECONDS
            else (durationSeconds * MARGIN_PERCENT / 100)
                .coerceIn(MIN_END_MARGIN_SECONDS, MAX_END_MARGIN_SECONDS)
    }
}

@Immutable
data class ContinueItem(
    val workId: Long,
    val workKind: String = KIND_ANIME,
    val workTitle: String,
    val workSlug: String,
    val posterUrl: String,
    val episodeId: Long,
    val episodeNumber: Int,
    val numberLabel: String = "",
    val seasonNumber: Int,
    val pageCount: Int = 0,
    val episodeTitle: String,
    val thumbnailUrl: String,
    val progress: Progress,
) {
    /** Whether resuming this one opens a reader rather than the player. */
    val isChapter: Boolean get() = workKind == KIND_MANGA || workKind == KIND_NOVEL

    /** Which of the three places resuming this one goes. */
    val opensAs: String get() = opensAs(workKind, pageCount)

    /** The number as it reads: "10.5" for a chapter that is one. */
    val displayNumber: String get() = numberLabel.ifBlank { episodeNumber.toString() }

    /**
     * What is left, beside the title: minutes on an episode, a percentage on
     * a chapter, where a page count or reading time is the whole and minutes
     * would be a guess. Null when there is no length to measure against.
     */
    val remainingLabel: String?
        get() {
            if (progress.durationSeconds <= 0) return null
            if (isChapter) {
                val percent = (progress.fraction * 100).toInt()
                return if (percent > 0) "%$percent" else null
            }
            val left = (progress.durationSeconds - progress.positionSeconds).coerceAtLeast(0)
            return "${((left + 59) / 60).coerceAtLeast(1)} dk kaldı"
        }

    /**
     * The line under the title.
     *
     * A manga has no seasons and a chapter has no runtime, so "1. Sezon · 12.
     * Bölüm" was two wrong facts about a manga in one line. It says how long
     * the chapter is instead, which is the thing a reader wants to know.
     */
    val subtitle: String
        get() = if (workKind == KIND_NOVEL) {
            // How far through, in percent, sits beside the title now
            // ([remainingLabel]); saying it twice was one line too many.
            episodeTitle.takeIf { it.isNotBlank() }?.let { "Bölüm $displayNumber · $it" } ?: "Bölüm $displayNumber"
        } else if (isChapter) {
            if (pageCount > 0) "Bölüm $displayNumber · $pageCount sayfa" else "Bölüm $displayNumber"
        } else {
            "$seasonNumber. Sezon · $episodeNumber. Bölüm"
        }
}

@Immutable
data class HomeFeed(
    val hero: List<Work> = emptyList(),
    val continueWatching: List<ContinueItem> = emptyList(),
    val latestEpisodes: List<Episode> = emptyList(),
    /** The manga side of the same feed: new chapters, and the newest titles. */
    val latestChapters: List<Episode> = emptyList(),
    val manga: List<Work> = emptyList(),
    /** And the novel side: new chapters, and the newest novels. */
    val latestNovelChapters: List<Episode> = emptyList(),
    val novels: List<Work> = emptyList(),
    val popular: List<Work> = emptyList(),
    val airing: List<Work> = emptyList(),
    val recentlyAdded: List<Work> = emptyList(),
) {
    val isEmpty: Boolean
        get() = hero.isEmpty() && popular.isEmpty() && recentlyAdded.isEmpty() &&
            airing.isEmpty() && latestEpisodes.isEmpty() && latestChapters.isEmpty() &&
            manga.isEmpty() && latestNovelChapters.isEmpty() && novels.isEmpty()
}

@Immutable
data class Genre(val name: String, val count: Int)

/** Everything needed to start one episode. */
@Immutable
data class Playback(
    val episode: Episode,
    val work: Work,
    val videos: List<MediaSource>,
    val subtitles: List<MediaSource>,
    val fonts: List<SubtitleFont>,
    val markers: Markers,
    val next: Episode?,
    val previous: Episode?,
    val resume: Progress?,
)

@Immutable
data class MediaSource(
    val id: Long,
    val label: String,
    val language: String,
    val mime: String,
    val height: Int,
    val sizeBytes: Long,
    val isDefault: Boolean,
    val url: String,
    /** Tried in order when [url] refuses — the friendly-to-S3 failover. */
    val fallbackUrls: List<String> = emptyList(),
) {
    /** Every address for this source, best first. */
    val allUrls: List<String> get() = listOf(url) + fallbackUrls

    val qualityLabel: String get() = if (height > 0) "${height}p" else label.ifBlank { "—" }
}

@Immutable
data class SubtitleFont(
    val family: String,
    val url: String,
    val origin: String,
)

/** -1 means "not marked"; 0 is a real marker at the very start of the episode. */
@Immutable
data class Markers(
    val introStart: Int = -1,
    val introEnd: Int = -1,
    val outroStart: Int = -1,
) {
    fun isInIntro(positionSeconds: Int): Boolean =
        introStart >= 0 && introEnd > introStart &&
            positionSeconds in introStart until introEnd

    fun isInOutro(positionSeconds: Int): Boolean =
        outroStart >= 0 && positionSeconds >= outroStart
}

@Immutable
data class Announcement(
    val id: Long,
    val title: String,
    val body: String,
    val link: String,
)
