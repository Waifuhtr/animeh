package com.animeh.app.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Custom emojis, the release calendar, friends' activity and the recap.
 */

/** One emoji an administrator added, typed as `:name:`. */
@Serializable
data class EmojiDto(
    val id: Long = 0,
    val name: String = "",
    val url: String = "",
    @Serializable(with = LenientBoolean::class) val animated: Boolean = false,
    val width: Int = 0,
    val height: Int = 0,
)

@Serializable
data class EmojiListDto(
    /** Bumped on every change; the app keeps its copy until this moves. */
    val version: Int = 0,
    val emojis: List<EmojiDto> = emptyList(),
)

@Serializable
data class EmojiUploadDto(
    val emojis: List<EmojiDto> = emptyList(),
    val failed: List<EmojiFailureDto> = emptyList(),
)

@Serializable
data class EmojiFailureDto(val filename: String = "", val message: String = "")

@Serializable
data class EmojiEnvelopeDto(val emoji: EmojiDto = EmojiDto())

@Serializable
data class EmojiRenameRequest(val name: String)

/** The week, Monday (1) to Sunday (7). */
@Serializable
data class ScheduleDto(val days: List<ScheduleDayDto> = emptyList())

@Serializable
data class ScheduleDayDto(
    val weekday: Int = 1,
    val items: List<ScheduleItemDto> = emptyList(),
)

@Serializable
data class ScheduleItemDto(
    @SerialName("work_id") val workId: Long = 0,
    val slug: String = "",
    val title: String = "",
    val kind: String = "anime",
    @SerialName("poster_url") val posterUrl: String = "",
    @SerialName("last_number") val lastNumber: String = "",
    @SerialName("last_date") val lastDate: String = "",
    @SerialName("next_date") val nextDate: String = "",
)

/** A friend, as the activity feed draws them. */
@Serializable
data class ActivityPersonDto(
    val id: Long = 0,
    val username: String = "",
    @SerialName("display_name") val displayName: String = "",
    val avatar: String = "",
    val frame: FrameDto? = null,
) {
    val name: String get() = displayName.ifBlank { username }
}

@Serializable
data class ActivityItemDto(
    val user: ActivityPersonDto = ActivityPersonDto(),
    @SerialName("work_id") val workId: Long = 0,
    @SerialName("work_title") val workTitle: String = "",
    @SerialName("work_kind") val workKind: String = "anime",
    @SerialName("poster_url") val posterUrl: String = "",
    @SerialName("episode_id") val episodeId: Long = 0,
    @SerialName("number_label") val numberLabel: String = "",
    @Serializable(with = LenientBoolean::class) val completed: Boolean = false,
    val at: String = "",
)

@Serializable
data class ActivityListDto(val items: List<ActivityItemDto> = emptyList())

@Serializable
data class PrivacyDto(
    @SerialName("share_activity")
    @Serializable(with = LenientBoolean::class)
    val shareActivity: Boolean = true,
)

@Serializable
data class PrivacyRequest(@SerialName("share_activity") val shareActivity: Boolean)

/** This month or this year, in numbers. */
@Serializable
data class RecapDto(
    val period: String = "month",
    val start: String = "",
    @SerialName("seconds_watched") val secondsWatched: Long = 0,
    val episodes: Int = 0,
    @SerialName("manga_chapters") val mangaChapters: Int = 0,
    @SerialName("novel_chapters") val novelChapters: Int = 0,
    val works: Int = 0,
    @SerialName("active_days") val activeDays: Int = 0,
    @SerialName("top_works") val topWorks: List<RecapWorkDto> = emptyList(),
    @SerialName("top_genres") val topGenres: List<RecapGenreDto> = emptyList(),
)

@Serializable
data class RecapWorkDto(
    @SerialName("work_id") val workId: Long = 0,
    val title: String = "",
    val kind: String = "anime",
    @SerialName("poster_url") val posterUrl: String = "",
    val count: Int = 0,
)

@Serializable
data class RecapGenreDto(val name: String = "", val count: Int = 0)
