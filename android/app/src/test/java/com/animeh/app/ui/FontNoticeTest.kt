package com.animeh.app.ui

import com.animeh.app.data.remote.dto.FontFetchResultDto
import com.animeh.app.data.remote.dto.SubtitleFontReportDto
import com.animeh.app.ui.screens.admin.FontNotice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FontNoticeTest {

    @Test
    fun `eksik font adıyla birlikte uyarı olarak söyleniyor`() {
        val report = SubtitleFontReportDto(
            families = listOf("A", "B", "C"),
            present = listOf("A"),
            fetched = listOf("B"),
            missing = listOf("C"),
        )
        val text = FontNotice.describe(report)!!
        assertTrue(FontNotice.isWarning(report))
        assertTrue(text.contains("1 font otomatik eklendi (B)"))
        assertTrue(text.contains("Bulunamayan 1 font var: C"))
    }

    @Test
    fun `hepsi varsa uyarı değil`() {
        val report = SubtitleFontReportDto(families = listOf("A", "B"), present = listOf("A", "B"))
        assertFalse(FontNotice.isWarning(report))
        assertEquals("Altyazının istediği 2 fontun hepsi zaten kayıtlı.", FontNotice.describe(report))
    }

    @Test
    fun `font istemeyen altyazıda bir şey gösterilmiyor`() {
        assertNull(FontNotice.describe(SubtitleFontReportDto()))
    }

    @Test
    fun `arşiv araması özetleniyor`() {
        assertEquals("Aranacak eksik font yok.", FontNotice.describe(FontFetchResultDto()))
        assertEquals(
            "1 font eklendi: X. 2 tanesi iki arşivde de yok, elle yüklenmeli.",
            FontNotice.describe(FontFetchResultDto(fetched = listOf("X"), missing = listOf("Y", "Z"))),
        )
    }
}
