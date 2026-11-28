package com.animeh.app.ui.screens.shorts.create

import com.animeh.app.data.local.entity.TokDraftEntity
import kotlinx.serialization.json.Json

/** Video gizliliği (sunucudaki `privacy`). */
val TOK_PRIVACY_VALUES = listOf("everyone", "friends", "self")

/** Bilinmeyen değer herkese açığa döner (sunucudaki `ShortPrivacy::normalise` ile aynı). */
fun normalisePrivacy(raw: String): String =
    raw.trim().lowercase().takeIf { it in TOK_PRIVACY_VALUES } ?: "everyone"

/** Taslak (yalnız cihazda). [sourceUri] kalıcı izinli içerik adresi, metin olarak. */
data class TokDraft(
    val id: Long = 0,
    val sourceUri: String,
    val description: String = "",
    val trimStartMs: Long = 0,
    /** < 0: sona kadar. */
    val trimEndMs: Long = -1,
    val privacy: String = "everyone",
    val allowComments: Boolean = true,
    val allowStitch: Boolean = true,
    val allowDownload: Boolean = true,
    val edits: TokEdits = TokEdits(),
    /** Zamanlanmış paylaşım (epoch ms); null = hemen. */
    val publishAt: Long? = null,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
)

/** Açıklamanın sunucu sınırı. */
const val TOK_DESCRIPTION_MAX = 2200

/** [TokDraftEntity] ↔ [TokDraft]. Bozuk düzenleme JSON'u boş düzenlemeye düşer. */
object DraftMapper {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        coerceInputValues = true
    }

    fun toEntity(draft: TokDraft, nowMs: Long = System.currentTimeMillis()): TokDraftEntity {
        val start = draft.trimStartMs.coerceAtLeast(0)
        val end = if (draft.trimEndMs < 0) -1 else draft.trimEndMs.coerceAtLeast(start)
        return TokDraftEntity(
            id = draft.id,
            sourceUri = draft.sourceUri,
            description = draft.description.take(TOK_DESCRIPTION_MAX),
            trimStartMs = start,
            trimEndMs = end,
            privacy = normalisePrivacy(draft.privacy),
            allowComments = draft.allowComments,
            allowStitch = draft.allowStitch,
            allowDownload = draft.allowDownload,
            editsJson = editsToJson(draft.edits),
            publishAt = draft.publishAt,
            createdAt = if (draft.createdAt > 0) draft.createdAt else nowMs,
            updatedAt = nowMs,
        )
    }

    fun fromEntity(entity: TokDraftEntity): TokDraft = TokDraft(
        id = entity.id,
        sourceUri = entity.sourceUri,
        description = entity.description,
        trimStartMs = entity.trimStartMs,
        trimEndMs = entity.trimEndMs,
        privacy = normalisePrivacy(entity.privacy),
        allowComments = entity.allowComments,
        allowStitch = entity.allowStitch,
        allowDownload = entity.allowDownload,
        edits = editsFromJson(entity.editsJson),
        publishAt = entity.publishAt,
        createdAt = entity.createdAt,
        updatedAt = entity.updatedAt,
    )

    fun editsToJson(edits: TokEdits): String = json.encodeToString(TokEdits.serializer(), edits.normalized())

    fun editsFromJson(raw: String): TokEdits =
        if (raw.isBlank()) {
            TokEdits()
        } else {
            runCatching { json.decodeFromString(TokEdits.serializer(), raw).normalized() }
                .getOrDefault(TokEdits())
        }
}
