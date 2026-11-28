package com.animeh.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FreshnessTest {

    @Test
    fun `never loaded is stale`() {
        assertTrue(Staleness(60_000, clock = { 1_000 }).isStale)
    }

    @Test
    fun `fresh until it ages or something changes`() {
        var now = 10_000L
        val staleness = Staleness(60_000, clock = { now })

        staleness.loaded()
        assertFalse(staleness.isStale)

        now += 59_999
        assertFalse(staleness.isStale)

        now += 1
        assertTrue("süre dolunca bayatlamalı", staleness.isStale)

        staleness.loaded()
        staleness.invalidate()
        assertTrue("değişiklik bildirilince bayatlamalı", staleness.isStale)

        staleness.loaded()
        assertFalse(staleness.isStale)
    }

    @Test
    fun `reads never count as changes`() {
        assertNull(DataChanges.kindFor("GET", "/wp-json/animeh/v1/me/history"))
        assertNull(DataChanges.kindFor("HEAD", "/wp-json/animeh/v1/admin/works"))
    }

    @Test
    fun `writes map to what they change`() {
        assertEquals(DataChanges.Kind.PROGRESS, DataChanges.kindFor("POST", "/wp-json/animeh/v1/me/history"))
        assertEquals(DataChanges.Kind.PROGRESS, DataChanges.kindFor("DELETE", "/wp-json/animeh/v1/me/history/12"))
        assertEquals(DataChanges.Kind.CATALOG, DataChanges.kindFor("POST", "/wp-json/animeh/v1/admin/works"))
        assertEquals(DataChanges.Kind.LIBRARY, DataChanges.kindFor("POST", "/wp-json/animeh/v1/me/favorites/3"))
        assertNull(DataChanges.kindFor("POST", "/wp-json/animeh/v1/auth/login"))
    }
}
