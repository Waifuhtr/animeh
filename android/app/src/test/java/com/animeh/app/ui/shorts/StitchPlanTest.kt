package com.animeh.app.ui.shorts

import com.animeh.app.ui.screens.shorts.create.RecordedClip
import com.animeh.app.ui.screens.shorts.create.STITCH_MAX_MS
import com.animeh.app.ui.screens.shorts.create.STITCH_MIN_MS
import com.animeh.app.ui.screens.shorts.create.StitchCut
import com.animeh.app.ui.screens.shorts.create.StitchExportDecision
import com.animeh.app.ui.screens.shorts.create.StitchSourceDecision
import com.animeh.app.ui.screens.shorts.create.TOK_MAX_VIDEO_MS
import com.animeh.app.ui.screens.shorts.create.adjustStitchCutRange
import com.animeh.app.ui.screens.shorts.create.clampStitch
import com.animeh.app.ui.screens.shorts.create.clampStitchCut
import com.animeh.app.ui.screens.shorts.create.decideStitchExport
import com.animeh.app.ui.screens.shorts.create.decideStitchSource
import com.animeh.app.ui.screens.shorts.create.defaultStitchCut
import com.animeh.app.ui.screens.shorts.create.formatStitchLength
import com.animeh.app.ui.screens.shorts.create.formatStitchTime
import com.animeh.app.ui.screens.shorts.create.resizeStitchCutLength
import com.animeh.app.ui.screens.shorts.create.stitchRemainingBudgetMs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StitchPlanTest {

    @Test
    fun clampsLengthBetweenOneAndFiveSeconds() {
        val tooShort = clampStitchCut(startMs = 2_000, endMs = 2_300, sourceDurationMs = 20_000)
        assertEquals(STITCH_MIN_MS, tooShort.lengthMs)
        assertEquals(2_000L, tooShort.startMs)

        val tooLong = clampStitchCut(startMs = 2_000, endMs = 15_000, sourceDurationMs = 20_000)
        assertEquals(STITCH_MAX_MS, tooLong.lengthMs)
        assertEquals(2_000L, tooLong.startMs)

        val normal = clampStitchCut(startMs = 1_000, endMs = 4_000, sourceDurationMs = 20_000)
        assertEquals(StitchCut(1_000, 4_000), normal)
    }

    @Test
    fun keepsCutInsideSourceDuration() {
        val nearEnd = clampStitchCut(startMs = 9_500, endMs = 12_000, sourceDurationMs = 10_000)
        assertEquals(StitchCut(7_500, 10_000), nearEnd)

        val negativeStart = clampStitchCut(startMs = -1_000, endMs = 2_000, sourceDurationMs = 10_000)
        assertEquals(StitchCut(0, 3_000), negativeStart)

        val veryShortSource = clampStitchCut(startMs = 200, endMs = 5_000, sourceDurationMs = 700)
        assertEquals(StitchCut(0, 700), veryShortSource)
    }

    @Test
    fun clampStitchHelperBuildsPlanWithTotalDuration() {
        val clips = listOf(
            RecordedClip("file:///reply.mp4", durationMs = 6_000, speed = 2f), // effective 3_000
        )
        val plan = clampStitch(
            sourceId = 99L,
            startMs = 1_000,
            endMs = 9_000,
            sourceDurationMs = 30_000,
            sourceUrl = "https://example.com/v.mp4",
            clips = clips,
        )
        assertEquals(99L, plan.sourceShortId)
        assertEquals(StitchCut(1_000, 6_000), plan.cut)
        assertEquals(8_000L, plan.totalMs)
    }

    @Test
    fun decideStitchSourceEnforcesAllowStitchAndVideoUrl() {
        // allowStitch = false always blocks, even with a valid URL
        val disabled = decideStitchSource(
            sourceShortId = 42L,
            allowStitch = false,
            videoUrl = "https://cdn.example.com/v.mp4",
            durationMs = 15_000L,
        )
        assertEquals(StitchSourceDecision.Disabled, disabled)

        // Blank URL or invalid ID yields MissingVideo
        val missingUrl = decideStitchSource(
            sourceShortId = 42L,
            allowStitch = true,
            videoUrl = "   ",
            durationMs = 15_000L,
        )
        assertEquals(StitchSourceDecision.MissingVideo, missingUrl)

        val invalidId = decideStitchSource(
            sourceShortId = 0L,
            allowStitch = true,
            videoUrl = "https://cdn.example.com/v.mp4",
            durationMs = 15_000L,
        )
        assertEquals(StitchSourceDecision.MissingVideo, invalidId)

        // Valid source allows stitch with default 0..5s cut (or clamped to source duration)
        val allowed = decideStitchSource(
            sourceShortId = 42L,
            allowStitch = true,
            videoUrl = "https://cdn.example.com/v.mp4",
            durationMs = 12_000L,
        )
        assertTrue(allowed is StitchSourceDecision.Allowed)
        val ok = allowed as StitchSourceDecision.Allowed
        assertEquals(42L, ok.sourceShortId)
        assertEquals("https://cdn.example.com/v.mp4", ok.sourceUrl)
        assertEquals(StitchCut(0L, 5_000L), ok.initialCut)

        // Short 3.2s video defaults to full 0..3.2s
        assertEquals(StitchCut(0L, 3_200L), defaultStitchCut(3_200L))
    }

    @Test
    fun decideStitchExportRequiresSourceCutAndRecordedClips() {
        val clip = RecordedClip("file:///reply.mp4", durationMs = 4_000L, speed = 1f)
        val cut = StitchCut(1_000L, 4_000L)

        // No recorded clips -> NotReady
        assertEquals(
            StitchExportDecision.NotReady,
            decideStitchExport(10L, "https://cdn.example.com/s.mp4", cut, emptyList()),
        )

        // Missing URL or cut -> NotReady
        assertEquals(
            StitchExportDecision.NotReady,
            decideStitchExport(10L, null, cut, listOf(clip)),
        )
        assertEquals(
            StitchExportDecision.NotReady,
            decideStitchExport(10L, "https://cdn.example.com/s.mp4", null, listOf(clip)),
        )
        assertEquals(
            StitchExportDecision.NotReady,
            decideStitchExport(10L, "https://cdn.example.com/s.mp4", StitchCut(2_000L, 2_000L), listOf(clip)),
        )

        // Valid single 1x reply clip STILL exports via Transformer (never pass-through)
        val decision = decideStitchExport(10L, "https://cdn.example.com/s.mp4", cut, listOf(clip))
        assertTrue(decision is StitchExportDecision.Export)
        val plan = (decision as StitchExportDecision.Export).plan
        assertEquals(10L, plan.sourceShortId)
        assertEquals(cut, plan.cut)
        assertEquals(7_000L, plan.totalMs)
    }

    @Test
    fun rangeAdjustmentAndBudgetHelpersRespectBounds() {
        // Dragging end handle beyond 5s shifts start forward to maintain 5s window
        val prev = StitchCut(0L, 5_000L)
        val draggedEnd = adjustStitchCutRange(
            newStartMs = 0L,
            newEndMs = 8_000L,
            previous = prev,
            sourceDurationMs = 20_000L,
        )
        assertEquals(StitchCut(3_000L, 8_000L), draggedEnd)

        // Dragging start handle too close to end pushes end forward to keep 1s minimum
        val draggedStart = adjustStitchCutRange(
            newStartMs = 4_700L,
            newEndMs = 5_000L,
            previous = prev,
            sourceDurationMs = 20_000L,
        )
        assertEquals(StitchCut(4_700L, 5_700L), draggedStart)

        // Preset resize near end of source stays inside duration
        val resized = resizeStitchCutLength(
            newLengthMs = 5_000L,
            currentCut = StitchCut(8_000L, 9_000L),
            sourceDurationMs = 10_000L,
        )
        assertEquals(StitchCut(5_000L, 10_000L), resized)

        // Remaining recording budget subtracts source cut from 180s max
        assertEquals(TOK_MAX_VIDEO_MS - 4_500L, stitchRemainingBudgetMs(StitchCut(500L, 5_000L)))

        // Formatting helpers
        assertEquals("0:04.2", formatStitchTime(4_250L))
        assertEquals("3.5 sn", formatStitchLength(3_500L))
    }
}
