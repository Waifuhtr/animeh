package com.animeh.app.ui.smoke

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasText
import androidx.compose.ui.text.input.TextFieldValue
import com.animeh.app.core.AppError
import com.animeh.app.core.UiState
import com.animeh.app.data.remote.dto.JikanHitDto
import com.animeh.app.data.remote.dto.NovelImageDto
import com.animeh.app.domain.Episode
import com.animeh.app.domain.KIND_NOVEL
import com.animeh.app.domain.Progress
import com.animeh.app.domain.Work
import com.animeh.app.domain.WorkStatus
import com.animeh.app.novel.NovelMarkup
import com.animeh.app.novel.NovelReaderContent
import com.animeh.app.novel.NovelReaderSettings
import com.animeh.app.novel.NovelReaderState
import com.animeh.app.novel.NovelTheme
import com.animeh.app.novel.SettingsSheet
import com.animeh.app.ui.screens.admin.AdminJikanContent
import com.animeh.app.ui.screens.admin.JikanActions
import com.animeh.app.ui.screens.admin.JikanState
import com.animeh.app.ui.screens.admin.NovelTextEditor
import com.animeh.app.ui.screens.detail.DetailUiState
import com.animeh.app.ui.screens.detail.NovelDetailActions
import com.animeh.app.ui.screens.detail.NovelDetailContent
import com.animeh.app.ui.theme.AnimehTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The novel screens, drawn for real on the JVM with the app's own theme.
 *
 * Each of these crashed or misbehaved on a phone at some point: the reader
 * multiplied the theme's unspecified letter spacing, and the MyAnimeList
 * list put the same key in a lazy list twice. A composition that throws
 * fails here.
 */
@RunWith(RobolectricTestRunner::class)
// A tall screen, so a lazy list composes the rows a test looks for.
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w411dp-h3000dp")
class NovelScreensTest {

    @get:Rule
    val compose = createComposeRule()

    private val work = Work(
        id = 7,
        slug = "deneme",
        kind = KIND_NOVEL,
        title = "Deneme Romanı",
        author = "Kugane Maruyama",
        synopsis = "Uzun bir konu. ".repeat(40),
        score = 8.6,
        status = WorkStatus.AIRING,
        format = "Light Novel",
        // The same genre twice — a hand-edited list can have that.
        genres = listOf("Fantastik", "Aksiyon", "Fantastik"),
    )

    private fun chapter(id: Long, number: Int, progress: Progress? = null, published: Boolean = true) = Episode(
        id = id,
        workId = 7,
        seasonNumber = 1,
        number = number,
        numberLabel = number.toString(),
        title = if (number == 2) "" else "Başlık $number",
        durationSeconds = 600,
        workKind = KIND_NOVEL,
        wordCount = 2000,
        progress = progress,
        published = published,
    )

    private val text = """
        # Birinci Bölüm

        Bir **kalın** ve *eğik* paragraf.
        İkinci satır.

        ***

        > Bir alıntı
        > iki satır

        ![Harita](img:42)

        ![Kayıp](img:99)

        ![Yerel](file:g001.jpg)

        ## Alt başlık

        Son paragraf.
    """.trimIndent()

    @Test
    fun `reader draws every kind of block with the app theme`() {
        val reached = mutableListOf<String>()
        val state = NovelReaderState(
            work = work,
            chapter = chapter(1, 1),
            blocks = NovelMarkup.parse(text),
            images = mapOf("42" to NovelImageDto(url = "https://example.invalid/a.jpg")),
            next = chapter(2, 2),
            previous = null,
            resumeIndex = 0,
        )

        compose.setContent {
            AnimehTheme {
                NovelReaderContent(
                    state = UiState.Success(state),
                    fraction = 0.4f,
                    settings = NovelReaderSettings(),
                    chromeVisible = true,
                    onToggleChrome = {},
                    onRetry = {},
                    onScroll = { _, _ -> },
                    onReachedEnd = { reached += "end" },
                    onBack = {},
                    onFavourite = {},
                    onSettings = {},
                    onChapter = { reached += "chapter:$it" },
                )
            }
        }

        compose.onNodeWithText("BÖLÜM 1").assertExists()
        compose.onNodeWithText("Sonraki").performClick()
        assertTrue(reached.contains("chapter:2"))
    }

    @Test
    fun `reader opens where the reader left off`() {
        compose.setContent {
            AnimehTheme {
                NovelReaderContent(
                    state = UiState.Success(
                        NovelReaderState(chapter = chapter(1, 1), blocks = NovelMarkup.parse(text), resumeIndex = 5)
                    ),
                    fraction = 0.5f,
                    settings = NovelReaderSettings(),
                    chromeVisible = true,
                    onToggleChrome = {}, onRetry = {}, onScroll = { _, _ -> }, onReachedEnd = {},
                    onBack = {}, onFavourite = {}, onSettings = {}, onChapter = {},
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("Şimdilik son bölüm").assertExists()
    }

    @Test
    fun `reader draws its loading, empty and error states and every theme`() {
        val current = mutableStateOf<UiState<NovelReaderState>>(UiState.Loading)
        val settings = mutableStateOf(NovelReaderSettings())

        compose.setContent {
            AnimehTheme {
                NovelReaderContent(
                    state = current.value,
                    fraction = 0f,
                    settings = settings.value,
                    chromeVisible = false,
                    onToggleChrome = {}, onRetry = {}, onScroll = { _, _ -> }, onReachedEnd = {},
                    onBack = {}, onFavourite = {}, onSettings = {}, onChapter = {},
                )
            }
        }

        current.value = UiState.Empty
        compose.waitForIdle()
        compose.onNodeWithText("Bu bölümün metni henüz eklenmemiş.").assertExists()

        current.value = UiState.Error(AppError.Network())
        compose.waitForIdle()

        current.value = UiState.Success(NovelReaderState(chapter = chapter(1, 1), blocks = NovelMarkup.parse(text)))
        NovelTheme.entries.forEach { theme ->
            settings.value = NovelReaderSettings(theme = theme, serif = theme.ordinal % 2 == 0, justify = true, fontSize = 30, lineHeight = 2.2f)
            compose.waitForIdle()
        }
    }

    @Test
    fun `reader appearance sheet draws`() {
        compose.setContent {
            AnimehTheme { SettingsSheet(settings = NovelReaderSettings(), onChange = {}) }
        }
        compose.onNodeWithText("Sepya").assertExists()
    }

    @Test
    fun `novel page draws and start reading opens the right chapter`() {
        val opened = mutableListOf<Long>()
        val chapters = listOf(
            chapter(11, 1, Progress(600, 600, 600, completed = true)),
            chapter(12, 2, Progress(120, 600, 120, completed = false)),
            chapter(13, 3, published = false),
        )

        compose.setContent {
            AnimehTheme {
                NovelDetailContent(
                    state = DetailUiState(work = UiState.Success(work), episodes = UiState.Success(chapters)),
                    signedIn = true,
                    onBack = {},
                    onReadChapter = { opened += it },
                    onSignIn = {},
                    onRecommend = {},
                    onGenreClick = { _, _ -> },
                    actions = NovelDetailActions(),
                )
            }
        }

        // Chapter 1 is read, chapter 2 half-read: "continue" means chapter 2.
        compose.onNodeWithText("Devam et · Bölüm 2").performClick()
        assertEquals(listOf(12L), opened)
    }

    @Test
    fun `novel page draws while loading, empty and signed out`() {
        val state = mutableStateOf(DetailUiState())
        val signIns = mutableListOf<Unit>()

        compose.setContent {
            AnimehTheme {
                NovelDetailContent(
                    state = state.value,
                    signedIn = false,
                    onBack = {}, onReadChapter = {}, onSignIn = { signIns += Unit }, onRecommend = {},
                    onGenreClick = { _, _ -> }, actions = NovelDetailActions(),
                )
            }
        }

        state.value = DetailUiState(work = UiState.Success(work), episodes = UiState.Loading)
        compose.waitForIdle()
        state.value = DetailUiState(work = UiState.Success(work.copy(genres = emptyList(), synopsis = "")), episodes = UiState.Empty)
        compose.waitForIdle()
        compose.onNodeWithText("Henüz bölüm yok.").assertExists()

        state.value = DetailUiState(work = UiState.Success(work), episodes = UiState.Success(listOf(chapter(1, 1))))
        compose.waitForIdle()
        compose.onNodeWithText("Okumaya başla").performClick()
        assertEquals(1, signIns.size)
    }

    @Test
    fun `myanimelist list survives the same entry twice`() {
        // What the novel search used to return: every title twice.
        val hit = JikanHitDto(malId = 81669, title = "Overlord", kind = KIND_NOVEL, type = "Light Novel", score = 8.61)
        val state = JikanState(
            kind = KIND_NOVEL,
            query = "overlord",
            results = listOf(hit, hit.copy(title = "Overlord (kopya)"), hit.copy(malId = 1, workId = 5, title = "Başka Roman")),
            settingsLoaded = true,
        )

        compose.setContent {
            AnimehTheme {
                AdminJikanContent(state = state, snackbar = SnackbarHostState(), onBack = {}, actions = JikanActions())
            }
        }

        compose.onNodeWithText("Overlord").assertExists()
        val tree = compose.onRoot().printToString()
        assertEquals(tree, 1, compose.onAllNodesWithText("Güncelle").fetchSemanticsNodes().size)
    }

    @Test
    fun `myanimelist screen draws empty, loading and settings`() {
        val state = mutableStateOf(JikanState(settingsLoaded = true, baseUrl = "https://jikan.lucashdo.com"))

        compose.setContent {
            AnimehTheme {
                AdminJikanContent(state = state.value, snackbar = SnackbarHostState(), onBack = {}, actions = JikanActions())
            }
        }

        compose.onNodeWithText("Aramak için bir başlık yaz.").assertExists()
        compose.onNodeWithText("Roman").performClick()
        state.value = state.value.copy(loading = true, query = "x")
        compose.waitForIdle()
        compose.onNodeWithContentDescriptionSafe("Ayarlar")
    }

    @Test
    fun `chapter editor draws, formats and previews`() {
        val value = mutableStateOf(TextFieldValue(text))

        compose.setContent {
            AnimehTheme {
                NovelTextEditor(
                    value = value.value,
                    onValueChange = { value.value = it },
                    images = mapOf("42" to NovelImageDto(url = "https://example.invalid/a.jpg")),
                    localImages = mapOf("g001.jpg" to byteArrayOf(1, 2, 3)),
                    onAddImage = {},
                )
            }
        }

        compose.onNodeWithText("Önizle").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Düzenle").performClick()
        compose.waitForIdle()
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onNodeWithContentDescriptionSafe(label: String) {
        onNode(androidx.compose.ui.test.hasContentDescription(label)).performClick()
        waitForIdle()
    }
}
