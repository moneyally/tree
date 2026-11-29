package app.tree.shared

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * How the app looks and handles on this device: theme, text size, chat
 * extras. Display choices only (nothing about people or chats), so they
 * live in a small plain file beside the profile and are not synced.
 */
data class Look(
    /** "system", "dark" or "light". */
    val theme: String = "system",
    /** Text size, 0.85 to 1.4 of the system size. */
    val textScale: Float = 1f,
    /** The patterned chat background; off: a plain one. */
    val wallpaper: Boolean = true,
    /** Tighter bubbles and gaps: more messages on screen. */
    val compact: Boolean = false,
    /** One to three emoji alone in a message: shown large. */
    val bigEmoji: Boolean = true,
    /** Swipe a message sideways to answer it. */
    val swipeReply: Boolean = true,
    /** Computer: Enter sends, Shift+Enter breaks the line. Off: the other way round. */
    val enterSends: Boolean = true,
    /** "ko" or "en"; null: the system's. */
    val lang: String? = null,
    /** What swiping a chat to the left does (reference SwipeGestureSettingsView): archive, pin, read, mute, delete, folders. */
    val swipeAction: String = "archive",
    /** 절전: fewer animations (typing dots stand still, jumps instead of smooth scrolls). */
    val reduceMotion: Boolean = false,
    /** Emoji used lately, newest first, for the emoji panel and reactions. */
    val recentEmoji: List<String> = emptyList(),
    /** Chat background for the day / night theme ([Wallpaper.spec]); null: the default. A photo's picture is `<profile>.wallpaper-day|night`. */
    val wpDay: String? = null,
    val wpNight: String? = null,
    /**
     * Emoji panel (wave B3, reference Emoji.java): how often each emoji was
     * picked (`emojiUseHistory`), the Recent row sorted by it (`recentEmoji`,
     * at most [MAX_RECENT_PANEL]), whether the reference's default Recent was
     * filled once (`filled_default`), and the skin tone chosen per emoji
     * (`emojiColor`: a tone, or "tone1\u200Dtone2" for the handshake).
     */
    val emojiUse: Map<String, Int> = emptyMap(),
    val emojiRecent: List<String> = emptyList(),
    val emojiFilledDefault: Boolean = false,
    val emojiColor: Map<String, String> = emptyMap(),
    /** Panel page last open: 0 emoji, 1 GIF, 2 stickers (EmojiView `selected_page`). */
    val panelPage: Int = 0,
    /** Suggest stickers by emoji: 0 All Sets, 1 My Sets, 2 None (SharedConfig.suggestStickers, default 0). */
    val suggestStickers: Int = 0,
    /** Dynamic Pack Order (SharedConfig.updateStickersOrderOnSend, default true). */
    val dynamicPackOrder: Boolean = true,
    /** Power Saving: animation flags ([LiteMode]), "Low power mode" level (%) and "Enable Smooth Transitions". */
    val lite: Int = LiteMode.PRESET_HIGH,
    val powerSaver: Int = LiteMode.BATTERY_DEFAULT,
    val smoothTransitions: Boolean = true,
    /** Contacts tab: sorted by name (true) or by last seen (reference SharedConfig.sortContactsByName, default false). */
    val contactsByName: Boolean = false,
) {
    fun wallpaper(dark: Boolean): Wallpaper = Wallpaper.parse(if (dark) wpNight else wpDay) ?: if (dark) Wallpaper.DEFAULT_NIGHT else Wallpaper.DEFAULT

    fun usedEmoji(e: String): Look = copy(recentEmoji = (listOf(e) + recentEmoji.filter { it != e }).take(MAX_RECENT))

    /** The panel's Recent: the reference's default set until anything was picked or it was cleared (Emoji.java:1004-1012). */
    val panelRecent: List<String> get() = if (!emojiFilledDefault && emojiUse.isEmpty()) DEFAULT_RECENT else emojiRecent

    /**
     * An emoji picked in the panel (Emoji.addRecentEmoji, Emoji.java:893-904):
     * its count goes up; a new one, when [MAX_RECENT_PANEL] are kept, takes the
     * last place. With [sort] the Recent row is sorted again (the reference
     * sorts only while the emoji page is not on screen, EmojiView.java:4747-4750).
     */
    fun addRecentEmoji(code: String, sort: Boolean): Look {
        var use = if (!emojiFilledDefault && emojiUse.isEmpty()) DEFAULT_RECENT.withIndex().associate { (i, e) -> e to DEFAULT_RECENT.size - i } else emojiUse
        var recent = if (!emojiFilledDefault && emojiUse.isEmpty()) DEFAULT_RECENT else emojiRecent
        val count = use[code] ?: 0
        if (count == 0 && use.size >= MAX_RECENT_PANEL && recent.isNotEmpty()) {
            val last = recent.last()
            use = use - last
            recent = recent.dropLast(1) + code
        }
        use = LinkedHashMap(use).apply { put(code, count + 1) }
        val next = copy(emojiUse = use, emojiRecent = recent, emojiFilledDefault = true)
        return if (sort) next.sortEmoji() else next
    }

    /** Emoji.sortEmoji (Emoji.java:914-937): by count, most used first, at most [MAX_RECENT_PANEL]. */
    fun sortEmoji(): Look {
        val order = emojiRecent.withIndex().associate { (i, e) -> e to i }
        val sorted = emojiUse.keys.sortedWith(compareByDescending<String> { emojiUse[it] ?: 0 }.thenBy { order[it] ?: Int.MAX_VALUE }).take(MAX_RECENT_PANEL)
        return copy(emojiRecent = sorted)
    }

    /** "Clear recent emoji" (Emoji.clearRecentEmoji). */
    fun clearRecentEmoji(): Look = copy(emojiUse = emptyMap(), emojiRecent = emptyList(), emojiFilledDefault = true)

    companion object {
        const val MAX_RECENT = 24
        /** Emoji.java:84 MAX_RECENT_EMOJI_COUNT. */
        const val MAX_RECENT_PANEL = 48
        /** Emoji.java:75-82 DEFAULT_RECENT. */
        val DEFAULT_RECENT = listOf(
            "\uD83D\uDE02", "\uD83D\uDE18", "\u2764", "\uD83D\uDE0D", "\uD83D\uDE0A", "\uD83D\uDE01",
            "\uD83D\uDC4D", "\u263A", "\uD83D\uDE14", "\uD83D\uDE04", "\uD83D\uDE2D", "\uD83D\uDC8B",
            "\uD83D\uDE12", "\uD83D\uDE33", "\uD83D\uDE1C", "\uD83D\uDE48", "\uD83D\uDE09", "\uD83D\uDE03",
            "\uD83D\uDE22", "\uD83D\uDE1D", "\uD83D\uDE31", "\uD83D\uDE21", "\uD83D\uDE0F", "\uD83D\uDE1E",
            "\uD83D\uDE05", "\uD83D\uDE1A", "\uD83D\uDE4A", "\uD83D\uDE0C", "\uD83D\uDE00", "\uD83D\uDE0B",
            "\uD83D\uDE06", "\uD83D\uDC4C", "\uD83D\uDE10", "\uD83D\uDE15",
        )
        val SCALES = listOf(0.85f, 1f, 1.15f, 1.3f, 1.4f)
        val THEMES = listOf("system", "dark", "light")
        val SWIPES = listOf("archive", "pin", "read", "mute", "delete", "folders")

        /** One `key=value` per line; unknown or bad lines keep the default. */
        fun parse(text: String): Look {
            val kv = text.lines().mapNotNull { l -> l.indexOf('=').takeIf { it > 0 }?.let { l.substring(0, it) to l.substring(it + 1) } }.toMap()
            val d = Look()
            fun bool(k: String, def: Boolean) = kv[k]?.toBooleanStrictOrNull() ?: def
            return Look(
                theme = kv["theme"]?.takeIf { it in THEMES } ?: d.theme,
                textScale = kv["textScale"]?.toFloatOrNull()?.coerceIn(SCALES.first(), SCALES.last()) ?: d.textScale,
                wallpaper = bool("wallpaper", d.wallpaper),
                compact = bool("compact", d.compact),
                bigEmoji = bool("bigEmoji", d.bigEmoji),
                swipeReply = bool("swipeReply", d.swipeReply),
                enterSends = bool("enterSends", d.enterSends),
                reduceMotion = bool("reduceMotion", d.reduceMotion),
                swipeAction = kv["swipeAction"]?.takeIf { it in SWIPES } ?: d.swipeAction,
                lang = kv["lang"]?.takeIf { it == "ko" || it == "en" },
                wpDay = kv["wpDay"]?.takeIf { Wallpaper.parse(it) != null },
                wpNight = kv["wpNight"]?.takeIf { Wallpaper.parse(it) != null },
                lite = kv["lite"]?.toIntOrNull() ?: d.lite,
                powerSaver = kv["powerSaver"]?.toIntOrNull()?.coerceIn(0, 100) ?: d.powerSaver,
                smoothTransitions = bool("smoothTransitions", d.smoothTransitions),
                contactsByName = bool("contactsByName", d.contactsByName),
                recentEmoji = kv["recentEmoji"]?.split(' ')?.filter { it.isNotBlank() && it.length <= 16 }?.distinct()?.take(MAX_RECENT) ?: emptyList(),
                emojiUse = pairs(kv["emojiUse"]).mapNotNull { (k, v) -> v.toIntOrNull()?.takeIf { it > 0 }?.let { k to it } }.toMap(),
                emojiRecent = kv["emojiRecent"]?.split(' ')?.filter { it.isNotBlank() && it.length <= 32 }?.distinct()?.take(MAX_RECENT_PANEL) ?: emptyList(),
                emojiFilledDefault = bool("emojiFilledDefault", d.emojiFilledDefault),
                emojiColor = pairs(kv["emojiColor"]).filter { (k, v) -> k.length <= 32 && v.length <= 16 }.toMap(),
                panelPage = kv["panelPage"]?.toIntOrNull()?.takeIf { it in 0..2 } ?: d.panelPage,
                suggestStickers = kv["suggestStickers"]?.toIntOrNull()?.takeIf { it in 0..2 } ?: d.suggestStickers,
                dynamicPackOrder = bool("dynamicPackOrder", d.dynamicPackOrder),
            )
        }

        /** `a=1,b=2` (the reference's `emojis2` / `color` preference format). */
        private fun pairs(v: String?): List<Pair<String, String>> =
            v?.split(',')?.mapNotNull { p -> p.indexOf('=').takeIf { it > 0 }?.let { p.substring(0, it) to p.substring(it + 1) } } ?: emptyList()

        fun format(l: Look): String = buildString {
            appendLine("theme=${l.theme}")
            appendLine("textScale=${l.textScale}")
            appendLine("wallpaper=${l.wallpaper}")
            appendLine("compact=${l.compact}")
            appendLine("bigEmoji=${l.bigEmoji}")
            appendLine("swipeReply=${l.swipeReply}")
            appendLine("enterSends=${l.enterSends}")
            appendLine("reduceMotion=${l.reduceMotion}")
            appendLine("swipeAction=${l.swipeAction}")
            appendLine("lite=${l.lite}")
            appendLine("powerSaver=${l.powerSaver}")
            appendLine("smoothTransitions=${l.smoothTransitions}")
            appendLine("contactsByName=${l.contactsByName}")
            l.lang?.let { appendLine("lang=$it") }
            appendLine("recentEmoji=${l.recentEmoji.joinToString(" ")}")
            l.wpDay?.let { appendLine("wpDay=$it") }
            l.wpNight?.let { appendLine("wpNight=$it") }
            appendLine("emojiUse=${l.emojiUse.entries.joinToString(",") { "${it.key}=${it.value}" }}")
            appendLine("emojiRecent=${l.emojiRecent.joinToString(" ")}")
            appendLine("emojiFilledDefault=${l.emojiFilledDefault}")
            appendLine("emojiColor=${l.emojiColor.entries.joinToString(",") { "${it.key}=${it.value}" }}")
            appendLine("panelPage=${l.panelPage}")
            appendLine("suggestStickers=${l.suggestStickers}")
            appendLine("dynamicPackOrder=${l.dynamicPackOrder}")
        }
    }
}

/** The device's [Look], kept in `<profile>.look`. */
object Looks {
    private val flow = MutableStateFlow(Look())
    val state: StateFlow<Look> = flow
    private var file: File? = null

    /** Reads the file beside this profile (once per profile). */
    fun open(profilePath: String) {
        val f = File("$profilePath.look")
        if (f == file) return
        file = f
        flow.value = runCatching { Look.parse(f.readText()) }.getOrDefault(Look())
        applyLang(flow.value)
    }

    fun update(change: (Look) -> Look) {
        val next = change(flow.value)
        if (next == flow.value) return
        flow.value = next
        applyLang(next)
        file?.let { f -> runCatching { f.parentFile?.mkdirs(); f.writeText(Look.format(next)) } }
    }

    private fun photoFile(dark: Boolean): File? = file?.let { File(it.path.removeSuffix(".look") + if (dark) ".wallpaper-night" else ".wallpaper-day") }

    /** The picture of a photo wallpaper set in the settings. */
    fun wallpaperPhoto(dark: Boolean): ByteArray? = photoFile(dark)?.takeIf { it.exists() }?.let { runCatching { it.readBytes() }.getOrNull() }

    /** Sets the background for the day or night theme (a photo with its picture). */
    fun setWallpaper(dark: Boolean, w: Wallpaper?, photo: ByteArray? = null) {
        photoFile(dark)?.let { f -> runCatching { if (photo != null) f.writeBytes(photo) else if (w?.isPhoto != true) f.delete() } }
        val spec = w?.spec()
        update { if (dark) it.copy(wpNight = spec) else it.copy(wpDay = spec) }
        version.value++
    }

    /** Bumped when a wallpaper picture changes (the spec may stay the same). */
    val version = MutableStateFlow(0)

    private fun applyLang(l: Look) {
        when (l.lang) {
            "ko" -> Strings.lang = Lang.KO
            "en" -> Strings.lang = Lang.EN
        }
    }
}
