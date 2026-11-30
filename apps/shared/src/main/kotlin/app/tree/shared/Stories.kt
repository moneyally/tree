package app.tree.shared

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import uniffi.tree_ffi.StealthInfo
import uniffi.tree_ffi.StoryInfo
import uniffi.tree_ffi.StoryLimitsInfo
import uniffi.tree_ffi.StoryOptionsInfo
import uniffi.tree_ffi.StoryPeerInfo
import uniffi.tree_ffi.StoryPrivacyInfo
import uniffi.tree_ffi.StoryViewsInfo
import uniffi.tree_ffi.TextEntity
import uniffi.tree_ffi.TreeEvent

/**
 * Stories (reference `ui/Stories`), end-to-end encrypted: the engine
 * (`crates/tree-client/src/stories.rs`, PROTOCOL.md 8.17) keeps them; this
 * model feeds the stories row, the viewer, the editor, the privacy sheet,
 * "Posts" and the archive.
 */
class StoriesModel internal constructor(private val model: AppModel) {
    data class Ui(
        /** The row (`DialogStoriesCell`): this account first, then others. */
        val peers: List<StoryPeerInfo> = emptyList(),
        val limits: StoryLimitsInfo? = null,
        val stealth: StealthInfo? = null,
        val closeFriends: List<String> = emptyList(),
        val hideFrom: List<String> = emptyList(),
        /** Bumped whenever stories change, so open screens reload. */
        val version: Int = 0,
    )

    private val _state = MutableStateFlow(Ui())
    val state: StateFlow<Ui> = _state.asStateFlow()

    /** Circles shown above the chats (not hidden); hidden ones go to the archive row. */
    fun rowPeers(archive: Boolean): List<StoryPeerInfo> =
        _state.value.peers.filter { p -> if (archive) p.hidden else p.mine || (!p.hidden && p.count > 0u) }

    suspend fun load() {
        val peers = model.call { it.storyPeers() } ?: return
        val limits = model.call { it.storyLimits() }
        val stealth = model.call { it.stealth() }
        val close = model.call { it.closeFriends() } ?: emptyList()
        val hide = model.call { it.storyHideFrom() } ?: emptyList()
        _state.update { Ui(peers, limits, stealth, close, hide, it.version + 1) }
    }

    internal suspend fun onEvent(e: TreeEvent.Story) {
        load()
    }

    suspend fun stories(owner: String): List<StoryInfo> = model.call { it.peerStories(owner) } ?: emptyList()

    suspend fun kept(owner: String, album: String? = null): List<StoryInfo> = model.call { it.keptStories(owner, album) } ?: emptyList()

    suspend fun archive(): List<StoryInfo> = model.call { it.storyArchive() } ?: emptyList()

    suspend fun media(owner: String, id: String): ByteArray? = model.call { it.storyMedia(owner, id) }

    suspend fun canSave(owner: String, id: String): Boolean = model.call { it.canSaveStory(owner, id) } ?: false

    /** Posts a story; null on failure (the error shows). */
    suspend fun post(media: ByteArray, mime: String, caption: String, entities: List<TextEntity>, options: StoryOptionsInfo, channel: String? = null): String? {
        val id = model.call { s ->
            if (channel != null) s.postChannelStory(channel, media, mime, caption, entities, options)
            else s.postStory(media, mime, caption, entities, options)
        }
        load()
        return id
    }

    suspend fun view(owner: String, id: String) {
        model.call { it.viewStory(owner, id) }
        load()
    }

    suspend fun react(owner: String, id: String, emoji: String, remove: Boolean): Boolean {
        val ok = model.call { it.reactStory(owner, id, emoji, remove) } != null
        load()
        return ok
    }

    suspend fun reply(owner: String, id: String, text: String): Boolean = model.call { it.replyStory(owner, id, text) } != null

    suspend fun delete(id: String): Boolean {
        val ok = model.call { it.deleteStory(id) } != null
        load()
        return ok
    }

    suspend fun edit(
        id: String,
        caption: String? = null,
        privacy: StoryPrivacyInfo? = null,
        keep: Boolean? = null,
        allowScreenshots: Boolean? = null,
        albums: List<String>? = null,
    ): Boolean {
        val ok = model.call { it.editStory(id, caption, emptyList(), privacy, keep, allowScreenshots, albums) } != null
        load()
        return ok
    }

    suspend fun views(id: String): StoryViewsInfo? = model.call { it.storyViews(id) }

    suspend fun setHidden(owner: String, hidden: Boolean) {
        model.call { it.setStoriesHidden(owner, hidden) }
        load()
    }

    suspend fun setMuted(owner: String, muted: Boolean) {
        model.call { it.setStoriesMuted(owner, muted) }
        load()
    }

    suspend fun setCloseFriends(accounts: List<String>) {
        model.call { it.setCloseFriends(accounts) }
        load()
    }

    suspend fun setHideFrom(accounts: List<String>) {
        model.call { it.setStoryHideFrom(accounts) }
        load()
    }

    /** "Hide My View" (premium); null when refused (no premium, cooldown). */
    suspend fun activateStealth(): StealthInfo? {
        val s = model.call { it.activateStealth() }
        load()
        return s
    }

    /** The story a chat message answers ("Reply privately..."). */
    suspend fun replyOf(group: String, msg: String): uniffi.tree_ffi.StoryRefInfo? = model.call { it.storyReplyOf(group, msg) }

    companion object {
        /** Lifetimes (CaptionStory.periods): 6, 12, 24, 48 hours. */
        val PERIODS = listOf(6 * 3600L, 12 * 3600L, 86400L, 2 * 86400L)
        const val DEFAULT_PERIOD = 86400L
        /** A photo story shows this long (PeerStoriesView IMAGE_LIVE_TIME). */
        const val IMAGE_MS = 10_000L

        fun options(
            privacy: StoryPrivacyInfo = StoryPrivacyInfo("everyone", emptyList(), emptyList()),
            period: Long = DEFAULT_PERIOD,
            keep: Boolean = false,
            allowScreenshots: Boolean = true,
            albums: List<String> = emptyList(),
            width: Int? = null,
            height: Int? = null,
        ) = StoryOptionsInfo(period, keep, allowScreenshots, privacy, albums, width?.toUInt(), height?.toUInt(), null)
    }
}
