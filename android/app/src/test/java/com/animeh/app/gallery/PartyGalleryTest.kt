package com.animeh.app.gallery

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.animeh.app.data.remote.dto.EmojiDto
import com.animeh.app.player.ads.AdBreakState
import com.animeh.app.player.ui.AdOverlay
import com.animeh.app.player.ui.PartyChat
import com.animeh.app.player.ui.PartyHeader
import com.animeh.app.player.ui.PartyTheatreOverlay
import com.animeh.app.player.ui.ReactionLayer
import com.animeh.app.player.ui.ReadyOverlay
import com.animeh.app.player.ui.ReadyUi
import com.animeh.app.social.ChatMessage
import com.animeh.app.social.RoomMember
import com.animeh.app.social.RoomReaction
import com.animeh.app.ui.emoji.EmojiPickerSheet
import com.animeh.app.ui.emoji.LocalEmojis
import com.animeh.app.ui.theme.AnimehTheme
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File

/**
 * The watch party inside the player, photographed with sample data.
 *
 * The room needs Firebase, which a test run has none of; the player's own
 * screens are drawn here from the same composables with a room's worth of
 * members, chat and reactions handed in.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w393dp-h851dp-xhdpi")
class PartyGalleryTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val demo = DemoServer()
    private lateinit var out: File
    private val shots = mutableListOf<String>()

    @Before
    fun setUp() {
        val target = System.getenv("GALLERY_OUT").orEmpty()
        assumeTrue("GALLERY_OUT verilmedi; galeri atlandı", target.isNotBlank())
        out = File(target).apply { mkdirs() }
        System.setProperty("robolectric.pixelCopyRenderMode", "hardware")
        demo.start()
    }

    @After
    fun tearDown() {
        if (::out.isInitialized) {
            File(out, "screens-${javaClass.simpleName}-${System.nanoTime()}.tsv").writeText(shots.joinToString("\n"))
        }
        demo.shutdown()
    }

    private val emojis: List<EmojiDto> by lazy {
        listOf("kedi", "hype", "aglayan", "kalp", "efsane", "uyku").mapIndexed { i, name ->
            EmojiDto(id = i + 1L, name = name, url = demo.apiBase.substringBefore("/wp-json") + "/img/emoji-$i.png", animated = false)
        }
    }

    private val members = listOf(
        RoomMember("1", "Demo"),
        RoomMember("2", "Ayşe"),
        RoomMember("3", "Mert"),
    )

    private val chat = listOf(
        ChatMessage("a", "2", "Ayşe", "", "Geldim! Başlayalım mı?", 1),
        ChatMessage("b", "1", "Demo", "", "Hazır mısın'a bas, birlikte başlatalım :hype:", 2),
        ChatMessage("c", "3", "Mert", "", "Bu sahne efsane :efsane: :efsane:", 3),
        ChatMessage("d", "2", "Ayşe", "", ":aglayan:", 4),
    )

    @Composable
    private fun Frame(content: @Composable () -> Unit) {
        AnimehTheme {
            CompositionLocalProvider(LocalEmojis provides emojis) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { content() }
            }
        }
    }

    @Composable
    private fun Video(overlay: @Composable () -> Unit = {}) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(Brush.linearGradient(listOf(Color(0xFF6D28D9), Color(0xFF0EA5E9)))),
        ) { overlay() }
    }

    @Test
    fun party() {
        compose.setContent {
            Frame {
                Column {
                    Video {
                        ReactionLayer(
                            flowOf(
                                RoomReaction("r1", "2", "Ayşe", "🔥"),
                                RoomReaction("r2", "3", "Mert", ":kalp:"),
                                RoomReaction("r3", "2", "Ayşe", "😂"),
                            )
                        )
                    }
                    PartyHeader(members, "K7Q2M9XA3P", false, {}, {}, {}, {}, {})
                    PartyChat(chat, myUid = "1", onSend = {}, onReact = {}, modifier = Modifier.weight(1f))
                }
            }
        }
        settle(8)
        shot("50-oda-dikey", "Birlikte izle · bölüm ekranında oda, sohbet, tepkiler", "Birlikte izle")
    }

    @Test
    fun ready() {
        compose.setContent {
            Frame {
                Column {
                    Video { ReadyOverlay(ReadyUi("Ayşe", mine = false, answered = false, ready = 2, total = 3, countdown = null), {}, {}, {}) }
                    PartyHeader(members, "K7Q2M9XA3P", false, {}, {}, {}, {}, {})
                }
            }
        }
        settle()
        shot("51-oda-hazir-misin", "Birlikte izle · Hazır mısın?", "Birlikte izle")
    }

    @Test
    fun countdown() {
        compose.setContent {
            Frame {
                Column {
                    Video { ReadyOverlay(ReadyUi("Ayşe", mine = false, answered = true, ready = 3, total = 3, countdown = 2), {}, {}, {}) }
                }
            }
        }
        settle()
        shot("52-oda-geri-sayim", "Birlikte izle · 3-2-1 geri sayım", "Birlikte izle")
    }

    @Test
    fun adNotice() {
        compose.setContent {
            Frame {
                Column {
                    Video {
                        AdOverlay(
                            AdBreakState.Notice(4, "Animeh'in ücretsiz kalabilmesi reklamlar sayesinde. Desteğin için teşekkürler 💜"),
                            onSkip = {},
                            onClick = {},
                        )
                    }
                }
            }
        }
        settle()
        shot("53-reklam-notu", "Reklam öncesi not (herkese)", "Birlikte izle")
    }

    @Test
    fun adWaiting() {
        compose.setContent {
            Frame {
                Column {
                    Video { AdOverlay(AdBreakState.Waiting(2, 3), onSkip = {}, onClick = {}) }
                }
            }
        }
        settle()
        shot("54-reklam-bekleme", "Birlikte izle · reklamı biten diğerlerini bekliyor", "Birlikte izle")
    }

    @Test
    @Config(qualifiers = "w851dp-h393dp-xhdpi")
    fun theatre() {
        compose.setContent {
            Frame {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Brush.linearGradient(listOf(Color(0xFF6D28D9), Color(0xFF0EA5E9)))),
                ) {
                    PartyTheatreOverlay(members, chat, "1", {}, {})
                    ReactionLayer(flowOf(RoomReaction("r1", "2", "Ayşe", "🔥"), RoomReaction("r2", "3", "Mert", ":kedi:")))
                }
            }
        }
        settle(8)
        shot("55-oda-yatay", "Birlikte izle · tam ekranda sayı, son mesajlar, tepkiler", "Birlikte izle")
    }

    @Test
    fun picker() {
        compose.setContent {
            Frame { EmojiPickerSheet(onPick = {}, onDismiss = {}, title = "Tepki gönder") }
        }
        settle()
        shot("56-emoji-secici", "Emoji seçici (özel emojiler)", "Birlikte izle")
    }

    @Test
    fun invite() {
        compose.setContent {
            Frame {
                com.animeh.app.ui.screens.social.InviteSheet(
                    friends = listOf(
                        com.animeh.app.data.remote.dto.UserDto(id = 2, username = "waifuhr", avatar = demo.apiBase.substringBefore("/wp-json") + "/img/avatar-2.png"),
                        com.animeh.app.data.remote.dto.UserDto(id = 3, username = "mert", displayName = "Mert", avatar = demo.apiBase.substringBefore("/wp-json") + "/img/avatar-3.png"),
                    ),
                    onDismiss = {},
                    onInvite = {},
                )
            }
        }
        settle()
        compose.onNodeWithText("waifuhr").performClick()
        settle(8)
        shot("57-davet-penceresi", "Birlikte izle · arkadaş davet et", "Birlikte izle")
    }

    @Test
    fun achievement() {
        val badge = com.animeh.app.domain.Badges.from(
            com.animeh.app.data.remote.dto.UserStatsDto(episodesCompleted = 51)
        ).first { it.id == "marathon" }

        compose.setContent {
            Frame {
                com.animeh.app.ui.achievement.AchievementOverlay(badge = badge, earned = 4, total = 11, onDismiss = {})
            }
        }
        settle(30)
        shot("58-basarim-acildi", "Başarım açıldı kartı", "Uygulama")
    }

    private val update = com.animeh.app.data.remote.dto.AppUpdateDto(
        latestVersion = "0.6.8",
        url = "https://example.com/animeh-0.6.8.apk",
        notes = "Başarım kartı yenilendi\nDavet penceresi yeni tasarımda\nHatalar düzeltildi",
        help = com.animeh.app.gallery.HELP,
    )

    @Test
    fun updateRequired() {
        compose.setContent { Frame { com.animeh.app.ui.update.UpdateRequiredOverlay(update, "0.6.7") } }
        settle()
        shot("60-guncelleme-gerekli", "Zorunlu güncelleme ekranı", "Uygulama")
        compose.onNodeWithText("Nasıl güncellenir?").performClick()
        settle(10)
        shot("61-guncelleme-nasil", "Zorunlu güncelleme · nasıl güncellenir", "Uygulama")
    }

    @Test
    fun updateThanks() {
        compose.setContent { Frame { com.animeh.app.ui.update.UpdateThanksDialog(update, onDismiss = {}) } }
        settle()
        shot("62-guncelleme-tesekkur", "Güncellemeden sonra teşekkür", "Uygulama")
    }

    private fun settle(rounds: Int = 20) {
        repeat(rounds) {
            ShadowLooper.idleMainLooper()
            compose.waitForIdle()
            Thread.sleep(60)
        }
    }

    private fun shot(name: String, title: String, group: String) {
        settle(5)
        val root = compose.activity.window.decorView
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

        File(out, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        shots += "$name\t$group\t$title"
    }
}

internal const val HELP = "1. \"Güncelle\"ye bas; yeni sürüm (APK) indirilir.\n" +
    "2. İndirme bitince bildirimden ya da İndirilenler klasöründen dosyayı aç.\n" +
    "3. Telefon \"bilinmeyen uygulamalar\" için izin isterse Ayarlar'da tarayıcına izin ver ve geri dön.\n" +
    "4. \"Güncelle\"ye bas. Eski sürümün üstüne kurulur; hesabın, listelerin ve ilerlemen silinmez."
