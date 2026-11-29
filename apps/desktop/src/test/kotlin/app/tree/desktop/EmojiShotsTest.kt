package app.tree.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import app.tree.shared.AppModel
import app.tree.shared.Lang
import app.tree.shared.Look
import app.tree.shared.Looks
import app.tree.shared.Strings
import app.tree.shared.stickerLists
import app.tree.ui.ContentPreview
import app.tree.ui.GifPage
import app.tree.ui.PanelPreview
import app.tree.ui.Route
import app.tree.ui.SkinTonePicker
import app.tree.ui.StickerPackSheet
import app.tree.ui.TreeNav
import app.tree.ui.TreePlatform
import app.tree.ui.TreeTheme
import app.tree.ui.TreeUi
import app.tree.ui.glass
import app.tree.ui.glassIsland
import app.tree.ui.panelInk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import java.awt.BasicStroke
import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertTrue

/** Screenshots of the emoji / GIF / sticker panel and its screens (wave B3), day and night. */
class EmojiShotsTest {
    private val url = System.getenv("TREE_URL")!!
    private val out = File(System.getenv("TREE_SHOTS") ?: "build/screenshots").apply { mkdirs() }

    private class Phone(d: DesktopPlatform, override val profilePath: String) : TreePlatform by d {
        override val isPhone = true
    }

    private fun save(name: String, scene: ImageComposeScene) {
        scene.render(0)
        Thread.sleep(500)
        scene.render(500_000_000L)
        Thread.sleep(300)
        val png = scene.render(1_000_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes
        File(out, "$name.png").writeBytes(png)
        assertTrue(png.size > 1000, name)
    }

    /** Phone 412 × 900 dp at density 2. */
    private fun shot(name: String, model: AppModel, platform: TreePlatform, nav: TreeNav, dark: Boolean) =
        ImageComposeScene(412 * 2, 900 * 2, Density(2f)) { TreeUi(model, platform, nav, dark) }.use { save(name, it) }

    /** The app's font (Noto Sans KR on the computer), as TreeUi uses it. */
    private var font: androidx.compose.ui.text.font.FontFamily? = null

    private fun part(name: String, dark: Boolean, w: Int = 412, h: Int = 420, content: @Composable () -> Unit) =
        ImageComposeScene(w * 2, h * 2, Density(2f)) {
            TreeTheme(dark = dark, font = font) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() } }
        }.use { save(name, it) }

    /** Our own simple sticker pictures (no reference art): a coloured blob with a face. */
    private fun sticker(i: Int): ByteArray {
        val img = BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        val hues = listOf(0.58f, 0.33f, 0.08f, 0.9f, 0.15f, 0.75f)
        g.color = Color.getHSBColor(hues[i % hues.size], 0.55f, 0.95f)
        g.fillOval(24 + (i % 3) * 6, 30, 208 - (i % 3) * 12, 196)
        g.color = Color(30, 30, 30)
        g.fillOval(90, 100, 18, 26); g.fillOval(150, 100, 18, 26)
        g.stroke = BasicStroke(8f)
        g.drawArc(90, 120 - (i % 2) * 20, 78, 50, 200, 140)
        g.dispose()
        return ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()
    }

    @Test
    fun emojiPanel() = runBlocking {
        Strings.lang = Lang.KO
        val dir = Files.createTempDirectory("tree-emoji-shots").toString()
        val scope = CoroutineScope(Dispatchers.IO)
        val alice = AppModel(this, Dispatchers.IO)
        val bob = AppModel(this, Dispatchers.IO)
        alice.createAccount("$dir/a.db", "pw", "정원", url, 8u)
        bob.createAccount("$dir/b.db", "pw", "민준", url, 8u)
        val p = Phone(DesktopPlatform(alice, scope), "$dir/phone.db")
        font = p.font
        val dm = alice.newChat()!!
        alice.invite(dm, bob.state.value.account)
        bob.syncNow(); bob.accept(dm); alice.syncNow()
        alice.send(dm, "내일 몇 시에 볼까?")
        bob.syncNow(); bob.send(dm, "3시 어때? 👍")
        alice.syncNow()

        val emo = listOf("😀", "😍", "😂", "😎", "🥳", "😴", "🤔", "😭", "👍", "❤", "🔥", "🎉")
        alice.rich.createPack("나무 친구들", (0 until 12).map { uniffi.tree_ffi.NewStickerItem("s$it", emo[it], "image/png", sticker(it)) })
        alice.rich.createPack("하루", (0 until 6).map { uniffi.tree_ffi.NewStickerItem("d$it", emo[11 - it], "image/png", sticker(it + 3)) })
        alice.refresh()
        val packs = alice.rich.state.value.packs
        val friends = packs.first { it.title == "나무 친구들" }.id
        alice.openChat(dm)
        alice.stickerLists.send(dm, friends, 2)
        alice.stickerLists.send(dm, friends, 5)
        alice.stickerLists.fave(friends, 0, false)
        alice.stickerLists.fave(friends, 7, false)
        alice.session!!.saveGif(sticker(1), "image/png", "웃음", 256u, 256u)
        alice.session!!.saveGif(sticker(4), "image/png", "파티", 256u, 180u)
        alice.stickerLists.load()

        // Panel open on each page, in the chat.
        Looks.open(p.profilePath)
        Looks.update { it.copy(panelPage = 0) }
        fun chatNav() = TreeNav().apply { panelOpen = true; push(Route.Chat(dm)) }
        shot("b3-01-emoji-dark", alice, p, chatNav(), dark = true)
        shot("b3-02-emoji-light", alice, p, chatNav(), dark = false)
        // Recent after use (counts) and a saved skin tone.
        Looks.update { l -> listOf("👍", "👍", "🌳", "❤").fold(l) { a, e -> a.addRecentEmoji(e, sort = true) }.copy(emojiColor = mapOf("👍" to "🏽")) }
        shot("b3-03-emoji-recent-tone-light", alice, p, chatNav(), dark = false)
        Looks.update { it.copy(panelPage = 2) }
        shot("b3-04-stickers-dark", alice, p, chatNav(), dark = true)
        shot("b3-05-stickers-light", alice, p, chatNav(), dark = false)
        Looks.update { it.copy(panelPage = 0) }

        // The pages alone (the GIF tab needs the server's relay, which the test server has not).
        val ink = @Composable { dark: Boolean, c: @Composable () -> Unit ->
            Box(Modifier.fillMaxSize().background(if (dark) androidx.compose.ui.graphics.Color(0xFF0F0F10) else androidx.compose.ui.graphics.Color(0xFFD5E3C7)), contentAlignment = Alignment.BottomCenter) {
                Box(Modifier.fillMaxWidth().padding(7.dp).glassIsland(glass())) { c() }
            }
        }
        val chat = alice.state.value.chats.first { it.id == dm }
        for (dark in listOf(true, false)) {
            val tag = if (dark) "dark" else "light"
            part("b3-06-gif-$tag", dark) { ink(dark) { Box(Modifier.fillMaxWidth().padding(bottom = 48.dp)) { Box(Modifier.fillMaxWidth().height(300.dp)) { GifPage(alice, p, chat, panelInk(), 0) {} } } } }
            part("b3-07-search-$tag", dark) {
                ink(dark) { app.tree.ui.EmojiPanel(alice, p, alice.rich.state.value, chat, false, true, {}, {}, {}, {}, {}, initialSearch = "하트") }
            }
            part("b3-08-search-none-$tag", dark) {
                ink(dark) { app.tree.ui.EmojiPanel(alice, p, alice.rich.state.value, chat, false, true, {}, {}, {}, {}, {}, initialSearch = "zzqq") }
            }
            part("b3-09-tones-$tag", dark, h = 220) {
                Box(Modifier.fillMaxSize().padding(20.dp)) {
                    androidx.compose.foundation.layout.Column {
                        SkinTonePicker("👍", Looks.state.value, panelInk()) {}
                        androidx.compose.foundation.layout.Spacer(Modifier.padding(10.dp))
                        SkinTonePicker("🤝", Look(emojiColor = mapOf("🤝" to "🏻‍🏿")), panelInk()) {}
                    }
                }
            }
            part("b3-10-preview-$tag", dark, h = 900) { ContentPreview(alice, p, chat, PanelPreview.Sticker(friends, 2, "😂", recent = true), panelInk(), {}) {} }
            part("b3-11-packsheet-$tag", dark, h = 900) { StickerPackSheet(alice, p, friends) {} }
        }
        // Stickers and Emoji settings, archived sets.
        shot("b3-12-settings-dark", alice, p, TreeNav().apply { push(Route.Stickers()) }, dark = true)
        shot("b3-13-settings-light", alice, p, TreeNav().apply { push(Route.Stickers()) }, dark = false)
        alice.stickerLists.archive(packs.first { it.title == "하루" }.id, true)
        shot("b3-14-settings-archived-row-light", alice, p, TreeNav().apply { push(Route.Stickers()) }, dark = false)
        shot("b3-15-archived-dark", alice, p, TreeNav().apply { push(Route.Stickers("archived")) }, dark = true)
        alice.stop(); bob.stop()
    }

}
