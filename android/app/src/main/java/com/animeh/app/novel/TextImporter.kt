package com.animeh.app.novel

import java.nio.charset.Charset
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/**
 * Plain text → chapters.
 *
 * A `.txt` novel is one long file with the chapters marked by a line of their
 * own: "Bölüm 12", "BÖLÜM 12: Dönüş", "Chapter 12", "12. Bölüm", or a line
 * starting with `#`. Splitting on those lines is right far more often than it
 * is wrong, and the preview shows the result before anything is sent, so a
 * book that does not follow the pattern is one tap away from "keep it as one
 * chapter".
 */
object TextImporter {

    private val CHAPTER_LINE = Regex(
        """^\s*(?:#{1,3}\s+.+|(?:bölüm|bolum|chapter|kısım|part)\s*[0-9IVXLC]+\b.*|[0-9]+\s*[.)]?\s*(?:bölüm|chapter)\b.*)\s*$""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Bytes to text: UTF-8 when it is, Turkish Windows otherwise.
     *
     * Older Turkish text files are Windows-1254, and read as UTF-8 every "ş"
     * and "ğ" in them turns into a replacement character.
     */
    fun decode(bytes: ByteArray): String {
        val utf8 = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)

        val text = try {
            utf8.decode(java.nio.ByteBuffer.wrap(bytes)).toString()
        } catch (_: CharacterCodingException) {
            String(bytes, Charset.forName("windows-1254"))
        }

        return text.removePrefix("﻿").replace("\r\n", "\n").replace('\r', '\n')
    }

    /**
     * Split into chapters at chapter lines, or keep it whole.
     *
     * Text before the first chapter line — a title, a foreword — becomes a
     * chapter of its own only if it has some length to it.
     */
    fun split(text: String, byHeadings: Boolean = true, fallbackTitle: String = "Bölüm 1"): List<ImportedChapter> {
        val clean = normalise(text)
        if (clean.isBlank()) return emptyList()

        if (!byHeadings) return listOf(ImportedChapter(fallbackTitle, clean))

        val chapters = mutableListOf<ImportedChapter>()
        var title = ""
        val body = StringBuilder()

        fun flush() {
            val content = body.toString().trim()
            if (content.isNotEmpty() && (title.isNotEmpty() || NovelMarkup.wordCount(content) >= 40)) {
                chapters += ImportedChapter(title.ifEmpty { "Giriş" }, content)
            }
            body.clear()
        }

        for (line in clean.split('\n')) {
            if (CHAPTER_LINE.matches(line) && line.trim().length <= 120) {
                flush()
                title = line.trim().trimStart('#').trim()
                continue
            }
            body.append(line).append('\n')
        }
        flush()

        // No chapter lines at all: the whole thing is one chapter.
        return chapters.ifEmpty { listOf(ImportedChapter(fallbackTitle, clean)) }
    }

    /**
     * Paragraphs as blank-line separated blocks.
     *
     * Many text files put a blank line between paragraphs already. Others
     * indent each paragraph and leave none; for those an indented line starts
     * a new paragraph. Runs of blank lines collapse to one.
     */
    fun normalise(text: String): String {
        val lines = text.replace("\r\n", "\n").split('\n').map { it.trimEnd() }
        val hasBlankSeparators = lines.count { it.isBlank() } * 4 >= lines.count { it.isNotBlank() }

        val out = StringBuilder()
        for (line in lines) {
            if (!hasBlankSeparators && (line.startsWith("  ") || line.startsWith("\t") || line.startsWith("　")) && out.isNotEmpty()) {
                out.append('\n')
            }
            out.append(line.trim()).append('\n')
        }

        return out.toString().replace(Regex("\n{3,}"), "\n\n").trim()
    }
}
