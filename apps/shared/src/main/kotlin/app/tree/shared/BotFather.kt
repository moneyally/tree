package app.tree.shared

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import uniffi.tree_ffi.BotAppInfo
import uniffi.tree_ffi.BotEdit
import uniffi.tree_ffi.MyBot
import uniffi.tree_ffi.NewStickerItem

/**
 * @BotFather: the app's own helper, talked to like a bot, for making and
 * running bots, mini apps, games and sticker packs. Its commands, their
 * order and their steps follow the reference's @BotFather
 * (docs/BOTFATHER_SPEC.md 2 and 6.2): pick a bot from reply buttons, then
 * answer one question at a time; /mybots is an inline-button menu edited
 * in place (2.6). Our own extras (/setdirectory, sticker packs) come after.
 *
 * It runs inside the app on this device: nothing typed here goes to any
 * server except the calls it makes on the person's behalf, so a bot token
 * it hands out is seen by nobody else. The server reserves the name, so no
 * real bot can pass for it. The conversation lives only in memory.
 */
class BotFather internal constructor(private val model: AppModel) {
    /** An inline button under a message: pressing it edits that message ([press]). */
    data class Btn(val text: String, val data: String)

    /**
     * One line of the conversation. `buttons`: reply buttons (tapping one
     * sends its text); `inline`: rows of inline buttons; `secret`: a token or
     * link, shown with a copy button.
     */
    data class Line(
        val fromBot: Boolean,
        val text: String,
        val at: Long,
        val buttons: List<String> = emptyList(),
        val secret: String? = null,
        val id: Long = 0,
        val inline: List<List<Btn>> = emptyList(),
    )

    private val _lines = MutableStateFlow<List<Line>>(emptyList())
    val lines: StateFlow<List<Line>> = _lines.asStateFlow()
    private var nextId = 1L

    /** What the next plain text (or picture) answers, or null. */
    private var waiting: Step? = null
    /** The command being answered, for /cancel's wording. */
    private var active: String? = null

    /** Draft of a new mini app or game. */
    private data class Draft(val kind: String, val title: String = "", val description: String = "", val photo: String? = null, val gif: String? = null, val url: String = "")

    private sealed interface Step {
        data object NewBotName : Step
        data class NewBotUsername(val name: String) : Step
        /** Waiting for "@bot" from the reply buttons, then runs [cmd] for it. */
        data class ChooseBot(val cmd: String) : Step
        /** A text field: name, about, description, commands, placeholder, domain. */
        data class Field(val bot: MyBot, val field: String) : Step
        /** A picture: userpic, description_pic. */
        data class Picture(val bot: MyBot, val field: String) : Step
        /** Enable / Disable (and other fixed answers) for [what]. */
        data class Choice(val bot: MyBot, val what: String) : Step
        data class MenuUrl(val bot: MyBot) : Step
        data class MenuText(val bot: MyBot, val url: String) : Step
        data class MainAppUrl(val bot: MyBot) : Step
        data class ConfirmDelete(val bot: MyBot) : Step
        data class TransferTo(val bot: MyBot) : Step
        data class TransferConfirm(val bot: MyBot, val to: String) : Step
        /** Making a mini app or game: [stage] is the field asked for now. */
        data class NewApp(val bot: MyBot, val draft: Draft, val stage: String) : Step
        /** Waiting for "@bot/short_name" from the reply buttons. */
        data class ChooseApp(val cmd: String, val kind: String) : Step
        data class AppField(val bot: MyBot, val app: BotAppInfo, val field: String) : Step
        data class ConfirmDeleteApp(val bot: MyBot, val app: BotAppInfo) : Step
        data object PackTitle : Step
        data class PackItems(val title: String, val items: List<NewStickerItem>) : Step
        data class PackEmoji(val title: String, val items: List<NewStickerItem>, val image: ByteArray, val mime: String) : Step
        data object InstallLink : Step
    }

    private fun now() = System.currentTimeMillis() / 1000
    private fun me(text: String) = _lines.update { it + Line(false, text, now(), id = nextId++) }
    private fun say(text: String, buttons: List<String> = emptyList(), secret: String? = null, inline: List<List<Btn>> = emptyList()) =
        _lines.update { it + Line(true, text, now(), buttons, secret, nextId++, inline) }
    /** Edits a message in place, as the reference's /mybots menu does. */
    private fun edit(id: Long, text: String, inline: List<List<Btn>>) =
        _lines.update { l -> l.map { if (it.id == id) it.copy(text = text, inline = inline) else it } }
    private fun s(key: String, vararg args: String): String = args.fold(Strings.t(key)) { acc, a -> acc.replaceFirst("%s", a) }
    private fun at(b: MyBot) = "@" + b.bot.username

    /** The first lines, when the chat opens empty. */
    fun greet() {
        if (_lines.value.isNotEmpty()) return
        say(Strings.t("botfather_hello"), listOf("/newbot", "/mybots", "/newapp", "/help"))
    }

    /** Sections of /help in the reference's order, then ours (design rule 4). */
    private fun sections(): List<Pair<String, List<String>>> = listOf(
        "" to listOf("/newbot", "/mybots"),
        "g_sec_edit" to listOf("/setname", "/setdescription", "/setabouttext", "/setuserpic", "/setcommands", "/deletebot", "/setdomain"),
        "g_sec_settings" to listOf("/token", "/revoke", "/setinline", "/setinlinegeo", "/setinlinefeedback", "/setjoingroups", "/setprivacy", "/setmenubutton", "/setattach"),
        "g_sec_apps" to listOf("/newapp", "/myapps", "/listapps", "/editapp", "/deleteapp"),
        "g_sec_games" to listOf("/newgame", "/mygames", "/listgames", "/editgame", "/deletegame"),
        "g_sec_ours" to listOf("/setdirectory", "/newpack", "/addpack", "/mypacks", "/delpack", "/cancel"),
    )

    /** Commands for the "/" menu: command and what it does. */
    fun commands(): List<Pair<String, String>> = sections().flatMap { it.second }.map { it to Strings.t("g_cmd_" + it.removePrefix("/")) } +
        ("/help" to Strings.t("g_cmd_help"))

    private fun help(): String = buildString {
        append(Strings.t("g_help_intro"))
        for ((head, cmds) in sections()) {
            append("\n\n")
            if (head.isNotEmpty()) append(Strings.t(head)).append('\n')
            append(cmds.joinToString("\n") { "$it - " + Strings.t("g_cmd_" + it.removePrefix("/")) })
        }
    }

    /** The person sent [raw]. */
    suspend fun send(raw: String) {
        val text = raw.trim()
        if (text.isEmpty()) return
        me(text)
        val w = waiting
        // /empty answers a question (clear or skip); /publish finishes the pack being made.
        if (text.startsWith("/") && text != "/empty" && !text.lowercase().startsWith("/publish")) {
            val cmd = text.substringBefore(' ').lowercase()
            if (cmd == "/cancel") { cancel(); return }
            waiting = null
            command(text); return
        }
        if (text.lowercase().startsWith("/publish")) { publish(); return }
        when (w) {
            null -> say(Strings.t("g_unknown"), listOf("/help"))
            else -> answer(w, text)
        }
    }

    private fun cancel() {
        val c = active
        waiting = null
        active = null
        if (c == null) say(Strings.t("g_nothing_to_cancel")) else say(s("g_cancelled", c))
    }

    private suspend fun answer(w: Step, text: String) {
        val empty = text == "/empty"
        when (w) {
            Step.NewBotName -> { waiting = Step.NewBotUsername(text.take(64)); say(Strings.t("g_newbot_username")) }
            is Step.NewBotUsername -> newBot(w.name, text)
            is Step.ChooseBot -> {
                val b = bots().firstOrNull { it.bot.username.equals(text.removePrefix("@"), true) }
                if (b == null) say(Strings.t("g_no_such_bot"), bots().map { at(it) }) else { waiting = null; forBot(w.cmd, b) }
            }
            is Step.Field -> field(w.bot, w.field, text, empty)
            is Step.Picture -> if (empty) { waiting = null; finish(model.editBot(w.bot.bot.account, pictureEdit(w.field, "")), okKey(w.field)) }
                else say(Strings.t("g_send_photo"))
            is Step.Choice -> choice(w.bot, w.what, text)
            is Step.MenuUrl -> {
                if (empty) { waiting = null; finish(model.editBot(w.bot.bot.account, BotEdit(menuType = "commands")), "g_ok_menu") }
                else if (!isHttps(text)) say(Strings.t("g_bad_url"))
                else { waiting = Step.MenuText(w.bot, text); say(Strings.t("g_ask_menu_text")) }
            }
            is Step.MenuText -> { waiting = null; finish(model.editBot(w.bot.bot.account, BotEdit(menuType = "web_app", menuText = text, menuUrl = w.url)), "g_ok_menu") }
            is Step.MainAppUrl -> {
                if (empty) { waiting = null; finish(model.editBot(w.bot.bot.account, BotEdit(clearMainApp = true)), "g_ok_main_app") }
                else if (!isHttps(text)) say(Strings.t("g_bad_url"))
                else { waiting = null; finish(model.editBot(w.bot.bot.account, BotEdit(mainAppUrl = text, mainAppMode = w.bot.bot.mainAppMode ?: "fullsize")), "g_ok_main_app") }
            }
            is Step.ConfirmDelete -> {
                waiting = null
                if (text == Strings.t("g_sure_phrase")) finish(model.deleteBot(w.bot.bot.account), "g_deleted") else say(Strings.t("g_not_deleted"))
            }
            is Step.TransferTo -> { waiting = Step.TransferConfirm(w.bot, text.removePrefix("@")); say(s("g_transfer_confirm", at(w.bot), "@" + text.removePrefix("@")), listOf(Strings.t("g_sure_phrase"))) }
            is Step.TransferConfirm -> {
                waiting = null
                if (text != Strings.t("g_sure_phrase")) { say(Strings.t("g_not_transferred")); return }
                if (model.transferBot(w.bot.bot.account, w.to)) say(s("g_transferred", at(w.bot), "@" + w.to)) else failed()
            }
            is Step.NewApp -> newAppStep(w, text, empty)
            is Step.ChooseApp -> {
                val (name, short) = text.removePrefix("@").split('/', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
                val b = bots().firstOrNull { it.bot.username.equals(name, true) }
                val app = b?.let { model.botApps(it.bot.account).firstOrNull { a -> a.kind == w.kind && a.shortName == short } }
                if (b == null || app == null) { say(Strings.t(if (w.kind == "game") "g_no_such_game" else "g_no_such_app")); return }
                waiting = null
                forApp(w.cmd, b, app)
            }
            is Step.AppField -> appField(w, text, empty)
            is Step.ConfirmDeleteApp -> {
                waiting = null
                if (text == Strings.t("g_sure_phrase")) finish(model.deleteBotApp(w.bot.bot.account, w.app.kind, w.app.shortName), if (w.app.kind == "game") "g_game_deleted" else "g_app_deleted")
                else say(Strings.t("g_not_deleted"))
            }
            Step.PackTitle -> { waiting = Step.PackItems(text.take(64), emptyList()); say(Strings.t("g_pack_send_image")) }
            is Step.PackItems -> say(Strings.t("g_pack_send_image"), listOf("/publish", "/cancel"))
            is Step.PackEmoji -> {
                val items = w.items + NewStickerItem("s${w.items.size + 1}", text.take(8), w.mime, w.image)
                waiting = Step.PackItems(w.title, items)
                say(Strings.t("g_pack_added").replace("%d", items.size.toString()), listOf("/publish"))
            }
            Step.InstallLink -> { waiting = null; done(model.rich.installPack(text), "g_pack_installed") }
        }
    }

    /** The person sent a picture: a bot photo, an app's photo or GIF, or a sticker. */
    suspend fun sendImage(bytes: ByteArray, mime: String) {
        _lines.update { it + Line(false, "🖼", now(), id = nextId++) }
        when (val w = waiting) {
            is Step.Picture -> {
                val ref = model.uploadBotPicture(bytes) ?: return failed()
                waiting = null
                finish(model.editBot(w.bot.bot.account, pictureEdit(w.field, ref)), okKey(w.field))
            }
            is Step.NewApp -> if (w.stage == "photo" || w.stage == "gif") {
                val ref = model.uploadBotPicture(bytes) ?: return failed()
                newAppStep(w, ref, false)
            } else say(Strings.t("g_image_unexpected"))
            is Step.AppField -> if (w.field == "photo" || w.field == "gif") appField(w, model.uploadBotPicture(bytes) ?: return failed(), false)
                else say(Strings.t("g_image_unexpected"))
            is Step.PackItems -> {
                if (w.items.size >= 120) { say(Strings.t("g_pack_full"), listOf("/publish")); return }
                waiting = Step.PackEmoji(w.title, w.items, bytes, mime)
                say(Strings.t("g_pack_emoji"))
            }
            else -> say(Strings.t("g_image_unexpected"), listOf("/help"))
        }
    }

    private fun pictureEdit(field: String, ref: String) = if (field == "userpic") BotEdit(userpic = ref) else BotEdit(descriptionPic = ref)

    private fun okKey(field: String) = "g_ok_$field"

    private fun failed() = say(Strings.t("g_failed") + (model.state.value.error?.let { "\n$it" } ?: "")).also { model.clearMessages() }

    /** "Success! … /help", or what went wrong. */
    private fun finish(ok: Boolean, key: String) { active = null; if (ok) say(Strings.t(key) + "\n/help") else failed() }

    private fun done(ok: Boolean, key: String) = if (ok) say(Strings.t(key), listOf("/mybots")) else failed()

    private fun isHttps(u: String) = u.startsWith("https://") && u.length > 8 && ' ' !in u

    private suspend fun bots(): List<MyBot> {
        model.loadBots()
        return model.state.value.bots.mine
    }

    private suspend fun command(text: String) {
        val cmd = text.substringBefore(' ').lowercase()
        val arg = text.substringAfter(' ', "").trim()
        active = cmd
        when (cmd) {
            "/start", "/help" -> { active = null; say(help()) }
            "/newbot" -> { waiting = Step.NewBotName; say(Strings.t("g_newbot_name")) }
            "/mybots" -> { active = null; myBots() }
            "/newpack" -> { waiting = Step.PackTitle; say(Strings.t("g_pack_title")) }
            "/addpack" -> if (arg.isNotBlank()) done(model.rich.installPack(arg), "g_pack_installed") else { waiting = Step.InstallLink; say(Strings.t("g_ask_link")) }
            "/mypacks" -> {
                active = null
                val packs = model.rich.state.value.packs
                if (packs.isEmpty()) say(Strings.t("g_no_packs"), listOf("/newpack", "/addpack"))
                else say(packs.joinToString("\n") { "${it.title} · ${it.items.size}" }, packs.map { "/delpack ${it.title}" })
            }
            "/delpack" -> {
                active = null
                val p = model.rich.state.value.packs.firstOrNull { it.title == arg }
                if (p == null) say(Strings.t("g_no_such_pack"), listOf("/mypacks")) else done(model.rich.removePack(p.id), "g_pack_removed")
            }
            "/myapps", "/editapp", "/deleteapp" -> chooseApp(cmd, "app")
            "/mygames", "/editgame", "/deletegame" -> chooseApp(cmd, "game")
            in botCommands -> {
                val list = bots()
                if (list.isEmpty()) { active = null; say(Strings.t("g_no_bots"), listOf("/newbot")); return }
                val named = arg.removePrefix("@")
                if (named.isNotEmpty()) {
                    val b = list.firstOrNull { it.bot.username.equals(named, true) } ?: return say(Strings.t("g_no_such_bot"))
                    forBot(cmd, b); return
                }
                // As the reference: choose from reply buttons, even with one bot.
                waiting = Step.ChooseBot(cmd)
                say(Strings.t("g_choose_" + cmd.removePrefix("/")), list.map { at(it) })
            }
            else -> { active = null; say(Strings.t("g_unknown"), listOf("/help")) }
        }
    }

    private val botCommands = setOf(
        "/setname", "/setdescription", "/setabouttext", "/setuserpic", "/setcommands", "/deletebot", "/setdomain",
        "/token", "/revoke", "/setinline", "/setinlinegeo", "/setinlinefeedback", "/setjoingroups", "/setprivacy", "/setmenubutton", "/setattach",
        "/newapp", "/listapps", "/newgame", "/listgames", "/setdirectory",
    )

    /** Runs a bot command once its bot is known. */
    private suspend fun forBot(cmd: String, b: MyBot) {
        val enable = listOf(Strings.t("g_enable"), Strings.t("g_disable"))
        when (cmd) {
            "/setname" -> ask(Step.Field(b, "name"), "g_ask_name")
            "/setdescription" -> ask(Step.Field(b, "description"), "g_ask_description")
            "/setabouttext" -> ask(Step.Field(b, "about"), "g_ask_about")
            "/setuserpic" -> ask(Step.Picture(b, "userpic"), "g_ask_userpic")
            "/setcommands" -> ask(Step.Field(b, "commands"), "g_ask_commands")
            "/setdomain" -> ask(Step.Field(b, "domain"), "g_ask_domain")
            "/deletebot" -> { waiting = Step.ConfirmDelete(b); say(s("g_confirm_delete", at(b), Strings.t("g_sure_phrase"))) }
            "/token" -> {
                active = null
                if (model.rotateBotToken(b.bot.account)) {
                    val tok = model.state.value.bots.token?.second
                    model.dismissToken()
                    say(s("g_token", at(b)), secret = tok)
                } else failed()
            }
            "/revoke" -> { active = null; done(model.revokeBotToken(b.bot.account), "g_revoked") }
            "/setinline" -> ask(Step.Field(b, "inline_placeholder"), if (b.bot.inline) "g_ask_placeholder_on" else "g_ask_placeholder", b.bot.inlinePlaceholder)
            "/setinlinegeo" -> { waiting = Step.Choice(b, "geo"); say(s("g_ask_geo", status(b.bot.inlineGeo)), enable) }
            "/setinlinefeedback" -> { waiting = Step.Choice(b, "feedback"); say(Strings.t("g_ask_feedback"), feedbackChoices()) }
            "/setjoingroups" -> { waiting = Step.Choice(b, "groups"); say(s("g_ask_groups", status(b.bot.joinGroups)), enable) }
            "/setprivacy" -> { waiting = Step.Choice(b, "privacy"); say(s("g_ask_privacy", status(b.bot.privacyMode)), enable) }
            "/setdirectory" -> { waiting = Step.Choice(b, "directory"); say(s("g_ask_directory", status(b.bot.directory)), enable) }
            "/setmenubutton" -> { waiting = Step.MenuUrl(b); say(Strings.t("g_ask_menu_url")) }
            "/setattach" -> {
                // The attachment menu opens the bot's main mini app (Configure Mini App first).
                if (b.bot.mainAppUrl == null) { active = null; say(Strings.t("g_attach_need_app")) }
                else { waiting = Step.Choice(b, "attach"); say(s("g_ask_attach", status("attach_menu" in b.bot.settings)), enable) }
            }
            "/newapp" -> { waiting = Step.NewApp(b, Draft("app"), "title"); say(Strings.t("g_app_title")) }
            "/newgame" -> { waiting = Step.NewApp(b, Draft("game"), "title"); say(Strings.t("g_game_title")) }
            "/listapps", "/listgames" -> {
                active = null
                val kind = if (cmd == "/listapps") "app" else "game"
                val apps = model.botApps(b.bot.account).filter { it.kind == kind }
                if (apps.isEmpty()) say(Strings.t(if (kind == "game") "g_no_games" else "g_no_apps"), listOf(if (kind == "game") "/newgame" else "/newapp"))
                else say(apps.joinToString("\n") { "${it.title} — " + link(b, it) })
            }
        }
    }

    private fun ask(step: Step, key: String, vararg args: String) { waiting = step; say(s(key, *args)) }

    private fun status(on: Boolean) = Strings.t(if (on) "g_status_on" else "g_status_off")

    private fun feedbackChoices() = listOf(Strings.t("g_feedback_off"), "1/1", "1/10", "1/100", "1/1000")

    private suspend fun field(b: MyBot, f: String, text: String, empty: Boolean) {
        val acct = b.bot.account
        val v = if (empty) "" else text
        val ok = when (f) {
            "name" -> model.editBot(acct, BotEdit(name = v.take(64)))
            "about" -> model.editBot(acct, BotEdit(about = v))
            "description" -> model.editBot(acct, BotEdit(description = v))
            "commands" -> model.editBot(acct, BotEdit(commands = if (empty) emptyList() else parseBotCommands(text)))
            "domain" -> model.editBot(acct, BotEdit(domain = v))
            // A placeholder turns inline mode on; /empty turns it off.
            "inline_placeholder" -> model.editBot(acct, BotEdit(inlinePlaceholder = v)) && model.setBotFeature(acct, "bot.inline", !empty)
            else -> false
        }
        if (!ok) { failed(); return }   // ask again: the server said why
        waiting = null
        finish(true, "g_ok_$f")
    }

    private suspend fun choice(b: MyBot, what: String, text: String) {
        val acct = b.bot.account
        if (what == "feedback") {
            val n = when (text) { Strings.t("g_feedback_off") -> 0u; "1/1" -> 1u; "1/10" -> 10u; "1/100" -> 100u; "1/1000" -> 1000u; else -> null }
                ?: return say(Strings.t("g_ask_feedback"), feedbackChoices())
            waiting = null
            finish(model.editBot(acct, BotEdit(inlineFeedback = n)), "g_ok_inline")
            return
        }
        val on = when (text) { Strings.t("g_enable") -> true; Strings.t("g_disable") -> false; else -> null }
            ?: return say(Strings.t("g_enable_or_disable"), listOf(Strings.t("g_enable"), Strings.t("g_disable")))
        waiting = null
        active = null
        val ok = when (what) {
            "geo" -> model.editBot(acct, BotEdit(inlineGeo = on))
            "attach" -> model.editBot(acct, BotEdit(settingsOn = if (on) listOf("attach_menu") else emptyList(), settingsOff = if (on) emptyList() else listOf("attach_menu")))
            "groups" -> model.setBotFeature(acct, "bot.join_groups", on)
            "privacy" -> model.setBotFeature(acct, "bot.privacy_mode", on)
            else -> model.setBotFeature(acct, "bot.directory", on)
        }
        if (!ok) failed() else say(if (what == "geo") Strings.t("g_ok_inline") + "\n/help" else s("g_new_status", status(on)) + "\n/help")
    }

    // --- mini apps and games ---

    private fun link(b: MyBot, a: BotAppInfo) = "tree://app/${b.bot.username}/${a.shortName}"

    private suspend fun newAppStep(w: Step.NewApp, text: String, empty: Boolean) {
        val game = w.draft.kind == "game"
        val d = w.draft
        when (w.stage) {
            "title" -> { waiting = w.copy(draft = d.copy(title = text.take(64)), stage = "description"); say(Strings.t("g_app_description")) }
            "description" -> { waiting = w.copy(draft = d.copy(description = text), stage = "photo"); say(Strings.t("g_app_photo")) }
            "photo" -> if (empty) say(Strings.t("g_app_photo")) else {
                waiting = w.copy(draft = d.copy(photo = text), stage = "gif"); say(Strings.t("g_app_gif"))
            }
            "gif" -> {
                val next = d.copy(gif = if (empty) null else text)
                if (game) { waiting = w.copy(draft = next, stage = "short"); say(Strings.t("g_game_short")) }
                else { waiting = w.copy(draft = next, stage = "url"); say(Strings.t("g_app_url")) }
            }
            "url" -> if (!isHttps(text)) say(Strings.t("g_bad_url")) else { waiting = w.copy(draft = d.copy(url = text), stage = "short"); say(Strings.t("g_app_short")) }
            "short" -> {
                if (!Regex("^[A-Za-z0-9_]{3,30}$").matches(text)) { say(Strings.t("g_bad_short")); return }
                val app = BotAppInfo(d.kind, text, d.title, d.description, d.photo, d.gif, d.url)
                if (model.botApps(w.bot.bot.account).any { it.kind == d.kind && it.shortName == text }) { say(Strings.t("g_short_taken")); return }
                if (!model.putBotApp(w.bot.bot.account, app)) { failed(); return }
                waiting = null
                active = null
                say(Strings.t(if (game) "g_game_done" else "g_app_done"), secret = link(w.bot, app))
            }
        }
    }

    private suspend fun chooseApp(cmd: String, kind: String) {
        val all = bots().flatMap { b -> model.botApps(b.bot.account).filter { it.kind == kind }.map { b to it } }
        if (all.isEmpty()) { active = null; say(Strings.t(if (kind == "game") "g_no_games" else "g_no_apps"), listOf(if (kind == "game") "/newgame" else "/newapp")); return }
        waiting = Step.ChooseApp(cmd, kind)
        say(Strings.t(if (kind == "game") "g_choose_game" else "g_choose_app"), all.map { (b, a) -> "@${b.bot.username}/${a.shortName}" })
    }

    private suspend fun forApp(cmd: String, b: MyBot, a: BotAppInfo) {
        if (cmd == "/deleteapp" || cmd == "/deletegame") {
            waiting = Step.ConfirmDeleteApp(b, a)
            say(s("g_confirm_delete", a.title, Strings.t("g_sure_phrase")))
            return
        }
        active = null
        say(appText(b, a), inline = appMenu(b, a))
    }

    private fun appText(b: MyBot, a: BotAppInfo) = s("g_app_menu", a.title, link(b, a))

    private fun appMenu(b: MyBot, a: BotAppInfo): List<List<Btn>> {
        val k = "${b.bot.account}:${a.kind}:${a.shortName}"
        val rows = mutableListOf(
            listOf(Btn(Strings.t("g_m_edit_title"), "af:title:$k"), Btn(Strings.t("g_m_edit_desc"), "af:description:$k")),
            listOf(Btn(Strings.t("g_m_edit_photo"), "af:photo:$k"), Btn(Strings.t("g_m_edit_gif"), "af:gif:$k")),
        )
        if (a.kind == "app") rows += listOf(Btn(Strings.t("g_m_edit_link"), "af:url:$k"))
        rows += listOf(Btn(Strings.t(if (a.kind == "game") "g_m_delete_game" else "g_m_delete_app"), "adel:$k"))
        return rows
    }

    private suspend fun appField(w: Step.AppField, text: String, empty: Boolean) {
        val a = w.app
        val next = when (w.field) {
            "title" -> a.copy(title = text.take(64))
            "description" -> a.copy(description = if (empty) "" else text)
            "photo" -> if (empty) return say(Strings.t("g_app_photo")) else a.copy(photo = text)
            "gif" -> a.copy(gif = if (empty) null else text)
            else -> if (!isHttps(text)) return say(Strings.t("g_bad_url")) else a.copy(url = text)
        }
        if (!model.putBotApp(w.bot.bot.account, next)) { failed(); return }
        waiting = null
        finish(true, if (a.kind == "game") "g_ok_game" else "g_ok_app")
    }

    // --- /mybots: the inline menu (docs/BOTFATHER_SPEC.md 2.6) ---

    private suspend fun myBots() {
        val list = bots()
        if (list.isEmpty()) { say(Strings.t("g_no_bots"), listOf("/newbot")); return }
        say(Strings.t("g_choose_from_list"), inline = botsList(list))
    }

    private fun botsList(list: List<MyBot>) = list.map { at(it) }.chunked(2).mapIndexed { i, row -> row.mapIndexed { j, n -> Btn(n, "bot:" + list[i * 2 + j].bot.account) } }

    private fun botMenu(b: MyBot): List<List<Btn>> {
        val a = b.bot.account
        return listOf(
            listOf(Btn(Strings.t("g_m_token"), "tok:$a"), Btn(Strings.t("g_m_edit_bot"), "edit:$a")),
            listOf(Btn(Strings.t("g_m_settings"), "set:$a"), Btn(Strings.t("g_m_payments"), "pay:$a")),
            listOf(Btn(Strings.t("g_m_transfer"), "xfer:$a"), Btn(Strings.t("g_m_delete"), "del:$a")),
            listOf(Btn(Strings.t("g_m_back_list"), "list")),
        )
    }

    private fun botText(b: MyBot) = s("g_here_it_is", b.bot.name, at(b))

    /** An inline button of message [id] was pressed. */
    suspend fun press(id: Long, data: String) {
        val parts = data.split(':')
        val what = parts[0]
        if (what == "list") {
            val list = bots()
            edit(id, Strings.t("g_choose_from_list"), botsList(list)); return
        }
        // The bot's account is the second field, or the third for these.
        val acct = parts.getOrNull(if (what in setOf("f", "af", "rg", "rt")) 2 else 1) ?: return
        val b = bots().firstOrNull { it.bot.account == acct } ?: return say(Strings.t("g_no_such_bot"))
        val back = listOf(Btn(Strings.t("g_m_back_bot"), "bot:${b.bot.account}"))
        val backSet = listOf(Btn(Strings.t("g_m_back_settings"), "set:${b.bot.account}"))
        when (what) {
            "bot" -> edit(id, botText(b), botMenu(b))
            "tok" -> edit(id, s("g_token_menu", at(b), Strings.t(if (b.tokenActive) "g_token_on" else "g_token_off")),
                listOf(listOf(Btn(Strings.t("g_m_new_token"), "rot:$acct"), Btn(Strings.t("g_m_revoke"), "rev:$acct")), back))
            "rot" -> forBot("/token", b)
            "rev" -> { model.revokeBotToken(acct); edit(id, s("g_token_menu", at(b), Strings.t("g_token_off")), listOf(back)) }
            "edit" -> edit(id, s("g_edit_menu", at(b), b.bot.name, b.bot.about.ifEmpty { "—" }, b.bot.description.ifEmpty { "—" },
                b.bot.commands.joinToString(", ") { "/" + it.command }.ifEmpty { "—" }), listOf(
                listOf(Btn(Strings.t("g_m_edit_name"), "f:setname:$acct"), Btn(Strings.t("g_m_edit_about"), "f:setabouttext:$acct")),
                listOf(Btn(Strings.t("g_m_edit_description"), "f:setdescription:$acct"), Btn(Strings.t("g_m_edit_description_pic"), "dp:$acct")),
                listOf(Btn(Strings.t("g_m_edit_botpic"), "f:setuserpic:$acct"), Btn(Strings.t("g_m_edit_commands"), "f:setcommands:$acct")),
                back,
            ))
            "dp" -> ask(Step.Picture(b, "description_pic"), "g_ask_description_pic")
            "f" -> { active = "/" + parts[1]; forBot("/" + parts[1], b) }
            "set" -> edit(id, s("g_settings_menu", at(b)), listOf(
                listOf(Btn(Strings.t("g_m_inline"), "inl:$acct"), Btn(Strings.t("g_m_groups"), "grp:$acct")),
                listOf(Btn(Strings.t("g_m_privacy"), "prv:$acct"), Btn(Strings.t("g_m_payments"), "pay:$acct")),
                listOf(Btn(Strings.t("g_m_rights_groups"), "rg:g:$acct"), Btn(Strings.t("g_m_rights_channels"), "rg:c:$acct")),
                listOf(Btn(Strings.t("g_m_menu_button"), "mb:$acct"), Btn(Strings.t("g_m_mini_app"), "ma:$acct")),
                listOf(Btn(Strings.t("g_m_domain"), "f:setdomain:$acct"), Btn(Strings.t("g_m_directory"), "dir:$acct")),
                back,
            ))
            "inl" -> edit(id, s("g_inline_menu", at(b), status(b.bot.inline), b.bot.inlinePlaceholder.ifEmpty { "—" }, status(b.bot.inlineGeo),
                if (b.bot.inlineFeedback == 0u) Strings.t("g_feedback_off") else "1/${b.bot.inlineFeedback}"), listOf(
                listOf(Btn(Strings.t(if (b.bot.inline) "g_m_turn_off" else "g_m_turn_on"), "inlt:$acct"), Btn(Strings.t("g_m_placeholder"), "f:setinline:$acct")),
                listOf(Btn(Strings.t("g_m_geo"), "f:setinlinegeo:$acct"), Btn(Strings.t("g_m_feedback"), "f:setinlinefeedback:$acct")),
                backSet,
            ))
            "inlt" -> { model.setBotFeature(acct, "bot.inline", !b.bot.inline); press(id, "inl:$acct") }
            "grp", "prv", "dir" -> {
                val (key, on) = when (what) { "grp" -> "bot.join_groups" to b.bot.joinGroups; "prv" -> "bot.privacy_mode" to b.bot.privacyMode; else -> "bot.directory" to b.bot.directory }
                val label = Strings.t(when (what) { "grp" -> "g_m_groups"; "prv" -> "g_m_privacy"; else -> "g_m_directory" })
                edit(id, s("g_toggle_menu", label, at(b), status(on)), listOf(
                    listOf(Btn(Strings.t(if (on) "g_m_turn_off" else "g_m_turn_on"), "tg:$acct:$key")), backSet))
            }
            "tg" -> {
                val key = parts[2]
                val cur = b.features.firstOrNull { it.key == key }?.applied ?: false
                model.setBotFeature(acct, key, !cur)
                press(id, (when (key) { "bot.join_groups" -> "grp"; "bot.privacy_mode" -> "prv"; else -> "dir" }) + ":$acct")
            }
            "pay" -> edit(id, Strings.t("g_payments_none"), listOf(back))
            "rg" -> {
                val groups = parts[1] == "g"
                val on = if (groups) b.adminRightsGroups else b.adminRightsChannels
                val rights = if (groups) GROUP_RIGHTS else CHANNEL_RIGHTS
                edit(id, s(if (groups) "g_rights_groups" else "g_rights_channels", at(b)),
                    rights.map { r -> Btn((if (r in on) "✅ " else "") + Strings.t("g_r_$r"), "rt:${parts[1]}:$acct:$r") }.chunked(2) + listOf(backSet))
            }
            "rt" -> {
                val groups = parts[1] == "g"
                val r = parts[3]
                val cur = if (groups) b.adminRightsGroups else b.adminRightsChannels
                val next = if (r in cur) cur - r else cur + r
                model.editBot(acct, if (groups) BotEdit(adminRightsGroups = next) else BotEdit(adminRightsChannels = next))
                press(id, "rg:${parts[1]}:$acct")
            }
            "mb" -> edit(id, s("g_menu_button_menu", at(b), b.bot.menuText?.let { "$it — ${b.bot.menuUrl}" } ?: Strings.t("g_menu_commands")), listOf(
                listOf(Btn(Strings.t("g_m_edit_menu_url"), "f:setmenubutton:$acct")),
                listOf(Btn(Strings.t("g_m_menu_commands"), "mbc:$acct")),
                backSet,
            ))
            "mbc" -> { model.editBot(acct, BotEdit(menuType = "commands")); press(id, "mb:$acct") }
            "ma" -> edit(id, s("g_mini_app_menu", at(b), b.bot.mainAppUrl ?: Strings.t("g_status_off"), Strings.t("g_mode_" + (b.bot.mainAppMode ?: "fullsize"))), listOf(
                listOf(Btn(Strings.t(if (b.bot.mainAppUrl == null) "g_m_enable_mini_app" else "g_m_edit_mini_app_url"), "mau:$acct")),
                listOf(Btn(Strings.t("g_mode_fullsize"), "mam:$acct:fullsize"), Btn(Strings.t("g_mode_compact"), "mam:$acct:compact"), Btn(Strings.t("g_mode_fullscreen"), "mam:$acct:fullscreen")),
                listOfNotNull(b.bot.mainAppUrl?.let { Btn(Strings.t("g_m_disable_mini_app"), "mad:$acct") }),
                backSet,
            ).filter { it.isNotEmpty() })
            "mau" -> ask(Step.MainAppUrl(b), "g_ask_main_app_url")
            "mam" -> { b.bot.mainAppUrl?.let { model.editBot(acct, BotEdit(mainAppUrl = it, mainAppMode = parts[2])) }; press(id, "ma:$acct") }
            "mad" -> { model.editBot(acct, BotEdit(clearMainApp = true)); press(id, "ma:$acct") }
            "xfer" -> { active = "/mybots"; ask(Step.TransferTo(b), "g_ask_transfer", at(b)) }
            "del" -> { active = "/deletebot"; waiting = Step.ConfirmDelete(b); say(s("g_confirm_delete", at(b), Strings.t("g_sure_phrase"))) }
            "af" -> {
                val app = model.botApps(b.bot.account).firstOrNull { it.kind == parts[3] && it.shortName == parts[4] } ?: return
                active = if (app.kind == "game") "/editgame" else "/editapp"
                waiting = Step.AppField(b, app, parts[1])
                say(Strings.t(when (parts[1]) { "title" -> "g_app_title"; "description" -> "g_app_description"; "photo" -> "g_app_photo"; "gif" -> "g_app_gif"; else -> "g_app_url" }))
            }
            "adel" -> {
                val app = model.botApps(b.bot.account).firstOrNull { it.kind == parts[2] && it.shortName == parts[3] } ?: return
                active = if (app.kind == "game") "/deletegame" else "/deleteapp"
                waiting = Step.ConfirmDeleteApp(b, app)
                say(s("g_confirm_delete", app.title, Strings.t("g_sure_phrase")))
            }
        }
    }

    private suspend fun newBot(name: String, username: String) {
        val n = username.trim().removePrefix("@").lowercase()
        if (model.createBot(n)) {
            waiting = null
            active = null
            val tok = model.state.value.bots.token?.second
            model.dismissToken()
            val made = model.state.value.bots.mine.firstOrNull { it.bot.username == n }
            if (made != null && name.isNotBlank()) model.editBot(made.bot.account, BotEdit(name = name))
            say(s("g_bot_made", "@$n"), secret = tok)
        } else {
            // Ask again, as the reference does; the server says why (taken, reserved, not ending in bot...).
            say(Strings.t("g_bot_failed") + (model.state.value.error?.let { "\n$it" } ?: ""))
            model.clearMessages()
        }
    }

    private suspend fun publish() {
        val w = when (val c = waiting) { is Step.PackItems -> c; is Step.PackEmoji -> Step.PackItems(c.title, c.items); else -> null }
        if (w == null || w.items.isEmpty()) { say(Strings.t("g_pack_empty"), listOf("/newpack")); return }
        waiting = null
        active = null
        val link = model.rich.createPack(w.title, w.items)
        if (link == null) say(Strings.t("g_failed")) else say(Strings.t("g_pack_made").replace("%s", w.title), secret = link)
    }

    companion object {
        /** The helper's @name (reserved on the server) and how it shows. */
        const val USERNAME = "BotFather"

        /** ChatAdministratorRights a bot may ask for by default (Bot API order). */
        val GROUP_RIGHTS = listOf(
            "can_change_info", "can_delete_messages", "can_restrict_members", "can_invite_users", "can_pin_messages",
            "can_manage_topics", "can_manage_video_chats", "can_promote_members", "is_anonymous", "can_manage_chat",
        )
        val CHANNEL_RIGHTS = listOf(
            "can_change_info", "can_post_messages", "can_edit_messages", "can_delete_messages", "can_invite_users",
            "can_manage_video_chats", "can_promote_members", "can_manage_chat",
        )
    }
}
