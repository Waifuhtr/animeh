package com.animeh.app.data.repository

import android.graphics.Bitmap

/**
 * Where to look for a video's cover, and how to tell a black frame.
 *
 * Kept apart from the upload code so the arithmetic can be tested without a
 * video file.
 */
object CoverFrames {

    /** Mean luma (0–255) under which a frame reads as black. */
    const val DARK_LUMA = 24f

    /**
     * Moments to try, in order: one second in first (as before), then further
     * into the video, then the very start as a last resort.
     *
     * @param durationUs Length of the video; 0 when unknown.
     */
    fun momentsUs(durationUs: Long): List<Long> {
        if (durationUs <= 0L) return listOf(1_000_000L, 2_000_000L, 3_000_000L, 0L)

        val fractions = listOf(0.25, 0.5, 0.15, 0.75)

        return (listOf(1_000_000L, 2_000_000L) + fractions.map { (durationUs * it).toLong() } + 0L)
            .filter { it in 0L until durationUs }
            .distinct()
    }

    /** Average luma of a bitmap, measured on a 16×16 reduction of it. */
    fun meanLuma(bitmap: Bitmap): Float {
        val small = Bitmap.createScaledBitmap(bitmap, SAMPLE, SAMPLE, true)
        val pixels = IntArray(SAMPLE * SAMPLE)
        small.getPixels(pixels, 0, SAMPLE, 0, 0, SAMPLE, SAMPLE)
        if (small !== bitmap) small.recycle()

        return meanLuma(pixels)
    }

    /** Average luma of ARGB pixels. */
    fun meanLuma(pixels: IntArray): Float {
        if (pixels.isEmpty()) return 0f

        var sum = 0.0
        for (argb in pixels) {
            val r = (argb shr 16) and 0xFF
            val g = (argb shr 8) and 0xFF
            val b = argb and 0xFF
            sum += 0.2126 * r + 0.7152 * g + 0.0722 * b
        }

        return (sum / pixels.size).toFloat()
    }

    private const val SAMPLE = 16
}
