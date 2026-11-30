package app.tree.shared.webapp

import app.tree.shared.AppModel
import app.tree.shared.Strings
import java.util.WeakHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.tree_ffi.Bot

/**
 * Opening mini apps (docs/BOTFATHER_SPEC.md 3.1) and the app's side of the
 * bridge's requests: the launch signed by the server, the page URL with the
 * launch parameters in its fragment (`#tgWebAppData=...`, as the official
 * script reads them), bots' answers sent "via @bot", sendData, storage,
 * permissions. The sheet is drawn by `apps/ui` (MiniAppSheet.kt), the page
 * by the platform's WebView.
 */

/** How a mini app was opened (BOTFATHER_SPEC 3.1). */
enum class LaunchKind(val wire: String) {
    MAIN("main"), KEYBOARD("keyboard"), INLINE_BUTTON("inline_button"), MENU("menu"),
    INLINE_MODE("inline_mode"), DIRECT("direct"), ATTACH("attach"), JOIN_REQUEST("join_request"), SETTINGS("settings"),
    /** A game (answerCallbackQuery `url`): a plain page in the sheet, no launch data (not signed). */
    GAME("game"),
}

/** A story to make from a mini app's media (shareToStory): the bytes, caption and link. */
class StoryDraft(val bytes: ByteArray, val mime: String, val caption: String)

/** What the platform adds to the bridge (haptics, sensors, biometrics, shortcuts, files). */
open class MiniAppDevice {
    /** `WebApp.platform`: "android" on phones; "tdesktop" on computers (the value pages expect). */
    open val platform: String = "unknown"
    open fun haptic(type: String, style: String?) {}
    open fun biometryType(): String? = null
    open fun biometryAuth(reason: String?, done: (Boolean) -> Unit) = done(false)
    open fun startSensor(kind: String, refreshMs: Long, absolute: Boolean, out: (Map<String, Any?>) -> Unit): Boolean = false
    open fun stopSensor(kind: String): Boolean = false
    open fun homeScreenStatus(bot: String): String = "unsupported"
    open fun addToHomeScreen(bot: String, name: String, link: String, done: (Boolean) -> Unit) = done(false)
    open fun download(url: String, fileName: String, done: (Boolean) -> Unit) = done(false)
    open fun hasLocation(): Boolean = false
    open fun location(done: (Triple<Double, Double, Int?>?) -> Unit) = done(null)
}

/** One open mini app. */
class MiniAppPage(
    val bot: Bot,
    val kind: LaunchKind,
    /** The chat it belongs to (answers and sendData go there), if any. */
    val group: String?,
    /** The keyboard button's text (sendData's button_text). */
    val buttonText: String?,
    /** The page with the launch parameters (load this). */
    val url: String,
    val initData: String,
    val queryId: String?,
    val bridge: WebAppBridge,
    /** `compact`, `fullsize` or `fullscreen` (BotFather Configure Mini App / link `mode`). */
    val mode: String,
    /** Bumped to reload the page (⋯ → Reload page). */
    val reloads: Int = 0,
)

/** The person's choice of chats for a shared message or a request (null: cancelled). */
class ChatPick(val title: String, val allow: (app.tree.shared.Chat) -> Boolean, val multiple: Boolean = false, val done: (List<String>?) -> Unit)

class MiniApps internal constructor(private val model: AppModel) {
    private val _page = MutableStateFlow<MiniAppPage?>(null)
    val page: StateFlow<MiniAppPage?> = _page
    private val _pick = MutableStateFlow<ChatPick?>(null)
    /** A chat picker the sheet must show (shareMessage, requestChat). */
    val pick: StateFlow<ChatPick?> = _pick
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var poll: Job? = null

    private val _collapsed = MutableStateFlow(false)
    /** The sheet is minimised to a bar (the person, or a story being made from it). */
    val collapsed: StateFlow<Boolean> = _collapsed
    fun collapse(on: Boolean) { _collapsed.value = on }
    private val _story = MutableStateFlow<StoryDraft?>(null)
    /** shareToStory's media, for the story editor (taken by the UI). */
    val story: StateFlow<StoryDraft?> = _story
    fun takeStory(): StoryDraft? = _story.value.also { _story.value = null }
    private var lastStoryMs = 0L

    /** Set by the UI: the page's JavaScript runner (the WebView), on its own thread. */
    @Volatile var runScript: (String) -> Unit = {}
    /** Set by the UI. */
    var openUrl: (String) -> Unit = {}
    var clipboard: () -> String? = { null }
    var device: MiniAppDevice = MiniAppDevice()
    /** Theme params of the current theme (WebAppTheme.params), set by the UI. */
    var theme: Map<String, String> = WebAppTheme.params(dark = false)
        set(v) { field = v; _page.value?.bridge?.setTheme(v) }

    /**
     * Opens bot [bot]'s mini app at [url] (https). [group]: the chat it is
     * opened from. The first launch of a bot shows the reference's
     * disclaimer first ([needsDisclaimer]).
     */
    suspend fun open(bot: Bot, url: String, kind: LaunchKind, group: String? = null, startParam: String? = null, buttonText: String? = null, mode: String? = null, joinQuery: String? = null): Boolean {
        if (!WebAppBridge.allowedUrl(url)) { model._state.update { it.copy(error = "the mini app URL must be https") }; return false }
        val st = model.state.value
        val (first, last) = st.name.trim().let { n -> n.substringBefore(' ') to n.substringAfter(' ', "").ifEmpty { null } }
        val lang = if (Strings.lang == app.tree.shared.Lang.KO) "ko" else "en"
        val info = model.callWebApp { it.webappLaunch(bot.account, kind.wire, group, startParam, first.ifEmpty { "Secretgram" }, last, null, lang, joinQuery) } ?: return false
        val bridge = WebAppBridge(bot.account, bot.name.ifEmpty { bot.username }, WebAppBridge.origin(url), actionsFor(bot), { js -> runScript(js) })
        bridge.setTheme(theme, notifyPage = false)
        val page = MiniAppPage(
            bot = bot, kind = kind, group = group, buttonText = buttonText,
            url = pageUrl(url, info.initData, theme, device.platform, startParam, kind),
            initData = info.initData, queryId = info.queryId, bridge = bridge,
            mode = mode ?: if (kind == LaunchKind.DIRECT || kind == LaunchKind.MAIN) (bot.mainAppMode ?: "fullsize") else "compact",
        )
        _collapsed.value = false
        _page.value = page
        if (info.queryId != null) startPolling(page)
        return true
    }

    /**
     * A game the bot answered a Play press with (answerCallbackQuery `url`):
     * shown in the sheet as the reference shows games, a page with no launch
     * data and none of the mini app methods that need one.
     */
    fun openGame(bot: Bot, url: String, group: String?): Boolean {
        if (!WebAppBridge.allowedUrl(url)) return false
        val bridge = WebAppBridge(bot.account, bot.name.ifEmpty { bot.username }, WebAppBridge.origin(url), actionsFor(bot), { js -> runScript(js) })
        bridge.setTheme(theme, notifyPage = false)
        _collapsed.value = false
        _page.value = MiniAppPage(bot, LaunchKind.GAME, group, null, url, "", null, bridge, "fullsize")
        return true
    }

    fun reload() { _page.update { it?.let { p -> MiniAppPage(p.bot, p.kind, p.group, p.buttonText, p.url, p.initData, p.queryId, p.bridge, p.mode, p.reloads + 1) } } }

    /** Closes the sheet (after the page's closing confirmation, if any). */
    fun close() {
        poll?.cancel(); poll = null
        _collapsed.value = false
        _page.value = null
        _pick.value = null
    }

    /** First launch of this bot on this device: the disclaimer (strings.xml:7391-7392). */
    // Kept in the app's own namespace of the bot ("<bot>#app"), which pages cannot address.
    fun needsDisclaimer(bot: String): Boolean = model.session?.let { runCatching { it.webappLocalGet(false, "$bot#app", "tos") }.getOrNull() } == null
    fun acceptDisclaimer(bot: String) { runCatching { model.session?.webappLocalSet(false, "$bot#app", "tos", "1") } }

    private fun startPolling(page: MiniAppPage) {
        poll?.cancel()
        poll = scope.launch {
            while (isActive && _page.value === page) {
                val answers = model.callWebApp { it.webappAnswers() }.orEmpty()
                for (a in answers) {
                    val g = a.group ?: page.group ?: continue
                    model.callWebApp { it.webappSendResult(g, a.bot, a.resultJson) }
                    // The reference closes the mini app once the bot answered.
                    withContext(Dispatchers.Default) { close() }
                }
                delay(1500)
            }
        }
    }

    private fun actionsFor(bot: Bot) = object : WebAppActions {
        val acct = bot.account
        fun bg(block: suspend () -> Unit) { scope.launch { block() } }
        override fun close() { this@MiniApps.close() }
        override fun openLink(url: String, tryInstantView: Boolean) = openUrl(url)
        override fun openInternalLink(pathFull: String) {
            // Our links: tree://app/<bot>/<short> opens that mini app; others go to the app's link handling.
            val p = pathFull.removePrefix("tree://")
            if (p.startsWith("app/")) bg { openLink("tree://$p") } else openUrl("tree://$p")
        }
        override fun switchInlineQuery(query: String, chatTypes: List<String>) {
            // Inline mode in the chat's input (BotKit), the sheet closes (reference onWebAppSwitchInlineQuery).
            model.botKit.setInput("@${bot.username} $query")
            this@MiniApps.close()
        }
        override fun sendData(data: String) {
            val g = _page.value?.group ?: return
            val text = _page.value?.buttonText ?: ""
            bg { model.callWebApp { it.webappSendData(g, acct, data, text) }; this@MiniApps.close() }
        }
        override fun clipboardText(): String? = clipboard()
        override fun haptic(type: String, style: String?) = device.haptic(type, style)
        override fun storage(secure: Boolean, op: String, key: String?, value: String?, done: (String?, String?) -> Unit) = bg {
            try {
                val s = model.session ?: return@bg done(null, "UNKNOWN_ERROR")
                withContext(Dispatchers.IO) {
                    when (op) {
                        "save" -> { s.webappLocalSet(secure, acct, key!!, value); done(null, null) }
                        "get" -> done(s.webappLocalGet(secure, acct, key!!), null)
                        "clear" -> { s.webappLocalClear(secure, acct); done(null, null) }
                        // One profile per device: no older account's storage to import (BotStorage.java:337-393).
                        "restore" -> done(null, "RESTORE_UNAVAILABLE")
                        else -> done(null, "UNKNOWN_ERROR")
                    }
                }
            } catch (e: uniffi.tree_ffi.TreeException) {
                done(null, (e as? uniffi.tree_ffi.TreeException.Usage)?.reason ?: "UNKNOWN_ERROR")
            }
        }
        override fun invokeCustom(method: String, params: Any?, done: (Any?, String?) -> Unit) = bg {
            @Suppress("UNCHECKED_CAST") val p = params as? Map<String, Any?> ?: emptyMap()
            val s = model.session ?: return@bg done(null, "UNKNOWN_ERROR")
            try {
                withContext(Dispatchers.IO) {
                    when (method) {
                        "saveStorageValue" -> { s.webappCloudSet(acct, p.optString("key") ?: "", p.optString("value") ?: ""); done(true, null) }
                        "getStorageValues" -> {
                            val keys = p.optList("keys")?.mapNotNull { it as? String }.orEmpty()
                            val vals = s.webappCloudGet(acct, keys)
                            done(keys.zip(vals).toMap(), null)
                        }
                        "deleteStorageValues" -> { s.webappCloudRemove(acct, p.optList("keys")?.mapNotNull { it as? String }.orEmpty()); done(true, null) }
                        "getStorageKeys" -> done(s.webappCloudKeys(acct), null)
                        else -> done(null, "METHOD_INVALID")
                    }
                }
            } catch (e: uniffi.tree_ffi.TreeException) {
                done(null, (e as? uniffi.tree_ffi.TreeException.Usage)?.reason ?: "UNKNOWN_ERROR")
            }
        }
        override fun writeAllowed(done: (Boolean) -> Unit) = bg { done(model.callWebApp { it.webappAccess(acct, null, null) }?.write == true) }
        override fun allowWrite(done: (Boolean) -> Unit) = bg { done(model.callWebApp { it.webappAccess(acct, true, null) }?.write == true) }
        override fun shareContact(done: (Boolean) -> Unit) = bg {
            val g = model.callWebApp { it.botChat(acct) }
            val st = model.state.value
            done(g != null && model.callWebApp { it.sendContact(g, st.account, st.name) } != null)
        }
        override fun biometryType(): String? = device.biometryType()
        override fun biometryAuth(reason: String?, done: (Boolean, String?) -> Unit) = device.biometryAuth(reason) { ok ->
            done(ok, if (ok) model.session?.let { runCatching { it.webappLocalGet(true, "$acct#app", "biometric_token") }.getOrNull() } else null)
        }
        override fun biometryUpdateToken(token: String, done: (Boolean) -> Unit) = bg {
            val s = model.session
            done(s != null && runCatching { s.webappLocalSet(true, "$acct#app", "biometric_token", token.ifEmpty { null }) }.isSuccess)
        }
        override fun biometryTokenSaved(): Boolean = model.session?.let { runCatching { it.webappLocalGet(true, "$acct#app", "biometric_token") }.getOrNull() } != null
        override fun deviceId(): String = model.session?.let { runCatching { it.webappLocalGet(false, "$acct#app", "device_id") }.getOrNull() } ?: newDeviceId()
        private fun newDeviceId(): String {
            val b = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
            val id = b.joinToString("") { "%02x".format(it) }
            runCatching { model.session?.webappLocalSet(false, "$acct#app", "device_id", id) }
            return id
        }
        override fun hasLocation(): Boolean = device.hasLocation()
        override fun location(done: (Map<String, Any?>) -> Unit) = device.location { l ->
            done(if (l == null) mapOf("available" to false) else mapOf("available" to true, "latitude" to l.first, "longitude" to l.second, "horizontal_accuracy" to l.third))
        }
        override fun startSensor(kind: String, refreshMs: Long, absolute: Boolean): Boolean =
            device.startSensor(kind, refreshMs, absolute) { v -> _page.value?.bridge?.sensor(kind, v) }
        override fun stopSensor(kind: String): Boolean = device.stopSensor(kind)
        override fun homeScreenStatus(): String = device.homeScreenStatus(acct)
        override fun addToHomeScreen(done: (Boolean) -> Unit) = device.addToHomeScreen(acct, bot.name.ifEmpty { bot.username }, "tree://app/${bot.username}", done)
        override fun emojiAccess(allow: Boolean, done: (Boolean) -> Unit) = bg { done(model.callWebApp { it.webappAccess(acct, null, allow) }?.emoji == true) }
        override fun emojiAccessGranted(): Boolean = false
        override fun setEmojiStatus(customEmojiId: String, duration: Long, done: (String?) -> Unit) = bg {
            val look = model.callWebApp { it.premiumLook() } ?: return@bg done("UNKNOWN_ERROR")
            val until = if (duration > 0) System.currentTimeMillis() / 1000 + duration else null
            val ok = model.setPremiumLook(look.copy(statusEmoji = customEmojiId, statusUntil = until))
            done(if (ok) null else "SERVER_ERROR")
        }
        override fun download(url: String, fileName: String) = device.download(url, fileName) {}
        override fun sharePrepared(id: String, done: (String?) -> Unit) = bg {
            val p = model.callWebApp { it.webappPrepared(acct, id) } ?: return@bg done("MESSAGE_EXPIRED")
            _pick.value = ChatPick(Strings.t("wa_share_with"), allow = { c -> c.id.isNotEmpty() }) { chosen ->
                _pick.value = null
                if (chosen.isNullOrEmpty()) { done("USER_DECLINED"); return@ChatPick }
                bg {
                    val sent = chosen.all { g -> model.callWebApp { it.webappSendResult(g, acct, p.resultJson) } != null }
                    done(if (sent) null else "UNKNOWN_ERROR")
                }
            }
        }
        override fun requestChat(reqId: String, done: (Boolean) -> Unit) = bg {
            val button = model.callWebApp { it.webappButton(acct, reqId) }?.let { MiniJson.obj(it) } ?: return@bg done(false)
            val g = model.callWebApp { it.botChat(acct) } ?: return@bg done(false)
            val users = button.optObj("request_users")
            val req = (users ?: button.optObj("request_chat") ?: button.optObj("request_managed_bot"))?.optDouble("request_id")?.toLong() ?: 0L
            val max = users?.optDouble("max_quantity")?.toInt() ?: 1
            _pick.value = ChatPick(Strings.t("wa_choose_chat"), allow = { c -> if (users != null) c.peer != null else c.peer == null }, multiple = max > 1) { chosen ->
                _pick.value = null
                if (chosen.isNullOrEmpty()) { done(false); return@ChatPick }
                bg {
                    val chats = model.state.value.chats.filter { it.id in chosen }
                    val ok = if (users != null) {
                        val list = chats.mapNotNull { c -> c.peer?.let { mapOf("account" to it, "name" to c.title) } }.take(max)
                        model.callWebApp { it.webappSendShared(g, acct, reqId, req, MiniJson.write(list), null) } != null
                    } else {
                        val c = chats.first()
                        model.callWebApp { it.webappSendShared(g, acct, reqId, req, "[]", MiniJson.write(mapOf("id" to c.id, "title" to c.title))) } != null
                    }
                    done(ok)
                }
            }
        }
        override fun shareToStory(mediaUrl: String, text: String?, link: String?) = bg {
            // BotWebViewContainer.java:2491-2620: the media (https) into the story editor, text as caption.
            val now = System.currentTimeMillis()
            if (now - lastStoryMs < 2000 || !mediaUrl.startsWith("https://")) return@bg
            lastStoryMs = now
            val got = withContext(Dispatchers.IO) { fetch(mediaUrl, 20L * 1024 * 1024) } ?: return@bg
            val caption = listOfNotNull(text?.takeIf { it.isNotBlank() }, link).joinToString("\n")
            _story.value = StoryDraft(got.first, got.second, caption)
            _collapsed.value = true
        }
        override fun serverless(name: String, input: Any?, done: (Any?, Map<String, Any?>?) -> Unit) = bg {
            val page = _page.value ?: return@bg done(null, mapOf("type" to "UNKNOWN_ERROR", "message" to "closed"))
            val r = withContext(Dispatchers.IO) { callServerless(page, name, input) }
            done(r.first, r.second)
        }
        override fun setFullscreen(on: Boolean): String? = null
    }

    /** `tree://app/<bot>/<short>[?startapp=x][&mode=compact]` (BotFather direct links) and `tree://app/<bot>` (main app). */
    suspend fun openLink(link: String): Boolean {
        val m = Regex("^tree://app/([A-Za-z0-9_]+)(?:/([A-Za-z0-9_]+))?/?(?:\\?(.*))?$").find(link.trim()) ?: return false
        val (user, short, query) = m.destructured
        val q = query.split('&').filter { it.contains('=') }.associate { it.substringBefore('=') to it.substringAfter('=') }
        val bot = model.callWebApp { it.findBot("@$user") } ?: return false
        if (short.isEmpty()) {
            val url = bot.mainAppUrl ?: return false
            return open(bot, url, LaunchKind.MAIN, startParam = q["startapp"], mode = q["mode"] ?: bot.mainAppMode)
        }
        val app = model.callWebApp { it.botApps(bot.account) }?.firstOrNull { it.kind == "app" && it.shortName == short } ?: return false
        return open(bot, app.url, LaunchKind.DIRECT, startParam = q["startapp"], mode = q["mode"])
    }

    /** GET of a media file (https, at most [max] bytes): bytes and type. */
    private fun fetch(url: String, max: Long): Pair<ByteArray, String>? = runCatching {
        val c = java.net.URI(url).toURL().openConnection() as java.net.HttpURLConnection
        c.instanceFollowRedirects = false
        c.connectTimeout = 15_000; c.readTimeout = 30_000
        c.inputStream.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            while (true) { val n = input.read(buf); if (n < 0) break; out.write(buf, 0, n); if (out.size() > max) return null }
            out.toByteArray() to (c.contentType ?: "application/octet-stream")
        }
    }.getOrNull()

    /**
     * Serverless.call: a POST to the bot owner's own server, at the mini
     * app's origin: `<origin>/serverless/<name>` with the JSON `{"input": ...}`
     * and the launch's initData in `X-Secretgram-Init-Data`, so the bot's
     * server checks who calls (initData signature) as the hosted product's
     * platform would. https only; the answer is `{"result": ...}` or an error
     * `{"error": {message, type, parameters}}` with any status.
     */
    internal fun callServerless(page: MiniAppPage, name: String, input: Any?): Pair<Any?, Map<String, Any?>?> {
        fun err(type: String, msg: String, status: Int = 0) = null to mapOf<String, Any?>("message" to msg, "type" to type, "status" to status, "parameters" to emptyMap<String, Any?>())
        if (!Regex("^[A-Za-z0-9_-]{1,64}$").matches(name)) return err("ENDPOINT_INVALID", "endpoint name")
        val origin = WebAppBridge.origin(page.url) ?: return err("UNKNOWN_ERROR", "no origin")
        if (!origin.startsWith("https://") && !WebAppBridge.allowedUrl(origin + "/")) return err("UNKNOWN_ERROR", "https only")
        return runCatching {
            val c = java.net.URI("$origin/serverless/$name").toURL().openConnection() as java.net.HttpURLConnection
            c.instanceFollowRedirects = false
            c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 15_000; c.readTimeout = 30_000
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("X-Secretgram-Init-Data", page.initData)
            c.outputStream.use { it.write(MiniJson.write(mapOf("input" to input)).toByteArray()) }
            val status = c.responseCode
            val body = (if (status < 400) c.inputStream else c.errorStream)?.use { s -> String(s.readBytes().let { if (it.size > 1024 * 1024) it.copyOf(1024 * 1024) else it }, Charsets.UTF_8) } ?: ""
            val v = MiniJson.obj(body)
            when {
                status < 400 && "result" in v -> v["result"] to null
                v.optObj("error") != null -> null to (v.optObj("error")!! + ("status" to status))
                status == 401 || status == 403 -> err("UNAUTHORIZED", "the bot's server refused", status)
                status == 404 -> err("ENDPOINT_NOT_FOUND", "no such endpoint", status)
                else -> err("ENDPOINT_ERROR", "the bot's server answered $status", status)
            }
        }.getOrElse { err("UNKNOWN_ERROR", it.message ?: "network") }
    }

    companion object {
        /** The page URL with the launch parameters in the fragment (webapps "Initializing Mini Apps"). */
        fun pageUrl(url: String, initData: String, theme: Map<String, String>, platform: String, startParam: String?, kind: LaunchKind): String {
            fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
            val frag = buildList {
                add("tgWebAppData=" + enc(initData))
                add("tgWebAppVersion=" + WebAppNames.VERSION)
                add("tgWebAppPlatform=" + enc(platform))
                add("tgWebAppThemeParams=" + enc(MiniJson.write(theme)))
                if (!startParam.isNullOrEmpty()) add("tgWebAppStartParam=" + enc(startParam))
            }.joinToString("&")
            var base = url.substringBefore('#')
            val oldFrag = url.substringAfter('#', "")
            // Direct link and main mini apps also get tgWebAppStartParam as a GET parameter (webapps).
            if (!startParam.isNullOrEmpty() && (kind == LaunchKind.DIRECT || kind == LaunchKind.MAIN)) {
                base += (if ('?' in base) "&" else "?") + "tgWebAppStartParam=" + enc(startParam)
            }
            return base + "#" + (if (oldFrag.isEmpty()) "" else "$oldFrag&") + frag
        }
    }
}

private val all = WeakHashMap<AppModel, MiniApps>()

/** The mini apps of this model (one sheet at a time). */
val AppModel.miniApps: MiniApps get() = synchronized(all) { all.getOrPut(this) { MiniApps(this) } }

/** [AppModel.call] for this package (it is internal to the shared module, same module). */
internal suspend fun <T> AppModel.callWebApp(block: (uniffi.tree_ffi.TreeSession) -> T): T? = call(block)
