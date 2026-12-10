package app.tree.shared.webapp

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * The mini app bridge, the app's half: the reference's event protocol
 * (`ui/web/BotWebViewContainer.java`), so pages written for the official
 * mini app script work unchanged.
 *
 * Page to app: `window.TelegramWebviewProxy.postEvent(eventType, eventData)`
 * (eventData a JSON string), delivered by the platform WebView as one
 * message `{"eventType", "eventData"}` ([onMessage]; reference
 * `BOT_WEB_MESSAGE_SHIM`, BotWebViewContainer.java:385-388).
 * App to page: `window.Telegram.WebView.receiveEvent(event, data)`
 * ([notify]; BotWebViewContainer.java:1245).
 *
 * Isolation (BOTFATHER_SPEC 7.2): messages are taken only from the trusted
 * origin of the current document (BotWebViewContainer.java:1500-1507);
 * methods that need a user gesture work only within 10 s of a tap
 * (`lastClickMs`, BotWebViewContainer.java:1641, 1977-1991, 2720); every
 * permission and popup is drawn by the app ([WebAppUi.dialog]).
 *
 * This class has no platform code: it is unit tested on the desktop JVM
 * (`WebAppBridgeTest`) and used as is by both apps.
 */
object WebAppNames {
    /**
     * The global the official script and pages use. Compatibility name only;
     * 변호사 확인 필요 (docs/BOTFATHER_SPEC.md 7.6): change it here alone.
     */
    const val COMPAT = "Telegram"
    /** Secretgram's own name for the same object (`window.Secretgram.WebApp`). */
    const val OWN = "Secretgram"
    /** The page's outgoing proxy object (BotWebViewContainer.java:386). */
    const val PROXY = "TelegramWebviewProxy"
    /** The message channel the platform WebView listens on (BotWebViewContainer.java:383). */
    const val CHANNEL = "TelegramWebviewProxyMessage"
    /**
     * `WebApp.version`: the newest Bot API version whose mini app features
     * this app implements (BOTFATHER_SPEC 6.3.6). 9.6: requestChat.
     */
    const val VERSION = "9.6"
}

/** MainButton / SecondaryButton (reference BotButtons.ButtonState). */
data class BottomButtonState(
    val visible: Boolean = false,
    val active: Boolean = true,
    val text: String = "",
    /** ARGB; null: the theme default (button_color / bottom bar). */
    val color: Int? = null,
    val textColor: Int? = null,
    val progress: Boolean = false,
    val shine: Boolean = false,
    /** Secondary only: left, right, top, bottom (BotWebViewContainer.java:2115). */
    val position: String = "left",
    val iconCustomEmojiId: String? = null,
)

data class PopupButton(val id: String, val text: String, val destructive: Boolean)

/** A dialog the app draws over the mini app (never the page). */
sealed class WebAppDialog {
    data class Popup(val title: String?, val message: String, val buttons: List<PopupButton>) : WebAppDialog()
    object WriteAccess : WebAppDialog()
    object Phone : WebAppDialog()
    data class Biometry(val reason: String?) : WebAppDialog()
    object EmojiAccess : WebAppDialog()
    data class EmojiStatus(val customEmojiId: String, val duration: Long) : WebAppDialog()
    object LocationAccess : WebAppDialog()
    data class Download(val url: String, val fileName: String) : WebAppDialog()
    data class QrScan(val text: String?) : WebAppDialog()
    data class ShareMessage(val id: String) : WebAppDialog()
    data class RequestChat(val reqId: String) : WebAppDialog()
    object CloseConfirm : WebAppDialog()
}

/** What the sheet shows, driven by the page. */
data class WebAppUi(
    val ready: Boolean = false,
    val expanded: Boolean = false,
    val fullscreen: Boolean = false,
    /** web_app_set_header_color: an explicit colour, or a theme key (bg_color / secondary_bg_color). */
    val headerColor: Int? = null,
    val headerColorKey: String? = null,
    val backgroundColor: Int? = null,
    val bottomBarColor: Int? = null,
    val main: BottomButtonState = BottomButtonState(text = "Continue"),
    val secondary: BottomButtonState = BottomButtonState(text = "Cancel"),
    val backVisible: Boolean = false,
    val settingsVisible: Boolean = false,
    val closingConfirmation: Boolean = false,
    val verticalSwipes: Boolean = true,
    val orientationLocked: Boolean = false,
    val dialog: WebAppDialog? = null,
    val closed: Boolean = false,
    val active: Boolean = true,
)

/** What the bridge asks of the app. Answers come back through the callbacks. */
interface WebAppActions {
    fun close() {}
    fun expand() {}
    fun openLink(url: String, tryInstantView: Boolean) {}
    fun openInternalLink(pathFull: String) {}
    fun switchInlineQuery(query: String, chatTypes: List<String>) {}
    fun sendData(data: String) {}
    fun clipboardText(): String? = null
    fun haptic(type: String, style: String?) {}
    /** DeviceStorage (`secure` false) / SecureStorage: op save, get, clear, restore. */
    fun storage(secure: Boolean, op: String, key: String?, value: String?, done: (value: String?, error: String?) -> Unit) = done(null, "UNSUPPORTED")
    /** web_app_invoke_custom_method (CloudStorage: saveStorageValue, getStorageValues, deleteStorageValues, getStorageKeys). */
    fun invokeCustom(method: String, params: Any?, done: (result: Any?, error: String?) -> Unit) = done(null, "METHOD_INVALID")
    /** requestWriteAccess: is it already allowed? */
    fun writeAllowed(done: (Boolean) -> Unit) = done(false)
    fun allowWrite(done: (Boolean) -> Unit) = done(false)
    /** requestContact: shares the person's contact card with the bot. */
    fun shareContact(done: (Boolean) -> Unit) = done(false)
    /** "finger", "face", "unknown", or null: no biometrics on this device. */
    fun biometryType(): String? = null
    fun biometryAuth(reason: String?, done: (ok: Boolean, token: String?) -> Unit) = done(false, null)
    fun biometryUpdateToken(token: String, done: (Boolean) -> Unit) = done(false)
    fun biometryTokenSaved(): Boolean = false
    fun deviceId(): String = ""
    fun openBotProfile() {}
    fun hasLocation(): Boolean = false
    fun location(done: (Map<String, Any?>) -> Unit) = done(mapOf("available" to false))
    fun startSensor(kind: String, refreshMs: Long, absolute: Boolean): Boolean = false
    fun stopSensor(kind: String): Boolean = false
    fun homeScreenStatus(): String = "unsupported"
    fun addToHomeScreen(done: (Boolean) -> Unit) = done(false)
    fun emojiAccess(allow: Boolean, done: (Boolean) -> Unit) = done(false)
    fun emojiAccessGranted(): Boolean = false
    fun setEmojiStatus(customEmojiId: String, duration: Long, done: (error: String?) -> Unit) = done("UNSUPPORTED")
    fun download(url: String, fileName: String) {}
    fun sharePrepared(id: String, done: (error: String?) -> Unit) = done("MESSAGE_EXPIRED")
    fun requestChat(reqId: String, done: (Boolean) -> Unit) = done(false)
    fun scanQr(text: String?) {}
    fun closeQr() {}
    fun hideKeyboard() {}
    /** null when done, else the error (fullscreen_failed). */
    fun setFullscreen(on: Boolean): String? = "UNSUPPORTED"
    fun lockOrientation(locked: Boolean) {}
    /** shareToStory: the media (https) into the story editor (`stories.rs`). */
    fun shareToStory(mediaUrl: String, text: String?, link: String?) {}
    /** Serverless.call: the bot owner's own endpoint `name` (MiniApps.callServerless); result or error object. */
    fun serverless(name: String, input: Any?, done: (Any?, Map<String, Any?>?) -> Unit) = done(null, mapOf("type" to "UNSUPPORTED", "message" to "no endpoint"))
}

class WebAppBridge(
    /** The bot's account id (storage namespaces). */
    val bot: String,
    /** The bot's display name, for permission texts. */
    val botName: String,
    /** Origin of the mini app (scheme://host[:port]); messages from others are dropped. */
    var trustedOrigin: String?,
    private val actions: WebAppActions,
    /** Runs a script in the page's top frame. */
    private val run: (String) -> Unit,
    private val now: () -> Long = { System.currentTimeMillis() },
) {
    private val _ui = MutableStateFlow(WebAppUi())
    val ui: StateFlow<WebAppUi> = _ui

    var themeParams: Map<String, String> = emptyMap()
        private set

    /** Last user tap on the mini app or its buttons (BotWebViewContainer.java:5225). */
    var lastClickMs = 0L
        private set

    private var lastDialogClosed = 0L
    private var dialogSequentialOpenTimes = 0
    private var lastDialogCooldownTime = 0L
    private var shownDialogsCount = 0
    private var lastDialogType = -1
    private var blockedDialogsUntil = 0L
    private var biometryRequested = false
    private var biometryGranted = false
    private var locationRequested = false
    private var locationGranted = false
    private var qrPending = false
    private var pendingRequestChat: String? = null

    /** Every event the page sent (newest last), for tests and diagnostics. */
    val received = ArrayDeque<String>()

    fun userGesture() { lastClickMs = now() }

    private fun gesture(): Boolean = now() - lastClickMs <= 10_000

    fun setTheme(params: Map<String, String>, notifyPage: Boolean = true) {
        themeParams = params
        if (notifyPage) notify("theme_changed", mapOf("theme_params" to params))
    }

    // ------------------------------------------------------------------
    // App to page

    /** `window.Telegram.WebView.receiveEvent(event, data)` (BotWebViewContainer.java:1245). */
    fun notify(event: String, data: Any?) {
        run("window.${WebAppNames.COMPAT}.WebView.receiveEvent(${MiniJson.quote(event)}, ${if (data == null) "null" else MiniJson.write(data)});")
    }

    private var lastViewport: Triple<Float, Boolean, Boolean>? = null

    fun viewport(heightDp: Float, stable: Boolean, expanded: Boolean) {
        lastViewport = Triple(heightDp, stable, expanded)
        _ui.update { it.copy(expanded = expanded) }
        notify("viewport_changed", mapOf("height" to heightDp, "is_state_stable" to stable, "is_expanded" to expanded))
    }

    private var safe = listOf(0f, 0f, 0f, 0f)
    private var contentTop = 0f

    /** safe_area_changed / content_safe_area_changed (BotWebViewContainer.java:3372-3393). */
    fun safeArea(left: Float, top: Float, right: Float, bottom: Float, contentTopDp: Float) {
        safe = listOf(left, top, right, bottom)
        contentTop = contentTopDp
        notify("safe_area_changed", mapOf("left" to left, "top" to top, "right" to right, "bottom" to bottom))
        notify("content_safe_area_changed", mapOf("left" to 0, "top" to contentTopDp, "right" to 0, "bottom" to 0))
    }

    /** The sheet is shown or minimised (`visibility_changed`, BotWebViewContainer.java:374, 1119). */
    fun visibility(visible: Boolean) {
        _ui.update { it.copy(active = visible) }
        notify("visibility_changed", mapOf("is_visible" to visible))
    }

    fun pressMain() { if (_ui.value.main.visible && _ui.value.main.active) { userGesture(); notify("main_button_pressed", null) } }
    fun pressSecondary() { if (_ui.value.secondary.visible && _ui.value.secondary.active) { userGesture(); notify("secondary_button_pressed", null) } }
    fun pressSettings() { userGesture(); notify("settings_button_pressed", null) }

    /** Back in the header: the page's BackButton if shown (true), else the app closes. */
    fun pressBack(): Boolean {
        if (!_ui.value.backVisible) return false
        notify("back_button_pressed", null)
        return true
    }

    /** The person tried to close: false when the closing confirmation is shown instead. */
    fun requestClose(): Boolean {
        if (_ui.value.closingConfirmation && _ui.value.dialog == null) {
            _ui.update { it.copy(dialog = WebAppDialog.CloseConfirm) }
            return false
        }
        _ui.update { it.copy(closed = true) }
        return true
    }

    // ------------------------------------------------------------------
    // Page to app

    /**
     * One message from the page's bridge channel. `sourceOrigin` is what the
     * WebView reports; `currentOrigin` the top document's origin now.
     */
    fun onMessage(sourceOrigin: String?, currentOrigin: String?, payload: String?) {
        if (payload == null || payload.length > 1024 * 1024) return // BotWebViewContainer.java:1512
        val t = trustedOrigin
        if (t == null || t != sourceOrigin || t != currentOrigin) return // :1500-1507
        val o = MiniJson.obj(payload)
        val type = o["eventType"] as? String ?: return
        if (type.isEmpty() || type.length > 128) return // :1517
        postEvent(type, o["eventData"] as? String)
    }

    /** Dispatches one event (BotWebViewContainer.java:1575-3205, same names and payloads). */
    fun postEvent(type: String, data: String?) {
        received.addLast(type)
        if (received.size > 200) received.removeFirst()
        val o = MiniJson.obj(data)
        when (type) {
            "web_app_ready" -> _ui.update { it.copy(ready = true) }
            "web_app_expand" -> { _ui.update { it.copy(expanded = true) }; actions.expand() }
            "web_app_close" -> { _ui.update { it.copy(closed = true) }; actions.close() }
            "web_app_request_viewport" -> lastViewport?.let { (h, st, ex) -> notify("viewport_changed", mapOf("height" to h, "is_state_stable" to st, "is_expanded" to ex)) }
            "web_app_request_theme" -> notify("theme_changed", mapOf("theme_params" to themeParams))
            "web_app_request_safe_area" -> notify("safe_area_changed", mapOf("left" to safe[0], "top" to safe[1], "right" to safe[2], "bottom" to safe[3]))
            "web_app_request_content_safe_area" -> notify("content_safe_area_changed", mapOf("left" to 0, "top" to contentTop, "right" to 0, "bottom" to 0))
            "web_app_setup_closing_behavior" -> _ui.update { it.copy(closingConfirmation = o.optBool("need_confirmation")) }
            "web_app_setup_swipe_behavior" -> _ui.update { it.copy(verticalSwipes = o.optBool("allow_vertical_swipe")) }
            "web_app_set_background_color" -> parseColor(o.optString("color", "#ffffff"))?.let { c -> _ui.update { it.copy(backgroundColor = c or 0xFF000000.toInt()) } }
            "web_app_set_header_color" -> {
                val c = o.optString("color")
                if (!c.isNullOrEmpty()) parseColor(c)?.takeIf { it != 0 }?.let { col -> _ui.update { it.copy(headerColor = col, headerColorKey = null) } }
                else when (val k = o.optString("color_key")) { "bg_color", "secondary_bg_color" -> _ui.update { it.copy(headerColor = null, headerColorKey = k) } }
            }
            "web_app_set_bottom_bar_color" -> {
                val c = o.optString("color")
                _ui.update { it.copy(bottomBarColor = if (c.isNullOrEmpty()) null else parseColor(c)) }
            }
            "web_app_setup_main_button" -> _ui.update { it.copy(main = button(o, it.main, secondary = false)) }
            "web_app_setup_secondary_button" -> _ui.update { it.copy(secondary = button(o, it.secondary, secondary = true)) }
            "web_app_setup_back_button" -> _ui.update { it.copy(backVisible = o.optBool("is_visible")) }
            "web_app_setup_settings_button" -> _ui.update { it.copy(settingsVisible = o.optBool("is_visible")) }
            "web_app_data_send" -> o.optString("data")?.let { actions.sendData(it) }
            "web_app_trigger_haptic_feedback" -> {
                val t = o.optString("type") ?: return
                actions.haptic(t, o.optString("impact_style") ?: o.optString("notification_type"))
            }
            "web_app_open_link" -> {
                // Only allowed protocols (MessagesController.webAppAllowedProtocols): http(s).
                val url = o.optString("url") ?: return
                val scheme = url.substringBefore(':', "").lowercase()
                if ((scheme == "https" || scheme == "http") && gesture()) {
                    lastClickMs = 0
                    actions.openLink(url, o.optBool("try_instant_view"))
                }
            }
            "web_app_open_tg_link" -> {
                val p = o.optString("path_full") ?: return
                if (gesture()) { lastClickMs = 0; actions.openInternalLink(p.removePrefix("/")) }
            }
            "web_app_switch_inline_query" -> {
                val q = o.optString("query") ?: return
                actions.switchInlineQuery(q, o.optList("chat_types")?.mapNotNull { it as? String }.orEmpty())
            }
            "web_app_read_text_from_clipboard" -> {
                val req = o.optString("req_id") ?: return
                val text = if (gesture()) actions.clipboardText() else null
                notify("clipboard_text_received", if (text == null) mapOf("req_id" to req) else mapOf("req_id" to req, "data" to text))
            }
            "web_app_open_popup" -> openPopup(o)
            "web_app_open_scan_qr_popup" -> if (!qrPending) { qrPending = true; _ui.update { it.copy(dialog = WebAppDialog.QrScan(o.optString("text"))) }; actions.scanQr(o.optString("text")) }
            "web_app_close_scan_qr_popup" -> if (qrPending) qrClosed()
            "web_app_open_invoice" -> {
                // Payments are not built (rule 5; ⛔ 정원 결정 필요 + 변호사 확인 필요).
                notify("invoice_closed", mapOf("slug" to (o.optString("slug") ?: ""), "status" to "failed"))
            }
            "web_app_request_write_access" -> {
                if (ignoreDialog(3)) { notify("write_access_requested", mapOf("status" to "cancelled")); return }
                actions.writeAllowed { allowed ->
                    if (allowed) notify("write_access_requested", mapOf("status" to "allowed"))
                    else showDialog(3, WebAppDialog.WriteAccess)
                }
            }
            "web_app_request_phone" -> {
                if (ignoreDialog(4)) { notify("phone_requested", mapOf("status" to "cancelled")); return }
                showDialog(4, WebAppDialog.Phone)
            }
            "web_app_invoke_custom_method" -> {
                val req = o.optString("req_id") ?: return
                val method = o.optString("method") ?: return
                if (method == "serverless.call") {
                    val prm = o.optObj("params") ?: emptyMap()
                    actions.serverless(prm.optString("name") ?: "", prm["input"]) { result, error ->
                        notify("custom_method_invoked", if (error != null) mapOf("req_id" to req, "error" to error) else mapOf("req_id" to req, "result" to result))
                    }
                    return
                }
                actions.invokeCustom(method, o["params"]) { result, error ->
                    notify("custom_method_invoked", if (error != null) mapOf("req_id" to req, "error" to error) else mapOf("req_id" to req, "result" to result))
                }
            }
            "web_app_biometry_get_info" -> biometryInfo()
            "web_app_biometry_request_access" -> {
                if (actions.biometryType() == null) { biometryInfo(); return }
                if (biometryRequested || biometryGranted) { biometryRequested = true; biometryInfo(); return }
                _ui.update { it.copy(dialog = WebAppDialog.Biometry(o.optString("reason"))) }
            }
            "web_app_biometry_request_auth" -> {
                if (!biometryGranted) { notify("biometry_auth_requested", mapOf("status" to "failed")); return }
                actions.biometryAuth(o.optString("reason")) { ok, token ->
                    notify("biometry_auth_requested", mapOf("status" to if (ok) "authorized" else "failed", "token" to token))
                }
            }
            "web_app_biometry_update_token" -> {
                val token = o.optString("token") ?: return
                if (!biometryGranted) { notify("biometry_token_updated", mapOf("status" to "failed")); return }
                actions.biometryUpdateToken(token) { ok -> notify("biometry_token_updated", mapOf("status" to if (!ok) "failed" else if (token.isEmpty()) "removed" else "updated")) }
            }
            "web_app_biometry_open_settings", "web_app_open_location_settings" -> if (gesture()) { lastClickMs = 0; actions.openBotProfile() }
            "web_app_request_fullscreen" -> {
                val err = actions.setFullscreen(true)
                if (err == null) { _ui.update { it.copy(fullscreen = true) }; notify("fullscreen_changed", mapOf("is_fullscreen" to true, "blur_enabled" to o.optBool("blur", true))) }
                else notify("fullscreen_failed", mapOf("error" to err))
            }
            "web_app_exit_fullscreen" -> {
                val err = actions.setFullscreen(false)
                if (err == null) { _ui.update { it.copy(fullscreen = false) }; notify("fullscreen_changed", mapOf("is_fullscreen" to false)) }
                else notify("fullscreen_failed", mapOf("error" to err))
            }
            "web_app_toggle_orientation_lock" -> { val l = o.optBool("locked"); _ui.update { it.copy(orientationLocked = l) }; actions.lockOrientation(l) }
            "web_app_start_accelerometer", "web_app_start_gyroscope", "web_app_start_device_orientation" -> {
                val kind = sensorKind(type)
                // refresh_rate clamped to 20..1000 ms (BotWebViewContainer.java:2654).
                val rate = (o.optDouble("refresh_rate")?.toLong() ?: 1000L).coerceIn(20L, 1000L)
                if (actions.startSensor(kind, rate, o.optBool("need_absolute"))) notify("${kind}_started", null)
                else notify("${kind}_failed", mapOf("error" to "UNSUPPORTED"))
            }
            "web_app_stop_accelerometer", "web_app_stop_gyroscope", "web_app_stop_device_orientation" -> {
                val kind = sensorKind(type)
                if (actions.stopSensor(kind)) notify("${kind}_stopped", null) else notify("${kind}_failed", mapOf("error" to "UNSUPPORTED"))
            }
            "web_app_add_to_home_screen" -> {
                if (!gesture()) return
                if (actions.homeScreenStatus() == "added") { notify("home_screen_added", null); return }
                actions.addToHomeScreen { ok -> if (ok) notify("home_screen_added", null) else notify("home_screen_failed", mapOf("error" to "UNSUPPORTED")) }
            }
            "web_app_check_home_screen" -> notify("home_screen_checked", mapOf("status" to actions.homeScreenStatus()))
            "web_app_set_emoji_status" -> {
                if (!gesture()) return
                val id = o.optString("custom_emoji_id")
                if (id.isNullOrEmpty()) { notify("emoji_status_failed", mapOf("error" to "SUGGESTED_EMOJI_INVALID")); return }
                _ui.update { it.copy(dialog = WebAppDialog.EmojiStatus(id, o.optDouble("duration")?.toLong() ?: 0L)) }
            }
            "web_app_request_emoji_status_access" -> {
                if (!gesture()) return
                if (actions.emojiAccessGranted()) notify("emoji_status_access_requested", mapOf("status" to "allowed"))
                else _ui.update { it.copy(dialog = WebAppDialog.EmojiAccess) }
            }
            "web_app_check_location" -> notify("location_checked", locationCheck())
            "web_app_request_location" -> {
                if (locationGranted) actions.location { notify("location_requested", it) }
                else if (!actions.hasLocation()) notify("location_requested", mapOf("available" to false))
                else _ui.update { it.copy(dialog = WebAppDialog.LocationAccess) }
            }
            "web_app_request_file_download" -> {
                if (!gesture()) return
                val url = o.optString("url"); val name = o.optString("file_name")
                if (url.isNullOrEmpty() || name.isNullOrEmpty() || !url.startsWith("https://")) { notify("file_download_requested", mapOf("status" to "cancelled")); return }
                _ui.update { it.copy(dialog = WebAppDialog.Download(url, name)) }
            }
            "web_app_send_prepared_message" -> {
                if (!gesture()) return
                val id = o.optString("id")
                if (id.isNullOrEmpty()) { notify("prepared_message_failed", mapOf("error" to "MESSAGE_EXPIRED")); return }
                _ui.update { it.copy(dialog = WebAppDialog.ShareMessage(id)) }
            }
            "web_app_request_chat" -> {
                val req = o.optString("req_id") ?: return
                pendingRequestChat = req
                _ui.update { it.copy(dialog = WebAppDialog.RequestChat(req)) }
            }
            "web_app_device_storage_save_key", "web_app_secure_storage_save_key" -> storage(type, o, "save")
            "web_app_device_storage_get_key", "web_app_secure_storage_get_key" -> storage(type, o, "get")
            "web_app_device_storage_clear", "web_app_secure_storage_clear" -> storage(type, o, "clear")
            "web_app_secure_storage_restore_key" -> storage(type, o, "restore")
            "web_app_hide_keyboard" -> actions.hideKeyboard()
            "web_app_share_to_story" -> {
                // BotWebViewContainer.java:2491-2500: after a tap only; the media into the story editor.
                if (!gesture()) return
                lastClickMs = 0
                val media = o.optString("media_url")?.takeIf { it.isNotEmpty() } ?: return
                actions.shareToStory(media, o.optString("text"), o.optObj("widget_link")?.optString("url"))
            }
            "web_app_allow_scroll", "web_app_verify_age", "iframe_ready", "iframe_will_reload" -> {}
            else -> {}
        }
    }

    private fun sensorKind(type: String) = when {
        type.endsWith("accelerometer") -> "accelerometer"
        type.endsWith("gyroscope") -> "gyroscope"
        else -> "device_orientation"
    }

    private fun button(o: Map<String, Any?>, last: BottomButtonState, secondary: Boolean): BottomButtonState {
        // BotWebViewContainer.java:2079-2132.
        val text = (o.optString("text") ?: last.text).trim()
        val visible = o.optBool("is_visible") && text.isNotEmpty()
        return BottomButtonState(
            visible = visible,
            active = o.optBool("is_active"),
            text = text,
            color = if (o.containsKey("color")) parseColor(o.optString("color")) ?: last.color else last.color,
            textColor = if (o.containsKey("text_color")) parseColor(o.optString("text_color")) ?: last.textColor else last.textColor,
            progress = o.optBool("is_progress_visible") && visible,
            shine = o.optBool("has_shine_effect") && visible,
            position = if (secondary) (o.optString("position") ?: last.position) else last.position,
            iconCustomEmojiId = o.optString("icon_custom_emoji_id")?.takeIf { it.all(Char::isDigit) && it.isNotEmpty() },
        )
    }

    private fun openPopup(o: Map<String, Any?>) {
        // BotWebViewContainer.java:1705-1823: one at a time; three within
        // 150 ms of each other start a 3 s cooldown; 1-3 buttons.
        if (_ui.value.dialog != null) return
        val t = now()
        if (t - lastDialogClosed <= 150) {
            dialogSequentialOpenTimes++
            if (dialogSequentialOpenTimes >= 3) { dialogSequentialOpenTimes = 0; lastDialogCooldownTime = t; return }
        }
        if (t - lastDialogCooldownTime <= 3000) return
        val message = o.optString("message") ?: return
        val buttons = o.optList("buttons")?.mapNotNull { b ->
            @Suppress("UNCHECKED_CAST") val m = b as? Map<String, Any?> ?: return@mapNotNull null
            val id = m.optString("id") ?: ""
            when (m.optString("type") ?: "default") {
                "ok" -> PopupButton(id, app.tree.shared.Strings.t("wa_ok"), false)
                "close" -> PopupButton(id, app.tree.shared.Strings.t("wa_close"), false)
                "cancel" -> PopupButton(id, app.tree.shared.Strings.t("wa_cancel"), false)
                "destructive" -> PopupButton(id, m.optString("text") ?: return@mapNotNull null, true)
                else -> PopupButton(id, m.optString("text") ?: return@mapNotNull null, false)
            }
        } ?: return
        if (buttons.isEmpty() || buttons.size > 3) return
        _ui.update { it.copy(dialog = WebAppDialog.Popup(o.optString("title"), message, buttons)) }
    }

    private fun ignoreDialog(type: Int): Boolean {
        // BotWebViewContainer.java:3449-3462.
        if (_ui.value.dialog != null) return true
        if (blockedDialogsUntil > 0 && now() < blockedDialogsUntil) return true
        if (lastDialogType == type && shownDialogsCount > 3) { blockedDialogsUntil = now() + 3000; shownDialogsCount = 0; return true }
        return false
    }

    private fun showDialog(type: Int, d: WebAppDialog) {
        if (ignoreDialog(type)) return
        _ui.update { it.copy(dialog = d) }
        if (lastDialogType != type) { lastDialogType = type; shownDialogsCount = 0; blockedDialogsUntil = 0 }
        shownDialogsCount++
    }

    private fun biometryInfo() {
        // BotBiometry.getStatus (BotBiometry.java:345-358).
        val type = actions.biometryType()
        val m = LinkedHashMap<String, Any?>()
        m["available"] = type != null
        if (type != null) m["type"] = type
        m["access_requested"] = biometryRequested
        m["access_granted"] = biometryGranted
        m["token_saved"] = actions.biometryTokenSaved()
        m["device_id"] = actions.deviceId()
        notify("biometry_info_received", m)
    }

    private fun locationCheck(): Map<String, Any?> {
        // BotLocation.checkObject (BotLocation.java:344-357).
        val m = LinkedHashMap<String, Any?>()
        m["available"] = actions.hasLocation()
        if (actions.hasLocation()) {
            m["access_requested"] = locationRequested
            if (locationRequested) m["access_granted"] = locationGranted
        }
        return m
    }

    private fun storage(type: String, o: Map<String, Any?>, op: String) {
        // BotWebViewContainer.java:3211-3370 (setStorageKey, getStorageKey, ...).
        val secure = type.startsWith("web_app_secure_storage")
        val prefix = if (secure) "secure_storage" else "device_storage"
        val req = o.optString("req_id") ?: return
        val fail = "${prefix}_failed"
        val key = o.optString("key")
        if (op != "clear" && key == null) { notify(fail, mapOf("req_id" to req, "error" to "KEY_INVALID")); return }
        actions.storage(secure, op, key, if (op == "save") o.optString("value") else null) { value, error ->
            if (error != null) { notify(fail, mapOf("req_id" to req, "error" to error)); return@storage }
            when (op) {
                "save" -> notify("${prefix}_key_saved", mapOf("req_id" to req))
                "get" -> notify("${prefix}_key_received", if (secure && value == null) mapOf("req_id" to req, "value" to null, "can_restore" to false) else mapOf("req_id" to req, "value" to value))
                "clear" -> notify("${prefix}_cleared", mapOf("req_id" to req))
                "restore" -> notify("${prefix}_key_restored", mapOf("req_id" to req, "value" to value))
            }
        }
    }

    // ------------------------------------------------------------------
    // The app's dialogs answer

    private fun closeDialog() {
        _ui.update { it.copy(dialog = null) }
        lastDialogClosed = now()
    }

    /** A popup button (or dismissal: `buttonId` null). */
    fun popupClosed(buttonId: String?) {
        closeDialog()
        if (buttonId != null) userGesture()
        notify("popup_closed", if (buttonId == null) emptyMap<String, Any?>() else mapOf("button_id" to buttonId))
    }

    /** A yes/no permission dialog was answered. */
    fun answer(dialog: WebAppDialog, yes: Boolean) {
        closeDialog()
        when (dialog) {
            WebAppDialog.WriteAccess -> if (yes) actions.allowWrite { ok -> notify("write_access_requested", mapOf("status" to if (ok) "allowed" else "cancelled")) }
                else notify("write_access_requested", mapOf("status" to "cancelled"))
            WebAppDialog.Phone -> if (yes) actions.shareContact { ok -> notify("phone_requested", mapOf("status" to if (ok) "sent" else "cancelled")) }
                else notify("phone_requested", mapOf("status" to "cancelled"))
            is WebAppDialog.Biometry -> {
                biometryRequested = true
                if (yes) actions.biometryAuth(null) { ok, _ -> if (ok) biometryGranted = true; biometryInfo() } else biometryInfo()
            }
            WebAppDialog.EmojiAccess -> actions.emojiAccess(yes) { ok -> notify("emoji_status_access_requested", mapOf("status" to if (yes && ok) "allowed" else "cancelled")) }
            is WebAppDialog.EmojiStatus -> if (yes) actions.setEmojiStatus(dialog.customEmojiId, dialog.duration) { err ->
                if (err == null) notify("emoji_status_set", null) else notify("emoji_status_failed", mapOf("error" to err))
            } else notify("emoji_status_failed", mapOf("error" to "USER_DECLINED"))
            WebAppDialog.LocationAccess -> {
                locationRequested = true
                locationGranted = yes
                if (yes) actions.location { notify("location_requested", it) } else notify("location_requested", mapOf("available" to false))
                notify("location_checked", locationCheck())
            }
            is WebAppDialog.Download -> if (yes) { actions.download(dialog.url, dialog.fileName); notify("file_download_requested", mapOf("status" to "downloading")) }
                else notify("file_download_requested", mapOf("status" to "cancelled"))
            is WebAppDialog.ShareMessage -> if (yes) actions.sharePrepared(dialog.id) { err ->
                if (err == null) notify("prepared_message_sent", null) else notify("prepared_message_failed", mapOf("error" to err))
            } else notify("prepared_message_failed", mapOf("error" to "USER_DECLINED"))
            is WebAppDialog.RequestChat -> if (yes) actions.requestChat(dialog.reqId) { ok ->
                notify(if (ok) "requested_chat_sent" else "requested_chat_failed", mapOf("req_id" to dialog.reqId))
            } else notify("requested_chat_failed", mapOf("req_id" to dialog.reqId))
            WebAppDialog.CloseConfirm -> if (yes) { _ui.update { it.copy(closed = true) }; actions.close() }
            is WebAppDialog.QrScan -> qrClosed()
            is WebAppDialog.Popup -> notify("popup_closed", emptyMap<String, Any?>())
        }
    }

    /** The QR scanner read a code (`qr_text_received`). */
    fun qrText(text: String) {
        userGesture()
        notify("qr_text_received", mapOf("data" to text))
    }

    private fun qrClosed() {
        qrPending = false
        if (_ui.value.dialog is WebAppDialog.QrScan) closeDialog()
        actions.closeQr()
        notify("scan_qr_popup_closed", null)
    }

    /** Sensor readings from the platform (accelerometer_changed, ...). */
    fun sensor(kind: String, values: Map<String, Any?>) = notify("${kind}_changed", values)

    companion object {
        /** `#RRGGBB` (or `#RGB`) to ARGB; null when malformed (Color.parseColor). */
        fun parseColor(s: String?): Int? {
            if (s == null || !s.startsWith("#")) return null
            val h = s.substring(1)
            val full = when (h.length) { 3 -> h.map { "$it$it" }.joinToString(""); 6, 8 -> h; else -> return null }
            val v = full.toLongOrNull(16) ?: return null
            return if (full.length == 6) (0xFF000000 or v).toInt() else v.toInt()
        }

        fun hex(c: Int): String = "#%02x%02x%02x".format((c shr 16) and 0xFF, (c shr 8) and 0xFF, c and 0xFF)

        /** An origin (scheme://host[:port], default ports dropped) as BotWebViewContainer.getOriginHost. */
        fun origin(url: String?): String? {
            if (url.isNullOrEmpty()) return null
            val m = Regex("^([A-Za-z][A-Za-z0-9+.-]*)://([^/?#:]+)(?::(\\d+))?").find(url) ?: return null
            val scheme = m.groupValues[1].lowercase()
            val host = m.groupValues[2].lowercase()
            val port = m.groupValues[3].toIntOrNull()
            val keep = port != null && !(scheme == "http" && port == 80) && !(scheme == "https" && port == 443)
            return "$scheme://$host" + if (keep) ":$port" else ""
        }

        /**
         * Pages a mini app may load (BOTFATHER_SPEC 7.2): https only; http
         * only to this machine (local development).
         */
        fun allowedUrl(url: String?): Boolean {
            val o = origin(url) ?: return false
            return o.startsWith("https://") || o == "http://localhost" || o.startsWith("http://localhost:") || o == "http://127.0.0.1" || o.startsWith("http://127.0.0.1:")
        }
    }
}
