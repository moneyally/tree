package app.tree.shared

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import uniffi.tree_ffi.FetchedLinkInfo
import uniffi.tree_ffi.Preview

/**
 * The link preview of the text being written (reference ChatActivity searchLinks /
 * showFieldPanelForWebPage 15991-16033, MessagePreviewView "Link" tab 1110-1205).
 * The page is fetched by this device (tree-client link_preview.rs), never by the
 * server; the preview, with its picture as an encrypted blob, goes inside the
 * encrypted message. `loading`: "Getting Link Info..." (GettingLinkInfo).
 */
data class LinkDraft(
    val url: String,
    val loading: Boolean = true,
    val info: FetchedLinkInfo? = null,
    /** "Move Up" (invert_media): the preview above the text. */
    val above: Boolean = false,
    /** "Shrink Photo" (force_small_media). */
    val small: Boolean = false,
    /** "Do Not Preview": this link is sent without one. */
    val removed: Boolean = false,
) {
    val hasMedia: Boolean get() = info?.image != null
}

class LinkPreviews(private val model: AppModel) {
    private val _state = MutableStateFlow<Map<String, LinkDraft>>(emptyMap())
    /** Chat -> the draft's preview. */
    val state: StateFlow<Map<String, LinkDraft>> = _state.asStateFlow()

    /** Scales a fetched picture down and drops its metadata: (JPEG bytes, width, height). Set by the UI. */
    var shrink: ((ByteArray) -> Triple<ByteArray, Int, Int>?)? = null

    private val images = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()

    /** The text changed: finds its first link and fetches its page (once per link). */
    suspend fun onText(chat: String, text: String) {
        val url = uniffi.tree_ffi.firstLink(text)
        val cur = _state.value[chat]
        if (url == null) { if (cur != null) _state.update { it - chat }; return }
        if (cur?.url == url) return
        // Released: nothing is fetched (user.link_preview, "Link Previews").
        if (model.state.value.features.any { it.key == "user.link_preview" && !it.applied }) { _state.update { it - chat }; return }
        _state.update { it + (chat to LinkDraft(url)) }
        val info = model.call { it.fetchLinkPreview(url) }
        _state.update { m ->
            val d = m[chat]?.takeIf { it.url == url } ?: return@update m
            if (info == null) m - chat else m + (chat to d.copy(loading = false, info = info))
        }
    }

    fun remove(chat: String) = _state.update { m -> m[chat]?.let { m + (chat to it.copy(removed = true)) } ?: m }
    fun setAbove(chat: String, on: Boolean) = _state.update { m -> m[chat]?.let { m + (chat to it.copy(above = on)) } ?: m }
    fun setSmall(chat: String, on: Boolean) = _state.update { m -> m[chat]?.let { m + (chat to it.copy(small = on)) } ?: m }
    fun clear(chat: String) = _state.update { it - chat }

    /**
     * The preview to send with [text] (null: none, removed, or still loading),
     * its picture uploaded as an encrypted blob; the draft is cleared.
     */
    suspend fun take(chat: String, text: String): Preview? {
        val d = _state.value[chat]
        clear(chat)
        if (d == null || d.removed || d.loading || d.info == null || !text.contains(d.url.removePrefix("https://").removePrefix("http://"))) return null
        val i = d.info
        val picture = i.image?.let { raw ->
            val (bytes, w, h) = shrink?.invoke(raw) ?: return@let null
            model.call { it.attachPreviewImage(bytes, "image/jpeg", w.toUInt(), h.toUInt()) }
        }
        return Preview(i.url, i.title, i.description, i.site, picture, d.above, d.small)
    }

    /** A preview's picture (from the Tree server, never the site), cached for this session. */
    suspend fun image(p: Preview): ByteArray? {
        val img = p.image ?: return null
        images[img.blob]?.let { return it }
        return model.call { it.previewImage(img) }?.also { images[img.blob] = it }
    }

    /** The draft's own picture before sending (as fetched). */
    fun draftImage(chat: String): ByteArray? = _state.value[chat]?.info?.image
}
