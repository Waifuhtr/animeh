package com.animeh.app.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Novels on the wire.
 *
 * A novel is a [WorkDto] with `kind = "novel"` and a chapter is an
 * [EpisodeDto], exactly as on the manga side. What differs is the payload a
 * chapter is read from: text in the small format [com.animeh.app.novel.NovelMarkup]
 * parses, plus an address for every picture the text names as `img:<id>`.
 */

@Serializable
data class ChapterTextDto(
    val chapter: EpisodeDto = EpisodeDto(),
    val work: WorkDto = WorkDto(),
    val body: String = "",
    /** Picture id, as a string, to its addresses. */
    val images: Map<String, NovelImageDto> = emptyMap(),
    val next: EpisodeDto? = null,
    val previous: EpisodeDto? = null,
    val progress: ReadProgressDto? = null,
)

@Serializable
data class NovelImageDto(
    val url: String = "",
    @SerialName("fallback_urls") val fallbackUrls: List<String> = emptyList(),
    val height: Int = 0,
    val mime: String = "",
) {
    val candidates: List<String> get() = (listOf(url) + fallbackUrls).filter { it.isNotBlank() }
}

/* ── Admin ───────────────────────────────────────────────────────────── */

@Serializable
data class AdminNovelChapterDto(
    val chapter: EpisodeDto = EpisodeDto(),
    val body: String = "",
    val images: Map<String, NovelImageDto> = emptyMap(),
    val source: String = "",
)

@Serializable
data class NovelChapterSaveDto(
    val chapter: EpisodeDto? = null,
    /** Pictures that were named in the text but could not be stored. */
    val failed: List<NovelUploadFailureDto> = emptyList(),
)

@Serializable
data class NovelUploadFailureDto(
    val name: String = "",
    val message: String = "",
)

@Serializable
data class NovelChapterRequest(
    val number: Double,
    @SerialName("chapter_id") val chapterId: Long = 0,
    val title: String = "",
    val body: String = "",
    val published: Boolean = false,
    val source: String = "text",
)

@Serializable
data class NovelPublishRequest(val published: Boolean)

@Serializable
data class NovelImageUploadDto(
    val id: Long = 0,
    /** What to put in the text: `![](img:<id>)`. */
    val ref: String = "",
    val image: NovelImageDto? = null,
)

/* ── Jikan (MyAnimeList) ─────────────────────────────────────────────── */

@Serializable
data class JikanSearchDto(
    val items: List<JikanHitDto> = emptyList(),
    @SerialName("has_next") @Serializable(with = LenientBoolean::class) val hasNext: Boolean = false,
    val page: Int = 1,
)

@Serializable
data class JikanHitDto(
    @SerialName("mal_id") val malId: Long = 0,
    val title: String = "",
    @SerialName("poster_url") val posterUrl: String = "",
    val synopsis: String = "",
    /** MyAnimeList's own: "TV", "Manga", "Light Novel"… */
    val type: String = "",
    /** Which shelf it would land on here. */
    val kind: String = "anime",
    val score: Double = 0.0,
    /** Episodes or volumes, whichever the entry has. */
    val count: Int = 0,
    /** Non-zero when it has been imported already. */
    @SerialName("work_id") val workId: Long = 0,
)

@Serializable
data class JikanImportRequest(
    @SerialName("mal_id") val malId: Long,
    val kind: String,
    val publish: Boolean = false,
)

@Serializable
data class JikanImportDto(
    @Serializable(with = LenientBoolean::class) val created: Boolean = false,
    val work: WorkDto? = null,
)

@Serializable
data class JikanSettingsDto(
    @Serializable(with = LenientBoolean::class) val enabled: Boolean = true,
    @SerialName("base_url") val baseUrl: String = "",
    @SerialName("default_base_url") val defaultBaseUrl: String = "",
)

@Serializable
data class JikanSettingsRequest(
    val enabled: Boolean,
    @SerialName("base_url") val baseUrl: String,
)
