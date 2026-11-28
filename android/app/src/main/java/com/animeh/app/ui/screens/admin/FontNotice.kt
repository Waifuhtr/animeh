package com.animeh.app.ui.screens.admin

import com.animeh.app.data.remote.dto.FontFetchResultDto
import com.animeh.app.data.remote.dto.SubtitleFontReportDto

/**
 * The line shown to an administrator about a subtitle's fonts.
 *
 * Kept free of Android so it can be tested on its own: what matters is that a
 * missing font is never folded away into a count.
 */
object FontNotice {

    /** Whether the notice is a warning (something still has to be uploaded). */
    fun isWarning(report: SubtitleFontReportDto): Boolean = report.missing.isNotEmpty()

    /** Null when the subtitle names no fonts at all. */
    fun describe(report: SubtitleFontReportDto): String? {
        if (report.families.isEmpty()) return null

        val parts = mutableListOf<String>()
        val added = (report.embedded + report.fetched).distinct()

        if (added.isNotEmpty()) {
            parts += "${added.size} font otomatik eklendi (${added.joinToString(", ")})"
        }
        if (report.missing.isNotEmpty()) {
            parts += "Bulunamayan ${report.missing.size} font var: ${report.missing.joinToString(", ")}. " +
                "Bunları Fontlar ekranından ya da WordPress panelinden yüklemelisin; " +
                "yüklenmezse o satırlar yanlış yazı tipiyle görünür."
        }
        if (parts.isEmpty()) {
            return "Altyazının istediği ${report.families.size} fontun hepsi zaten kayıtlı."
        }

        return parts.joinToString(" ")
    }

    /** The outcome of searching the archives for the missing list. */
    fun describe(result: FontFetchResultDto): String {
        val parts = mutableListOf<String>()
        if (result.fetched.isNotEmpty()) parts += "${result.fetched.size} font eklendi: ${result.fetched.joinToString(", ")}."
        if (result.missing.isNotEmpty()) parts += "${result.missing.size} tanesi iki arşivde de yok, elle yüklenmeli."
        if (result.failed.isNotEmpty()) parts += "${result.failed.size} tanesi denenemedi, sonra tekrar dene."
        return parts.joinToString(" ").ifEmpty { "Aranacak eksik font yok." }
    }
}
