package com.animeh.app.novel

import android.content.Context
import android.graphics.Bitmap
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.rendering.PDFRenderer
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * PDF → [ImportedBook], on the phone.
 *
 * Two ways to read one, because PDFs come in two kinds:
 *
 * - **Metin**: the words, as text the reader can reflow and the editor can
 *   correct, with the pictures on each page pulled out after that page's
 *   text. Right for a typeset novel.
 * - **Sayfa görseli**: every page drawn as a picture. Right for a scan, or a
 *   light novel whose illustrations and layout are the point — there is no
 *   text in a scan to extract, and pulling one out of a laid-out page loses
 *   what made the page worth keeping.
 *
 * Chapters come from the PDF's own bookmarks when it has them, and otherwise
 * from a fixed number of pages each, which the preview lets you change.
 */
object PdfImporter {

    enum class Mode { TEXT, PAGES }

    /** Pictures smaller than this on either side are decoration, not art. */
    private const val MIN_IMAGE_SIDE = 120

    /** Pictures are scaled down to this width before they are sent. */
    const val MAX_IMAGE_WIDTH = 1400

    /** A rendered page is drawn at this width. */
    private const val PAGE_WIDTH = 1200

    class PdfException(message: String) : Exception(message)

    /**
     * Read a PDF.
     *
     * @param pagesPerChapter used when the PDF has no bookmarks; zero puts
     *   the whole book in one chapter.
     * @param onProgress pages done, pages in total.
     */
    fun read(
        context: Context,
        input: InputStream,
        mode: Mode,
        pagesPerChapter: Int,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ): ImportedBook {
        PDFBoxResourceLoader.init(context.applicationContext)

        val document = try {
            PDDocument.load(input)
        } catch (error: Exception) {
            throw PdfException("PDF açılamadı: ${error.message ?: "bozuk ya da şifreli dosya"}")
        }

        document.use { pdf ->
            if (pdf.isEncrypted) throw PdfException("Şifreli PDF'ler içe aktarılamıyor.")

            val pageCount = pdf.numberOfPages
            if (pageCount == 0) throw PdfException("PDF'de sayfa yok.")

            val ranges = bookmarks(pdf).ifEmpty { fixedRanges(pageCount, pagesPerChapter) }

            val info = pdf.documentInformation
            val chapters = mutableListOf<ImportedChapter>()
            var done = 0

            val renderer = if (mode == Mode.PAGES) PDFRenderer(pdf) else null
            val stripper = if (mode == Mode.TEXT) PDFTextStripper().apply {
                sortByPosition = true
                paragraphEnd = "\n\n"
                lineSeparator = "\n"
            } else null

            for (range in ranges) {
                val body = StringBuilder()
                val images = linkedMapOf<String, ByteArray>()

                for (index in range.first..range.last) {
                    val page = pdf.getPage(index)

                    if (renderer != null) {
                        val name = "s%04d.jpg".format(index + 1)
                        renderPage(renderer, index, page)?.let { bytes ->
                            images[name] = bytes
                            if (body.isNotEmpty()) body.append("\n\n")
                            body.append("![Sayfa ${index + 1}](file:").append(name).append(')')
                        }
                    } else if (stripper != null) {
                        stripper.startPage = index + 1
                        stripper.endPage = index + 1
                        val text = paragraphs(stripper.getText(pdf))
                        if (text.isNotBlank()) {
                            if (body.isNotEmpty()) body.append("\n\n")
                            body.append(text)
                        }

                        pageImages(page).forEachIndexed { position, bytes ->
                            val name = "p%04d-%02d.jpg".format(index + 1, position + 1)
                            images[name] = bytes
                            if (body.isNotEmpty()) body.append("\n\n")
                            body.append("![](file:").append(name).append(')')
                        }
                    }

                    done++
                    onProgress(done, pageCount)
                }

                if (body.isNotBlank()) {
                    chapters += ImportedChapter(
                        title = range.title.ifBlank { "Bölüm ${chapters.size + 1}" },
                        body = body.toString().trim(),
                        images = images,
                    )
                }
            }

            if (chapters.isEmpty()) {
                throw PdfException(
                    if (mode == Mode.TEXT) "PDF'den metin çıkmadı. Taranmış bir PDF olabilir: \"Sayfa görseli\" ile dene."
                    else "PDF sayfaları çizilemedi."
                )
            }

            return ImportedBook(
                title = info?.title.orEmpty().trim(),
                author = info?.author.orEmpty().trim(),
                chapters = chapters,
            )
        }
    }

    /* ── Chapters ────────────────────────────────────────────────────── */

    private data class Range(val title: String, val first: Int, val last: Int)

    /** Chapters from the top level of the bookmarks, as page ranges. */
    private fun bookmarks(pdf: PDDocument): List<Range> {
        val outline = runCatching { pdf.documentCatalog.documentOutline }.getOrNull() ?: return emptyList()

        val starts = mutableListOf<Pair<String, Int>>()
        var item: PDOutlineItem? = outline.firstChild
        while (item != null) {
            val page = runCatching {
                (item!!.destination as? PDPageDestination)?.retrievePageNumber()
                    ?: item!!.findDestinationPage(pdf)?.let { pdf.pages.indexOf(it) }
            }.getOrNull()

            if (page != null && page >= 0) starts += (item.title.orEmpty().trim() to page)
            item = item.nextSibling
        }

        val sorted = starts.distinctBy { it.second }.sortedBy { it.second }
        if (sorted.size < 2) return emptyList()

        val ranges = mutableListOf<Range>()

        // Pages before the first bookmark — a cover, a title page — are kept
        // as their own chapter rather than dropped.
        if (sorted.first().second > 0) ranges += Range("Giriş", 0, sorted.first().second - 1)

        sorted.forEachIndexed { index, (title, start) ->
            val end = (sorted.getOrNull(index + 1)?.second ?: pdf.numberOfPages) - 1
            if (end >= start) ranges += Range(title, start, end)
        }

        return ranges
    }

    private fun fixedRanges(pageCount: Int, pagesPerChapter: Int): List<Range> {
        val size = if (pagesPerChapter <= 0) pageCount else pagesPerChapter

        return (0 until pageCount step size).mapIndexed { index, start ->
            Range("Bölüm ${index + 1}", start, minOf(pageCount, start + size) - 1)
        }
    }

    /* ── Text ────────────────────────────────────────────────────────── */

    /**
     * What the stripper gives — a line break at the end of every printed
     * line, a blank line between paragraphs — turned into paragraphs that
     * reflow: lines joined with a space, a word hyphenated across a line
     * joined back together, and a running page number on a line of its own
     * dropped.
     */
    fun paragraphs(raw: String): String =
        raw.replace("\r\n", "\n")
            .split(Regex("\n\\s*\n"))
            .map { paragraph ->
                paragraph.split('\n')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() && !it.matches(Regex("""\d{1,4}""")) }
                    .fold(StringBuilder()) { out, line ->
                        when {
                            out.isEmpty() -> out.append(line)
                            out.endsWith("-") && line.firstOrNull()?.isLowerCase() == true ->
                                out.setLength(out.length - 1).let { out.append(line) }
                            else -> out.append(' ').append(line)
                        }
                    }
                    .toString()
                    // Something in the text that would read as a mark.
                    .replace(Regex("""^(#{1,3}|>)\s"""), "$1​ ")
            }
            .filter { it.isNotBlank() }
            .joinToString("\n\n")

    /* ── Pictures ────────────────────────────────────────────────────── */

    private fun pageImages(page: PDPage): List<ByteArray> {
        val resources = page.resources ?: return emptyList()

        return resources.xObjectNames.mapNotNull { name ->
            val xobject = runCatching { resources.getXObject(name) }.getOrNull() as? PDImageXObject ?: return@mapNotNull null
            if (xobject.width < MIN_IMAGE_SIDE || xobject.height < MIN_IMAGE_SIDE) return@mapNotNull null

            runCatching { xobject.image }.getOrNull()?.let { jpeg(it) }
        }
    }

    private fun renderPage(renderer: PDFRenderer, index: Int, page: PDPage): ByteArray? {
        val widthPoints = page.mediaBox?.width?.takeIf { it > 0 } ?: 595f
        val scale = PAGE_WIDTH / widthPoints

        return runCatching { renderer.renderImage(index, scale) }.getOrNull()?.let { jpeg(it) }
    }

    /** A bitmap as a JPEG no wider than [MAX_IMAGE_WIDTH], recycled after. */
    fun jpeg(bitmap: Bitmap): ByteArray {
        val scaled = if (bitmap.width > MAX_IMAGE_WIDTH) {
            Bitmap.createScaledBitmap(bitmap, MAX_IMAGE_WIDTH, bitmap.height * MAX_IMAGE_WIDTH / bitmap.width, true)
        } else bitmap

        // JPEG has no transparency: drawn on white, as on a page.
        val opaque = if (scaled.hasAlpha()) {
            Bitmap.createBitmap(scaled.width, scaled.height, Bitmap.Config.RGB_565).also { target ->
                android.graphics.Canvas(target).apply {
                    drawColor(android.graphics.Color.WHITE)
                    drawBitmap(scaled, 0f, 0f, null)
                }
            }
        } else scaled

        val out = ByteArrayOutputStream()
        opaque.compress(Bitmap.CompressFormat.JPEG, 85, out)

        if (opaque !== scaled) opaque.recycle()
        if (scaled !== bitmap) scaled.recycle()
        bitmap.recycle()

        return out.toByteArray()
    }
}
