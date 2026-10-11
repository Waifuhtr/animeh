package com.animeh.app.ui.emoji

import com.animeh.app.ui.emoji.EmojiTokens.Part
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EmojiTokensTest {

    private val known = setOf("kedi", "hype_2")

    @Test
    fun `known names become emojis, the rest stays text`() {
        val parts = EmojiTokens.split("selam :kedi: nasılsın :yok: :hype_2:") { it in known }

        assertEquals(
            listOf(
                Part.Text("selam "),
                Part.Emoji("kedi"),
                Part.Text(" nasılsın :yok: "),
                Part.Emoji("hype_2"),
            ),
            parts,
        )
    }

    @Test
    fun `times and smileys are not emojis`() {
        assertEquals(listOf(Part.Text("saat 10:30:15 :)")), EmojiTokens.split("saat 10:30:15 :)") { true })
    }

    @Test
    fun `a reaction is custom only when it is exactly one shortcode`() {
        assertEquals("kedi", EmojiTokens.customName(":kedi:"))
        assertNull(EmojiTokens.customName("🔥"))
        assertNull(EmojiTokens.customName(":kedi: :kedi:"))
    }
}
