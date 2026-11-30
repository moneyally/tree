package app.tree.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import app.tree.shared.*
import app.tree.ui.Route
import app.tree.ui.Tab
import app.tree.ui.TreeNav
import app.tree.ui.TreePlatform
import app.tree.ui.TreeTheme
import app.tree.ui.TreeUi
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Link previews made by the sender's device (LinkPreviews.kt, tree-client link_preview.rs) and
 * two-step verification (TwoStep.kt, recovery_password.rs): model flows against a real server and
 * a local web page, then screenshots day and night.
 */
class LinkTwoStepTest {
    private val out = File(System.getenv("TREE_SHOTS") ?: "build/screenshots").apply { mkdirs() }
    private val url = System.getenv("TREE_URL")!!

    private class Phone(d: DesktopPlatform, override val profilePath: String) : TreePlatform by d {
        override val isPhone = true
    }

    private fun render(name: String, tall: Int = 900, content: @Composable () -> Unit) {
        ImageComposeScene(width = 412 * 2, height = tall * 2, density = Density(2f)) { content() }.use { scene ->
            scene.render(0)
            Thread.sleep(400)
            scene.render(500_000_000L)
            Thread.sleep(300)
            val png = scene.render(1_000_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes
            File(out, "$name.png").writeBytes(png)
            assertTrue(png.size > 1000, name)
        }
    }

    /** A screen as the app shows it: theme, desktop font, background. */
    @Composable
    private fun themed(dark: Boolean, p: TreePlatform, content: @Composable () -> Unit) = TreeTheme(dark = dark, font = p.font) {
        androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = androidx.compose.material3.MaterialTheme.colorScheme.background) { content() }
    }

    private suspend fun until(what: String, check: suspend () -> Boolean) {
        repeat(80) { if (check()) return; delay(250) }
        error("timed out: $what")
    }

    /** A picture for the page: a gradient, as PNG. */
    private fun png(w: Int, h: Int): ByteArray {
        val img = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB)
        for (y in 0 until h) for (x in 0 until w) img.setRGB(x, y, ((x * 255 / w) shl 16) or ((y * 255 / h) shl 8) or 0x90)
        return ByteArrayOutputStream().also { javax.imageio.ImageIO.write(img, "png", it) }.toByteArray()
    }

    @Test
    fun linkPreviewsAndTwoStep() = runBlocking {
        val dir = Files.createTempDirectory("tree-link2fa").toString()
        // A local web site: a page with OpenGraph tags and its picture.
        val asked = CopyOnWriteArrayList<String>()
        val picture = png(800, 420)
        val site = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                asked += ex.requestURI.path
                val (type, body) = when (ex.requestURI.path) {
                    "/article" -> "text/html; charset=utf-8" to """<html><head><meta property="og:site_name" content="Forest Weekly">
                        <meta property="og:title" content="Why old trees matter"><meta property="og:description" content="Old forests store more carbon and shelter more life than young plantations.">
                        <meta property="og:image" content="/cover.png"></head></html>""".toByteArray()
                    "/cover.png" -> "image/png" to picture
                    else -> "text/plain" to ByteArray(0)
                }
                ex.responseHeaders.add("Content-Type", type)
                ex.sendResponseHeaders(if (body.isEmpty()) 404 else 200, if (body.isEmpty()) -1 else body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            start()
        }
        val link = "http://127.0.0.1:${site.address.port}/article"
        val alice = AppModel(this, Dispatchers.IO)
        val bob = AppModel(this, Dispatchers.IO)
        try {
            assertTrue(alice.createAccount("$dir/a.db", "pw", "Minjun", url, 8u))
            assertTrue(bob.createAccount("$dir/b.db", "pw", "Seoyeon", url, 8u))
            val pa = Phone(DesktopPlatform(alice, this), "$dir/a.db")
            val pb = Phone(DesktopPlatform(bob, this), "$dir/b.db")
            alice.links.shrink = app.tree.ui.linkShrink(pa)
            val g = assertNotNull(alice.newChat())
            assertTrue(alice.invite(g, bob.state.value.account))
            bob.syncNow(); bob.accept(g); alice.syncNow()

            // Typing a link: this device fetches the page (never the server).
            val text = "Have a look $link"
            alice.links.onText(g, text)
            val d = assertNotNull(alice.links.state.value[g])
            assertFalse(d.loading)
            assertEquals("Why old trees matter", d.info?.title)
            assertEquals("Forest Weekly", d.info?.site)
            assertTrue(d.hasMedia)
            assertEquals(listOf("/article", "/cover.png"), asked.toList())
            // Composer panel and the Link Preview options, day and night (the text kept as the chat's draft).
            alice.saveDraft(g, text)
            alice.refresh()
            alice.openChat(g)
            for (dark in listOf(false, true)) {
                val n = if (dark) "night" else "day"
                render("lp01_composer_$n") { TreeUi(alice, pa, TreeNav().apply { push(Route.Chat(g)) }, dark) }
                render("lp02_options_$n") {
                    TreeTheme(dark = dark, font = pa.font) {
                        Box(Modifier.fillMaxSize().background(Color(0xFF1A1A1A)).padding(16.dp), contentAlignment = Alignment.Center) {
                            val info = d.info!!
                            val bmp = pa.decodeImage(info.image!!, 640)
                            app.tree.ui.LinkOptionsContent(alice, g, d, text, bmp, uniffi.tree_ffi.Preview(info.url, info.title, info.description, info.site, null, false, false)) {}
                        }
                    }
                }
            }
            // Options: Move Up, Shrink Photo; "Do Not Preview" sends none.
            alice.links.onText(g, text)
            alice.saveDraft(g, "")
            alice.links.setAbove(g, true)
            alice.links.setSmall(g, false)
            val p = assertNotNull(alice.links.take(g, text))
            assertTrue(p.above)
            assertNotNull(p.image)
            assertEquals(800u, p.image!!.width)
            assertTrue(alice.send(g, text, preview = p))
            alice.links.onText(g, "second $link")
            alice.links.remove(g)
            assertNull(alice.links.take(g, "second $link"))
            assertTrue(alice.send(g, "Below this time $link", preview = uniffi.tree_ffi.Preview(p.url, p.title, p.description, p.site, p.image, false, true)))

            // Bob gets the preview inside the message and the picture from the Tree server.
            val before = asked.size
            bob.syncNow(); bob.openChat(g)
            val got = assertNotNull(bob.state.value.messages.firstOrNull { it.preview?.above == true }?.preview)
            assertEquals("Forest Weekly", got.site)
            assertNotNull(bob.links.image(got))
            assertEquals(before, asked.size, "the receiver never contacts the site")
            for (dark in listOf(false, true)) render("lp03_bubbles_${if (dark) "night" else "day"}") { TreeUi(bob, pb, TreeNav().apply { push(Route.Chat(g)) }, dark) }

            // Two-step verification: intro, set (needs the phrase), enter password, recover on a new device.
            val words = assertNotNull(alice.recoveryPhrase(false))
            assertNull(alice.twoStep.info())
            alice.openChat(null)
            for (dark in listOf(false, true)) {
                val n = if (dark) "night" else "day"
                render("ts01_privacy_$n", 1100) { TreeUi(alice, pa, TreeNav().apply { tab = Tab.SETTINGS; push(Route.Settings("privacy")) }, dark) }
                render("ts02_intro_$n") { TreeUi(alice, pa, TreeNav().apply { tab = Tab.SETTINGS; push(Route.Settings("two_step")) }, dark) }
            }
            assertTrue(alice.twoStep.set(words, null, "blue moon", "sky"))
            assertEquals("sky", alice.twoStep.info()?.hint)
            assertTrue(alice.twoStep.check("blue moon"))
            assertFalse(alice.twoStep.check("blue mood"))
            for (dark in listOf(false, true)) render("ts03_enter_${if (dark) "night" else "day"}") { TreeUi(alice, pa, TreeNav().apply { tab = Tab.SETTINGS; push(Route.Settings("two_step")) }, dark) }
            val h = assertNotNull(TwoStep.hint(alice, url, words))
            assertTrue(h.needed)
            assertEquals("sky", h.hint)
            val phone = AppModel(this, Dispatchers.IO)
            assertFalse(phone.recoverAccount("$dir/p.db", "pw", "Minjun", url, words, null, powBits = 8u), "the phrase alone is not enough")
            assertTrue(phone.recoverAccount("$dir/p2.db", "pw", "Minjun", url, words, "blue moon", powBits = 8u))
            assertEquals(alice.state.value.account, phone.state.value.account)
            phone.stop()
            // The new-device screens (onboarding).
            val fresh = AppModel(this, Dispatchers.IO)
            val pf = Phone(DesktopPlatform(fresh, this), "$dir/new.db")
            for (dark in listOf(false, true)) render("ts04_recover_${if (dark) "night" else "day"}") { themed(dark, pf) { app.tree.ui.RecoverAccountScreen(fresh, pf) {} } }
            // Passkeys screen (rows as the server lists them; this test server has passkeys off).
            val now = System.currentTimeMillis() / 1000
            val rows = listOf(uniffi.tree_ffi.PasskeyRow("a", "Google Password Manager", now - 86400 * 3, now - 3600), uniffi.tree_ffi.PasskeyRow("b", "YubiKey 5", now - 86400 * 40, null))
            for (dark in listOf(false, true)) render("pk01_passkeys_${if (dark) "night" else "day"}") { themed(dark, pa) { app.tree.ui.PasskeysScreen(alice, pa, TreeNav(), rows) } }
            // Turn off.
            assertTrue(alice.twoStep.set(words, "blue moon", null, ""))
            assertNull(alice.twoStep.info())
            assertFalse(assertNotNull(TwoStep.hint(alice, url, words)).needed)
        } finally {
            alice.stop(); bob.stop(); site.stop(0)
        }
    }
}
