package com.animeh.app.ui.shorts

import com.animeh.app.ui.screens.shorts.feed.parseShortLinkParts
import com.animeh.app.ui.screens.shorts.feed.shortLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TokLinkTest {

    private val host = "oyunceviri.riaslink.fun"

    @Test
    fun buildsGhostLink() {
        assertEquals("https://$host/tok/abc-1", shortLink(host, "abc-1"))
    }

    @Test
    fun acceptsValidHttpsPath() {
        assertEquals("abc-1", parseShortLinkParts("https", host, "/tok/abc-1", host))
        assertEquals("abc-1", parseShortLinkParts("https", host, "/tok/abc-1/", host))
        assertEquals("abc-1", parseShortLinkParts("HTTPS", host.uppercase(), "/tok/abc-1", host))
    }

    @Test
    fun rejectsTraversalAndBadSlugs() {
        assertNull(parseShortLinkParts("https", host, "/tok/../x", host))
        assertNull(parseShortLinkParts("https", host, "/tok/", host))
        assertNull(parseShortLinkParts("https", host, "/tok/ABC", host))
        assertNull(parseShortLinkParts("https", host, "/tok/a/b", host))
        assertNull(parseShortLinkParts("https", host, "/oda/abc", host))
        assertNull(parseShortLinkParts("https", host, null, host))
    }

    @Test
    fun rejectsOtherHostAndHttp() {
        assertNull(parseShortLinkParts("https", "evil.example", "/tok/abc-1", host))
        assertNull(parseShortLinkParts("https", "$host.evil.example", "/tok/abc-1", host))
        assertNull(parseShortLinkParts("http", host, "/tok/abc-1", host))
        assertNull(parseShortLinkParts("ftp", host, "/tok/abc-1", host))
    }

    @Test
    fun acceptsAppScheme() {
        assertEquals("abc", parseShortLinkParts("animeh", "tok", "/abc", host))
        assertNull(parseShortLinkParts("animeh", "oda", "/abc", host))
        assertNull(parseShortLinkParts("animeh", "tok", "/../abc", host))
    }
}
