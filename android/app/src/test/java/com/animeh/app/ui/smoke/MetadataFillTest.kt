package com.animeh.app.ui.smoke

import com.animeh.app.data.remote.dto.AdminWorkRequest
import com.animeh.app.data.remote.dto.WorkFieldsDto
import com.animeh.app.domain.KIND_ANIME
import com.animeh.app.domain.KIND_MANGA
import com.animeh.app.ui.screens.admin.MetadataSource
import com.animeh.app.ui.screens.admin.applyMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Boşları doldur" and "Hepsini değiştir" on the edit form. */
class MetadataFillTest {

    private val fields = WorkFieldsDto(
        kind = KIND_MANGA,
        title = "Sadece Ben Seviye Atlıyorum",
        titleEnglish = "Solo Leveling",
        synopsis = "Avcılar dünyası…",
        posterUrl = "https://cdn.mangabaka.dev/350@2",
        score = 8.62,
        year = 2018,
        status = "finished",
        format = "Manhwa",
        author = "Chu-Gong, DUBU",
        genres = listOf("Action", "Fantasy"),
        totalEpisodes = 201,
        adult = false,
        malId = 121496,
        mangabakaId = 3397,
    )

    @Test
    fun `filling keeps what was typed and fills the gaps`() {
        val form = AdminWorkRequest(id = 5, kind = KIND_MANGA, title = "Solo Leveling (TR)", status = "unknown", genres = emptyList())

        val filled = applyMetadata(form, fields, overwrite = false)

        assertEquals("Solo Leveling (TR)", filled.title)
        assertEquals("Avcılar dünyası…", filled.synopsis)
        assertEquals("https://cdn.mangabaka.dev/350@2", filled.posterUrl)
        assertEquals("finished", filled.status)
        assertEquals("Chu-Gong, DUBU", filled.author)
        assertEquals(listOf("Action", "Fantasy"), filled.genres)
        assertEquals(201, filled.totalEpisodes)
        assertEquals(3397L, filled.mangabakaId)
        assertEquals(121496L, filled.malId)
    }

    @Test
    fun `replacing takes everything the source has`() {
        val form = AdminWorkRequest(id = 5, kind = KIND_MANGA, title = "Eski", posterUrl = "https://eski.jpg", year = 1999)

        val filled = applyMetadata(form, fields, overwrite = true)

        assertEquals("Sadece Ben Seviye Atlıyorum", filled.title)
        assertEquals("https://cdn.mangabaka.dev/350@2", filled.posterUrl)
        assertEquals(2018, filled.year)
    }

    @Test
    fun `a source turns the adult flag on but never off`() {
        assertTrue(applyMetadata(AdminWorkRequest(adult = true), fields.copy(adult = false), true).adult == true)
        assertTrue(applyMetadata(AdminWorkRequest(adult = false), fields.copy(adult = true), false).adult == true)
    }

    @Test
    fun `an anime form keeps its studio and is offered MyAnimeList only`() {
        val form = AdminWorkRequest(kind = KIND_ANIME, studio = "Sunrise")
        val filled = applyMetadata(form, fields.copy(studio = "", author = "Biri"), overwrite = true)

        assertEquals("Sunrise", filled.studio)
        assertEquals(null, filled.author)
        assertEquals(listOf(MetadataSource.MYANIMELIST), MetadataSource.forKind(KIND_ANIME))
        assertEquals(listOf(MetadataSource.MANGABAKA, MetadataSource.MYANIMELIST), MetadataSource.forKind(KIND_MANGA))
    }
}
