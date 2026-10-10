package com.animeh.app.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Details from a metadata source — MangaBaka or MyAnimeList — on the wire.
 */

@Serializable
data class MangaBakaSearchDto(
    val items: List<MangaBakaHitDto> = emptyList(),
    @SerialName("has_next") @Serializable(with = LenientBoolean::class) val hasNext: Boolean = false,
    val page: Int = 1,
)

@Serializable
data class MangaBakaHitDto(
    val id: Long = 0,
    val title: String = "",
    @SerialName("poster_url") val posterUrl: String = "",
    val synopsis: String = "",
    /** "Manga", "Manhwa", "Novel"… */
    val type: String = "",
    /** Which shelf it lands on here. */
    val kind: String = "manga",
    val score: Double = 0.0,
    val count: Int = 0,
    val year: Int = 0,
    @Serializable(with = LenientBoolean::class) val adult: Boolean = false,
    /** Non-zero when it has been imported already. */
    @SerialName("work_id") val workId: Long = 0,
)

@Serializable
data class MangaBakaImportRequest(
    val id: Long,
    val publish: Boolean = false,
)

/** One entry's details mapped to a work's fields, nothing saved. */
@Serializable
data class WorkFieldsEnvelopeDto(val fields: WorkFieldsDto = WorkFieldsDto())

@Serializable
data class WorkFieldsDto(
    val kind: String = "",
    val title: String = "",
    @SerialName("title_english") val titleEnglish: String = "",
    val synopsis: String = "",
    @SerialName("poster_url") val posterUrl: String = "",
    val score: Double = 0.0,
    val year: Int = 0,
    val season: String = "",
    val status: String = "",
    val format: String = "",
    val studio: String = "",
    val author: String = "",
    val genres: List<String> = emptyList(),
    @SerialName("total_episodes") val totalEpisodes: Int = 0,
    @Serializable(with = LenientBoolean::class) val adult: Boolean = false,
    @SerialName("mal_id") val malId: Long = 0,
    @SerialName("mangabaka_id") val mangabakaId: Long = 0,
)
