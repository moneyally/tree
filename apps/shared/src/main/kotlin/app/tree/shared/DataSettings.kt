package app.tree.shared

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import uniffi.tree_ffi.Attachment
import uniffi.tree_ffi.CachedMediaInfo
import java.io.File

// Data and Storage (reference DataSettingsActivity, DataAutoDownloadActivity,
// CacheControlActivity, SaveToGallerySettingsActivity). The engine decides
// whether a received file may download by itself at all (user.auto_download:
// only from contacts and own devices, never view-once, the network and the
// size its option allows); these device settings narrow it per network
// (mobile / Wi-Fi / roaming), per kind of file and per kind of chat, as the
// reference's DownloadController presets do.

/** One network's auto-download preset (reference DownloadController.Preset). */
data class DownloadPreset(
    val enabled: Boolean,
    /** Per kind of chat ([DataRules.CONTACTS], PM, GROUPS, CHANNELS): which types ([DataRules.PHOTO] | VIDEO | DOCUMENT). */
    val mask: List<Int>,
    /** Largest photo / video / file that downloads by itself (bytes). */
    val photo: Long,
    val video: Long,
    val document: Long,
    val preloadVideo: Boolean,
    val preloadMusic: Boolean,
    val preloadStories: Boolean,
) {
    /** The reference's `mask_mask_mask_mask_photo_video_doc_audio_preloadVideo_preloadMusic_enabled_lessCallData_bitrate_preloadStories`. */
    fun format(): String = (mask.map { it.toString() } + listOf(photo, video, document, 524288L).map { it.toString() } +
        listOf(preloadVideo, preloadMusic, enabled).map { if (it) "1" else "0" } + listOf("0", "100", if (preloadStories) "1" else "0")).joinToString("_")

    /** Any type on for any kind of chat. */
    val any: Boolean get() = mask.any { it != 0 }

    fun sameAs(o: DownloadPreset) = mask == o.mask && photo == o.photo && video == o.video && document == o.document &&
        preloadVideo == o.preloadVideo && preloadMusic == o.preloadMusic && preloadStories == o.preloadStories

    companion object {
        /** Reference Preset(String) (DownloadController.java:118-160); null if malformed. */
        fun parse(s: String): DownloadPreset? {
            val a = s.split('_')
            if (a.size < 11) return null
            val n = a.map { it.toLongOrNull() ?: return null }
            return DownloadPreset(
                enabled = n[10] == 1L, mask = n.take(4).map { (it.toInt() and DataRules.ALL_TYPES) },
                photo = n[4], video = n[5], document = n[6], preloadVideo = n[8] == 1L, preloadMusic = n[9] == 1L,
                preloadStories = n.getOrNull(13) == 1L,
            )
        }

        /** Defaults (DownloadController.java:260-263); low has no story preload (:265). */
        val LOW = parse("1_1_1_1_1048576_512000_512000_524288_0_0_1_1_50_0")!!
        val MEDIUM = parse("13_13_13_13_1048576_10485760_1048576_524288_1_1_1_0_100_1")!!
        val HIGH = parse("13_13_13_13_1048576_15728640_3145728_524288_1_1_1_0_100_1")!!
        val PRESETS = listOf(LOW, MEDIUM, HIGH)
    }
}

/** Save to Gallery for one kind of chat (SaveToGallerySettingsHelper: off, 100 MB video limit). */
data class SaveGallery(val photo: Boolean = false, val video: Boolean = false, val limitVideo: Long = DataRules.SAVE_VIDEO_DEFAULT) {
    val enabled: Boolean get() = photo || video
}

data class DataPrefs(
    /** Mobile data = medium, Wi-Fi = high, roaming = low (DownloadController.java:270-272). */
    val mobile: DownloadPreset = DownloadPreset.MEDIUM,
    val wifi: DownloadPreset = DownloadPreset.HIGH,
    val roaming: DownloadPreset = DownloadPreset.LOW,
    /** Private chats, groups, channels. */
    val gallery: List<SaveGallery> = List(3) { SaveGallery() },
    /** Keep media per private chats / groups / channels / stories, in [DataRules.KEEP] values (CacheByChatsController.getDefault:38-47). */
    val keepMedia: List<Int> = listOf(DataRules.KEEP_FOREVER, DataRules.KEEP_MONTH, DataRules.KEEP_WEEK, DataRules.KEEP_TWO_DAYS),
    /** Maximum cache size in GB; [Int.MAX_VALUE]: no limit (`cache_limit`, CacheControlActivity.java:2568). */
    val cacheLimitGb: Int = Int.MAX_VALUE,
    /** `EnableStreaming` (SharedConfig.streamMedia, default true: SharedConfig.java:299). */
    val streaming: Boolean = true,
    /** "Use less data for calls": 0 never, 1 mobile, 2 always, 3 roaming (DataSettingsActivity.java:450-460). */
    val lessDataCalls: Int = 0,
) {
    fun preset(network: Int): DownloadPreset = when (network) { DataRules.NET_MOBILE -> mobile; DataRules.NET_WIFI -> wifi; else -> roaming }
    fun withPreset(network: Int, p: DownloadPreset) = when (network) { DataRules.NET_MOBILE -> copy(mobile = p); DataRules.NET_WIFI -> copy(wifi = p); else -> copy(roaming = p) }
    val isDefaultDownload: Boolean get() = mobile == DataPrefs().mobile && wifi == DataPrefs().wifi && roaming == DataPrefs().roaming
}

object DataRules {
    // Types (DownloadController.java:48-51) and kinds of chat (:53-56).
    const val PHOTO = 1
    const val AUDIO = 2
    const val VIDEO = 4
    const val DOCUMENT = 8
    const val ALL_TYPES = PHOTO or AUDIO or VIDEO or DOCUMENT
    const val CONTACTS = 0
    const val PM = 1
    const val GROUPS = 2
    const val CHANNELS = 3
    // Networks (DataAutoDownloadActivity currentType 0/1/2).
    const val NET_MOBILE = 0
    const val NET_WIFI = 1
    const val NET_ROAMING = 2
    /** Keep media values (CacheByChatsController.java:15-22). */
    const val KEEP_WEEK = 0
    const val KEEP_MONTH = 1
    const val KEEP_FOREVER = 2
    const val KEEP_DAY = 3
    const val KEEP_TWO_DAYS = 6
    /** Order of the keep-media menu (KeepMediaPopupView.java:65-76). */
    val KEEP = listOf(KEEP_DAY, KEEP_TWO_DAYS, KEEP_WEEK, KEEP_MONTH, KEEP_FOREVER)
    /** Cache size choices in GB (CacheControlActivity.java:2546-2558: by the device's size). */
    fun cacheChoices(deviceGb: Float): List<Int> = buildList {
        if (deviceGb <= 17) add(2)
        if (deviceGb > 5) add(5)
        if (deviceGb > 16) add(16)
        if (deviceGb > 32) add(32)
        add(Int.MAX_VALUE)
    }
    const val SAVE_VIDEO_DEFAULT = 100L * 1024 * 1024
    /** Largest size the slider reaches (FileLoader.DEFAULT_MAX_FILE_SIZE = 2000 MB). */
    const val MAX_FILE = 1024L * 1024 * 2000

    /** The reference size slider (MaxFileSizeCell.java:79-100): 500 KB … 2000 MB in four quarters. */
    fun sliderSize(progress: Float): Long {
        var p = progress.coerceIn(0f, 1f)
        var size = 500L * 1024
        if (p <= 0.25f) return size + (524L * 1024 * (p / 0.25f)).toLong()
        p -= 0.25f; size += 524L * 1024
        if (p < 0.25f) return size + (9L * 1024 * 1024 * (p / 0.25f)).toLong()
        p -= 0.25f; size += 9L * 1024 * 1024
        if (p <= 0.25f) return size + (90L * 1024 * 1024 * (p / 0.25f)).toLong()
        p -= 0.25f; size += 90L * 1024 * 1024
        return size + ((MAX_FILE - size) * (p / 0.25f)).toLong()
    }

    /** The slider position of a size (MaxFileSizeCell.setSize:117-131). */
    fun sliderProgress(size: Long): Float {
        var s = size - 500L * 1024
        if (s < 524L * 1024) return (s.toFloat() / (524 * 1024)).coerceAtLeast(0f) * 0.25f
        s -= 524L * 1024
        if (s < 9L * 1024 * 1024) return 0.25f + s.toFloat() / (9 * 1024 * 1024) * 0.25f
        s -= 9L * 1024 * 1024
        if (s < 90L * 1024 * 1024) return 0.5f + s.toFloat() / (90 * 1024 * 1024) * 0.25f
        s -= 90L * 1024 * 1024
        return (0.75f + s.toFloat() / (MAX_FILE - 100L * 1024 * 1024) * 0.25f).coerceAtMost(1f)
    }

    /** The type of a received file: voice messages count as audio (always downloaded: AutoDownloadAudioInfo). */
    fun typeOf(mime: String, voice: Boolean, gif: Boolean, videoNote: Boolean): Int = when {
        voice -> AUDIO
        gif || videoNote || mime.startsWith("video/") -> VIDEO
        mime.startsWith("image/") -> PHOTO
        else -> DOCUMENT
    }

    /** The kind of chat (reference DownloadController.canDownloadMedia: contact, private, group, channel). */
    fun chatKind(chat: Chat?, fromContact: Boolean): Int = when {
        chat == null -> PM
        chat.channel -> CHANNELS
        chat.peer == null && chat.others > 0 -> GROUPS
        fromContact -> CONTACTS
        else -> PM
    }

    /**
     * Whether this device wants a file the engine allowed to download by
     * itself: voice messages always; otherwise the current network's preset
     * must be on and include the type for the kind of chat, within its size.
     */
    fun wants(p: DataPrefs, network: Int?, type: Int, kind: Int, size: Long): Boolean {
        if (type == AUDIO) return true
        val pr = p.preset(network ?: return false)
        if (!pr.enabled || (pr.mask[kind] and type) == 0) return false
        val max = when (type) { PHOTO -> pr.photo; VIDEO -> pr.video; else -> pr.document }
        return size <= max
    }

    /**
     * The `user.auto_download` option that lets through everything the
     * presets may want (the engine's own rules then still apply): the
     * networks with an enabled preset and the largest size any of them allows.
     */
    fun engineOption(p: DataPrefs): String {
        fun max(pr: DownloadPreset) = if (pr.enabled && pr.any) maxOf(pr.photo, pr.video, pr.document) else -1L
        val m = maxOf(max(p.mobile), max(p.roaming)); val w = max(p.wifi)
        val net = when { m >= 0 -> "wifi+mobile"; w >= 0 -> "wifi"; else -> "never" }
        val bytes = maxOf(m, w, 1L)
        return "$net:${(bytes + 1023) / 1024}k"
    }

    /** Keep media in seconds (null: forever). */
    fun keepSeconds(v: Int): Long? = when (v) {
        KEEP_DAY -> 86_400L; KEEP_TWO_DAYS -> 2 * 86_400L; KEEP_WEEK -> 7 * 86_400L; KEEP_MONTH -> 30 * 86_400L; else -> null
    }

    /** Storage usage sections (CacheControlActivity.java:693-722): photos, videos, documents, music, voice. */
    enum class Section { PHOTOS, VIDEOS, DOCUMENTS, MUSIC, VOICE }

    fun sectionOf(c: CachedMediaInfo): Section = when {
        c.voice -> Section.VOICE
        c.gif || c.videoNote || c.mime.startsWith("video/") -> Section.VIDEOS
        c.mime.startsWith("image/") -> Section.PHOTOS
        c.mime.startsWith("audio/") -> Section.MUSIC
        else -> Section.DOCUMENTS
    }

    /**
     * Files to remove now: those older than their chat kind's "keep media"
     * period, then the oldest ones while the total is above the maximum
     * cache size (MaxCacheSizeInfo). `kindOf`: 0 private, 1 group, 2 channel.
     */
    fun toClean(p: DataPrefs, files: List<CachedMediaInfo>, kindOf: (String?) -> Int, now: Long): List<String> {
        val gone = mutableListOf<String>()
        val kept = mutableListOf<CachedMediaInfo>()
        for (f in files.sortedBy { it.at }) {
            val keep = keepSeconds(p.keepMedia[kindOf(f.group).coerceIn(0, 2)])
            if (keep != null && now - f.at > keep) gone += f.path else kept += f
        }
        if (p.cacheLimitGb != Int.MAX_VALUE) {
            val limit = p.cacheLimitGb.toLong() * 1000 * 1024 * 1024
            var total = kept.sumOf { it.size.toLong() }
            for (f in kept) {
                if (total <= limit) break
                gone += f.path
                total -= f.size.toLong()
            }
        }
        return gone
    }

    // --- the file ---

    fun parse(text: String): DataPrefs {
        val kv = text.lines().mapNotNull { l -> l.indexOf('=').takeIf { it > 0 }?.let { l.substring(0, it) to l.substring(it + 1) } }.toMap()
        val d = DataPrefs()
        fun gallery(i: Int): SaveGallery {
            val v = kv["gallery$i"]?.split('_') ?: return d.gallery[i]
            return SaveGallery(v.getOrNull(0) == "1", v.getOrNull(1) == "1", v.getOrNull(2)?.toLongOrNull()?.coerceIn(1, 4L * 1000 * 1024 * 1024) ?: SAVE_VIDEO_DEFAULT)
        }
        return DataPrefs(
            mobile = kv["mobile"]?.let { DownloadPreset.parse(it) } ?: d.mobile,
            wifi = kv["wifi"]?.let { DownloadPreset.parse(it) } ?: d.wifi,
            roaming = kv["roaming"]?.let { DownloadPreset.parse(it) } ?: d.roaming,
            gallery = List(3) { gallery(it) },
            keepMedia = kv["keepMedia"]?.split(',')?.mapNotNull { it.toIntOrNull()?.takeIf { v -> v in KEEP } }?.takeIf { it.size == 4 } ?: d.keepMedia,
            cacheLimitGb = kv["cacheLimitGb"]?.toIntOrNull()?.takeIf { it in listOf(2, 5, 16, 32, Int.MAX_VALUE) } ?: d.cacheLimitGb,
            streaming = kv["streaming"]?.toBooleanStrictOrNull() ?: d.streaming,
            lessDataCalls = kv["lessDataCalls"]?.toIntOrNull()?.coerceIn(0, 3) ?: d.lessDataCalls,
        )
    }

    fun format(p: DataPrefs): String = buildString {
        appendLine("mobile=${p.mobile.format()}")
        appendLine("wifi=${p.wifi.format()}")
        appendLine("roaming=${p.roaming.format()}")
        p.gallery.forEachIndexed { i, g -> appendLine("gallery$i=${if (g.photo) 1 else 0}_${if (g.video) 1 else 0}_${g.limitVideo}") }
        appendLine("keepMedia=${p.keepMedia.joinToString(",")}")
        appendLine("cacheLimitGb=${p.cacheLimitGb}")
        appendLine("streaming=${p.streaming}")
        appendLine("lessDataCalls=${p.lessDataCalls}")
    }
}

/** The device's [DataPrefs], in `<profile>.data`. */
object DataStore {
    private val flow = MutableStateFlow(DataPrefs())
    val state: StateFlow<DataPrefs> = flow
    private var file: File? = null

    /** The platform says the device is roaming (Android); the roaming preset then applies to mobile data. */
    @Volatile var roaming = false
    /** The last network the app reported ([DataRules.NET_MOBILE] / NET_WIFI), null while offline. */
    @Volatile var network: Int? = null

    fun open(profilePath: String) {
        val f = File("$profilePath.data")
        if (f == file) return
        file = f
        flow.value = runCatching { DataRules.parse(f.readText()) }.getOrDefault(DataPrefs())
    }

    fun update(change: (DataPrefs) -> DataPrefs) {
        val next = change(flow.value)
        if (next == flow.value) return
        flow.value = next
        file?.let { f -> runCatching { f.parentFile?.mkdirs(); f.writeText(DataRules.format(next)) } }
    }

    /** The preset in force: roaming overrides mobile. */
    fun currentNetwork(): Int? = network?.let { if (it == DataRules.NET_MOBILE && roaming) DataRules.NET_ROAMING else it }
}

/** Applies the presets to the engine's `user.auto_download` option (kept applied; the presets decide). */
suspend fun AppModel.applyAutoDownload(): Boolean {
    val want = DataRules.engineOption(DataStore.state.value)
    val f = state.value.features.firstOrNull { it.key == "user.auto_download" }
    if (f != null && f.applied && f.option == want) return true
    return setFeature("user.auto_download", true, want)
}

/** Whether this device's presets want a file the engine let download by itself. */
fun AppModel.autoDownloadWanted(group: String, file: Attachment): Boolean {
    val chat = state.value.chats.firstOrNull { it.id == group }
    // The engine only lets through files from contacts and own devices.
    val kind = DataRules.chatKind(chat, fromContact = true)
    val type = DataRules.typeOf(file.mime, file.voice, file.gif, file.videoNote)
    return DataRules.wants(DataStore.state.value, DataStore.currentNetwork(), type, kind, file.size.toLong())
}

/** Downloaded files on this device with their chat and type (Storage Usage). */
suspend fun AppModel.cachedMediaInfo(): List<CachedMediaInfo> = call { it.cachedMediaInfo() } ?: emptyList()

/** Removes these downloaded files ("Clear Cache" for the chosen sections). */
suspend fun AppModel.removeCachedMedia(paths: List<String>): uniffi.tree_ffi.StorageCleanReport? =
    if (paths.isEmpty()) uniffi.tree_ffi.StorageCleanReport(0u, 0uL) else call { it.removeCachedMedia(paths) }

/** Keep media and maximum cache size, applied now; returns what was removed. */
suspend fun AppModel.applyKeepMedia(now: Long = System.currentTimeMillis() / 1000): uniffi.tree_ffi.StorageCleanReport? {
    val files = cachedMediaInfo()
    val chats = state.value.chats.associateBy { it.id }
    val gone = DataRules.toClean(DataStore.state.value, files, { g ->
        val c = g?.let { chats[it] }
        when (c?.let { Notify.typeOf(it) }) { NotifyType.CHANNEL -> 2; NotifyType.GROUP -> 1; else -> 0 }
    }, now)
    return removeCachedMedia(gone)
}

/** Total bytes of a folder (the app's own files on disk). */
suspend fun AppModel.folderSize(dir: File?): Long = withContext(io) { dir?.walkTopDown()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L }
