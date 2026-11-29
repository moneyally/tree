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
    /** Power Saving: animation flags ([LiteMode]), "Low power mode" level (%) and "Enable Smooth Transitions". */
    val lite: Int = LiteMode.PRESET_HIGH,
    val powerSaver: Int = LiteMode.BATTERY_DEFAULT,
    val smoothTransitions: Boolean = true,
    /** Contacts tab: sorted by name (true) or by last seen (reference SharedConfig.sortContactsByName, default false). */
    val contactsByName: Boolean = false,
) {
    fun wallpaper(dark: Boolean): Wallpaper = Wallpaper.parse(if (dark) wpNight else wpDay) ?: if (dark) Wallpaper.DEFAULT_NIGHT else Wallpaper.DEFAULT

    fun usedEmoji(e: String): Look = copy(recentEmoji = (listOf(e) + recentEmoji.filter { it != e }).take(MAX_RECENT))

    companion object {
        const val MAX_RECENT = 24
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
            )
        }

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
