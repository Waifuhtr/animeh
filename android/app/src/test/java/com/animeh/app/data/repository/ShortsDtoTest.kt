package com.animeh.app.data.repository

import com.animeh.app.data.remote.dto.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Wire compatibility tests for [ShortDto], [ShortCommentDto], B6/B7 DTOs,
 * and upload/update request bodies.
 */
class ShortsDtoTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        explicitNulls = false
        encodeDefaults = true
    }

    @Test
    fun legacyShortJsonUsesSafeDefaults() {
        val raw = """
            {
              "id": 5,
              "slug": "dans-7",
              "description": "eski yanıt",
              "video_url": "https://cdn.test/v.mp4",
              "like_count": 9,
              "liked": 1,
              "saved": "0"
            }
        """.trimIndent()

        val dto = json.decodeFromString<ShortDto>(raw)

        assertEquals(5L, dto.id)
        assertEquals("dans-7", dto.slug)
        assertTrue(dto.liked)
        assertFalse(dto.saved)
        assertEquals("everyone", dto.privacy)
        assertTrue(dto.allowComments)
        assertTrue(dto.allowStitch)
        assertTrue(dto.allowDownload)
        assertEquals(0L, dto.repostCount)
        assertFalse(dto.reposted)
        assertFalse(dto.pinned)
        assertNull(dto.pinnedAt)
        assertEquals("", dto.coverText)
        assertEquals(0L, dto.stitchOf)
        assertEquals("", dto.publishAt)
    }

    @Test
    fun fullShortJsonDecodesAllNewFieldsIncludingLenientBooleans() {
        val raw = """
            {
              "id": 42,
              "slug": "yeni-42",
              "description": "açıklama",
              "privacy": "friends",
              "allow_comments": "0",
              "allow_stitch": 1,
              "allow_download": "false",
              "repost_count": 17,
              "reposted": "1",
              "pinned": true,
              "pinned_at": "2026-11-27 23:10:00",
              "cover_text": "Kapak yazısı",
              "stitch_of": 99,
              "publish_at": "2026-12-01 12:00:00"
            }
        """.trimIndent()

        val dto = json.decodeFromString<ShortDto>(raw)

        assertEquals(42L, dto.id)
        assertEquals("friends", dto.privacy)
        assertFalse(dto.allowComments)
        assertTrue(dto.allowStitch)
        assertFalse(dto.allowDownload)
        assertEquals(17L, dto.repostCount)
        assertTrue(dto.reposted)
        assertTrue(dto.pinned)
        assertEquals("2026-11-27 23:10:00", dto.pinnedAt)
        assertEquals("Kapak yazısı", dto.coverText)
        assertEquals(99L, dto.stitchOf)
        assertEquals("2026-12-01 12:00:00", dto.publishAt)
    }

    @Test
    fun shortCommentDtoDecodesLegacyAndNewModerationFields() {
        val legacy = json.decodeFromString<ShortCommentDto>("""{"id":1,"body":"merhaba"}""")
        assertFalse(legacy.pinned)
        assertFalse(legacy.creatorLiked)
        assertFalse(legacy.isCreator)

        val modern = json.decodeFromString<ShortCommentDto>(
            """{"id":2,"body":"sabit","pinned":"1","creator_liked":1,"is_creator":"true"}"""
        )
        assertTrue(modern.pinned)
        assertTrue(modern.creatorLiked)
        assertTrue(modern.isCreator)
    }

    @Test
    fun b6AndB7DtosDecodeContractPayloads() {
        val report = json.decodeFromString<ShortReportSubmitDto>(
            """{"id":12,"target_kind":"short","target_id":5,"reason":"spam","note":"reklam","status":"open","created":true,"created_at":"2026-11-27 23:20:00"}"""
        )
        assertEquals(12L, report.id)
        assertEquals("short", report.targetKind)
        assertEquals(5L, report.targetId)
        assertTrue(report.created)

        val collectionPage = json.decodeFromString<ShortCollectionPageDto>(
            """
            {
              "collection": {"id":3,"user_id":7,"name":"Favoriler","is_public":"1","item_count":1,"created_at":"2026-11-27 23:16:00"},
              "items": [{"id":5,"pinned":1}],
              "has_more": "0"
            }
            """.trimIndent()
        )
        assertEquals(3L, collectionPage.collection.id)
        assertTrue(collectionPage.collection.isPublic)
        assertEquals(1, collectionPage.items.size)
        assertTrue(collectionPage.items[0].pinned)
        assertFalse(collectionPage.hasMore)

        val explore = json.decodeFromString<ShortExploreDto>(
            """{"tags":[{"tag":"anime","items":[{"id":9}]}],"items":[{"id":10}]}"""
        )
        assertEquals(1, explore.tags.size)
        assertEquals("anime", explore.tags[0].tag)
        assertEquals(9L, explore.tags[0].items[0].id)
        assertEquals(10L, explore.items[0].id)
    }

    @Test
    fun shortUpdateRequestOmitsNullFieldsWhileKeepingExplicitValues() {
        val encoded = json.encodeToString(
            ShortUpdateRequest(
                description = "yeni açıklama",
                privacy = "self",
                allowDownload = false,
            )
        )

        assertTrue(encoded.contains(""""description":"yeni açıklama""""))
        assertTrue(encoded.contains(""""privacy":"self""""))
        assertTrue(encoded.contains(""""allow_download":false"""))
        assertFalse(encoded.contains("allow_comments"))
        assertFalse(encoded.contains("publish_at"))
        assertFalse(encoded.contains("stitch_of"))
    }

    @Test
    fun collectionContainsAndReportTargetsAndProfilePrivacyDecodeProperly() {
        val colDefault = json.decodeFromString<ShortCollectionDto>("""{"id":1,"name":"Raf"}""")
        assertFalse(colDefault.contains)

        val colContained = json.decodeFromString<ShortCollectionDto>("""{"id":2,"name":"Raf","contains":"1"}""")
        assertTrue(colContained.contains)

        val reportList = json.decodeFromString<AdminShortReportListDto>(
            """
            {
              "items": [
                {
                  "id": 10,
                  "target_kind": "short",
                  "target_id": 5,
                  "target": {
                    "id": 5,
                    "slug": "klip-5",
                    "cover_url": "https://cdn.test/5.jpg",
                    "description": "kısa özet",
                    "creator_name": "Eren"
                  }
                },
                {
                  "id": 11,
                  "target_kind": "comment",
                  "target_id": 8,
                  "target": {
                    "id": 8,
                    "short_id": 5,
                    "body": "yorum önizlemesi",
                    "author_name": "Mikasa"
                  }
                },
                {
                  "id": 12,
                  "target_kind": "short",
                  "target_id": 9,
                  "target": null
                }
              ],
              "total": 3,
              "has_more": false
            }
            """.trimIndent()
        )
        assertEquals(3, reportList.items.size)
        val shortTarget = reportList.items[0].target
        assertEquals(5L, shortTarget?.id)
        assertEquals("klip-5", shortTarget?.slug)
        assertEquals("https://cdn.test/5.jpg", shortTarget?.coverUrl)
        assertEquals("kısa özet", shortTarget?.description)
        assertEquals("Eren", shortTarget?.creatorName)

        val commentTarget = reportList.items[1].target
        assertEquals("yorum önizlemesi", commentTarget?.body)
        assertEquals("Mikasa", commentTarget?.authorName)
        assertNull(reportList.items[2].target)

        val creatorDefault = json.decodeFromString<ShortCreatorDto>("""{"id":3,"username":"ali"}""")
        assertTrue(creatorDefault.likedPublic)
        assertTrue(creatorDefault.profileViews)

        val creatorFlags = json.decodeFromString<ShortCreatorDto>(
            """{"id":3,"username":"ali","liked_public":"0","profile_views":false}"""
        )
        assertFalse(creatorFlags.likedPublic)
        assertFalse(creatorFlags.profileViews)

        val bioOnlyReq = json.encodeToString(ShortProfileRequest(bio = "merhaba", link = ""))
        assertFalse(bioOnlyReq.contains("liked_public"))
        assertFalse(bioOnlyReq.contains("profile_views"))

        val privacyReq = json.encodeToString(
            ShortProfileRequest(bio = "merhaba", link = "", likedPublic = false, profileViews = true)
        )
        assertTrue(privacyReq.contains(""""liked_public":false"""))
        assertTrue(privacyReq.contains(""""profile_views":true"""))
    }
}
