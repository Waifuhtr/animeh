package com.animeh.app.reader

/**
 * How a page too tall to decode in one piece is cut up.
 *
 * Phones cannot hold an image taller (or wider) than their GPU's largest
 * texture — 16384 pixels on most, 8192 or 4096 on some — and Coil asks for
 * hardware bitmaps, so a long-strip manhwa page past that height came back
 * as "BitmapFactory returned a null bitmap" from every address. The file is
 * fine; it just has to be decoded as a stack of horizontal slices, each well
 * inside every limit, drawn one under the other.
 *
 * Pure arithmetic, tested without a device.
 */
object TilePlan {

    /** Height of one slice in source pixels. Far below every texture limit. */
    const val TILE_HEIGHT = 2048

    /** Slices are worth it past this height; below it one bitmap is fine. */
    const val TALL = 8192

    data class Tile(val top: Int, val bottom: Int) {
        val height: Int get() = bottom - top
    }

    data class Plan(val width: Int, val height: Int, val sampleSize: Int, val tiles: List<Tile>)

    /**
     * The slices for an image of [width] × [height] shown [targetWidth]
     * pixels wide. The sample size halves the decode only when the source is
     * at least twice as wide as the screen — a 720-wide strip on a 1080
     * screen is drawn at full detail.
     */
    fun plan(width: Int, height: Int, targetWidth: Int, tileHeight: Int = TILE_HEIGHT): Plan {
        require(width > 0 && height > 0) { "boyut bilinmiyor: ${width}x$height" }

        var sample = 1
        if (targetWidth > 0) {
            while (width / (sample * 2) >= targetWidth) sample *= 2
        }

        val step = tileHeight.coerceAtLeast(sample)
        val tiles = generateSequence(0) { it + step }
            .takeWhile { it < height }
            .map { top -> Tile(top, minOf(height, top + step)) }
            .toList()

        return Plan(width, height, sample, tiles)
    }
}
