package app.tree.shared

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import uniffi.tree_ffi.GifResult
import uniffi.tree_ffi.SavedGifInfo
import uniffi.tree_ffi.StickerRefInfo
import java.util.WeakHashMap

/** What the emoji/sticker/GIF panel lists (wave B3, engine `sticker_lists`). */
data class PanelLists(
    /** Favourite stickers, newest first (at most [faveLimit]). */
    val faves: List<StickerRefInfo> = emptyList(),
    /** Recent stickers without the favourites (reference EmojiView.checkDocuments:6364-6373). */
    val recent: List<StickerRefInfo> = emptyList(),
    val faveLimit: Int = 5,
    /** Saved GIFs, newest first. */
    val savedGifs: List<SavedGifInfo> = emptyList(),
    /** The trending GIFs (an empty search through the relay). */
    val trending: List<GifResult> = emptyList(),
    val loaded: Boolean = false,
)

/**
 * The panel's lists on top of [AppModel]: favourite and recent stickers,
 * pack order and archive, saved and trending GIFs. All on this device
 * (the reference keeps them on its servers; see `sticker_lists.rs`).
 */
class StickerLists internal constructor(private val model: AppModel) {
    private val _state = MutableStateFlow(PanelLists())
    val state: StateFlow<PanelLists> = _state.asStateFlow()

    private suspend fun <T> call(block: (uniffi.tree_ffi.TreeSession) -> T): T? = model.call(block)

    /** Reloads the lists (the panel calls this when it opens and after a change). */
    suspend fun load() {
        val faves = call { it.faveStickers() } ?: emptyList()
        val recent = (call { it.recentStickers() } ?: emptyList()).filter { r -> faves.none { it.pack == r.pack && it.index == r.index } }
        val limit = call { it.faveStickerLimit() }?.toInt() ?: 5
        val gifs = call { it.savedGifs() } ?: emptyList()
        _state.value = _state.value.copy(faves = faves, recent = recent, faveLimit = limit, savedGifs = gifs, loaded = true)
    }

    /** The trending GIFs (reference `FeaturedGifs`), once the relay offers GIFs. */
    suspend fun loadTrending() {
        if (!model.rich.state.value.relays.gif) return
        val r = call { it.gifSearch("", 50u) } ?: return
        _state.value = _state.value.copy(trending = r)
    }

    fun isFave(pack: String, index: Int): Boolean = _state.value.faves.any { it.pack == pack && it.index.toInt() == index }

    /** Adds or removes a favourite; returns true when the oldest was replaced (limit reached). */
    suspend fun fave(pack: String, index: Int, remove: Boolean): Boolean? =
        call { it.faveSticker(pack, index.toUInt(), remove) }.also { load() }

    suspend fun removeRecent(pack: String, index: Int) { call { it.removeRecentSticker(pack, index.toUInt()) }; load() }

    suspend fun clearRecent() { call { it.clearRecentStickers() }; load() }

    /** Sends a sticker; with Dynamic Pack Order its pack moves to the front (StickersActivity DynamicPackOrder). */
    suspend fun send(group: String, pack: String, index: Int): Boolean {
        val ok = model.rich.sendSticker(group, pack, index)
        if (ok && Looks.state.value.dynamicPackOrder && model.rich.state.value.packs.any { it.id == pack }) {
            call { it.moveStickerPackToFront(pack) }
            model.refresh()
        }
        load()
        return ok
    }

    suspend fun reorder(ids: List<String>) { call { it.reorderStickerPacks(ids) }; model.refresh() }

    suspend fun archive(id: String, archived: Boolean): Boolean =
        (call { it.archiveStickerPack(id, archived) } != null).also { model.refresh() }

    suspend fun gifBytes(id: String, preview: Boolean): ByteArray? = call { it.savedGifBytes(id, preview) }

    suspend fun sendSavedGif(group: String, id: String): Boolean =
        (call { it.sendSavedGif(group, id) } != null).also { load(); model.refresh() }

    /** A GIF from a search: sent through the relay, then saved by the engine. */
    suspend fun sendGif(group: String, gif: GifResult): Boolean = model.rich.sendGif(group, gif).also { load() }

    suspend fun removeSavedGif(id: String) { call { it.removeSavedGif(id) }; load() }

    /** "Save to GIFs" for a GIF from a search (fetched through the relay). */
    suspend fun saveFound(gif: GifResult): Boolean? {
        val bytes = call { it.gifMedia(gif.media) } ?: return null
        return call { it.saveGif(bytes, sniffMime(bytes), gif.title, gif.width, gif.height) }.also { load() }
    }

    companion object {
        /** The type of a GIF provider's answer (GIF, MP4 or WebM, else WebP). */
        fun sniffMime(b: ByteArray): String = when {
            b.size >= 4 && b[0] == 'G'.code.toByte() && b[1] == 'I'.code.toByte() && b[2] == 'F'.code.toByte() -> "image/gif"
            b.size >= 8 && String(b, 4, 4, Charsets.ISO_8859_1) == "ftyp" -> "video/mp4"
            b.size >= 4 && b[0] == 0x1A.toByte() && b[1] == 0x45.toByte() -> "video/webm"
            else -> "image/webp"
        }

        private val all = WeakHashMap<AppModel, StickerLists>()
        fun of(model: AppModel): StickerLists = synchronized(all) { all.getOrPut(model) { StickerLists(model) } }
    }
}

/** The panel's lists for this model. */
val AppModel.stickerLists: StickerLists get() = StickerLists.of(this)
