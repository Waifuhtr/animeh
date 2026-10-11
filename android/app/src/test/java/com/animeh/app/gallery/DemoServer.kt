package com.animeh.app.gallery

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import com.animeh.app.data.remote.dto.AdminChaptersDto
import com.animeh.app.data.remote.dto.ActivityItemDto
import com.animeh.app.data.remote.dto.ActivityListDto
import com.animeh.app.data.remote.dto.ActivityPersonDto
import com.animeh.app.data.remote.dto.EmojiDto
import com.animeh.app.data.remote.dto.EmojiListDto
import com.animeh.app.data.remote.dto.PrivacyDto
import com.animeh.app.data.remote.dto.RecapDto
import com.animeh.app.data.remote.dto.RecapGenreDto
import com.animeh.app.data.remote.dto.RecapWorkDto
import com.animeh.app.data.remote.dto.ScheduleDayDto
import com.animeh.app.data.remote.dto.ScheduleDto
import com.animeh.app.data.remote.dto.ScheduleItemDto
import com.animeh.app.data.remote.dto.AnnouncementDto
import com.animeh.app.data.remote.dto.AnnouncementListDto
import com.animeh.app.data.remote.dto.ChapterPagesDto
import com.animeh.app.data.remote.dto.ChapterTextDto
import com.animeh.app.data.remote.dto.ClientConfigDto
import com.animeh.app.data.remote.dto.DashboardCountsDto
import com.animeh.app.data.remote.dto.DashboardDto
import com.animeh.app.data.remote.dto.EpisodeDto
import com.animeh.app.data.remote.dto.EpisodeListDto
import com.animeh.app.data.remote.dto.GenreDto
import com.animeh.app.data.remote.dto.GenreListDto
import com.animeh.app.data.remote.dto.HistoryDto
import com.animeh.app.data.remote.dto.HistoryListDto
import com.animeh.app.data.remote.dto.HomeDto
import com.animeh.app.data.remote.dto.JikanHitDto
import com.animeh.app.data.remote.dto.JikanSearchDto
import com.animeh.app.data.remote.dto.MangaStatsDto
import com.animeh.app.data.remote.dto.NovelStatsDto
import com.animeh.app.data.remote.dto.PageDto
import com.animeh.app.data.remote.dto.ProfileDto
import com.animeh.app.data.remote.dto.ProgressDto
import com.animeh.app.data.remote.dto.ReadProgressDto
import com.animeh.app.data.remote.dto.ReviewDto
import com.animeh.app.data.remote.dto.ReviewListDto
import com.animeh.app.data.remote.dto.UserDto
import com.animeh.app.data.remote.dto.UserStatsDto
import com.animeh.app.data.remote.dto.WalletDto
import com.animeh.app.data.remote.dto.WorkDto
import com.animeh.app.data.remote.dto.WorkListDto
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import java.io.ByteArrayOutputStream

/**
 * A stand-in backend with a small, made-up catalogue.
 *
 * Every answer is built from the app's own DTO classes, so it has exactly the
 * shape the real server sends. Anything not listed answers `{}`: every DTO
 * field has a default, so a screen asking for something else simply draws
 * its empty state. Cover art is generated: a gradient with the title on it.
 */
class DemoServer {

    val server = MockWebServer()
    private val json = Json { encodeDefaults = true }

    /** Paths asked for that had no fixture — printed so a gap is visible. */
    val unanswered = mutableSetOf<String>()

    val apiBase: String get() = server.url("/wp-json/animeh/v1/").toString()
    private fun img(name: String) = server.url("/img/$name.png").toString()

    /* ── The catalogue ───────────────────────────────────────────────── */

    private data class Demo(val work: WorkDto, val colors: Pair<Int, Int>)

    private val demos: List<Demo> by lazy {
        fun work(id: Long, kind: String, title: String, english: String, genres: List<String>, format: String, score: Double, year: Int, colors: Pair<Int, Int>, extra: WorkDto.() -> WorkDto = { this }) =
            Demo(
                WorkDto(
                    id = id, slug = "demo-$id", kind = kind, title = title, titleEnglish = english,
                    synopsis = SYNOPSIS, posterUrl = img("poster-$id"), bannerUrl = img("banner-$id"),
                    score = score, year = year, status = if (id % 3 == 0L) "finished" else "airing",
                    format = format, genres = genres, totalEpisodes = 12, durationSeconds = 1440,
                    published = true, studio = "Demo Stüdyo",
                ).extra(),
                colors,
            )

        listOf(
            work(1, "anime", "Gökyüzü Muhafızları", "Sky Wardens", listOf("Aksiyon", "Fantastik", "Macera"), "TV", 8.7, 2025, 0xFF6D28D9.toInt() to 0xFF0EA5E9.toInt()),
            work(2, "anime", "Ay Işığı Kafesi", "Moonlit Café", listOf("Romantik", "Gündelik Yaşam"), "TV", 8.1, 2024, 0xFFDB2777.toInt() to 0xFFF59E0B.toInt()),
            work(3, "anime", "Demir Çiçek", "Iron Blossom", listOf("Bilim Kurgu", "Mecha"), "Movie", 7.9, 2023, 0xFF0F766E.toInt() to 0xFF84CC16.toInt()),
            work(4, "anime", "Kayıp Şehrin Yankısı", "Echoes of the Lost City", listOf("Gizem", "Dram"), "TV", 8.4, 2025, 0xFF1E3A8A.toInt() to 0xFF9333EA.toInt()),
            work(5, "anime", "Rüzgarın Çocukları", "Children of the Wind", listOf("Macera", "Komedi"), "OVA", 7.5, 2022, 0xFFEA580C.toInt() to 0xFFFACC15.toInt()),
            work(6, "anime", "Sessiz Kılıç", "Silent Blade", listOf("Aksiyon", "Tarihi"), "TV", 8.9, 2025, 0xFF111827.toInt() to 0xFFDC2626.toInt()),
            work(7, "anime", "Gece Yarısı Oteli", "Midnight Hotel", listOf("Dram", "Gizem"), "TV", 7.2, 2024, 0xFF831843.toInt() to 0xFF1E1B4B.toInt()) { copy(adult = true) },
            work(11, "manga", "Gece Kütüphanecisi", "The Night Librarian", listOf("Fantastik", "Gizem"), "Manga", 8.3, 2023, 0xFF312E81.toInt() to 0xFF14B8A6.toInt()) { copy(author = "Ayşe Kara", totalEpisodes = 42) },
            work(12, "manga", "Kırmızı Mürekkep", "Red Ink", listOf("Dram", "Okul"), "Manhwa", 7.8, 2024, 0xFF7F1D1D.toInt() to 0xFFF472B6.toInt()) { copy(author = "Min Seo", totalEpisodes = 88) },
            work(13, "manga", "Yıldız Avcıları", "Star Hunters", listOf("Bilim Kurgu", "Aksiyon"), "Manga", 8.0, 2022, 0xFF0C4A6E.toInt() to 0xFFA78BFA.toInt()) { copy(author = "Kenji Mori", totalEpisodes = 30) },
            work(21, "novel", "Kehanetin Son Sayfası", "The Last Page of the Prophecy", listOf("Fantastik", "Macera", "Isekai"), "Light Novel", 8.6, 2024, 0xFF4C1D95.toInt() to 0xFFF97316.toInt()) { copy(author = "Deniz Aydın", totalEpisodes = 3) },
            work(22, "novel", "Kar Altındaki Bahçe", "The Garden Under the Snow", listOf("Romantik", "Dram"), "Novel", 7.7, 2023, 0xFF0E7490.toInt() to 0xFFE0F2FE.toInt()) { copy(author = "Elif Şahin") },
            work(23, "novel", "Saat Kulesinin Bekçisi", "Keeper of the Clock Tower", listOf("Gizem", "Fantastik"), "Web Novel", 8.2, 2025, 0xFF78350F.toInt() to 0xFFFDE68A.toInt()) { copy(author = "Can Yıldız") },
        )
    }

    private val works get() = demos.map { it.work }
    private fun of(kind: String) = works.filter { it.kind == kind }
    private fun work(id: Long) = works.first { it.id == id }

    private fun episodes(workId: Long): List<EpisodeDto> {
        val work = work(workId)
        val count = when (work.kind) {
            "novel" -> 3
            "manga" -> 6
            else -> 8
        }
        return (1..count).map { n ->
            EpisodeDto(
                id = workId * 100 + n,
                workId = workId,
                number = n,
                numberLabel = n.toString(),
                title = CHAPTER_TITLES[(n - 1) % CHAPTER_TITLES.size],
                synopsis = "Bölüm $n hakkında kısa bir açıklama.",
                thumbnailUrl = img("thumb-$workId-$n"),
                durationSeconds = if (work.kind == "novel") 540 + n * 60 else 1440,
                published = true,
                publishedAt = "2026-10-0${n % 9 + 1} 12:00:00",
                workTitle = work.title,
                workPoster = work.posterUrl,
                pageCount = if (work.kind == "manga") 18 else 0,
                workKind = work.kind,
                wordCount = if (work.kind == "novel") 1800 + n * 200 else 0,
                progress = when {
                    work.kind == "novel" && n == 1 -> ProgressDto(600, 600, 600, completed = true)
                    work.kind == "novel" && n == 2 -> ProgressDto(250, 660, 250, completed = false)
                    work.kind == "anime" && n <= 2 -> ProgressDto(1440, 1440, 1440, completed = true)
                    work.kind == "anime" && n == 3 -> ProgressDto(600, 1440, 600, completed = false)
                    else -> null
                },
            )
        }
    }

    private val reviews = ReviewListDto(
        items = listOf(
            ReviewDto(id = 1, author = "kitapkurdu", score = 9, body = "Kurgusu çok sağlam :efsane: karakterler zamanla gerçekten büyüyor. Özellikle ikinci yarı harika :kedi: :kalp:", upVotes = 24, createdAt = "2026-09-28 10:00:00"),
            ReviewDto(id = 2, author = "geceokuru", score = 7, body = "Başı biraz yavaş ama sabredince değiyor.", upVotes = 8, downVotes = 1, createdAt = "2026-10-02 21:30:00"),
        ),
        total = 2,
        rating = 8.4,
        ratingCount = 126,
    )

    private fun history(): List<HistoryDto> = listOf(1L to 3, 21L to 2, 11L to 4).map { (workId, n) ->
        val work = work(workId)
        HistoryDto(
            workId = workId, workKind = work.kind, workTitle = work.title, workSlug = work.slug,
            posterUrl = work.posterUrl, episodeId = workId * 100 + n, episodeNumber = n, numberLabel = n.toString(),
            pageCount = if (work.kind == "manga") 18 else 0, episodeTitle = CHAPTER_TITLES[n - 1],
            thumbnailUrl = img("thumb-$workId-$n"),
            positionSeconds = if (work.kind == "manga") 9 else 400,
            durationSeconds = when (work.kind) { "manga" -> 18; "novel" -> 660; else -> 1440 },
            updatedAt = "2026-10-09 20:00:00",
        )
    }

    private val user = UserDto(
        id = 1, username = "demo", displayName = "Demo Kullanıcı", email = "demo@example.com",
        isAdmin = true, isModerator = true,
    )

    /* ── Routing ─────────────────────────────────────────────────────── */

    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = try {
                answer(request)
            } catch (error: Throwable) {
                MockResponse().setResponseCode(500).setBody("""{"code":"demo","message":"${error.message}"}""")
            }
        }
        server.start()
    }

    fun shutdown() = server.shutdown()

    private fun ok(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)

    private inline fun <reified T> dto(value: T) = ok(json.encodeToString(value))

    private fun answer(request: RecordedRequest): MockResponse {
        val url = request.requestUrl ?: return ok("{}")
        val path = url.encodedPath

        if (path.startsWith("/img/")) return image(path.removePrefix("/img/").removeSuffix(".png"))

        val route = path.removePrefix("/wp-json/animeh/v1/").trimEnd('/')
        val parts = route.split('/')
        val kind = url.queryParameter("kind")

        return when {
            route == "config" -> dto(ClientConfigDto(apiBase = apiBase, siteName = "Animeh Demo"))
            route == "catalog/home" -> dto(
                HomeDto(
                    hero = of("anime").take(4) + of("novel").take(1),
                    popular = of("anime").sortedByDescending { it.score },
                    recentlyAdded = works.reversed().filter { it.kind == "anime" },
                    airing = of("anime").filter { it.status == "airing" },
                    latestEpisodes = of("anime").take(4).map { episodes(it.id)[2] },
                    latestChapters = of("manga").map { episodes(it.id)[5] },
                    manga = of("manga"),
                    latestNovelChapters = of("novel").take(1).map { episodes(it.id)[2] },
                    novels = of("novel"),
                    continueWatching = history(),
                )
            )
            route == "catalog/works" -> dto(WorkListDto(items = of(kind ?: "anime"), total = of(kind ?: "anime").size))
            route == "catalog/genres" -> dto(GenreListDto(listOf("Aksiyon", "Fantastik", "Macera", "Romantik", "Dram", "Gizem", "Komedi", "Bilim Kurgu").map { GenreDto(it, 12) }))
            parts.size == 3 && parts[0] == "catalog" && parts[1] == "works" -> dto(work(parts[2].toLong()))
            parts.size == 4 && parts[0] == "catalog" && parts[3] == "episodes" -> dto(EpisodeListDto(episodes(parts[2].toLong())))
            parts.size == 4 && parts[0] == "catalog" && parts[3] == "similar" -> {
                val w = work(parts[2].toLong())
                dto(WorkListDto(items = of(w.kind).filter { it.id != w.id }))
            }
            parts.size == 3 && parts[0] == "works" && parts[2] == "reviews" -> dto(reviews)
            route == "announcements" -> dto(AnnouncementListDto(listOf(AnnouncementDto(1, "Hoş geldin!", "Roman bölümü artık uygulamada. Keşfet'ten göz at."))))
            route == "me" -> dto(
                ProfileDto(
                    user = user,
                    stats = UserStatsDto(
                        episodesStarted = 48, episodesCompleted = 41, secondsWatched = 61200, worksStarted = 9, worksCompleted = 4, favorites = 7,
                        manga = MangaStatsDto(chaptersStarted = 30, chaptersCompleted = 27, pagesRead = 540, worksStarted = 3, worksCompleted = 1),
                        novel = NovelStatsDto(chaptersStarted = 12, chaptersCompleted = 10, secondsRead = 25200, worksStarted = 2, worksCompleted = 1),
                    ),
                    points = WalletDto(balance = 1240, earned = 2310),
                )
            )
            route == "me/points" -> dto(WalletDto(balance = 1240, earned = 2310))
            route == "me/continue" || route == "me/history" -> dto(HistoryListDto(history()))
            route == "me/library" -> dto(WorkListDto(items = listOf(work(1), work(21), work(11), work(4)), total = 4))
            parts.size == 3 && parts[0] == "chapters" && parts[2] == "pages" -> {
                val id = parts[1].toLong()
                val w = work(id / 100)
                dto(
                    ChapterPagesDto(
                        chapter = episodes(w.id).first { it.id == id },
                        work = w,
                        pages = (1..18).map { PageDto(position = it, url = img("page-${w.id}-$it"), mirrored = true) },
                        next = episodes(w.id).firstOrNull { it.id == id + 1 },
                        progress = ReadProgressDto(1, 18, false),
                    )
                )
            }
            parts.size == 3 && parts[0] == "chapters" && parts[2] == "text" -> {
                val id = parts[1].toLong()
                val w = work(id / 100)
                dto(
                    ChapterTextDto(
                        chapter = episodes(w.id).first { it.id == id },
                        work = w,
                        body = NOVEL_TEXT,
                        images = mapOf("1" to com.animeh.app.data.remote.dto.NovelImageDto(url = img("illustration"))),
                        next = episodes(w.id).firstOrNull { it.id == id + 1 },
                        previous = episodes(w.id).firstOrNull { it.id == id - 1 },
                    )
                )
            }
            route == "admin/dashboard" -> dto(DashboardDto(counts = DashboardCountsDto(works = works.size, worksPublished = works.size, episodes = 61)))
            route == "admin/works" -> dto(WorkListDto(items = of(kind ?: "anime"), total = of(kind ?: "anime").size))
            parts.size == 5 && parts[0] == "admin" && parts[1] == "novel" && parts[4] == "chapters" -> {
                val w = work(parts[3].toLong())
                dto(AdminChaptersDto(w, episodes(w.id).mapIndexed { i, e -> e.copy(published = i < 2, progress = null) }))
            }
            route == "admin/jikan/search" -> dto(
                JikanSearchDto(
                    listOf(
                        JikanHitDto(81669, "Kehanetin Son Sayfası", img("poster-21"), "Bir kehanetin son sayfasını arayan genç bir kâtibin hikâyesi.", "Light Novel", "novel", 8.61, 14, workId = 21),
                        JikanHitDto(90000, "Saat Kulesinin Bekçisi", img("poster-23"), "Zamanı durdurabilen bir saat kulesi ve onu koruyan bekçi.", "Light Novel", "novel", 8.2, 6),
                        JikanHitDto(90001, "Kar Altındaki Bahçe", img("poster-22"), "Kışın ortasında açan tek bir bahçe.", "Novel", "novel", 7.7, 3),
                    )
                )
            )
            route == "emojis" || route == "admin/emojis" -> dto(EmojiListDto(version = 3, emojis = emojis))
            route == "catalog/schedule" -> dto(
                ScheduleDto(
                    (1..7).map { day ->
                        ScheduleDayDto(
                            weekday = day,
                            items = works.filter { it.status == "airing" && (it.id % 7 + 1).toInt() == day || (day == 6 && it.id == 11L) }
                                .map { w ->
                                    ScheduleItemDto(
                                        workId = w.id, slug = w.slug, title = w.title, kind = w.kind, posterUrl = w.posterUrl,
                                        lastNumber = "7", lastDate = "2026-10-0${day.coerceAtMost(9)}", nextDate = "2026-10-1${day.coerceAtMost(9)}",
                                    )
                                },
                        )
                    }
                )
            )
            route == "social/activity" -> dto(
                ActivityListDto(
                    listOf(
                        ActivityItemDto(ActivityPersonDto(2, "ayse", "Ayşe", img("avatar-2")), 1, work(1).title, "anime", work(1).posterUrl, 103, "3", false, "2026-10-11 09:30:00"),
                        ActivityItemDto(ActivityPersonDto(3, "mert", "Mert", img("avatar-3")), 12, work(12).title, "manga", work(12).posterUrl, 1205, "5", true, "2026-10-10 21:10:00"),
                        ActivityItemDto(ActivityPersonDto(4, "ece", "Ece", img("avatar-4")), 21, work(21).title, "novel", work(21).posterUrl, 2102, "2", false, "2026-10-09 18:00:00"),
                    )
                )
            )
            route == "me/privacy" -> dto(PrivacyDto(true))
            route == "me/recap" -> dto(
                RecapDto(
                    period = url.queryParameter("period") ?: "month", start = "2026-10-01",
                    secondsWatched = 61200, episodes = 41, mangaChapters = 27, novelChapters = 10, works = 9, activeDays = 12,
                    topWorks = listOf(1L, 11L, 21L).map { RecapWorkDto(it, work(it).title, work(it).kind, work(it).posterUrl, 10 - it.toInt() % 5) },
                    topGenres = listOf("Fantastik", "Macera", "Aksiyon", "Gizem").map { RecapGenreDto(it, 4) },
                )
            )
            else -> {
                unanswered += "${request.method} $route"
                ok("{}")
            }
        }
    }

    private val emojis: List<EmojiDto> by lazy {
        listOf("kedi", "hype", "aglayan", "kalp", "efsane", "uyku").mapIndexed { i, name ->
            EmojiDto(id = i + 1L, name = name, url = img("emoji-$i"), animated = i % 2 == 0, width = 128, height = 128)
        }
    }

    /* ── Images ──────────────────────────────────────────────────────── */

    private fun image(name: String): MockResponse {
        val (width, height) = when {
            name.startsWith("banner") -> 1280 to 720
            name.startsWith("thumb") -> 640 to 360
            name.startsWith("page") -> 900 to 1300
            name.startsWith("illustration") -> 900 to 600
            name.startsWith("emoji") || name.startsWith("avatar") -> 128 to 128
            else -> 500 to 750
        }
        val id = name.split('-').getOrNull(1)?.toLongOrNull()
        val demo = demos.firstOrNull { it.work.id == id }
        val colors = demo?.colors ?: (0xFF4C1D95.toInt() to 0xFF0EA5E9.toInt())

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawPaint(Paint().apply {
            shader = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(), colors.first, colors.second, Shader.TileMode.CLAMP)
        })
        // Soft circles, so the art is not a flat gradient.
        val circle = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(46, 255, 255, 255) }
        canvas.drawCircle(width * 0.75f, height * 0.3f, width * 0.35f, circle)
        canvas.drawCircle(width * 0.2f, height * 0.8f, width * 0.25f, circle)

        val label = when {
            name.startsWith("page") -> "Sayfa ${name.substringAfterLast('-')}"
            name.startsWith("illustration") -> "Çizim"
            // No title on cover art: the app writes the title over every
            // card itself, and a second one underneath it reads as a bug.
            else -> ""
        }
        if (label.isNotEmpty() && !name.startsWith("thumb")) {
            val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = width / 11f
                typeface = Typeface.DEFAULT_BOLD
                setShadowLayer(8f, 0f, 2f, Color.argb(160, 0, 0, 0))
            }
            var y = height * 0.82f
            label.split(' ').chunked(2).map { it.joinToString(" ") }.forEach { line ->
                canvas.drawText(line, width * 0.08f, y, text)
                y += text.textSize * 1.15f
            }
        }

        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        bitmap.recycle()

        return MockResponse().setHeader("Content-Type", "image/png").setBody(Buffer().write(out.toByteArray()))
    }

    companion object {
        val CHAPTER_TITLES = listOf("Uyanış", "Kayıp Harita", "Fırtınanın Ortasında", "Eski Dostlar", "Yeniden Başlangıç", "Son Kapı", "Yankılar", "Şafak")

        const val SYNOPSIS = "Küçük bir kasabada büyüyen genç bir kahraman, yıllardır kayıp olan bir haritanın izini sürerken kendini " +
            "eski bir sırrın ortasında bulur. Yol boyunca edindiği dostlar ve karşılaştığı düşmanlar, ona kim olduğunu ve " +
            "neyin uğruna savaştığını yeniden düşündürecektir."

        val NOVEL_TEXT = """
            # Kayıp Harita

            Kütüphanenin en arka rafında, tozla kaplanmış bir kitabın arasından sararmış bir kağıt düştü. **Ela** eğilip aldığında, kağıdın üzerindeki çizgilerin bir harita olduğunu hemen anladı.

            "Bu olamaz," diye fısıldadı. Haritanın köşesinde, yalnızca masallarda adı geçen şehrin işareti vardı.

            Dışarıda rüzgar pencereleri sarsıyordu. Ela haritayı ceketinin iç cebine koydu ve lambayı söndürdü. *Yarın,* diye düşündü, *her şey değişecek.*

            ***

            Sabah olduğunda kasaba her zamanki gibi sessizdi. Fırından yayılan ekmek kokusu sokakları dolduruyor, çocuklar okula koşuyordu.

            > Bir harita, gideceğin yeri değil, kim olacağını gösterir.

            ![Kasabanın eski haritası](img:1)

            Ela, ihtiyar kâtibin kapısını çaldığında kalbi hızla atıyordu. Kapı gıcırdayarak açıldı ve içeriden tanıdık bir ses yükseldi: "Seni bekliyordum."

            Masanın üzerinde, onunkiyle aynı haritanın bir kopyası duruyordu.
        """.trimIndent()
    }
}
