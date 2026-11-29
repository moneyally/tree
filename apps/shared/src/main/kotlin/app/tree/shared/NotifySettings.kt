package app.tree.shared

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

// Notifications and Sounds (reference NotificationsSettingsActivity,
// NotificationsCustomSettingsActivity, ProfileNotificationsActivity).
// The engine decides whether a message may notify at all (mute, silent
// send, request, user.notification_content: DeviceSafety.notify); these
// device settings narrow that further, as the reference keeps them in its
// notification preferences on the device. Values and defaults carry the
// reference file:line they come from.

/** The reference's notification types (NotificationsController.TYPE_*). */
enum class NotifyType(val key: String) { PRIVATE("private"), GROUP("group"), CHANNEL("channel"), STORIES("stories"), REACTIONS("reactions") }

/** Settings of one type (NotificationsCustomSettingsActivity.updateRows:1395-1525). */
data class TypeNotify(
    /** Notifications off until (unix seconds); 0: on. Reference `EnableAll2`/`EnableGroup2`/`EnableChannel2` (NotificationsSettingsActivity.java:1073-1095). */
    val offUntil: Long = 0,
    /** `MessagePreview` (`EnablePreviewAll/Group/Channel`, default true: NotificationsCustomSettingsActivity.java:1469-1472). */
    val preview: Boolean = true,
    /** `Sound`: [Notify.SOUND_DEFAULT] or [Notify.SOUND_NONE] (getSound:297, default `SoundDefault`). */
    val sound: String = Notify.SOUND_DEFAULT,
    /** `Vibrate`, reference values: 0 default, 1 short, 2 disabled, 3 long, 4 only if silent (vibrateLabels:1322). */
    val vibrate: Int = 0,
    /** `PopupNotification`: 0 no popup … 3 always (popupOptions:1330, default 0). */
    val popup: Int = 0,
    /** `NotificationsImportance`: 0 high, 1 urgent, 4 low, 5 medium (priorityOptions:1336, default 1). */
    val priority: Int = 1,
    /** `LedColor` (getLedColor:265, default 0xff0000ff). */
    val led: Int = Notify.LED_DEFAULT,
) {
    fun on(now: Long): Boolean = offUntil < now
}

/** Per chat: `ProfileNotificationsActivity` (key = chat id). */
data class ChatNotify(
    /** An exception's on/off ("notify2_"); null: as its type. A mute in the engine always wins. */
    val notify: Boolean? = null,
    /** `custom_<id>`: the values below are used instead of the type's. */
    val custom: Boolean = false,
    /** `content_preview_<id>` (ProfileNotificationsActivity.java:946, default true). */
    val preview: Boolean = true,
    val sound: String = Notify.SOUND_DEFAULT,
    /** `vibrate_<id>` (:818, default 0). */
    val vibrate: Int = 0,
    /** `priority_<id>`: 3 "Same as in Settings" (:829, default 3), 4 low, 5 medium, 0 high, 1 urgent. */
    val priority: Int = 3,
    /** `smart_max_count_<id>` / `smart_delay_<id>` (:842-843, defaults 2 and 180 s; 0 count = off). */
    val smartCount: Int = 2,
    val smartDelay: Int = 180,
    /** `popup_<id>`: 0 default, 1 enabled, 2 disabled (:910). */
    val popup: Int = 0,
    /** `color_<id>` (:889, default 0xff0000ff). */
    val led: Int = Notify.LED_DEFAULT,
    /** Calls: `calls_vibrate_<id>` and `ringtone_<id>` (:812, :851). */
    val callsVibrate: Int = 0,
    val ringtone: String = Notify.SOUND_DEFAULT,
) {
    val isDefault: Boolean get() = this == ChatNotify()
}

/** Everything on the Notifications and Sounds screen (NotificationsSettingsActivity.onFragmentCreate:181-225). */
data class NotifyPrefs(
    val types: Map<NotifyType, TypeNotify> = emptyMap(),
    /** Stories: `EnableAllStories` (null: automatic, the important ones), `EnableHideStoriesSenders`. */
    val storiesAll: Boolean? = null,
    val storiesImportant: Boolean = true,
    val storiesHideSenders: Boolean = false,
    /** Reactions: `EnableReactionsMessages/Stories` (+ `…Contacts`), `EnableReactionsPreview` (NotificationsCustomSettingsActivity.java:1417-1466). */
    val reactMessages: Boolean = true,
    val reactMessagesContacts: Boolean = false,
    val reactStories: Boolean = true,
    val reactStoriesContacts: Boolean = false,
    val reactPreview: Boolean = true,
    /** Voice calls: `EnableCallVibrate` (NotificationsSettingsActivity.java:1046), `CallsRingtone`. */
    val callsVibrate: Int = 0,
    val callsRingtone: String = Notify.SOUND_DEFAULT,
    /** Badge counter: `badgeNumber` true, `badgeNumberMuted` false, `badgeNumberMessages` true (NotificationsController.java:209-211). */
    val badgeShow: Boolean = true,
    val badgeMuted: Boolean = false,
    val badgeMessages: Boolean = true,
    /** In-app (NotificationsSettingsActivity.java:1019-1025), all default true. */
    val inAppSounds: Boolean = true,
    val inAppVibrate: Boolean = true,
    val inAppPreview: Boolean = true,
    val inChatSound: Boolean = true,
    val inAppPopup: Boolean = true,
    /** Events: `EnableContactJoined`, `PinnedMessages` (default true: :1027-1029). */
    val contactJoined: Boolean = true,
    val pinned: Boolean = true,
    /** Other (Android): `pushService` (MessagesController.keepAliveService, default false: MessagesController.java:1609), `pushConnection`, `repeat_messages` minutes (default 60: NotificationsController.java:3308; 0 off). */
    val keepAlive: Boolean = false,
    val backgroundConnection: Boolean = false,
    val repeatMinutes: Int = 60,
    /** Per-chat settings (exceptions), by chat id. */
    val chats: Map<String, ChatNotify> = emptyMap(),
) {
    fun type(t: NotifyType): TypeNotify = types[t] ?: TypeNotify()
    fun chat(id: String): ChatNotify = chats[id] ?: ChatNotify()
    fun withType(t: NotifyType, change: (TypeNotify) -> TypeNotify) = copy(types = types + (t to change(type(t))))
    fun withChat(id: String, change: (ChatNotify) -> ChatNotify): NotifyPrefs {
        val c = change(chat(id))
        return copy(chats = if (c.isDefault) chats - id else chats + (id to c))
    }
}

/** What the platform shows for one message. */
data class NotifyOut(
    val title: String,
    /** The message text, or null (names only). */
    val text: String?,
    /** A banner/notification (false: only a sound, e.g. in the open chat). */
    val banner: Boolean,
    val sound: Boolean,
    /** Reference vibrate value (0 default … 4 only if silent); 2: none. */
    val vibrate: Int,
    /** Reference importance (0 high, 1 urgent, 4 low, 5 medium). */
    val priority: Int,
    val group: String,
    /** The account's first name while several accounts are open (NotificationsController.java:4341-4345). */
    val account: String? = null,
)

object Notify {
    const val SOUND_DEFAULT = "default"
    const val SOUND_NONE = "none"
    /** 0xff0000ff (NotificationsCustomSettingsActivity.getLedColor:265, ProfileNotificationsActivity.java:889). */
    const val LED_DEFAULT = 0xff0000ff.toInt()
    /** Repeat Notifications choices in minutes (NotificationsSettingsActivity.java:784-806). */
    val REPEAT = listOf(0, 5, 10, 30, 60, 120, 240)
    /** Vibrate dialog orders (AlertsCreator.createVibrationSelectDialog:7093-7114). */
    val VIBRATE_GLOBAL = listOf(2, 0, 1, 3, 4)
    val VIBRATE_CHAT = listOf(0, 1, 3, 2)
    /** Importance dialog orders (AlertsCreator.createPrioritySelectDialog:7431-7464). */
    val PRIORITY_GLOBAL = listOf(4, 5, 0, 1)
    val PRIORITY_CHAT = listOf(3, 4, 5, 0, 1)
    /** Popup dialog (AlertsCreator.createPopupSelectDialog:7551). */
    val POPUP = listOf(0, 1, 2, 3)
    /** LED colours: what is saved and how it is drawn (TextColorCell.java:40-41). */
    val LED_SAVED = listOf(0xffff0000, 0xffff8e01, 0xffffff00, 0xff00ff00, 0xff00ffff, 0xff0000ff, 0xffd274f9, 0xffff00ff, 0xffffffff).map { it.toInt() }
    val LED_SHOWN = listOf(0xfff04444, 0xffff8e01, 0xffffce1f, 0xff79d660, 0xff40edf6, 0xff46beff, 0xffd274f9, 0xffff4f96, 0xffbbbbbb).map { it.toInt() }

    /** Which type a chat belongs to: channel, private (a 1:1 chat with one person) or group (named, or more people). */
    fun typeOf(c: Chat): NotifyType = when {
        c.channel -> NotifyType.CHANNEL
        c.peer != null || c.others == 0 -> NotifyType.PRIVATE
        else -> NotifyType.GROUP
    }

    /**
     * Whether a chat notifies, before the engine's mute: an exception's own
     * on/off, else its type's (reference NotificationsController.isGlobalNotificationsEnabled:6312).
     */
    fun enabled(p: NotifyPrefs, chat: Chat, now: Long): Boolean =
        p.chat(chat.id).notify ?: p.type(typeOf(chat)).on(now)

    /**
     * What to show for a new message the engine allows (`showText`: its
     * `notificationPlan`). `foreground`: the app is in front (in-app rules);
     * `open`: the message is in the chat on screen (only the in-chat sound).
     * Null: nothing at all.
     */
    fun decide(p: NotifyPrefs, chat: Chat, title: String, text: String?, showText: Boolean, foreground: Boolean, open: Boolean, now: Long): NotifyOut? {
        if (open) return if (p.inChatSound) NotifyOut(title, null, banner = false, sound = true, vibrate = 2, priority = 1, group = chat.id) else null
        if (!enabled(p, chat, now)) return null
        val t = p.type(typeOf(chat))
        val c = p.chats[chat.id]?.takeIf { it.custom }
        val preview = (c?.preview ?: true) && t.preview
        val sound = c?.sound ?: t.sound
        val vibrate = c?.vibrate?.takeIf { it != 0 } ?: t.vibrate
        val priority = c?.priority?.takeIf { it != 3 } ?: t.priority
        var body = if (showText && preview) text else null
        var withSound = sound != SOUND_NONE
        var vib = vibrate
        if (foreground) {
            if (!p.inAppPreview) body = null
            if (!p.inAppSounds) withSound = false
            if (!p.inAppVibrate) vib = 2
        }
        return NotifyOut(title, body, banner = true, sound = withSound, vibrate = vib, priority = priority, group = chat.id)
    }

    /**
     * The app icon's badge (reference NotificationsController.getTotalAllUnreadCount:1787):
     * nothing when off; unread messages (or chats with unread messages) of
     * unmuted chats, or of all chats with "Include Muted Chats".
     */
    fun badge(p: NotifyPrefs, chats: List<Chat>): Int {
        if (!p.badgeShow) return 0
        val counted = chats.filter { (p.badgeMuted || !it.muted) && (it.unread > 0 || it.markedUnread) }
        return if (p.badgeMessages) counted.sumOf { maxOf(it.unread, 1) } else counted.size
    }

    /**
     * The exceptions of a type, as the reference lists them
     * (NotificationsSettingsActivity.loadExceptions): chats of that type
     * with their own settings, or muted in the engine while the type is on.
     */
    fun exceptions(p: NotifyPrefs, chats: List<Chat>, type: NotifyType, now: Long): List<Chat> =
        chats.filter { typeOf(it) == type && (p.chats[it.id]?.let { c -> c.notify != null || c.custom } == true || (it.muted && p.type(type).on(now))) }

    // --- the file: one `key=value` per line, like Look ---

    fun parse(text: String): NotifyPrefs {
        val kv = text.lines().mapNotNull { l -> l.indexOf('=').takeIf { it > 0 }?.let { l.substring(0, it) to l.substring(it + 1) } }.toMap()
        val d = NotifyPrefs()
        fun b(k: String, def: Boolean) = kv[k]?.toBooleanStrictOrNull() ?: def
        fun i(k: String, def: Int) = kv[k]?.toIntOrNull() ?: def
        fun s(k: String, def: String) = kv[k]?.takeIf { it == SOUND_DEFAULT || it == SOUND_NONE } ?: def
        val types = NotifyType.entries.associateWith { t ->
            val p = "type.${t.key}."
            val td = TypeNotify()
            TypeNotify(
                offUntil = kv["${p}off"]?.toLongOrNull() ?: td.offUntil, preview = b("${p}preview", td.preview), sound = s("${p}sound", td.sound),
                vibrate = i("${p}vibrate", td.vibrate).coerceIn(0, 4), popup = i("${p}popup", td.popup).coerceIn(0, 3),
                priority = i("${p}priority", td.priority).coerceIn(0, 5), led = i("${p}led", td.led),
            )
        }.filterValues { it != TypeNotify() }
        val chatIds = kv.keys.filter { it.startsWith("chat.") }.map { it.removePrefix("chat.").substringBefore('.') }.filter { it.isNotEmpty() && it.length <= 128 }.toSet()
        val chats = chatIds.associateWith { id ->
            val p = "chat.$id."
            val cd = ChatNotify()
            ChatNotify(
                notify = kv["${p}notify"]?.toBooleanStrictOrNull(), custom = b("${p}custom", cd.custom), preview = b("${p}preview", cd.preview),
                sound = s("${p}sound", cd.sound), vibrate = i("${p}vibrate", cd.vibrate).coerceIn(0, 4), priority = i("${p}priority", cd.priority).coerceIn(0, 5),
                smartCount = i("${p}smartCount", cd.smartCount).coerceIn(0, 10), smartDelay = i("${p}smartDelay", cd.smartDelay).coerceIn(0, 86400),
                popup = i("${p}popup", cd.popup).coerceIn(0, 2), led = i("${p}led", cd.led), callsVibrate = i("${p}callsVibrate", cd.callsVibrate).coerceIn(0, 4),
                ringtone = s("${p}ringtone", cd.ringtone),
            )
        }.filterValues { !it.isDefault }
        return NotifyPrefs(
            types = types, storiesAll = kv["storiesAll"]?.toBooleanStrictOrNull(), storiesImportant = b("storiesImportant", d.storiesImportant),
            storiesHideSenders = b("storiesHideSenders", d.storiesHideSenders), reactMessages = b("reactMessages", d.reactMessages),
            reactMessagesContacts = b("reactMessagesContacts", d.reactMessagesContacts), reactStories = b("reactStories", d.reactStories),
            reactStoriesContacts = b("reactStoriesContacts", d.reactStoriesContacts), reactPreview = b("reactPreview", d.reactPreview),
            callsVibrate = i("callsVibrate", d.callsVibrate).coerceIn(0, 4), callsRingtone = s("callsRingtone", d.callsRingtone),
            badgeShow = b("badgeShow", d.badgeShow), badgeMuted = b("badgeMuted", d.badgeMuted), badgeMessages = b("badgeMessages", d.badgeMessages),
            inAppSounds = b("inAppSounds", d.inAppSounds), inAppVibrate = b("inAppVibrate", d.inAppVibrate), inAppPreview = b("inAppPreview", d.inAppPreview),
            inChatSound = b("inChatSound", d.inChatSound), inAppPopup = b("inAppPopup", d.inAppPopup), contactJoined = b("contactJoined", d.contactJoined),
            pinned = b("pinned", d.pinned), keepAlive = b("keepAlive", d.keepAlive), backgroundConnection = b("backgroundConnection", d.backgroundConnection),
            repeatMinutes = i("repeatMinutes", d.repeatMinutes).takeIf { it in REPEAT } ?: d.repeatMinutes, chats = chats,
        )
    }

    fun format(p: NotifyPrefs): String = buildString {
        for ((t, v) in p.types) {
            val k = "type.${t.key}."
            appendLine("${k}off=${v.offUntil}"); appendLine("${k}preview=${v.preview}"); appendLine("${k}sound=${v.sound}")
            appendLine("${k}vibrate=${v.vibrate}"); appendLine("${k}popup=${v.popup}"); appendLine("${k}priority=${v.priority}"); appendLine("${k}led=${v.led}")
        }
        p.storiesAll?.let { appendLine("storiesAll=$it") }
        listOf(
            "storiesImportant" to p.storiesImportant, "storiesHideSenders" to p.storiesHideSenders, "reactMessages" to p.reactMessages,
            "reactMessagesContacts" to p.reactMessagesContacts, "reactStories" to p.reactStories, "reactStoriesContacts" to p.reactStoriesContacts,
            "reactPreview" to p.reactPreview, "badgeShow" to p.badgeShow, "badgeMuted" to p.badgeMuted, "badgeMessages" to p.badgeMessages,
            "inAppSounds" to p.inAppSounds, "inAppVibrate" to p.inAppVibrate, "inAppPreview" to p.inAppPreview, "inChatSound" to p.inChatSound,
            "inAppPopup" to p.inAppPopup, "contactJoined" to p.contactJoined, "pinned" to p.pinned, "keepAlive" to p.keepAlive,
            "backgroundConnection" to p.backgroundConnection,
        ).forEach { (k, v) -> appendLine("$k=$v") }
        appendLine("callsVibrate=${p.callsVibrate}"); appendLine("callsRingtone=${p.callsRingtone}"); appendLine("repeatMinutes=${p.repeatMinutes}")
        for ((id, c) in p.chats) {
            if (id.any { it == '\n' || it == '=' || it == '.' }) continue
            val k = "chat.$id."
            c.notify?.let { appendLine("${k}notify=$it") }
            appendLine("${k}custom=${c.custom}"); appendLine("${k}preview=${c.preview}"); appendLine("${k}sound=${c.sound}")
            appendLine("${k}vibrate=${c.vibrate}"); appendLine("${k}priority=${c.priority}"); appendLine("${k}smartCount=${c.smartCount}")
            appendLine("${k}smartDelay=${c.smartDelay}"); appendLine("${k}popup=${c.popup}"); appendLine("${k}led=${c.led}")
            appendLine("${k}callsVibrate=${c.callsVibrate}"); appendLine("${k}ringtone=${c.ringtone}")
        }
    }
}

/** The device's [NotifyPrefs], in `<profile>.notify` (opened with the profile, like [Looks]). */
object Notifies {
    private val flow = MutableStateFlow(NotifyPrefs())
    val state: StateFlow<NotifyPrefs> = flow
    private var file: File? = null

    fun open(profilePath: String) {
        val f = File("$profilePath.notify")
        if (f == file) return
        file = f
        flow.value = runCatching { Notify.parse(f.readText()) }.getOrDefault(NotifyPrefs())
    }

    /** Another (not selected) account's settings, read from its own file (Accounts.kt). */
    fun read(profilePath: String): NotifyPrefs =
        if (File("$profilePath.notify") == file) flow.value
        else runCatching { Notify.parse(File("$profilePath.notify").readText()) }.getOrDefault(NotifyPrefs())

    fun update(change: (NotifyPrefs) -> NotifyPrefs) {
        val next = change(flow.value)
        if (next == flow.value) return
        flow.value = next
        file?.let { f -> runCatching { f.parentFile?.mkdirs(); f.writeText(Notify.format(next)) } }
    }

    /** "Reset All Notifications" (NotificationsSettingsActivity.java:613-640): every setting back to its default. */
    fun resetAll() = update { NotifyPrefs() }
}

/** The text of a "pinned a message" notification (reference `NotificationActionPinnedNoText`, strings.xml:1827, without the names). */
internal fun pinnedNotice(): String = if (Strings.lang == Lang.KO) "메시지를 고정했어요" else "pinned a message"
