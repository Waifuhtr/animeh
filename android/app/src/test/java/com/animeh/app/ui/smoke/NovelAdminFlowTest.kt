package com.animeh.app.ui.smoke

import android.net.Uri
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.animeh.app.data.local.SnapshotCache
import com.animeh.app.data.remote.AdminApi
import com.animeh.app.data.remote.UserApi
import com.animeh.app.data.remote.dto.AdminChaptersDto
import com.animeh.app.data.remote.dto.AdminNovelChapterDto
import com.animeh.app.data.remote.dto.EpisodeDto
import com.animeh.app.data.remote.dto.JikanHitDto
import com.animeh.app.data.remote.dto.JikanSearchDto
import com.animeh.app.data.remote.dto.JikanSettingsDto
import com.animeh.app.data.remote.dto.NovelChapterSaveDto
import com.animeh.app.data.remote.dto.WorkDto
import com.animeh.app.data.remote.dto.WorkListDto
import com.animeh.app.data.repository.AdminRepository
import com.animeh.app.data.repository.JikanRepository
import com.animeh.app.data.repository.LibraryRepository
import com.animeh.app.data.repository.NovelRepository
import com.animeh.app.domain.KIND_NOVEL
import com.animeh.app.ui.screens.admin.AdminJikanViewModel
import com.animeh.app.ui.screens.admin.AdminNovelChaptersScreen
import com.animeh.app.ui.screens.admin.AdminNovelChaptersViewModel
import com.animeh.app.ui.screens.admin.AdminNovelEditorScreen
import com.animeh.app.ui.screens.admin.AdminNovelEditorViewModel
import com.animeh.app.ui.screens.admin.AdminNovelImportScreen
import com.animeh.app.ui.screens.admin.AdminNovelImportViewModel
import com.animeh.app.ui.screens.admin.AdminWorksViewModel
import com.animeh.app.ui.screens.admin.ImportSource
import com.animeh.app.ui.theme.AnimehTheme
import com.animeh.app.core.UiState
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import retrofit2.Response
import java.io.ByteArrayOutputStream
import java.io.File
import java.lang.reflect.Proxy
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * The novel admin screens with their real view models, against a fake API.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w411dp-h3000dp")
class NovelAdminFlowTest {

    @get:Rule
    val compose = createComposeRule()

    /** Every call the fake API received, by method name. */
    private val calls = mutableListOf<Pair<String, List<Any?>>>()

    private inline fun <reified T> fake(noinline answer: (String, List<Any?>) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, args ->
            // A suspend function's last argument is its continuation.
            val real = args.orEmpty().filterNot { it is kotlin.coroutines.Continuation<*> }
            calls += method.name to real
            when (method.name) {
                "toString" -> "fake"
                "hashCode" -> 0
                "equals" -> false
                else -> answer(method.name, real) ?: throw UnsupportedOperationException(method.name)
            }
        } as T

    private val novel = WorkDto(id = 7, kind = KIND_NOVEL, title = "Deneme Romanı")

    private fun chapter(id: Long, number: Int, published: Boolean) = EpisodeDto(
        id = id, workId = 7, number = number, numberLabel = number.toString(),
        title = "Bölüm başlığı $number", durationSeconds = 600, published = published, wordCount = 2000,
    )

    private val adminApi: AdminApi = fake { name, args ->
        when (name) {
            "adminNovelChapters" -> Response.success(AdminChaptersDto(novel, listOf(chapter(1, 1, true), chapter(2, 2, false))))
            "adminNovelChapter" -> Response.success(
                AdminNovelChapterDto(chapter(2, 2, false), body = "# Başlık\n\nMetin **kalın**.\n\n![](img:5)")
            )
            "publishNovelChapter" -> Response.success(NovelChapterSaveDto(chapter(args[0] as Long, 2, true)))
            "importNovelChapter" -> Response.success(NovelChapterSaveDto(chapter(9, 3, false)))
            "saveNovelChapter" -> Response.success(NovelChapterSaveDto(chapter(9, 3, false)))
            "jikanSearch" -> {
                val hit = JikanHitDto(malId = 81669, title = "Overlord", kind = KIND_NOVEL)
                Response.success(JikanSearchDto(items = listOf(hit, hit, hit.copy(malId = 2, title = "Başka"))))
            }
            "jikanSettings" -> Response.success(JikanSettingsDto(baseUrl = "https://jikan.lucashdo.com"))
            "mangabakaSearch" -> {
                val hit = com.animeh.app.data.remote.dto.MangaBakaHitDto(id = 3397, title = "Sadece Ben Seviye Atlıyorum", type = "Manhwa", kind = "manga")
                Response.success(com.animeh.app.data.remote.dto.MangaBakaSearchDto(items = listOf(hit, hit, hit.copy(id = 9, title = "Başka"))))
            }
            "works" -> Response.success(WorkListDto(items = listOf(novel.copy(kind = args[1] as String, title = "Raf: ${args[1]}"))))
            else -> null
        }
    }

    private val novels by lazy {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        val userApi: UserApi = fake { _, _ -> null }
        val library = LibraryRepository(
            context,
            { error("not used here") },
            userApi,
            fake { _, _ -> null },
            fake { _, _ -> null },
            fake { _, _ -> null },
            SnapshotCache(fake { _, _ -> null }, Json),
        )
        NovelRepository(userApi, adminApi, library, context.contentResolver)
    }

    /**
     * Wait for work that hops between threads: the main looper is paused
     * under Robolectric, so it is drained explicitly while waiting.
     */
    private fun waitFor(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!condition() && System.currentTimeMillis() < deadline) {
            idle()
            Thread.sleep(20)
        }
        idle()
    }

    private fun idle() {
        repeat(5) {
            ShadowLooper.idleMainLooper()
            compose.waitForIdle()
        }
    }

    @Test
    fun `chapter list shows drafts and publishes them all`() {
        val viewModel = AdminNovelChaptersViewModel(novels, SavedStateHandle(mapOf("workId" to 7L)))

        compose.setContent {
            AnimehTheme { AdminNovelChaptersScreen(onBack = {}, onEdit = {}, onImport = {}, onPreview = {}, viewModel = viewModel) }
        }
        idle()

        compose.onNodeWithText("1 taslak bölüm").assertExists()
        compose.onNodeWithText("Tümünü yayınla").performClick()
        idle()
        assertTrue(calls.any { it.first == "publishNovelChapter" && it.second[0] == 2L })
    }

    @Test
    fun `editor loads a chapter and previews it`() {
        val viewModel = AdminNovelEditorViewModel(novels, SavedStateHandle(mapOf("workId" to 7L, "chapterId" to 2L)))

        compose.setContent { AnimehTheme { AdminNovelEditorScreen(onBack = {}, viewModel = viewModel) } }
        idle()

        compose.onNodeWithText("Önizle").performClick()
        idle()
        compose.onNodeWithText("Başlık").assertExists()
    }

    @Test
    fun `a new chapter in the editor takes the next number`() {
        val viewModel = AdminNovelEditorViewModel(novels, SavedStateHandle(mapOf("workId" to 7L, "chapterId" to 0L)))
        compose.setContent { AnimehTheme { AdminNovelEditorScreen(onBack = {}, viewModel = viewModel) } }
        idle()
        assertEquals("3", viewModel.state.value.number)
    }

    @Test
    fun `importing an epub shows its chapters and uploads them as drafts`() {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        val file = File(context.cacheDir, "kitap.epub").apply { writeBytes(epub()) }
        val viewModel = AdminNovelImportViewModel(context, novels, context.contentResolver, SavedStateHandle(mapOf("workId" to 7L)))

        compose.setContent { AnimehTheme { AdminNovelImportScreen(onBack = {}, viewModel = viewModel) } }
        viewModel.pick(ImportSource.EPUB, Uri.fromFile(file))

        waitFor { !viewModel.state.value.parsing && viewModel.state.value.items.isNotEmpty() }

        compose.onNodeWithText("Birinci Bölüm").assertExists()
        // Open the in-memory editor for a chapter and close it again.
        compose.onAllNodesWithContentDescription("Düzenle")[0].performClick()
        idle()
        compose.onNodeWithText("Tamam").performClick()
        idle()

        compose.onNode(hasText("2 bölümü taslak olarak yükle")).performClick()
        waitFor { viewModel.state.value.finished }
        assertTrue(viewModel.state.value.message.orEmpty(), viewModel.state.value.finished)

        val uploads = calls.filter { it.first == "importNovelChapter" }
        assertEquals(2, uploads.size)
        assertEquals(3.0, (uploads.first().second[2] as Map<*, *>).let { fields ->
            val body = fields["number"] as okhttp3.RequestBody
            val buffer = okio.Buffer().also { body.writeTo(it) }
            buffer.readUtf8().toDouble()
        }, 0.0)
    }

    @Test
    fun `pasted text with chapter lines becomes chapters`() {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        val viewModel = AdminNovelImportViewModel(context, novels, context.contentResolver, SavedStateHandle(mapOf("workId" to 7L)))

        compose.setContent { AnimehTheme { AdminNovelImportScreen(onBack = {}, viewModel = viewModel) } }
        viewModel.paste("Bölüm 1\nİlk bölümün metni.\n\nBölüm 2\nİkinci bölümün metni.")
        idle()

        assertEquals(2, viewModel.state.value.items.size)
        compose.onNodeWithText("Bölüm 2").assertExists()
    }

    @Test
    fun `myanimelist view model keeps one row per entry`() {
        val viewModel = AdminJikanViewModel(JikanRepository(adminApi), com.animeh.app.data.repository.MangaBakaRepository(adminApi))
        viewModel.setKind(KIND_NOVEL)
        viewModel.setSource(com.animeh.app.ui.screens.admin.MetadataSource.MYANIMELIST)
        viewModel.setQuery("overlord")
        viewModel.search(1)
        waitFor { viewModel.state.value.results.isNotEmpty() }
        assertEquals(listOf(81669L, 2L), viewModel.state.value.results.map { it.malId })
    }

    @Test
    fun `manga shelf searches MangaBaka by default, one row per series`() {
        val viewModel = AdminJikanViewModel(JikanRepository(adminApi), com.animeh.app.data.repository.MangaBakaRepository(adminApi))
        viewModel.setKind(com.animeh.app.domain.KIND_MANGA)
        assertEquals(com.animeh.app.ui.screens.admin.MetadataSource.MANGABAKA, viewModel.state.value.source)
        viewModel.setQuery("solo leveling")
        viewModel.search(1)
        waitFor { viewModel.state.value.results.isNotEmpty() }
        assertEquals(listOf(3397L, 9L), viewModel.state.value.results.map { it.malId })
        assertTrue(calls.any { it.first == "mangabakaSearch" })
    }

    @Test
    fun `a library shelf asks only for its own kind`() {
        val repository = AdminRepository(adminApi, OkHttpClient(), ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver)
        val viewModel = AdminWorksViewModel(repository)
        idle()
        assertTrue("nothing is loaded before the shelf is known", calls.none { it.first == "works" })

        viewModel.setKind(KIND_NOVEL)
        waitFor { viewModel.state.value is UiState.Success }
        assertEquals(listOf(KIND_NOVEL), calls.filter { it.first == "works" }.map { it.second[1] })
        assertEquals("Raf: novel", (viewModel.state.value as UiState.Success).data.single().title)
    }

    private fun epub(): ByteArray {
        val files = mapOf(
            "META-INF/container.xml" to """<container><rootfiles><rootfile full-path="OEBPS/content.opf"/></rootfiles></container>""",
            "OEBPS/content.opf" to """<package><metadata><dc:title>Kitap</dc:title></metadata><manifest>
                <item id="a" href="a.xhtml" media-type="application/xhtml+xml"/>
                <item id="b" href="b.xhtml" media-type="application/xhtml+xml"/>
                </manifest><spine><itemref idref="a"/><itemref idref="b"/></spine></package>""",
            "OEBPS/a.xhtml" to "<html><body><h1>Birinci Bölüm</h1>" + "<p>${"kelime ".repeat(60)}</p></body></html>",
            "OEBPS/b.xhtml" to "<html><body><h1>İkinci Bölüm</h1>" + "<p>${"kelime ".repeat(60)}</p></body></html>",
        )
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            files.forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }
}
