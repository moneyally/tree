package app.tree.shared

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import uniffi.tree_ffi.Bot
import uniffi.tree_ffi.BotButton
import uniffi.tree_ffi.DiceInfo
import uniffi.tree_ffi.ForceReplyInfo
import uniffi.tree_ffi.GameInfo
import uniffi.tree_ffi.InlineAnswerInfo
import uniffi.tree_ffi.InlineResultInfo
import uniffi.tree_ffi.Message
import uniffi.tree_ffi.ReplyKeyboardInfo

// What bots put in a chat beyond text, the people's side (tree_client::bot_kit):
// reply keyboards and ForceReply (reference ChatActivityEnterView.setButtons,
// BotKeyboardView), every inline button kind (didPressedBotButton), inline
// mode ("@bot query", MentionsContainerView / ContextLinkCell), games and dice.
// All of it travels end-to-end encrypted; the server sees none of it.

/** The inline mode of the input: "@bot query". */
data class InlineUi(
    val bot: Bot,
    val query: String,
    val queryId: String? = null,
    val answer: InlineAnswerInfo? = null,
    val loading: Boolean = false,
)

/** The bot features of the open chat. */
data class BotChatUi(
    val chat: String? = null,
    /** The reply keyboard a bot gave this device. */
    val keyboard: ReplyKeyboardInfo? = null,
    /** The bot keyboard panel is open (reference POPUP_CONTENT_BOT_KEYBOARD). */
    val keyboardOpen: Boolean = false,
    /** A bot message asking for an answer (ForceReply). */
    val force: ForceReplyInfo? = null,
    val inline: InlineUi? = null,
    /** Bot accounts -> usernames, for "via @bot". */
    val via: Map<String, String> = emptyMap(),
    val dice: Map<String, DiceInfo> = emptyMap(),
    val games: Map<String, GameInfo> = emptyMap(),
    /** A switch_inline_query button asked to pick a chat: "@bot query" goes into the chosen one. */
    val switchPick: Pair<String, String>? = null,
    /** Text for the input (switch_inline_query_current_chat); the input takes it once. */
    val input: String? = null,
)

/** "@username query" at the start of the input (reference MentionsAdapter.searchUsernameOrHashtag: an inline bot is "@name " first). */
fun inlinePrefix(text: String): Pair<String, String>? {
    if (!text.startsWith("@")) return null
    val space = text.indexOf(' ')
    if (space <= 1) return null
    val name = text.substring(1, space)
    if (!name.all { it.isLetterOrDigit() || it == '_' }) return null
    return name to text.substring(space + 1)
}

class BotKit(private val model: AppModel) {
    private val _state = MutableStateFlow(BotChatUi())
    val state: StateFlow<BotChatUi> = _state

    /** Reads the open chat's keyboard and ForceReply again (after messages change). */
    suspend fun load(chat: String) {
        val kb = model.call { it.replyKeyboard(chat) }
        val force = model.call { it.forceReply(chat) }
        _state.update {
            val same = it.chat == chat
            val newKb = kb?.msg != it.keyboard?.msg
            // A new keyboard opens by itself unless used up (reference setButtons: showPopup).
            val open = when {
                kb == null -> false
                !same || newKb -> !kb.used
                else -> it.keyboardOpen
            }
            it.copy(chat = chat, keyboard = kb, keyboardOpen = open, force = force, inline = if (same) it.inline else null)
        }
    }

    fun toggleKeyboard() = _state.update { it.copy(keyboardOpen = !it.keyboardOpen && it.keyboard != null) }
    fun closeKeyboard() = _state.update { it.copy(keyboardOpen = false) }

    /** A text button of the reply keyboard: its text goes out (a one-time keyboard hides). */
    suspend fun pressKey(chat: String, row: Int, col: Int): Boolean {
        val kb = _state.value.keyboard ?: return false
        val ok = model.call { it.pressKeyButton(chat, kb.msg, row.toUInt(), col.toUInt()) } != null
        if (ok && kb.oneTime) _state.update { it.copy(keyboardOpen = false) }
        model.refresh()
        load(chat)
        return ok
    }

    /** request_location: the person's place goes to the bot. */
    suspend fun shareLocation(chat: String, lat: Double, lon: Double, accuracy: Int?): Boolean {
        val kb = _state.value.keyboard
        val ok = model.rich.sendLocation(chat, lat, lon, accuracy)
        if (ok && kb != null && kb.oneTime) {
            model.call { it.markKeyboardUsed(chat, kb.msg) }
            _state.update { it.copy(keyboardOpen = false) }
        }
        return ok
    }

    /** request_users: the picked accounts (with the names shown) go to the bot. */
    suspend fun shareUsers(chat: String, request: Long, accounts: List<String>, names: List<String>): Boolean {
        val kb = _state.value.keyboard ?: return false
        return model.call { it.shareUsersWithBot(chat, kb.msg, request, accounts, names) } != null
    }

    /** request_chat: one of the person's chats goes to the bot. */
    suspend fun shareChat(chat: String, request: Long, picked: String, title: String?): Boolean {
        val kb = _state.value.keyboard ?: return false
        return model.call { it.shareChatWithBot(chat, kb.msg, request, picked, title) } != null
    }

    suspend fun clearForce(chat: String) {
        model.call { it.clearForceReply(chat) }
        _state.update { it.copy(force = null) }
    }

    // --- inline buttons ---

    /** What a press of an inline button does, for the app to carry out. */
    sealed class Press {
        data class OpenUrl(val url: String) : Press()
        /** A web_app button: the bot's mini app at [url] (MiniAppLaunch.kt opens the sheet). */
        data class WebApp(val bot: String, val url: String, val text: String) : Press()
        data class Copied(val text: String) : Press()
        /** Put "@bot query" in the input of this chat, or of a chat to pick (`pick`, `kinds`). */
        data class Switch(val text: String, val pick: Boolean, val kinds: List<String>?) : Press()
        object Sent : Press()
        object Failed : Press()
    }

    /** The bot behind a message: its sender, or the bot it came "via". */
    suspend fun botOf(state: UiState, m: Message): String? =
        m.via ?: state.members.firstOrNull { it.id == m.sender }?.bot

    suspend fun press(state: UiState, chat: String, m: Message, b: BotButton): Press {
        return when (b.kind) {
            "url" -> b.url?.let { Press.OpenUrl(it) } ?: Press.Failed
            "web_app" -> { val bot = botOf(state, m); val u = b.url; if (bot != null && u != null) Press.WebApp(bot, u, b.text) else Press.Failed }
            "copy" -> b.copy?.let { Press.Copied(it) } ?: Press.Failed
            "switch" -> {
                val bot = botOf(state, m) ?: return Press.Failed
                val name = viaName(bot) ?: return Press.Failed
                Press.Switch("@$name " + (b.query ?: ""), pick = !b.current, kinds = b.chosen)
            }
            "game" -> if (model.call { it.pressGame(chat, m.id) } != null) Press.Sent else Press.Failed
            else -> if (model.pressButton(chat, m.id, b.data)) Press.Sent else Press.Failed
        }
    }

    /** The username of bot `account` (for "via @bot"), cached. */
    suspend fun viaName(account: String): String? {
        _state.value.via[account]?.let { return it }
        val name = model.call { it.botInfo(account) }?.username ?: return null
        _state.update { it.copy(via = it.via + (account to name)) }
        return name
    }

    fun startSwitchPick(text: String, kinds: List<String>?) = _state.update { it.copy(switchPick = text to (kinds?.joinToString(",") ?: "")) }
    fun endSwitchPick() = _state.update { it.copy(switchPick = null) }

    // --- inline mode ---

    /**
     * The input changed: "@bot query" asks the bot (after a short pause, as
     * the reference waits before searchForContextBotResults), anything else
     * leaves inline mode.
     */
    suspend fun onInput(chat: String, text: String, location: Pair<Double, Double>? = null) {
        val p = inlinePrefix(text)
        if (p == null) { _state.update { it.copy(inline = null) }; return }
        val (name, query) = p
        val cur = _state.value.inline
        val bot = if (cur?.bot?.username.equals(name, true)) cur!!.bot else model.call { it.findBot(name) }
        if (bot == null || !bot.inline) { _state.update { it.copy(inline = null) }; return }
        if (cur != null && cur.bot.account == bot.account && cur.query == query && cur.answer != null) return
        _state.update { it.copy(inline = InlineUi(bot, query, loading = true, answer = cur?.answer?.takeIf { _ -> cur.bot.account == bot.account })) }
        delay(400)
        if (_state.value.inline?.query != query) return
        val qid = model.call { it.inlineQuery(chat, bot.account, query, "", location?.first, location?.second) } ?: run {
            _state.update { s -> s.copy(inline = s.inline?.copy(loading = false)) }
            return
        }
        _state.update { s -> s.copy(inline = s.inline?.copy(queryId = qid)) }
        // The answer arrives through the sync loop (InlineResults); wait for it a while.
        repeat(60) {
            model.syncNow()
            val a = model.call { it.inlineAnswer(qid) }
            if (a != null) {
                _state.update { s -> if (s.inline?.query == query) s.copy(inline = s.inline!!.copy(answer = a, loading = false)) else s }
                return
            }
            delay(250)
        }
        _state.update { s -> s.copy(inline = s.inline?.copy(loading = false)) }
    }

    /** Sends the chosen result "via @bot"; the input empties. */
    suspend fun choose(r: InlineResultInfo, replyTo: String?): Boolean {
        val qid = _state.value.inline?.queryId ?: return false
        val ok = model.call { it.sendInlineResult(qid, r.id, replyTo) } != null
        // Sending answers a ForceReply too (the engine cleared it).
        if (ok) _state.update { it.copy(inline = null, force = null) }
        model.refresh()
        return ok
    }

    fun setInput(text: String) = _state.update { it.copy(input = text) }
    fun takeInput(): String? = _state.value.input.also { _state.update { s -> s.copy(input = null) } }

    fun leaveInline() = _state.update { it.copy(inline = null) }

    // --- dice and games ---

    suspend fun dice(chat: String, id: String): DiceInfo? {
        _state.value.dice[id]?.let { return it }
        val d = model.call { it.dice(chat, id) } ?: return null
        _state.update { it.copy(dice = it.dice + (id to d)) }
        return d
    }

    suspend fun game(chat: String, id: String, fresh: Boolean = false): GameInfo? {
        if (!fresh) _state.value.games[id]?.let { return it }
        val g = model.call { it.game(chat, id) } ?: return null
        _state.update { it.copy(games = it.games + (id to g)) }
        return g
    }

    /** A public picture (a game's photo, an inline thumbnail) by its reference. */
    suspend fun picture(ref: String): ByteArray? = model.call { it.botPicture(ref) }

    suspend fun sendDice(chat: String, emoji: String): Boolean = (model.call { it.sendDice(chat, emoji) } != null).also { model.refresh() }
}

/** The emoji of the dice (api.html sendDice). */
val diceEmoji = listOf("🎲", "🎯", "🏀", "⚽", "🎳", "🎰")
