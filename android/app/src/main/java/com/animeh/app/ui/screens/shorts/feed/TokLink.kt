package com.animeh.app.ui.screens.shorts.feed

import android.net.Uri

/** Hayalet bağlantı: web'de gerçek sayfası olmayan, uygulamaya açılan adres. */
fun shortLink(host: String, slug: String): String = "https://$host/tok/$slug"

/** Uygulama içi şema: `animeh://tok/{slug}`. */
const val TOK_APP_SCHEME = "animeh"
const val TOK_APP_HOST = "tok"

private val SLUG_RE = Regex("^[a-z0-9-]{1,200}$")

/**
 * Bağlantıdan videonun slug'ını çıkarır; tanınmayan bağlantıda null.
 * Kabul edilenler: `https://{host}/tok/{slug}` ve `animeh://tok/{slug}`;
 * slug yalnız `[a-z0-9-]+`.
 */
fun parseShortLink(uri: Uri, host: String): String? =
    parseShortLinkParts(uri.scheme, uri.host, uri.path, host)

/** [parseShortLink]'in Android'den bağımsız çekirdeği (birim testleri bunu dener). */
fun parseShortLinkParts(scheme: String?, host: String?, path: String?, expectedHost: String): String? {
    val s = scheme?.lowercase() ?: return null
    val h = host?.lowercase() ?: return null
    val p = path ?: return null

    val slugPart = when {
        s == "https" && expectedHost.isNotBlank() && h == expectedHost.lowercase() -> {
            if (!p.startsWith("/tok/")) return null
            p.removePrefix("/tok/")
        }
        s == TOK_APP_SCHEME && h == TOK_APP_HOST -> p.removePrefix("/")
        else -> return null
    }
    val slug = slugPart.removeSuffix("/")
    return slug.takeIf { SLUG_RE.matches(it) }
}

/** Akışın nereden beslendiği. */
sealed interface TokFeedSource {
    /** Sekme: `for_you`, `following`, `friends`, `explore`… */
    data class Tab(val tab: String) : TokFeedSource

    /** Profil ızgarası, koleksiyon vb. hazır liste; [start] açılacak indeks. */
    data class Ids(val ids: List<Long>, val start: Int) : TokFeedSource

    /** Hayalet bağlantıdan tek video. */
    data class Slug(val slug: String) : TokFeedSource
}
