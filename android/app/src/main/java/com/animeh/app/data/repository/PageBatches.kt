package com.animeh.app.data.repository

/**
 * Splitting a chapter's pages into uploads the server will accept whole.
 *
 * PHP drops files past `max_file_uploads` (20 by default) and the entire
 * request past `post_max_size`, and says nothing either way: a forty-page
 * manhwa chapter sent in one request used to arrive as twenty pages. So the
 * pages go in groups that fit both limits, in reading order, each group
 * appended after the last.
 *
 * The order is the server's own rule — the first number in the file name,
 * then natural order — copied here so that groups are contiguous runs of
 * the final order and the server's sort inside each group agrees with it.
 *
 * Pure: tested on a plain JVM.
 */
object PageBatches {

    data class Page(val name: String, val size: Long)

    /** The first number in a file name, as the server's PageOrder reads it. */
    fun number(name: String): Long? =
        Regex("""\d+""").find(name.substringAfterLast('/').substringAfterLast('\\'))?.value?.toBigIntegerOrNull()
            ?.let { if (it.bitLength() < 63) it.toLong() else Long.MAX_VALUE }

    /** Reading order, matching PageOrder::sort on the server. */
    val ORDER: Comparator<String> = Comparator { left, right ->
        val a = number(left)
        val b = number(right)
        when {
            a != null && b != null -> if (a == b) natural(left, right) else a.compareTo(b)
            a != null -> -1
            b != null -> 1
            else -> natural(left, right)
        }
    }

    /**
     * Groups of pages, in order, each within [maxFiles] files and
     * [maxBytes] bytes (zero for no byte limit). A page bigger than
     * [maxBytes] on its own still gets a group of its own — the server is
     * then the one to say what it made of it.
     */
    fun split(pages: List<Page>, maxFiles: Int, maxBytes: Long): List<List<Page>> {
        val files = maxFiles.coerceAtLeast(1)
        val groups = mutableListOf<MutableList<Page>>()
        var bytes = 0L

        for (page in pages.sortedWith(compareBy(ORDER) { it.name })) {
            val current = groups.lastOrNull()
            val fits = current != null && current.size < files && (maxBytes <= 0 || bytes + page.size <= maxBytes)

            if (fits) {
                current!!.add(page)
                bytes += page.size
            } else {
                groups += mutableListOf(page)
                bytes = page.size
            }
        }

        return groups
    }

    /** strnatcasecmp: runs of digits compared as numbers, the rest case-blind. */
    private fun natural(left: String, right: String): Int {
        val a = left.lowercase()
        val b = right.lowercase()
        var i = 0
        var j = 0

        while (i < a.length && j < b.length) {
            if (a[i].isDigit() && b[j].isDigit()) {
                val startA = i
                val startB = j
                while (i < a.length && a[i].isDigit()) i++
                while (j < b.length && b[j].isDigit()) j++
                val numA = a.substring(startA, i).trimStart('0')
                val numB = b.substring(startB, j).trimStart('0')
                if (numA.length != numB.length) return numA.length - numB.length
                val cmp = numA.compareTo(numB)
                if (cmp != 0) return cmp
            } else {
                if (a[i] != b[j]) return a[i] - b[j]
                i++
                j++
            }
        }

        return (a.length - i) - (b.length - j)
    }
}
