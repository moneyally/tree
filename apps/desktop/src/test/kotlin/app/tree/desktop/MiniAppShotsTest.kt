package app.tree.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import app.tree.shared.AppModel
import app.tree.shared.webapp.LaunchKind
import app.tree.shared.webapp.MiniAppPage
import app.tree.shared.webapp.MiniApps
import app.tree.shared.webapp.WebAppActions
import app.tree.shared.webapp.WebAppBridge
import app.tree.shared.webapp.WebAppDialog
import app.tree.shared.webapp.WebAppTheme
import app.tree.ui.MiniAppDisclaimer
import app.tree.ui.MiniAppSheet
import app.tree.ui.TreeNav
import app.tree.ui.TreePlatform
import app.tree.ui.TreeTheme
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import javafx.application.Platform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat
import uniffi.tree_ffi.Bot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The computer's mini app WebView (JavaFX, headless with Monocle) loading a
 * local test page through the real bridge script, and screenshots of the
 * mini app sheet day and night with that page in it.
 */
class MiniAppShotsTest {
    private val out = File(System.getenv("TREE_SHOTS") ?: "build/screenshots").apply { mkdirs() }

    private fun bot() = Bot(
        account = "botacct0000000000000AA", username = "coffee_bot", description = "", commands = emptyList(),
        privacyMode = true, joinGroups = true, inline = false, directory = false, name = "Coffee Shop", about = "",
        userpic = null, descriptionPic = null, inlinePlaceholder = "", inlineGeo = false, inlineFeedback = 0u,
        menuType = "web_app", menuText = "Order", menuUrl = "https://coffee.example/app", mainAppUrl = "https://coffee.example/app", mainAppMode = "fullsize", settings = emptyList(),
    )

    private fun serve(): Pair<HttpServer, String> {
        val html = javaClass.getResourceAsStream("/webapp/test.html")!!.readBytes()
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        s.createContext("/") { ex ->
            ex.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
            ex.sendResponseHeaders(200, html.size.toLong()); ex.responseBody.use { it.write(html) }
        }
        s.start()
        return s to "http://127.0.0.1:${s.address.port}/app.html"
    }

    private fun waitFor(what: String, secs: Int = 30, f: () -> Boolean) {
        val end = System.currentTimeMillis() + secs * 1000
        while (System.currentTimeMillis() < end) { if (f()) return; Thread.sleep(50) }
        error("timed out: $what")
    }

    /** Loads the test page in a real JavaFX WebView with the bridge; returns the page, the view and a picture. */
    private fun loadPage(dark: Boolean, url: String, actions: WebAppActions = object : WebAppActions {}): Triple<MiniAppPage, FxMiniApp, ImageBitmap> {
        Fx.start()
        var fx: FxMiniApp? = null
        val theme = WebAppTheme.params(dark)
        val bridge = WebAppBridge("botacct0000000000000AA", "Coffee Shop", WebAppBridge.origin(url), actions, { js -> fx?.run(js) })
        bridge.setTheme(theme, notifyPage = false)
        val initData = "query_id=Q1&user=%7B%22id%22%3A%22me%22%2C%22first_name%22%3A%22Alice%22%7D&auth_date=1&signature=x"
        val page = MiniAppPage(bot(), LaunchKind.MENU, "00", null, MiniApps.pageUrl(url, initData, theme, "tdesktop", null, LaunchKind.MENU), initData, "Q1", bridge, "fullsize")
        val dir = java.nio.file.Files.createTempDirectory("webapp").toFile()
        val app = Fx.onFx {
            FxMiniApp(page, dir).also { a ->
                a.view.setPrefSize(412.0, 640.0)
                // Shown in a (headless) window so that WebKit paints it.
                javafx.stage.Stage().apply { scene = javafx.scene.Scene(a.view, 412.0, 640.0); show() }
                a.load()
            }
        }
        fx = app
        waitFor("the page's ready()") { bridge.ui.value.ready }
        waitFor("the main button") { bridge.ui.value.main.visible }
        Thread.sleep(1500)
        val img = Fx.onFx { app.snapshot() }!!.toComposeImageBitmap()
        return Triple(page, app, img)
    }

    @Test
    fun javaFxPageTalksThroughTheBridge() {
        val (server, url) = serve()
        try {
            val calls = mutableListOf<String>()
            val actions = object : WebAppActions {
                override fun invokeCustom(method: String, params: Any?, done: (Any?, String?) -> Unit) { calls += method; done(listOf("theme"), null) }
            }
            val (page, fx, _) = loadPage(false, url, actions)
            val ui = page.bridge.ui.value
            assertEquals("Pay 11.50", ui.main.text)
            assertTrue(ui.secondary.visible && ui.secondary.text == "Cart")
            assertEquals("bg_color", ui.headerColorKey)
            // The page saw the launch: initDataUnsafe, theme, colour scheme, our own name for the object.
            val title = Fx.onFx { fx.engine.title }
            val t = app.tree.shared.webapp.MiniJson.obj(title)
            assertEquals("Alice", t["name"], title)
            assertEquals("#FFFFFF", t["bg"].toString().uppercase())
            assertEquals("light", t["scheme"])
            assertEquals(true, t["own"])
            assertEquals("Q1", t["query"])
            waitFor("CloudStorage.getKeys") { Fx.onFx { fx.engine.executeScript("window.__keys") } == "[\"theme\"]" }
            assertEquals(listOf("getStorageKeys"), calls)
            // The MainButton press reaches the page; its popup is the app's dialog; the answer goes back.
            page.bridge.pressMain()
            waitFor("the popup") { page.bridge.ui.value.dialog != null }
            val d = assertIs<WebAppDialog.Popup>(page.bridge.ui.value.dialog)
            assertEquals("Pay 11.50?", d.message)
            page.bridge.popupClosed("yes")
            waitFor("the callback") { Fx.onFx { fx.engine.title } == "popup:yes" }
            // No file:// (or any non-https scheme) in a mini app's WebView.
            // The page itself cannot go there (WebKit refuses file: from a web page) ...
            Fx.onFx { fx.engine.executeScript("location.href = 'file:///etc/hostname'") }
            Thread.sleep(1000)
            assertTrue(Fx.onFx { fx.engine.location }?.startsWith("file:") != true)
            // ... and a navigation that gets there anyway is stopped by the app.
            val local = java.io.File.createTempFile("secret", ".html").apply { writeText("<p>local file</p>"); deleteOnExit() }
            Fx.onFx { fx.engine.load(local.toURI().toString()) }
            waitFor("the file URL is stopped") { fx.blocked?.startsWith("file:") == true }
            waitFor("blank instead") { Fx.onFx { fx.engine.location }?.startsWith("file:") != true }
        } finally {
            server.stop(0)
        }
    }

    private class PagePlatform(d: DesktopPlatform, private val img: ImageBitmap) : TreePlatform by d {
        override val isPhone = true
        @Composable
        override fun MiniAppWebView(page: MiniAppPage, covered: Boolean, modifier: Modifier) {
            Box(modifier) { Image(img, null, Modifier.fillMaxSize(), alignment = androidx.compose.ui.Alignment.TopStart, contentScale = ContentScale.FillWidth) }
        }
    }

    private fun render(name: String, content: @Composable () -> Unit) {
        ImageComposeScene(width = 412 * 2, height = 860 * 2, density = Density(2f)) { content() }.use { scene ->
            scene.render(0); Thread.sleep(300); scene.render(500_000_000L); Thread.sleep(200)
            val png = scene.render(1_000_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes
            File(out, "$name.png").writeBytes(png)
            assertTrue(png.size > 1000, name)
        }
    }

    @Test
    fun sheetShots() {
        val (server, url) = serve()
        try {
            for (dark in listOf(false, true)) {
                val (page, _, img) = loadPage(dark, url)
                val model = AppModel(CoroutineScope(Dispatchers.Default))
                val platform = PagePlatform(DesktopPlatform(model, CoroutineScope(Dispatchers.Default)), img)
                val tag = if (dark) "night" else "day"
                render("miniapp_sheet_$tag") { TreeTheme(dark = dark, font = Fonts.app) { MiniAppSheet(model, platform, TreeNav(), page, dark) } }
                page.bridge.postEvent("web_app_open_popup", """{"title":"Order","message":"Pay 11.50?","buttons":[{"id":"yes","type":"default","text":"Pay"},{"id":"no","type":"cancel"}]}""")
                assertNotNull(page.bridge.ui.value.dialog)
                render("miniapp_popup_$tag") { TreeTheme(dark = dark, font = Fonts.app) { MiniAppSheet(model, platform, TreeNav(), page, dark) } }
                page.bridge.popupClosed(null)
                page.bridge.postEvent("web_app_setup_secondary_button", """{"is_visible":true,"is_active":true,"text":"Cart","position":"top","color":"#E8E8E8","text_color":"#229AF0"}""")
                page.bridge.postEvent("web_app_setup_back_button", """{"is_visible":true}""")
                render("miniapp_two_rows_$tag") { TreeTheme(dark = dark, font = Fonts.app) { MiniAppSheet(model, platform, TreeNav(), page, dark) } }
                render("miniapp_disclaimer_$tag") { TreeTheme(dark = dark, font = Fonts.app) { MiniAppDisclaimer(page, dark, {}, {}) } }
            }
        } finally {
            server.stop(0)
        }
    }
}
