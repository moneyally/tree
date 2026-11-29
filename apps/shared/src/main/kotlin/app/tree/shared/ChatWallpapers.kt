package app.tree.shared

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Per-chat wallpapers (docs/WALLPAPER_PREMIUM_SPEC.md A.7-A.8): for me on
 * this device, or for me and the other person of a 1:1 chat (premium,
 * "Apply for Me and %s"). The engine keeps them (`wallpaper.rs`).
 */
class ChatWallpapers internal constructor(private val model: AppModel) {
    data class Entry(val wallpaper: Wallpaper, val photo: ByteArray?, val byPeer: Boolean, val forBoth: Boolean)

    private val _chats = MutableStateFlow<Map<String, Entry?>>(emptyMap())
    val chats: StateFlow<Map<String, Entry?>> = _chats.asStateFlow()

    /** Steps of the freeform gradient (it moves when this device sends a message, ChatActivity.java:26425). */
    private val _phase = MutableStateFlow(0)
    val phase: StateFlow<Int> = _phase.asStateFlow()

    fun sent() { _phase.value = (_phase.value + 1) % 8 }

    /** Loads a chat's wallpaper (its photo too). */
    suspend fun load(group: String) {
        val w = model.call { it.chatWallpaper(group) }
        val e = w?.let { info ->
            val wp = Wallpaper.parse(info.spec) ?: return@let null
            Entry(wp, if (info.hasPhoto) model.call { it.chatWallpaperPhoto(group) } else null, info.byPeer, info.forBoth)
        }
        _chats.update { it + (group to e) }
    }

    /** Sets (or with null removes) a chat's wallpaper; [forBoth] needs premium. */
    suspend fun set(group: String, w: Wallpaper?, photo: ByteArray?, forBoth: Boolean): Boolean {
        val ok = model.call { it.setChatWallpaper(group, w?.spec() ?: "", photo, forBoth) } != null
        if (ok) load(group)
        return ok
    }
}
