package app.tree.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import app.tree.shared.webapp.MiniAppDevice
import app.tree.shared.webapp.MiniAppPage
import app.tree.shared.webapp.WebAppBridge
import app.tree.shared.webapp.WebAppNames
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javafx.application.Platform
import javafx.concurrent.Worker
import javafx.embed.swing.JFXPanel
import javafx.embed.swing.SwingFXUtils
import javafx.scene.Scene
import javafx.scene.web.WebEngine
import javafx.scene.web.WebView
import netscape.javascript.JSObject

/**
 * The computer's mini app WebView: JavaFX WebView (WebKit), the smallest
 * engine with a JavaScript bridge that builds here (docs/BOTFATHER_SPEC.md
 * 7.7: JavaFX 21 ~52 MB of jars for Linux against ~150 MB+ for CEF/JCEF,
 * and the system browser cannot host the bridge or the app's own dialogs).
 *
 * Isolation (BOTFATHER_SPEC 7.2), as the reference's BotWebViewContainer:
 * * https pages only (http only to this machine, for development); any
 *   other scheme (file:, data:, jar:, custom) is stopped;
 * * one WebView per mini app, its storage (localStorage, IndexedDB, cache)
 *   in a directory of that bot only, and cookies per bot ([BotCookies]);
 * * the bridge object is set on the top document only and every message
 *   is checked against the mini app's origin (WebAppBridge.onMessage);
 * * new windows open in the system browser, never inside;
 * * the page's own alert/confirm/prompt get no native dialog (confirm and
 *   prompt answer "no"; alerts show in the app's dialog via the bridge);
 * * taps on the page count as user gestures (lastClickMs).
 */
object Fx {
    @Volatile private var started = false

    /** Starts the JavaFX toolkit once (also headless with Monocle in tests). */
    fun start() {
        if (started) return
        synchronized(this) {
            if (started) return
            val done = CountDownLatch(1)
            try { Platform.startup { done.countDown() } } catch (_: IllegalStateException) { done.countDown() }
            done.await(20, TimeUnit.SECONDS)
            Platform.setImplicitExit(false)
            started = true
        }
    }

    fun <T> onFx(block: () -> T): T {
        if (Platform.isFxApplicationThread()) return block()
        var r: Result<T>? = null
        val l = CountDownLatch(1)
        Platform.runLater { r = runCatching(block); l.countDown() }
        l.await(30, TimeUnit.SECONDS)
        return r!!.getOrThrow()
    }
}

/** Cookies kept apart per bot: the JVM has one CookieHandler, which routes by the open mini app. */
object BotCookies : java.net.CookieHandler() {
    private val stores = HashMap<String, java.net.CookieManager>()
    @Volatile var active: String = ""
    private val system: java.net.CookieHandler? = java.net.CookieHandler.getDefault()
    private fun store() = synchronized(stores) { stores.getOrPut(active) { java.net.CookieManager(null, java.net.CookiePolicy.ACCEPT_ORIGINAL_SERVER) } }
    override fun get(uri: java.net.URI, headers: Map<String, List<String>>): Map<String, List<String>> = store().get(uri, headers)
    override fun put(uri: java.net.URI, headers: Map<String, List<String>>) = store().put(uri, headers)
    fun install() { if (java.net.CookieHandler.getDefault() !== this) java.net.CookieHandler.setDefault(this) }
}

/** The script the page gets (apps/ui resources webapp/bridge.js), names filled in. */
fun bridgeScript(platform: String): String {
    val raw = WebAppBridge::class.java.getResourceAsStream("/webapp/bridge.js")?.readBytes()?.toString(Charsets.UTF_8) ?: ""
    return raw.replace("__COMPAT__", WebAppNames.COMPAT).replace("__VERSION__", WebAppNames.VERSION).replace("__PLATFORM__", platform)
}

/** One mini app's JavaFX page; use from the FX thread unless noted. */
class FxMiniApp(val page: MiniAppPage, dataRoot: File, private val platform: String = "tdesktop") {
    val view: WebView
    val engine: WebEngine
    private val proxy = Proxy()
    /** Last page origin seen; the bridge's current origin. */
    @Volatile var origin: String? = null
        private set
    @Volatile var blocked: String? = null
        private set
    /** Alerts the page raised (shown by the app). */
    var onAlert: (String) -> Unit = {}
    var onExternal: (String) -> Unit = {}

    /** The page's outgoing bridge (window.TelegramWebviewProxy); public for the JS bridge. */
    inner class Proxy {
        @Suppress("unused")
        fun postEvent(type: String?, data: String?) {
            val o = origin
            page.bridge.onMessage(o, WebAppBridge.origin(engine.location), app.tree.shared.webapp.MiniJson.write(mapOf("eventType" to type, "eventData" to data)))
        }
    }

    init {
        BotCookies.install()
        BotCookies.active = page.bot.account
        view = WebView()
        engine = view.engine
        val dir = File(dataRoot, sha(page.bot.account)).apply { mkdirs() }
        engine.userDataDirectory = dir
        engine.isJavaScriptEnabled = true
        engine.setCreatePopupHandler { _ ->
            // window.open / target=_blank: the system browser (a throwaway engine learns the URL).
            val probe = WebEngine()
            probe.locationProperty().addListener { _, _, u -> if (!u.isNullOrEmpty()) { onExternal(u); Platform.runLater { probe.load(null) } } }
            probe
        }
        engine.setOnAlert { e -> onAlert(e.data ?: "") }
        engine.setConfirmHandler { false }
        engine.setPromptHandler { null }
        engine.locationProperty().addListener { _, _, u ->
            if (u.isNullOrEmpty() || u == "about:blank") {
                origin = null
            } else if (!WebAppBridge.allowedUrl(u)) {
                blocked = u
                Platform.runLater { engine.loadWorker.cancel(); engine.loadContent("<html></html>") }
            } else {
                origin = WebAppBridge.origin(u)
            }
        }
        engine.loadWorker.stateProperty().addListener { _, _, st ->
            if (st == Worker.State.RUNNING || st == Worker.State.SUCCEEDED) inject()
        }
        view.addEventFilter(javafx.scene.input.MouseEvent.MOUSE_PRESSED) { page.bridge.userGesture() }
        view.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED) { page.bridge.userGesture() }
        view.heightProperty().addListener { _, _, h -> page.bridge.viewport(h.toFloat(), true, page.bridge.ui.value.expanded) }
        page.bridge.trustedOrigin = WebAppBridge.origin(page.url)
    }

    private val script = bridgeScript(platform)

    private fun inject() {
        val o = WebAppBridge.origin(engine.location) ?: return
        if (o != page.bridge.trustedOrigin) return // only the mini app's own top document gets the bridge
        try {
            val w = engine.executeScript("window") as JSObject
            w.setMember(WebAppNames.PROXY, proxy)
            engine.executeScript(script)
        } catch (_: Exception) {
        }
    }

    /** Runs a script in the page (any thread). */
    fun run(js: String) = Platform.runLater { runCatching { engine.executeScript(js) } }

    fun load() {
        if (!WebAppBridge.allowedUrl(page.url)) { blocked = page.url; return }
        engine.load(page.url)
    }

    /** A still picture of the page (for dialogs drawn over it, and screenshots). */
    fun snapshot(): java.awt.image.BufferedImage? = runCatching { SwingFXUtils.fromFXImage(view.snapshot(null, null), null) }.getOrNull()

    companion object {
        fun sha(s: String): String = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }.take(24)
    }
}

/** Where mini apps keep their per-bot web storage (next to the profile). */
fun miniAppDataRoot(profilePath: String): File = File(File(profilePath).absoluteFile.parentFile, "webapp")

/** The Compose view: the live page in a Swing panel, a picture of it while the app draws over it. */
@Composable
fun DesktopMiniAppWebView(page: MiniAppPage, covered: Boolean, modifier: Modifier, profilePath: String, openExternal: (String) -> Unit, setRunner: ((String) -> Unit) -> Unit) {
    var still by remember { mutableStateOf<ImageBitmap?>(null) }
    val holder = remember(page.bot.account, page.url, page.reloads) {
        Fx.start()
        val panel = JFXPanel()
        val app = Fx.onFx {
            val a = FxMiniApp(page, miniAppDataRoot(profilePath))
            a.onExternal = openExternal
            a.onAlert = { msg -> page.bridge.postEvent("web_app_open_popup", app.tree.shared.webapp.MiniJson.write(mapOf("title" to "", "message" to msg, "buttons" to listOf(mapOf("id" to "", "type" to "close"))))) }
            panel.scene = Scene(a.view)
            a.load()
            a
        }
        setRunner(app::run)
        panel to app
    }
    DisposableEffect(holder) {
        onDispose { setRunner {}; Platform.runLater { holder.second.engine.load(null) } }
    }
    LaunchedEffect(covered) {
        still = if (covered) Fx.onFx { holder.second.snapshot() }?.toComposeImageBitmap() else null
    }
    val s = still
    if (covered && s != null) Image(s, null, modifier, contentScale = ContentScale.FillBounds)
    else if (covered) Box(modifier)
    else SwingPanel(factory = { holder.first }, modifier = modifier)
}

/** The computer has no haptics, sensors or biometrics; downloads go to ~/Downloads. */
class DesktopMiniAppDevice : MiniAppDevice() {
    override val platform: String = "tdesktop"
    override fun download(url: String, fileName: String, done: (Boolean) -> Unit) {
        Thread {
            val ok = runCatching {
                require(url.startsWith("https://"))
                val dir = File(System.getProperty("user.home"), "Downloads").apply { mkdirs() }
                val safe = fileName.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]"), "_").take(120).ifEmpty { "download" }
                java.net.URI(url).toURL().openStream().use { input -> File(dir, safe).outputStream().use { input.copyTo(it) } }
            }.isSuccess
            done(ok)
        }.start()
    }
}
