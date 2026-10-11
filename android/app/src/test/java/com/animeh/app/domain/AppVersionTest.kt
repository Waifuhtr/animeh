package com.animeh.app.domain

import com.animeh.app.data.remote.dto.ClientConfigDto
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppVersionTest {

    @Test
    fun `versions compare part by part`() {
        assertTrue(AppVersion.isNewer("0.6.7", "0.6.6"))
        assertTrue(AppVersion.isNewer("0.6.10", "0.6.9"))
        assertFalse(AppVersion.isNewer("0.6.7", "0.6.7-debug"))
        assertEquals(0, AppVersion.compare("0.7", "0.7.0"))
        assertEquals("0.6.7", AppVersion.clean("v0.6.7-debug"))
    }

    @Test
    fun `config sections that arrive as empty lists are read as empty`() {
        val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
        val config = json.decodeFromString<ClientConfigDto>(
            """{"api_base":"https://x/","firebase":[],"ads":[],"update":{"latest_version":"0.6.8","url":"https://x/a.apk","notes":"Yeni","help":"1. Bas"}}"""
        )

        assertFalse(config.ads.isUsable)
        assertTrue(config.update.isUsable)
        assertEquals("0.6.8", config.update.latestVersion)
    }
}
