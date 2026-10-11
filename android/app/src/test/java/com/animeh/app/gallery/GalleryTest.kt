package com.animeh.app.gallery

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.animeh.app.MainActivity
import com.animeh.app.data.prefs.SessionStore
import com.animeh.app.data.prefs.SettingsStore
import com.animeh.app.data.remote.dto.SessionDto
import com.animeh.app.data.remote.dto.UserDto
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import javax.inject.Inject

/**
 * The design gallery: the real app, started the way a phone starts it — the
 * same activity, the same Hilt graph, the same navigation and view models —
 * talking to [DemoServer] instead of the site, and photographed screen by
 * screen.
 *
 * Runs only when `GALLERY_OUT` names a folder; the pictures and a
 * `screens.tsv` list of them land there, and `tools/gallery/build.py` turns
 * that into the web page.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = HiltTestApplication::class, qualifiers = "w393dp-h851dp-xhdpi")
class GalleryTest {

    private val hilt = HiltAndroidRule(this)
    private val compose = createEmptyComposeRule()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(hilt).around(compose)

    @Inject lateinit var settingsStore: SettingsStore
    @Inject lateinit var sessionStore: SessionStore

    private val demo = DemoServer()
    private lateinit var out: File
    private val shots = mutableListOf<String>()
    private val failures = mutableListOf<String>()
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() {
        val target = System.getenv("GALLERY_OUT").orEmpty()
        assumeTrue("GALLERY_OUT verilmedi; galeri atlandı", target.isNotBlank())
        out = File(target).apply { mkdirs() }

        // The image threads draw on Robolectric's real graphics.
        System.setProperty("robolectric.pixelCopyRenderMode", "hardware")

        demo.start()
        hilt.inject()
        runBlocking { settingsStore.setApiBase(demo.apiBase) }
    }

    @After
    fun tearDown() {
        scenario?.close()
        if (::out.isInitialized) {
            File(out, "screens-${javaClass.simpleName}-${System.nanoTime()}.tsv").writeText(shots.joinToString("\n"))
            if (failures.isNotEmpty()) File(out, "failures.txt").appendText(failures.joinToString("\n", postfix = "\n"))
            println("Yanıtsız uçlar: ${demo.unanswered.sorted()}")
        }
        demo.shutdown()
    }

    @Test
    fun signedIn() {
        sessionStore.save(
            SessionDto(
                accessToken = "demo", refreshToken = "demo", expiresIn = 86_400,
                user = UserDto(id = 1, username = "demo", displayName = "Demo Kullanıcı", isAdmin = true, isModerator = true),
            )
        )

        runBlocking { settingsStore.setIntroSeen() }
        launch()
        shot("01-ana-sayfa", "Ana sayfa", "Uygulama")
        step("02-ana-sayfa-romanlar", "Ana sayfa · manga ve roman rafları", "Uygulama") {
            scrollTo("Romanlar")
        }
        launch()
        step("08-ana-sayfa-manga", "Ana sayfa · Manga sekmesi", "Uygulama") { click("Manga") }
        step("09-ana-sayfa-roman", "Ana sayfa · Roman sekmesi", "Uygulama") { click("Roman") }

        step("03-kesfet-anime", "Keşfet · Anime", "Uygulama") { tab("Keşfet") }
        step("04-kesfet-manga", "Keşfet · Manga", "Uygulama") { click("Manga") }
        step("05-kesfet-roman", "Keşfet · Roman", "Uygulama") { click("Roman") }
        step("06-kitaplik", "Kitaplık", "Uygulama") { tab("Kitaplık") }
        step("07-profil", "Profil", "Uygulama") { tab("Profil") }
        step("07b-profil-rozetler", "Profil · rozetler ve özet", "Uygulama") { scrollTo("Rozetler") }
        step("41-ozet", "Aylık özet (paylaşılabilir kart)", "Uygulama") { scrollTo("Özetin"); click("Özetin") }

        launch()
        step("40-takvim", "Yayın takvimi", "Uygulama") { tab("Keşfet"); click("Takvim") }

        launch()
        step("42-arkadas-etkinligi", "Arkadaş etkinliği", "Uygulama") {
            tab("Profil")
            scrollTo("Arkadaşlar")
            click("Arkadaşlar")
            click("Etkinlik")
        }

        launch()
        step("43-yonetim-emojiler", "Yönetim · Emojiler", "Yönetim") {
            tab("Yönetim")
            scrollTo("Emojiler")
            click("Emojiler")
        }

        launch(workId = 1)
        step("44-elestiri-emoji", "Eleştirilerde özel emojiler", "Sayfalar") { scrollTo("kitapkurdu") }

        launch(workId = 1)
        shot("10-anime-detay", "Anime sayfası", "Sayfalar")
        launch(workId = 11)
        shot("11-manga-detay", "Manga sayfası", "Sayfalar")
        step("12-manga-okuyucu", "Manga okuyucu", "Okuyucular") { click("Oku") }
        step("12b-manga-okuyucu-bolum-sonu", "Manga okuyucu · bölüm sonu", "Okuyucular") { scrollTo("SONRAKİ BÖLÜM") }

        launch(workId = 7)
        shot("18-yetiskin-uyari", "Yetişkin içerik uyarısı", "Sayfalar")

        launch(workId = 21)
        shot("13-roman-detay", "Roman sayfası", "Sayfalar")
        step("14-roman-detay-icindekiler", "Roman sayfası · içindekiler", "Sayfalar") { scrollTo("İçindekiler") }
        step("15-roman-okuyucu", "Roman okuyucu", "Okuyucular") {
            scrollTo("Devam et", substring = true)
            click("Devam et", substring = true)
        }
        step("16-roman-okuyucu-gorunum", "Roman okuyucu · görünüm ayarları", "Okuyucular") {
            compose.onNode(hasContentDescription("Görünüm")).performClick()
        }
        step("17-roman-okuyucu-sepya", "Roman okuyucu · sepya", "Okuyucular") { click("Sepya") }

        launch()
        step("20-yonetim", "Yönetim paneli", "Yönetim") { tab("Yönetim") }
        step("21-yonetim-roman-kutuphanesi", "Roman kütüphanesi", "Yönetim") { scrollTo("Roman kütüphanesi"); click("Roman kütüphanesi") }
        step("22-yonetim-roman-bolumleri", "Roman bölümleri (taslaklar)", "Yönetim") {
            compose.onAllNodes(hasContentDescription("Bölümler", substring = true) or hasContentDescription("Bölüm", substring = true)).onFirst().performClick()
        }
        step("23-yonetim-roman-ice-aktar", "Roman içe aktarma (EPUB / PDF / TXT)", "Yönetim") {
            compose.onNode(hasContentDescription("İçe aktar", substring = true)).performClick()
        }

        launch()
        step("24-yonetim-jikan", "MyAnimeList (Jikan) içe aktarma", "Yönetim") {
            tab("Yönetim")
            scrollTo("Bilgi içe aktar (MangaBaka, MyAnimeList)")
            click("Bilgi içe aktar (MangaBaka, MyAnimeList)")
            click("Roman")
        }
    }

    @Test
    fun firstLaunch() {
        sessionStore.clear()
        runBlocking { settingsStore.setIntroSeen(false) }
        launch()
        shot("00-tanitim", "İlk açılış tanıtımı", "Hesap")
    }

    @Test
    fun signedOut() {
        sessionStore.clear()
        runBlocking { settingsStore.setIntroSeen() }
        launch()
        shot("30-ana-sayfa-misafir", "Ana sayfa · giriş yapmadan", "Hesap")
        step("31-giris", "Giriş", "Hesap") {
            tab("Profil")
            click("Giriş yap")
        }
    }

    /* ── Helpers ─────────────────────────────────────────────────────── */

    private fun launch(workId: Long? = null) {
        scenario?.close()
        val context = ApplicationProvider.getApplicationContext<HiltTestApplication>()
        val intent = Intent(context, MainActivity::class.java).apply {
            if (workId != null) data = Uri.parse("animeh://anime/$workId")
        }
        scenario = ActivityScenario.launch(intent)

        // Until the launch screen has gone: it lifts once the home feed has
        // answered, and a picture of it is not a picture of the app. It is
        // not composed the instant the activity starts, so first wait for it
        // to appear, then for it to leave.
        fun splashUp() = runCatching {
            compose.onAllNodes(hasText("yükleniyor", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }.getOrDefault(true)

        val appear = System.currentTimeMillis() + 3_000
        while (System.currentTimeMillis() < appear && !splashUp()) settle(2)
        val deadline = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < deadline && splashUp()) {
            compose.mainClock.advanceTimeBy(500)
            settle(5)
        }
        settle()
    }

    /** Let requests, image loads and animations finish. */
    private fun settle(rounds: Int = 30) {
        repeat(rounds) {
            ShadowLooper.idleMainLooper()
            compose.waitForIdle()
            Thread.sleep(60)
        }
    }

    private fun step(name: String, title: String, group: String, action: () -> Unit) {
        try {
            action()
            settle()
            shot(name, title, group)
        } catch (error: Throwable) {
            failures += "$name: ${error.message?.lineSequence()?.firstOrNull()}"
        }
    }

    private fun shot(name: String, title: String, group: String) {
        settle(10)
        val bitmap = capture()
        File(out, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        shots += "$name\t$group\t$title"
    }

    /**
     * Every window on screen, drawn in order onto one picture — the activity,
     * then any sheet or dialog above it, as a phone composites them.
     *
     * Drawn straight into a canvas rather than through captureToImage(),
     * which waits for a frame Robolectric's paused looper never delivers.
     */
    private fun capture(): Bitmap {
        var base: android.view.View? = null
        scenario!!.onActivity { base = it.window.decorView }
        val root = base!!
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val global = Class.forName("android.view.WindowManagerGlobal")
        val instance = global.getMethod("getInstance").invoke(null)
        @Suppress("UNCHECKED_CAST")
        val views = global.getDeclaredField("mViews").apply { isAccessible = true }.get(instance) as List<android.view.View>

        for (view in views.ifEmpty { listOf(root) }) {
            if (view.width == 0 || view.height == 0 || !view.isShown) continue
            val at = IntArray(2).also(view::getLocationOnScreen)
            canvas.save()
            canvas.translate(at[0].toFloat(), at[1].toFloat())
            view.draw(canvas)
            canvas.restore()
        }

        return bitmap
    }

    private fun node(text: String, substring: Boolean = false): SemanticsNodeInteraction =
        compose.onAllNodes(hasText(text, substring = substring)).onFirst()

    private fun click(text: String, substring: Boolean = false) {
        runCatching { node(text, substring).performScrollTo() }
        node(text, substring).performClick()
        settle()
    }

    private fun tab(label: String) {
        // The bottom bar's item, by its label: the last match, since a screen
        // may use the same word in its own title.
        val nodes = compose.onAllNodes(hasText(label))
        val count = nodes.fetchSemanticsNodes().size
        nodes[count - 1].performClick()
        settle()
    }

    private fun scrollTo(text: String, substring: Boolean = false) {
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText(text, substring = substring))
        settle()
    }
}
