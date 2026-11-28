package com.animeh.app.ui.screens.shorts.search

import com.animeh.app.data.prefs.SettingsStore
import com.animeh.app.data.remote.dto.ShortDto
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/** Tok arama geçmişinde tutulan en fazla sorgu. */
const val TOK_SEARCH_HISTORY_MAX = 10

/** Tek bir sorgunun saklanan en uzun hâli. */
const val TOK_SEARCH_QUERY_MAX_CHARS = 100

/**
 * Tok arama geçmişi (yalnız cihazda, SettingsStore'da).
 * En fazla 10 kayıt; tekrar aranan başa gelir; boşluklar kırpılır.
 */
class TokSearchHistory @Inject constructor(private val store: SettingsStore) {

    suspend fun add(q: String) {
        val current = store.tokSearchHistory.first()
        val next = pushRecent(current, q)
        if (next != current) store.setTokSearchHistory(next)
    }

    fun recent(): Flow<List<String>> = store.tokSearchHistory

    suspend fun clear() = store.setTokSearchHistory(emptyList())
}

/**
 * [q]'yu listenin başına koyar: kırpar, iç boşlukları teke indirir, büyük/küçük
 * harf farkı gözetmeden tekilleştirir ve [max] kayıtta keser. Boş sorgu listeyi
 * değiştirmez (yalnız [max]'a kırpar).
 */
fun pushRecent(list: List<String>, q: String, max: Int = TOK_SEARCH_HISTORY_MAX): List<String> {
    val limit = max.coerceAtLeast(0)
    val clean = normaliseQuery(q)
    if (clean.isEmpty()) return list.take(limit)
    val rest = list.filterNot { it.equals(clean, ignoreCase = true) }
    return (listOf(clean) + rest).take(limit)
}

private val WHITESPACE = Regex("\\s+")

private fun normaliseQuery(q: String): String =
    q.trim().replace(WHITESPACE, " ").take(TOK_SEARCH_QUERY_MAX_CHARS).trimEnd()

/**
 * Videonun altındaki "Ara: …" çubuğunun önerisi: ilk etiket → ses adı → null.
 * Etiket başındaki `#` atılır.
 */
fun searchHint(short: ShortDto): String? {
    val tag = short.tags.asSequence()
        .map { it.trim().removePrefix("#").trim() }
        .firstOrNull { it.isNotEmpty() }
    if (tag != null) return tag
    return short.sound?.title?.trim()?.takeIf { it.isNotEmpty() }
}
