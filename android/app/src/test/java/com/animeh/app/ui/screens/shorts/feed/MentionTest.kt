package com.animeh.app.ui.screens.shorts.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MentionTest {

    @Test
    fun `trailing at-name is the query`() {
        assertEquals("ay", mentionQuery("selam @ay"))
        assertEquals("şule_1", mentionQuery("@şule_1"))
    }

    @Test
    fun `no query without a trailing mention`() {
        assertNull(mentionQuery("selam"))
        assertNull(mentionQuery("@ay "))
        assertNull(mentionQuery("mail@ornek"))
        assertNull(mentionQuery("selam @"))
    }

    @Test
    fun `completing replaces only the typed part`() {
        assertEquals("selam @ayse ", completeMention("selam @ay", "ayse"))
        assertEquals("düz metin", completeMention("düz metin", "ayse"))
    }
}
