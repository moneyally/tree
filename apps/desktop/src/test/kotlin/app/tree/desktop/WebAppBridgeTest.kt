package app.tree.desktop

import app.tree.shared.webapp.LaunchKind
import app.tree.shared.webapp.MiniApps
import app.tree.shared.webapp.MiniJson
import app.tree.shared.webapp.WebAppActions
import app.tree.shared.webapp.WebAppBridge
import app.tree.shared.webapp.WebAppDialog
import app.tree.shared.webapp.WebAppTheme
import app.tree.shared.webapp.miniApps
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The mini app bridge's event handling against the reference protocol
 * (ui/web/BotWebViewContainer.java): names, payloads, origin checks, user
 * gestures, popups and their limits, storage and custom methods, theme params.
 */
class WebAppBridgeTest {
    private val origin = "https://shop.example.com"
    private var clock = 1_000_000L
    private val scripts = mutableListOf<String>()
    private val calls = mutableListOf<String>()

    private val actions = object : WebAppActions {
        override fun close() { calls += "close" }
        override fun openLink(url: String, tryInstantView: Boolean) { calls += "link:$url" }
        override fun openInternalLink(pathFull: String) { calls += "tg:$pathFull" }
        override fun sendData(data: String) { calls += "data:$data" }
        override fun clipboardText(): String = "copied"
        override fun haptic(type: String, style: String?) { calls += "haptic:$type:$style" }
        override fun storage(secure: Boolean, op: String, key: String?, value: String?, done: (String?, String?) -> Unit) {
            calls += "storage:$secure:$op:$key:$value"
            when {
                op == "get" -> done(if (key == "k") "v" else null, null)
                op == "save" && key == "full" -> done(null, "QUOTA_EXCEEDED")
                else -> done(null, null)
            }
        }
        override fun invokeCustom(method: String, params: Any?, done: (Any?, String?) -> Unit) {
            calls += "custom:$method"
            if (method == "getStorageKeys") done(listOf("a", "b"), null) else done(null, "METHOD_INVALID")
        }
        override fun writeAllowed(done: (Boolean) -> Unit) = done(false)
        override fun allowWrite(done: (Boolean) -> Unit) { calls += "allowWrite"; done(true) }
        override fun shareToStory(mediaUrl: String, text: String?, link: String?) { calls += "story:$mediaUrl:$text:$link" }
        override fun serverless(name: String, input: Any?, done: (Any?, Map<String, Any?>?) -> Unit) {
            calls += "serverless:$name"
            if (name == "order") done(mapOf("ok" to true), null) else done(null, mapOf("type" to "ENDPOINT_NOT_FOUND"))
        }
    }

    private fun bridge() = WebAppBridge("bot1", "Shop", origin, actions, { scripts += it }, { clock })

    private fun post(b: WebAppBridge, type: String, data: Map<String, Any?>? = null, from: String = origin) =
        b.onMessage(from, from, MiniJson.write(mapOf("eventType" to type, "eventData" to data?.let { MiniJson.write(it) })))

    /** The last event the page got: name and data. */
    private fun last(): Pair<String, Map<String, Any?>> {
        val s = scripts.last()
        val m = Regex("""^window\.Telegram\.WebView\.receiveEvent\("([a-z_]+)", (.*)\);$""").find(s) ?: error("not an event: $s")
        return m.groupValues[1] to MiniJson.obj(m.groupValues[2])
    }

    @Test
    fun onlyTheMiniAppsOwnDocumentIsHeard() {
        val b = bridge()
        post(b, "web_app_ready", from = "https://evil.example.com")
        assertFalse(b.ui.value.ready, "another origin")
        b.onMessage(origin, "https://evil.example.com", """{"eventType":"web_app_ready"}""")
        assertFalse(b.ui.value.ready, "the top document moved to another origin")
        b.onMessage(origin, origin, """{"eventType":"${"x".repeat(129)}"}""")
        b.onMessage(origin, origin, "x".repeat(1024 * 1024 + 1))
        assertTrue(b.received.isEmpty())
        post(b, "web_app_ready")
        assertTrue(b.ui.value.ready)
    }

    @Test
    fun buttonsColoursAndHeader() {
        val b = bridge()
        post(b, "web_app_setup_main_button", mapOf("is_visible" to true, "is_active" to true, "text" to " Pay 10 ", "color" to "#ff0000", "text_color" to "#ffffff", "is_progress_visible" to false))
        val m = b.ui.value.main
        assertTrue(m.visible && m.active)
        assertEquals("Pay 10", m.text)
        assertEquals(0xFFFF0000.toInt(), m.color)
        // An empty text hides it (BotWebViewContainer.java:2083).
        post(b, "web_app_setup_main_button", mapOf("is_visible" to true, "text" to ""))
        assertFalse(b.ui.value.main.visible)
        post(b, "web_app_setup_secondary_button", mapOf("is_visible" to true, "is_active" to true, "text" to "Later", "position" to "top"))
        assertEquals("top", b.ui.value.secondary.position)
        post(b, "web_app_set_header_color", mapOf("color" to "#123456"))
        assertEquals(0xFF123456.toInt(), b.ui.value.headerColor)
        post(b, "web_app_set_header_color", mapOf("color_key" to "secondary_bg_color"))
        assertEquals("secondary_bg_color", b.ui.value.headerColorKey)
        assertNull(b.ui.value.headerColor)
        post(b, "web_app_set_background_color", mapOf("color" to "#abc"))
        assertEquals(0xFFAABBCC.toInt(), b.ui.value.backgroundColor)
        post(b, "web_app_set_bottom_bar_color", mapOf("color" to "#010203"))
        assertEquals(0xFF010203.toInt(), b.ui.value.bottomBarColor)
        post(b, "web_app_setup_back_button", mapOf("is_visible" to true))
        post(b, "web_app_setup_settings_button", mapOf("is_visible" to true))
        assertTrue(b.ui.value.backVisible && b.ui.value.settingsVisible)
        assertTrue(b.pressBack())
        assertEquals("back_button_pressed" to emptyMap(), last().first to emptyMap<String, Any?>())
        b.pressSettings()
        assertEquals("settings_button_pressed", last().first)
        post(b, "web_app_setup_main_button", mapOf("is_visible" to true, "is_active" to true, "text" to "Go"))
        b.pressMain()
        assertEquals("main_button_pressed", last().first)
        post(b, "web_app_setup_main_button", mapOf("is_visible" to true, "is_active" to false, "text" to "Go"))
        scripts.clear(); b.pressMain()
        assertTrue(scripts.isEmpty(), "an inactive button does nothing")
    }

    @Test
    fun popupsAndTheirLimits() {
        val b = bridge()
        post(b, "web_app_open_popup", mapOf("title" to "T", "message" to "M", "buttons" to listOf(mapOf("id" to "a", "type" to "ok"), mapOf("id" to "d", "type" to "destructive", "text" to "Delete"))))
        val d = assertIs<WebAppDialog.Popup>(b.ui.value.dialog)
        assertEquals(listOf("OK", "Delete"), d.buttons.map { it.text }.let { listOf(if (it[0] == "확인") "OK" else it[0], it[1]) })
        assertTrue(d.buttons[1].destructive)
        // One at a time.
        post(b, "web_app_open_popup", mapOf("message" to "other", "buttons" to listOf(mapOf("id" to "x", "type" to "close"))))
        assertEquals("M", (b.ui.value.dialog as WebAppDialog.Popup).message)
        b.popupClosed("d")
        assertEquals("popup_closed" to mapOf<String, Any?>("button_id" to "d"), last())
        // Four buttons: refused (:1739).
        post(b, "web_app_open_popup", mapOf("message" to "m", "buttons" to List(4) { mapOf("id" to "$it", "type" to "close") }))
        assertNull(b.ui.value.dialog)
        // Three popups each within 150 ms of the last closing: a 3 s cooldown (:1709-1721).
        repeat(3) {
            clock += 100
            post(b, "web_app_open_popup", mapOf("message" to "spam", "buttons" to listOf(mapOf("id" to "", "type" to "close"))))
            if (b.ui.value.dialog != null) b.popupClosed(null)
        }
        clock += 100
        post(b, "web_app_open_popup", mapOf("message" to "spam", "buttons" to listOf(mapOf("id" to "", "type" to "close"))))
        assertNull(b.ui.value.dialog, "cooling down")
        clock += 3100
        post(b, "web_app_open_popup", mapOf("message" to "later", "buttons" to listOf(mapOf("id" to "", "type" to "close"))))
        assertEquals("later", (b.ui.value.dialog as WebAppDialog.Popup).message)
        b.popupClosed(null)
        assertEquals("popup_closed" to emptyMap<String, Any?>(), last())
    }

    @Test
    fun userGesturesGateLinksAndClipboard() {
        val b = bridge()
        post(b, "web_app_open_link", mapOf("url" to "https://example.org/"))
        assertTrue(calls.none { it.startsWith("link:") }, "no tap: nothing opens")
        b.userGesture()
        post(b, "web_app_open_link", mapOf("url" to "javascript:alert(1)"))
        post(b, "web_app_open_link", mapOf("url" to "https://example.org/"))
        assertEquals(listOf("link:https://example.org/"), calls.filter { it.startsWith("link:") })
        post(b, "web_app_open_link", mapOf("url" to "https://example.org/2"))
        assertEquals(1, calls.count { it.startsWith("link:") }, "one open per tap (lastClickMs = 0)")
        post(b, "web_app_read_text_from_clipboard", mapOf("req_id" to "r1"))
        assertEquals("clipboard_text_received" to mapOf<String, Any?>("req_id" to "r1"), last(), "no tap: no text")
        b.userGesture()
        post(b, "web_app_read_text_from_clipboard", mapOf("req_id" to "r2"))
        assertEquals(mapOf<String, Any?>("req_id" to "r2", "data" to "copied"), last().second)
        clock += 11_000
        post(b, "web_app_read_text_from_clipboard", mapOf("req_id" to "r3"))
        assertEquals(mapOf<String, Any?>("req_id" to "r3"), last().second, "a tap counts 10 s")
        b.userGesture()
        post(b, "web_app_open_tg_link", mapOf("path_full" to "/app/shop_bot/menu"))
        assertTrue("tg:app/shop_bot/menu" in calls)
    }

    @Test
    fun storageCustomMethodsAndPermissions() {
        val b = bridge()
        post(b, "web_app_device_storage_save_key", mapOf("req_id" to "1", "key" to "k", "value" to "v"))
        assertEquals("device_storage_key_saved" to mapOf<String, Any?>("req_id" to "1"), last())
        post(b, "web_app_device_storage_get_key", mapOf("req_id" to "2", "key" to "k"))
        assertEquals("device_storage_key_received" to mapOf<String, Any?>("req_id" to "2", "value" to "v"), last())
        post(b, "web_app_secure_storage_get_key", mapOf("req_id" to "3", "key" to "none"))
        assertEquals("secure_storage_key_received" to mapOf<String, Any?>("req_id" to "3", "value" to null, "can_restore" to false), last())
        post(b, "web_app_secure_storage_save_key", mapOf("req_id" to "4", "key" to "full", "value" to "x"))
        assertEquals("secure_storage_failed" to mapOf<String, Any?>("req_id" to "4", "error" to "QUOTA_EXCEEDED"), last())
        post(b, "web_app_device_storage_clear", mapOf("req_id" to "5"))
        assertEquals("device_storage_cleared", last().first)
        assertTrue("storage:true:save:full:x" in calls)
        post(b, "web_app_invoke_custom_method", mapOf("req_id" to "6", "method" to "getStorageKeys", "params" to emptyMap<String, Any?>()))
        assertEquals("custom_method_invoked" to mapOf<String, Any?>("req_id" to "6", "result" to listOf("a", "b")), last())
        post(b, "web_app_invoke_custom_method", mapOf("req_id" to "7", "method" to "nope", "params" to emptyMap<String, Any?>()))
        assertEquals(mapOf<String, Any?>("req_id" to "7", "error" to "METHOD_INVALID"), last().second)
        // Write access: the app's own dialog, then allowed.
        post(b, "web_app_request_write_access")
        assertEquals(WebAppDialog.WriteAccess, b.ui.value.dialog)
        b.answer(WebAppDialog.WriteAccess, true)
        assertEquals("write_access_requested" to mapOf<String, Any?>("status" to "allowed"), last())
        // Payments are not built: invoices fail at once.
        post(b, "web_app_open_invoice", mapOf("slug" to "abc"))
        assertEquals("invoice_closed" to mapOf<String, Any?>("slug" to "abc", "status" to "failed"), last())
        // Sensors without hardware: *_failed UNSUPPORTED; haptics reach the device.
        post(b, "web_app_start_gyroscope", mapOf("refresh_rate" to 5))
        assertEquals("gyroscope_failed" to mapOf<String, Any?>("error" to "UNSUPPORTED"), last())
        post(b, "web_app_trigger_haptic_feedback", mapOf("type" to "impact", "impact_style" to "light"))
        assertTrue("haptic:impact:light" in calls)
        post(b, "web_app_data_send", mapOf("data" to "x"))
        assertTrue("data:x" in calls)
        post(b, "web_app_check_home_screen")
        assertEquals("home_screen_checked" to mapOf<String, Any?>("status" to "unsupported"), last())
        post(b, "web_app_biometry_get_info")
        assertEquals(false, last().second["available"])
    }

    @Test
    fun storiesAndServerless() {
        val b = bridge()
        post(b, "web_app_share_to_story", mapOf("media_url" to "https://cdn.example/p.jpg", "text" to "Hi", "widget_link" to mapOf("url" to "https://x.example", "name" to "X")))
        assertTrue(calls.none { it.startsWith("story:") }, "a tap first (BotWebViewContainer.java:2492)")
        b.userGesture()
        post(b, "web_app_share_to_story", mapOf("media_url" to "https://cdn.example/p.jpg", "text" to "Hi", "widget_link" to mapOf("url" to "https://x.example", "name" to "X")))
        assertTrue("story:https://cdn.example/p.jpg:Hi:https://x.example" in calls)
        post(b, "web_app_invoke_custom_method", mapOf("req_id" to "s1", "method" to "serverless.call", "params" to mapOf("name" to "order", "input" to mapOf("n" to 2))))
        assertEquals("custom_method_invoked" to mapOf<String, Any?>("req_id" to "s1", "result" to mapOf("ok" to true)), last())
        post(b, "web_app_invoke_custom_method", mapOf("req_id" to "s2", "method" to "serverless.call", "params" to mapOf("name" to "nope")))
        assertEquals(mapOf<String, Any?>("type" to "ENDPOINT_NOT_FOUND"), last().second["error"])
    }

    @Test
    fun serverlessCallsTheBotOwnersServer() {
        val seen = mutableListOf<String>()
        val srv = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        srv.createContext("/serverless/") { ex ->
            seen += ex.requestURI.path + "|" + ex.requestHeaders.getFirst("X-Secretgram-Init-Data") + "|" + ex.requestBody.readBytes().toString(Charsets.UTF_8)
            val (code, body) = if (ex.requestURI.path.endsWith("/order")) 200 to """{"result":{"total":7}}""" else 404 to "{}"
            ex.sendResponseHeaders(code, body.length.toLong()); ex.responseBody.use { it.write(body.toByteArray()) }
        }
        srv.start()
        try {
            val url = "http://127.0.0.1:${srv.address.port}/app"
            val bot = uniffi.tree_ffi.Bot(account = "b", username = "x_bot", description = "", commands = emptyList(), privacyMode = true, joinGroups = true, inline = false, directory = false, name = "X",
                about = "", userpic = null, descriptionPic = null, inlinePlaceholder = "", inlineGeo = false, inlineFeedback = 0u, menuType = "default", menuText = null, menuUrl = null, mainAppUrl = null, mainAppMode = null, settings = emptyList())
            val page = app.tree.shared.webapp.MiniAppPage(bot, LaunchKind.MAIN, null, null, url, "query_id=Q&signature=s", null, bridge(), "fullsize")
            val ma = app.tree.shared.AppModel(kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default)).miniApps
            val (r, e) = ma.callServerless(page, "order", mapOf("n" to 2))
            assertEquals(mapOf<String, Any?>("total" to 7.0), r)
            assertNull(e)
            assertEquals("/serverless/order|query_id=Q&signature=s|{\"input\":{\"n\":2}}", seen.single())
            val (r2, e2) = ma.callServerless(page, "missing", null)
            assertNull(r2)
            assertEquals("ENDPOINT_NOT_FOUND", e2?.get("type"))
            assertEquals("ENDPOINT_INVALID", ma.callServerless(page, "../x", null).second?.get("type"), "names stay one path segment")
        } finally {
            srv.stop(0)
        }
    }

    @Test
    fun closingConfirmationAndClose() {
        val b = bridge()
        post(b, "web_app_setup_closing_behavior", mapOf("need_confirmation" to true))
        assertFalse(b.requestClose())
        assertEquals(WebAppDialog.CloseConfirm, b.ui.value.dialog)
        b.answer(WebAppDialog.CloseConfirm, true)
        assertTrue(b.ui.value.closed && "close" in calls)
        val c = bridge()
        post(c, "web_app_close", emptyMap())
        assertTrue(c.ui.value.closed)
    }

    @Test
    fun themeParamsAsTheReference() {
        val day = WebAppTheme.params(dark = false)
        val night = WebAppTheme.params(dark = true)
        assertEquals(15, day.size)
        assertEquals(listOf("bg_color", "section_bg_color", "secondary_bg_color", "text_color", "hint_color"), day.keys.take(5))
        assertEquals("#FFFFFF", day["bg_color"])
        assertEquals("#1A1D21", day["text_color"])
        assertEquals("#229AF0", day["button_color"])
        assertEquals("#F1F1F3", day["bottom_bar_bg_color"])
        assertEquals("#1E1E1E", night["bg_color"])
        assertEquals("#181819", night["section_bg_color"])
        // windowBackgroundWhiteGrayText2 has alpha at night: blended over the background.
        assertEquals("#7E7E7F", night["subtitle_text_color"])
        val b = bridge()
        b.setTheme(night)
        assertEquals("theme_changed", last().first)
        @Suppress("UNCHECKED_CAST")
        assertEquals("#1E1E1E", (last().second["theme_params"] as Map<String, Any?>)["bg_color"])
    }

    @Test
    fun pageUrlCarriesTheLaunch() {
        val u = MiniApps.pageUrl("https://shop.example.com/app?x=1#top", "query_id=Q&user=%7B%7D&auth_date=1&signature=s", WebAppTheme.params(false), "tdesktop", "promo", LaunchKind.DIRECT)
        assertTrue(u.startsWith("https://shop.example.com/app?x=1&tgWebAppStartParam=promo#top&tgWebAppData="), u)
        val frag = u.substringAfter('#').split('&').associate { it.substringBefore('=') to java.net.URLDecoder.decode(it.substringAfter('='), "UTF-8") }
        assertEquals("query_id=Q&user=%7B%7D&auth_date=1&signature=s", frag["tgWebAppData"])
        assertEquals("9.6", frag["tgWebAppVersion"])
        assertEquals("tdesktop", frag["tgWebAppPlatform"])
        assertEquals("#FFFFFF", MiniJson.obj(frag["tgWebAppThemeParams"])["bg_color"])
        assertTrue(WebAppBridge.allowedUrl("https://a.example/") && WebAppBridge.allowedUrl("http://127.0.0.1:8080/x"))
        for (bad in listOf("http://a.example/", "file:///etc/passwd", "data:text/html,x", "javascript:1", "tree://app/x", "jar:file:/x!/y"))
            assertFalse(WebAppBridge.allowedUrl(bad), bad)
        assertEquals("https://a.example", WebAppBridge.origin("https://A.example:443/p?q#f"))
        assertEquals("http://localhost:8080", WebAppBridge.origin("http://localhost:8080/"))
    }

    @Test
    fun jsonRoundTrip() {
        val v = mapOf("a" to listOf(1L, 2.5, true, null, "x\"y\n</script>"), "b" to mapOf("c" to "한글"))
        val s = MiniJson.write(v)
        assertFalse("</script>" in s)
        assertEquals(MiniJson.write(MiniJson.parse(s)), s)
        assertNull(MiniJson.parseOrNull("{bad"))
    }
}
