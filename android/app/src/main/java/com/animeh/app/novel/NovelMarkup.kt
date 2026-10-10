package com.animeh.app.novel

/**
 * The text format a novel chapter is stored in, read into blocks.
 *
 * The same small set of marks the server documents in `NovelText.php`:
 *
 *     # Başlık              heading (##, ### smaller)
 *     boş satır             new paragraph
 *     ***  ya da  ---       scene break
 *     > alıntı              quotation
 *     **kalın**, *eğik*     emphasis (also _eğik_)
 *     ![açıklama](img:42)   picture, on its own line
 *
 * Kept free of Android on purpose: the reader draws these blocks, the
 * editor's preview draws the same blocks, the importers write text that has
 * to come back out of here unchanged — and all of it is tested on a plain JVM.
 */
object NovelMarkup {

    /** One run of text with its emphasis. */
    data class Span(val text: String, val bold: Boolean = false, val italic: Boolean = false)

    sealed interface Block {
        /** Characters a reader goes through, for measuring progress. */
        val weight: Int

        data class Heading(val level: Int, val spans: List<Span>) : Block {
            override val weight: Int get() = spans.sumOf { it.text.length }
        }

        data class Paragraph(val spans: List<Span>) : Block {
            override val weight: Int get() = spans.sumOf { it.text.length }
        }

        data class Quote(val spans: List<Span>) : Block {
            override val weight: Int get() = spans.sumOf { it.text.length }
        }

        /** `***` — a change of scene. */
        data object SceneBreak : Block {
            override val weight: Int get() = 1
        }

        /**
         * A picture. [ref] is what follows the colon: a source id once the
         * chapter is stored, a file name while it is still being imported.
         */
        data class Image(val scheme: String, val ref: String, val alt: String) : Block {
            /** About as long as looking at a picture takes, in characters. */
            override val weight: Int get() = 400

            val id: Long? get() = if (scheme == "img") ref.toLongOrNull() else null
        }
    }

    private val IMAGE_LINE = Regex("""^!\[([^\]\n]*)]\((img|file):([^)\s]+)\)$""")
    private val HEADING = Regex("""^(#{1,3})\s+(.*)$""")
    private val SCENE_BREAK = Regex("""^(\*\s*){3,}$|^(-\s*){3,}$""")

    /** Read a whole chapter. */
    fun parse(text: String): List<Block> {
        val blocks = mutableListOf<Block>()
        val paragraph = StringBuilder()
        val quote = StringBuilder()

        fun flushParagraph() {
            if (paragraph.isNotBlank()) blocks += Block.Paragraph(inline(paragraph.toString().trim()))
            paragraph.clear()
        }

        fun flushQuote() {
            if (quote.isNotBlank()) blocks += Block.Quote(inline(quote.toString().trim()))
            quote.clear()
        }

        for (raw in text.replace("\r\n", "\n").replace('\r', '\n').split('\n')) {
            val line = raw.trimEnd()
            val trimmed = line.trim()

            if (trimmed.isEmpty()) {
                flushParagraph()
                flushQuote()
                continue
            }

            val image = IMAGE_LINE.matchEntire(trimmed)
            if (image != null) {
                flushParagraph()
                flushQuote()
                blocks += Block.Image(image.groupValues[2], image.groupValues[3], image.groupValues[1])
                continue
            }

            if (SCENE_BREAK.matches(trimmed)) {
                flushParagraph()
                flushQuote()
                blocks += Block.SceneBreak
                continue
            }

            val heading = HEADING.matchEntire(trimmed)
            if (heading != null) {
                flushParagraph()
                flushQuote()
                blocks += Block.Heading(heading.groupValues[1].length, inline(heading.groupValues[2].trim()))
                continue
            }

            if (trimmed.startsWith(">")) {
                flushParagraph()
                if (quote.isNotEmpty()) quote.append('\n')
                quote.append(trimmed.removePrefix(">").trimStart())
                continue
            }

            flushQuote()
            // A single line break inside a paragraph is kept: poetry, letters
            // and dialogue laid out line by line rely on it.
            if (paragraph.isNotEmpty()) paragraph.append('\n')
            paragraph.append(trimmed)
        }

        flushParagraph()
        flushQuote()

        return blocks
    }

    /**
     * Emphasis inside one block.
     *
     * `**` toggles bold and a lone `*` or `_` toggles italic. A mark that is
     * never closed is shown as written rather than swallowing the rest of the
     * paragraph — the commonest way a typed chapter goes wrong is one stray
     * asterisk, and the whole paragraph turning italic is a worse result than
     * the asterisk being visible.
     */
    fun inline(text: String): List<Span> {
        val spans = mutableListOf<Span>()
        val current = StringBuilder()
        var bold = false
        var italic = false
        var i = 0

        fun flush() {
            if (current.isNotEmpty()) spans += Span(current.toString(), bold, italic)
            current.clear()
        }

        while (i < text.length) {
            val c = text[i]

            if (c == '*' && text.startsWith("**", i) && (bold || text.indexOf("**", i + 2) > i + 2)) {
                flush()
                bold = !bold
                i += 2
                continue
            }

            val isItalicMark = (c == '*' || c == '_') &&
                // Inside a word an underscore is part of it: snake_case, not
                // emphasis.
                !(c == '_' && i > 0 && text[i - 1].isLetterOrDigit() && i + 1 < text.length && text[i + 1].isLetterOrDigit())

            if (isItalicMark && (italic || text.indexOf(c, i + 1) > i + 1)) {
                flush()
                italic = !italic
                i += 1
                continue
            }

            current.append(c)
            i++
        }

        flush()

        return spans.ifEmpty { listOf(Span("")) }
    }

    /** The text with every mark removed — for excerpts and word counts. */
    fun plain(blocks: List<Block>): String = blocks.joinToString("\n\n") { block ->
        when (block) {
            is Block.Heading -> block.spans.joinToString("") { it.text }
            is Block.Paragraph -> block.spans.joinToString("") { it.text }
            is Block.Quote -> block.spans.joinToString("") { it.text }
            is Block.SceneBreak -> ""
            is Block.Image -> ""
        }
    }.trim()

    /** Words, as the server counts them. */
    fun wordCount(text: String): Int =
        plain(parse(text)).split(Regex("\\s+")).count { it.isNotBlank() }

    /**
     * How far through a chapter a block is, 0..1, measured in characters.
     *
     * Characters rather than block count: a chapter of one-line dialogue and
     * long descriptive paragraphs would otherwise jump and stall.
     */
    fun fractionAt(blocks: List<Block>, index: Int, withinBlock: Float = 0f): Float {
        val total = blocks.sumOf { it.weight }
        if (total <= 0 || blocks.isEmpty()) return 0f

        val before = blocks.take(index.coerceIn(0, blocks.size)).sumOf { it.weight }
        val inside = blocks.getOrNull(index)?.weight?.times(withinBlock.coerceIn(0f, 1f)) ?: 0f

        return ((before + inside) / total).coerceIn(0f, 1f)
    }

    /** The block a fraction lands in — the inverse of [fractionAt]. */
    fun indexAt(blocks: List<Block>, fraction: Float): Int {
        val total = blocks.sumOf { it.weight }
        if (total <= 0 || blocks.isEmpty()) return 0

        val target = fraction.coerceIn(0f, 1f) * total
        var running = 0
        blocks.forEachIndexed { index, block ->
            running += block.weight
            if (running > target) return index
        }

        return blocks.lastIndex
    }
}
