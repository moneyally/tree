package app.tree.shared

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Power Saving (reference LiteMode.java + LiteModeSettingsActivity): which
 * animations play, as bit flags, and "Low power mode" (all off below a
 * battery level). The flags live in [Look.lite], the level in
 * [Look.powerSaver] and "Enable Smooth Transitions" in [Look.smoothTransitions].
 */
object LiteMode {
    // LiteMode.java:28-55.
    const val STICKERS_KEYBOARD = 1
    const val STICKERS_CHAT = 2
    const val STICKERS = STICKERS_KEYBOARD or STICKERS_CHAT
    const val EMOJI_KEYBOARD = 4 or 16384
    const val EMOJI_REACTIONS = 8 or 8192
    const val EMOJI_CHAT = 16 or 4096
    const val EMOJI = EMOJI_KEYBOARD or EMOJI_REACTIONS or EMOJI_CHAT
    const val CHAT_BACKGROUND = 32
    const val CHAT_FORUM_TWOCOLUMN = 64
    const val CHAT_SPOILER = 128
    const val CHAT_BLUR = 256
    const val CHAT_SCALE = 32768
    const val CHAT_THANOS = 65536
    const val LIQUID_GLASS = 1 shl 18
    const val CHAT = CHAT_BACKGROUND or CHAT_FORUM_TWOCOLUMN or CHAT_SPOILER or CHAT_BLUR or CHAT_SCALE or CHAT_THANOS or LIQUID_GLASS
    const val CALLS = 512
    const val AUTOPLAY_VIDEOS = 1024
    const val AUTOPLAY_GIFS = 2048
    const val PARTICLES = 1 shl 17

    /** PRESET_HIGH (LiteMode.java:77-90): the default on a fast device (loadPreference:261). */
    const val PRESET_HIGH = STICKERS or EMOJI or CHAT_BACKGROUND or CHAT_FORUM_TWOCOLUMN or CHAT_SPOILER or CHAT_BLUR or CHAT_SCALE or
        CHAT_THANOS or CALLS or AUTOPLAY_VIDEOS or AUTOPLAY_GIFS or PARTICLES
    /** "Low power mode" default level, % (BATTERY_HIGH = 10: LiteMode.java:95). */
    const val BATTERY_DEFAULT = 10

    /** The battery level now (0-100), as the platform reads it; null: no battery (a desktop on mains). */
    @Volatile var battery: () -> Int? = { null }

    private val _saving = MutableStateFlow(false)
    /** Low power mode is in force now (LiteMode.isPowerSaverApplied). */
    val saving: StateFlow<Boolean> = _saving

    /** Re-reads the battery (LiteMode.getValue checks it at most once a minute). */
    fun checkBattery(look: Look = Looks.state.value) {
        _saving.value = powerSaving(look.powerSaver, battery())
    }

    /** Level 0: never; 100: always; else when the battery is at or below it (LiteMode.isBatteryLow). */
    fun powerSaving(level: Int, battery: Int?): Boolean = when {
        level <= 0 -> false
        level >= 100 -> true
        else -> battery != null && battery <= level
    }

    /** Whether any of `flags` may play now (LiteMode.isEnabled: low power mode turns all off). */
    fun on(look: Look, flags: Int, saving: Boolean = _saving.value): Boolean = !saving && (look.lite and flags) != 0

    /** The setting itself, ignoring low power mode (LiteMode.isEnabledSetting). */
    fun setting(look: Look, flags: Int): Boolean = (look.lite and flags) != 0

    fun toggled(look: Look, flags: Int, on: Boolean): Look = look.copy(lite = if (on) look.lite or flags else look.lite and flags.inv())
}
