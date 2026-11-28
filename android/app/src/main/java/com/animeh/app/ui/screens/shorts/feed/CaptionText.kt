package com.animeh.app.ui.screens.shorts.feed

/**
 * Açıklamanın kapalı hâlde görünen kısmı.
 *
 * [head] ekranda gösterilecek metin, [truncated] ise "daha fazla" düğmesinin
 * gerekip gerekmediği.
 */
data class CaptionCut(val head: String, val truncated: Boolean)

/** İlerleme çubuğunun kendiliğinden göründüğü en kısa video süresi. */
const val PROGRESS_ALWAYS_FROM_MS = 15_000L

/**
 * Açıklamayı [maxLines] satıra (satır başına yaklaşık [charsPerLine] karakter)
 * sığacak şekilde kısaltır.
 *
 * Kelime ortasında kesmez: sınır bir kelimenin içine düşerse önceki boşluğa
 * geri çekilir. Tek kelime bütün bütçeden uzunsa (bağlantı gibi) mecburen
 * sert kesilir. Elle yazılmış satır sonları da satır sayılır.
 */
fun collapseCaption(text: String, maxLines: Int = 2, charsPerLine: Int = 38): CaptionCut {
    val clean = text.trim()
    val lines = maxLines.coerceAtLeast(1)
    val perLine = charsPerLine.coerceAtLeast(1)
    val budget = lines * perLine

    // Elle girilen satır sonları: N. satır sonundan sonrası zaten görünmez.
    var limit = budget
    var newlineCount = 0
    for (i in clean.indices) {
        if (clean[i] == '\n') {
            newlineCount++
            if (newlineCount >= lines) {
                limit = minOf(limit, i)
                break
            }
        }
    }

    if (clean.length <= limit) return CaptionCut(clean, truncated = false)

    // Sınır tam bir boşluğa denk geliyorsa kelime bitmiş demektir.
    val cutAt = if (clean[limit].isWhitespace()) {
        limit
    } else {
        val lastSpace = clean.lastIndexOfAny(charArrayOf(' ', '\n', '\t'), startIndex = limit - 1)
        if (lastSpace > 0) lastSpace else limit
    }

    return CaptionCut(clean.substring(0, cutAt).trimEnd(), truncated = true)
}

/** İlerleme çubuğu: ≥ 15 sn videolarda sürekli, kısalarda yalnız dokunulunca. */
fun shouldShowProgress(durationMs: Long, touched: Boolean): Boolean =
    touched || durationMs >= PROGRESS_ALWAYS_FROM_MS
