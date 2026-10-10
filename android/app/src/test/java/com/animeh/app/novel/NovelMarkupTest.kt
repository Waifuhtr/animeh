package com.animeh.app.novel

import com.animeh.app.novel.NovelMarkup.Block
import com.animeh.app.novel.NovelMarkup.Span
import org.junit.Assert.*
import org.junit.Test

class NovelMarkupTest {

    @Test
    fun `blocks come out in order with their kinds`() {
        val blocks = NovelMarkup.parse(
            "# Birinci Bölüm\n\nİlk paragraf.\nİkinci satır.\n\n***\n\n> Alıntı\n> devamı\n\n![Harita](img:42)\n\nSon."
        )

        assertEquals(6, blocks.size)
        assertEquals(1, (blocks[0] as Block.Heading).level)
        assertEquals("İlk paragraf.\nİkinci satır.", (blocks[1] as Block.Paragraph).spans.single().text)
        assertSame(Block.SceneBreak, blocks[2])
        assertEquals("Alıntı\ndevamı", (blocks[3] as Block.Quote).spans.single().text)
        assertEquals(42L, (blocks[4] as Block.Image).id)
        assertEquals("Harita", (blocks[4] as Block.Image).alt)
    }

    @Test
    fun `emphasis becomes spans`() {
        assertEquals(
            listOf(Span("Bir "), Span("kalın", bold = true), Span(" ve "), Span("eğik", italic = true), Span(".")),
            NovelMarkup.inline("Bir **kalın** ve *eğik*."),
        )
    }

    @Test
    fun `a stray asterisk is shown, not obeyed`() {
        assertEquals(listOf(Span("5 * 3 = 15")), NovelMarkup.inline("5 * 3 = 15"))
    }

    @Test
    fun `an underscore inside a word is not emphasis`() {
        assertEquals(listOf(Span("dosya_adi.txt")), NovelMarkup.inline("dosya_adi.txt"))
    }

    @Test
    fun `a file picture keeps its name`() {
        val image = NovelMarkup.parse("![](file:g001.jpg)").single() as Block.Image
        assertEquals("file", image.scheme)
        assertEquals("g001.jpg", image.ref)
        assertNull(image.id)
    }

    @Test
    fun `words are counted without marks`() {
        assertEquals(5, NovelMarkup.wordCount("# Başlık\n\n**Bir** iki *üç* dört\n\n![](img:1)\n\n***"))
    }

    @Test
    fun `progress fractions round-trip through block indexes`() {
        val blocks = NovelMarkup.parse((1..10).joinToString("\n\n") { "Paragraf $it ".repeat(10) })

        assertEquals(0f, NovelMarkup.fractionAt(blocks, 0), 0.0001f)
        assertEquals(0.5f, NovelMarkup.fractionAt(blocks, 5), 0.01f)
        assertEquals(5, NovelMarkup.indexAt(blocks, 0.51f))
        assertEquals(blocks.lastIndex, NovelMarkup.indexAt(blocks, 1f))
    }
}
