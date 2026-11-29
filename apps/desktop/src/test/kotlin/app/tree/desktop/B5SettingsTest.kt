package app.tree.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import app.tree.shared.*
import app.tree.ui.Route
import app.tree.ui.Tab
import app.tree.ui.TreeNav
import app.tree.ui.TreePlatform
import app.tree.ui.TreeUi
import app.tree.ui.sortContacts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Settings wave B5: Notifications and Sounds, Data and Storage, Power
 * Saving, Devices, Auto-lock and the contacts' sort, as rules (no server),
 * through the model (a real local server) and as screens (day and night).
 */
class B5SettingsTest {
    private val url = System.getenv("TREE_URL")
    private val dir = Files.createTempDirectory("tree-b5").toString()
    private val out = File(System.getenv("TREE_SHOTS") ?: "build/screenshots").apply { mkdirs() }

    private fun chat(id: String, others: Int = 1, channel: Boolean = false, muted: Boolean = false, unread: Int = 0) =
        Chat(id, "chat $id", "accepted", null, unread, muted = muted, channel = channel, others = others, peer = if (others == 1 && !channel) "p$id" else null)

    // --- rules ---

    @Test
    fun notifySettingsRoundTripAndDefaults() {
        val d = NotifyPrefs()
        // Reference defaults: badge on, muted chats not counted, messages counted; in-app all on; repeat 60 min.
        assertTrue(d.badgeShow && !d.badgeMuted && d.badgeMessages)
        assertTrue(d.inAppSounds && d.inAppVibrate && d.inAppPreview && d.inChatSound && d.inAppPopup)
        assertTrue(d.contactJoined && d.pinned)
        assertEquals(60, d.repeatMinutes)
        assertEquals(1, d.type(NotifyType.GROUP).priority)
        assertEquals(3, d.chat("x").priority)
        val p = d.withType(NotifyType.GROUP) { it.copy(offUntil = 99, preview = false, sound = Notify.SOUND_NONE, vibrate = 3, popup = 2, priority = 4) }
            .withChat("ab12") { it.copy(notify = true, custom = true, preview = false, smartCount = 3, smartDelay = 120) }
            .copy(badgeMuted = true, inAppSounds = false, repeatMinutes = 240, storiesAll = false)
        assertEquals(p, Notify.parse(Notify.format(p)))
        assertEquals(NotifyPrefs(), Notify.parse("nonsense\ntype.group.vibrate=x\nrepeatMinutes=7"))
        // A chat back at its defaults is not kept.
        assertTrue(p.withChat("ab12") { ChatNotify() }.chats.isEmpty())
    }

    @Test
    fun notifyDecisions() {
        val now = 1_000_000L
        val dm = chat("d1")
        val grp = chat("g1", others = 3)
        val ch = chat("c1", channel = true)
        assertEquals(NotifyType.PRIVATE, Notify.typeOf(dm))
        assertEquals(NotifyType.GROUP, Notify.typeOf(grp))
        assertEquals(NotifyType.CHANNEL, Notify.typeOf(ch))
        val base = NotifyPrefs()
        val out = assertNotNull(Notify.decide(base, grp, "t", "hello", showText = true, foreground = false, open = false, now = now))
        assertEquals("hello", out.text)
        assertTrue(out.banner && out.sound)
        // The engine said names only: never text.
        assertNull(Notify.decide(base, grp, "t", "hello", false, false, false, now)!!.text)
        // Groups off: nothing, unless the chat is an exception that is on.
        val off = base.withType(NotifyType.GROUP) { it.copy(offUntil = Long.MAX_VALUE / 2) }
        assertNull(Notify.decide(off, grp, "t", "x", true, false, false, now))
        assertNotNull(Notify.decide(off, dm, "t", "x", true, false, false, now), "other types unaffected")
        assertNotNull(Notify.decide(off.withChat(grp.id) { it.copy(notify = true) }, grp, "t", "x", true, false, false, now))
        // Off until a time: on again after it.
        val until = base.withType(NotifyType.GROUP) { it.copy(offUntil = now + 10) }
        assertNull(Notify.decide(until, grp, "t", "x", true, false, false, now))
        assertNotNull(Notify.decide(until, grp, "t", "x", true, false, false, now + 11))
        // Message preview off (type), or off in the chat's own settings.
        assertNull(Notify.decide(base.withType(NotifyType.GROUP) { it.copy(preview = false) }, grp, "t", "x", true, false, false, now)!!.text)
        assertNull(Notify.decide(base.withChat(grp.id) { it.copy(custom = true, preview = false) }, grp, "t", "x", true, false, false, now)!!.text)
        // Sound: no sound for the type; a chat's own sound wins.
        val quiet = base.withType(NotifyType.GROUP) { it.copy(sound = Notify.SOUND_NONE) }
        assertFalse(Notify.decide(quiet, grp, "t", "x", true, false, false, now)!!.sound)
        // In the app: In-App Sounds / Preview.
        val inApp = base.copy(inAppSounds = false, inAppPreview = false, inAppVibrate = false)
        val fg = Notify.decide(inApp, grp, "t", "x", true, foreground = true, open = false, now = now)!!
        assertTrue(fg.banner && !fg.sound && fg.text == null && fg.vibrate == 2)
        assertTrue(Notify.decide(inApp, grp, "t", "x", true, foreground = false, open = false, now = now)!!.sound, "in-app rules only in front")
        // The open chat: only the in-chat sound, and nothing without it.
        val open = Notify.decide(base, grp, "t", "x", true, true, open = true, now = now)!!
        assertTrue(!open.banner && open.sound)
        assertNull(Notify.decide(base.copy(inChatSound = false), grp, "t", "x", true, true, true, now))
    }

    @Test
    fun badgeCounter() {
        val chats = listOf(chat("a", unread = 3), chat("b", unread = 2, muted = true), chat("c"))
        assertEquals(3, Notify.badge(NotifyPrefs(), chats))
        assertEquals(5, Notify.badge(NotifyPrefs(badgeMuted = true), chats))
        assertEquals(1, Notify.badge(NotifyPrefs(badgeMessages = false), chats))
        assertEquals(0, Notify.badge(NotifyPrefs(badgeShow = false), chats))
        // Exceptions: chats with their own settings, or muted while the type is on.
        val p = NotifyPrefs().withChat("a") { it.copy(custom = true, sound = Notify.SOUND_NONE) }
        assertEquals(listOf("a", "b"), Notify.exceptions(p, chats, NotifyType.PRIVATE, 1000).map { it.id })
    }

    @Test
    fun autoDownloadPresets() {
        // The reference strings (DownloadController.java:260-263).
        assertEquals(listOf(13, 13, 13, 13), DownloadPreset.HIGH.mask)
        assertEquals(15728640L, DownloadPreset.HIGH.video)
        assertEquals(512000L, DownloadPreset.LOW.document)
        assertEquals(DownloadPreset.MEDIUM, DownloadPreset.parse(DownloadPreset.MEDIUM.format()))
        val d = DataPrefs()
        assertEquals(DownloadPreset.MEDIUM, d.mobile)
        assertEquals(DownloadPreset.HIGH, d.wifi)
        assertEquals(DownloadPreset.LOW, d.roaming)
        // Wi-Fi: photos to 1 MB, videos to 15 MB, files to 3 MB, every kind of chat.
        assertTrue(DataRules.wants(d, DataRules.NET_WIFI, DataRules.PHOTO, DataRules.GROUPS, 900_000))
        assertFalse(DataRules.wants(d, DataRules.NET_WIFI, DataRules.PHOTO, DataRules.GROUPS, 2_000_000))
        assertTrue(DataRules.wants(d, DataRules.NET_WIFI, DataRules.DOCUMENT, DataRules.CHANNELS, 3_000_000))
        // Roaming (low): photos only.
        assertFalse(DataRules.wants(d, DataRules.NET_ROAMING, DataRules.VIDEO, DataRules.CONTACTS, 10))
        // Voice messages always; offline nothing else.
        assertTrue(DataRules.wants(d.copy(wifi = d.wifi.copy(enabled = false)), DataRules.NET_WIFI, DataRules.AUDIO, DataRules.PM, 10))
        assertFalse(DataRules.wants(d, null, DataRules.PHOTO, DataRules.PM, 10))
        // A kind of chat switched off for a type.
        val noGroupsVideo = d.withPreset(DataRules.NET_WIFI, d.wifi.copy(mask = d.wifi.mask.toMutableList().also { it[DataRules.GROUPS] = DataRules.PHOTO }))
        assertFalse(DataRules.wants(noGroupsVideo, DataRules.NET_WIFI, DataRules.VIDEO, DataRules.GROUPS, 10))
        assertTrue(DataRules.wants(noGroupsVideo, DataRules.NET_WIFI, DataRules.VIDEO, DataRules.PM, 10))
        // The engine option lets through what the presets may want.
        assertEquals("wifi+mobile:15360k", DataRules.engineOption(d))
        val off = d.copy(mobile = d.mobile.copy(enabled = false), roaming = d.roaming.copy(enabled = false))
        assertEquals("wifi:15360k", DataRules.engineOption(off))
        assertTrue(DataRules.engineOption(off.copy(wifi = d.wifi.copy(enabled = false))).startsWith("never"))
        // The reference size slider: 500 KB at 0, 1 MB at a quarter, 2000 MB at the end, and back.
        assertEquals(500L * 1024, DataRules.sliderSize(0f))
        assertEquals(1024L * 1024, DataRules.sliderSize(0.25f))
        assertEquals(DataRules.MAX_FILE, DataRules.sliderSize(1f))
        assertEquals(0.5f, DataRules.sliderProgress(DataRules.sliderSize(0.5f)), 0.01f)
        // Kinds of media and the file.
        assertEquals(DataRules.AUDIO, DataRules.typeOf("audio/ogg", voice = true, gif = false, videoNote = false))
        assertEquals(DataRules.VIDEO, DataRules.typeOf("image/gif", false, gif = true, videoNote = false))
        val p = d.copy(keepMedia = listOf(DataRules.KEEP_WEEK, DataRules.KEEP_DAY, DataRules.KEEP_FOREVER, DataRules.KEEP_TWO_DAYS), cacheLimitGb = 5, streaming = false, lessDataCalls = 3,
            gallery = listOf(SaveGallery(true, false), SaveGallery(), SaveGallery(false, true, 5_000_000)))
        assertEquals(p, DataRules.parse(DataRules.format(p)))
        assertEquals(DataPrefs(), DataRules.parse("mobile=1_2\nkeepMedia=9,9\ncacheLimitGb=3"))
        assertEquals(listOf(5, 16, 32, Int.MAX_VALUE), DataRules.cacheChoices(64f))
        assertEquals(listOf(2, Int.MAX_VALUE), DataRules.cacheChoices(4f))
    }

    @Test
    fun keepMediaAndCacheLimit() {
        fun f(path: String, at: Long, size: Long, group: String?) = uniffi.tree_ffi.CachedMediaInfo(path, size.toULong(), at, group, "", "image/jpeg", false, false, false)
        val now = 100 * 86_400L
        val files = listOf(f("old-dm", now - 10 * 86_400, 10, "dm"), f("old-group", now - 3 * 86_400, 10, "grp"), f("new-group", now - 3600, 10, "grp"), f("old-channel", now - 8 * 86_400, 10, "ch"))
        val kind = { g: String? -> when (g) { "grp" -> 1; "ch" -> 2; else -> 0 } }
        // Defaults: private forever, groups a month, channels a week.
        assertEquals(listOf("old-channel"), DataRules.toClean(DataPrefs(), files, kind, now))
        val day = DataPrefs(keepMedia = listOf(DataRules.KEEP_FOREVER, DataRules.KEEP_DAY, DataRules.KEEP_FOREVER, DataRules.KEEP_TWO_DAYS))
        assertEquals(listOf("old-group"), DataRules.toClean(day, files, kind, now))
        // Over the cache limit (2 GB): the oldest go first until it fits.
        val limited = DataPrefs(keepMedia = List(4) { DataRules.KEEP_FOREVER }, cacheLimitGb = 2)
        val gb = files.map { it.copy(size = (1000L * 1024 * 1024).toULong()) }
        assertEquals(listOf("old-dm", "old-channel"), DataRules.toClean(limited, gb, kind, now))
    }

    @Test
    fun liteModeAutoLockAndSorting() {
        // Reference PRESET_HIGH = 262143 minus Liquid Glass (lite_mode6 migration: LiteMode.java:270).
        assertEquals(262143 and LiteMode.LIQUID_GLASS.inv(), LiteMode.PRESET_HIGH)
        val l = Look()
        assertTrue(LiteMode.on(l, LiteMode.CHAT_BACKGROUND, saving = false))
        val off = LiteMode.toggled(l, LiteMode.CHAT_BACKGROUND, false)
        assertFalse(LiteMode.on(off, LiteMode.CHAT_BACKGROUND, false))
        assertTrue(LiteMode.on(off, LiteMode.CHAT, false), "the group stays on while one of its parts is")
        assertFalse(LiteMode.on(l, LiteMode.CHAT_BACKGROUND, saving = true), "low power mode turns everything off")
        assertEquals(off, Look.parse(Look.format(off)))
        assertEquals(Look(powerSaver = 100, smoothTransitions = false, contactsByName = true), Look.parse(Look.format(Look(powerSaver = 100, smoothTransitions = false, contactsByName = true))))
        // Low power mode: 0 never, 100 always, else at or below the level.
        assertFalse(LiteMode.powerSaving(0, 1))
        assertTrue(LiteMode.powerSaving(100, null))
        assertTrue(LiteMode.powerSaving(10, 10))
        assertFalse(LiteMode.powerSaving(10, 11))
        assertFalse(LiteMode.powerSaving(10, null), "no battery: on mains")
        // Auto-lock: Disabled, 1 min, 5 min, 1 h, 5 h; default 1 h.
        assertEquals(listOf(0, 60, 300, 3600, 18000), AutoLock.CHOICES)
        assertEquals(3600, AutoLock.DEFAULT)
        assertFalse(AutoLock.due(0, 59_000, 60))
        assertTrue(AutoLock.due(0, 60_000, 60))
        assertFalse(AutoLock.due(0, 10_000_000, 0), "disabled never locks by itself")
        assertFalse(AutoLock.due(null, 10_000_000, 60))
        // Contacts: by last seen, newest first, unknown last; or by name.
        val cs = listOf(ContactRow("1", "다현", false, false, seen = 10), ContactRow("2", "가람", false, false), ContactRow("3", "나리", false, false, seen = 50))
        assertEquals(listOf("나리", "다현", "가람"), sortContacts(cs, byName = false).map { it.name })
        assertEquals(listOf("가람", "나리", "다현"), sortContacts(cs, byName = true).map { it.name })
    }

    // --- through the model ---

    @Test
    fun modelNotificationsStorageAndDevices() = runBlocking {
        val url = url ?: return@runBlocking
        Notifies.resetAll()
        val alice = AppModel(this, Dispatchers.IO)
        val bob = AppModel(this, Dispatchers.IO)
        assertTrue(alice.createAccount("$dir/m-alice.db", "pw", "alice", url, 8u))
        assertTrue(bob.createAccount("$dir/m-bob.db", "pw", "bob", url, 8u))
        val shown = mutableListOf<NotifyOut>()
        bob.notifyOut = { shown += it }
        assertTrue(bob.setFeature("user.notification_content", true))
        val g = assertNotNull(alice.newChat())
        assertTrue(alice.invite(g, bob.state.value.account))
        bob.syncNow(); bob.accept(g); alice.syncNow()
        bob.foreground = false

        // A private chat notifies with its text and the default sound.
        assertTrue(alice.send(g, "hello"))
        bob.syncNow()
        assertEquals("hello", shown.last().text)
        assertTrue(shown.last().sound && shown.last().banner)
        // Private chats off: nothing; the chat as an exception that is on: again.
        Notifies.update { it.withType(NotifyType.PRIVATE) { t -> t.copy(offUntil = Long.MAX_VALUE / 2) } }
        val n = shown.size
        assertTrue(alice.send(g, "quiet"))
        bob.syncNow()
        assertEquals(n, shown.size)
        Notifies.update { it.withChat(g) { c -> c.copy(notify = true, custom = true, preview = false, sound = Notify.SOUND_NONE) } }
        assertTrue(alice.send(g, "exception"))
        bob.syncNow()
        assertEquals(n + 1, shown.size)
        assertNull(shown.last().text, "the chat's own Message Preview is off")
        assertFalse(shown.last().sound, "the chat's own sound: none")
        // The open chat: only the in-chat sound.
        bob.openChat(g)
        assertTrue(alice.send(g, "while open"))
        bob.syncNow()
        assertTrue(!shown.last().banner && shown.last().sound)
        bob.openChat(null)
        // Pinned messages notify while the switch is on.
        Notifies.resetAll()
        alice.openChat(g)
        val first = alice.state.value.messages.first { it.text == "hello" }
        val before = shown.size
        alice.pinMessage(g, first.id, null)
        bob.syncNow()
        assertEquals(before + 1, shown.size)
        Notifies.update { it.copy(pinned = false) }
        alice.pinMessage(g, alice.state.value.messages.first { it.text == "quiet" }.id, null)
        bob.syncNow()
        assertEquals(before + 1, shown.size)
        Notifies.resetAll()

        // Storage: a received photo opened into the cache knows its chat; keep media for
        // private chats of one day removes it two days later.
        val media = File(dir, "bob-media").path
        assertTrue(alice.sendMedia(g, ByteArray(2000) { it.toByte() }, "photo.jpg", "image/jpeg"))
        bob.syncNow()
        val msg = bob.state.value.files.values.first { it.name == "photo.jpg" }
        assertNotNull(bob.openFile(msg.msgId, media))
        val info = bob.cachedMediaInfo()
        assertEquals(1, info.size)
        assertEquals(g, info[0].group)
        assertEquals(DataRules.Section.PHOTOS, DataRules.sectionOf(info[0]))
        assertEquals(0u, bob.applyKeepMedia()?.files, "forever by default for private chats")
        DataStore.update { it.copy(keepMedia = listOf(DataRules.KEEP_DAY, DataRules.KEEP_MONTH, DataRules.KEEP_WEEK, DataRules.KEEP_TWO_DAYS)) }
        assertEquals(1u, bob.applyKeepMedia(System.currentTimeMillis() / 1000 + 2 * 86_400)?.files)
        assertTrue(bob.cachedMediaInfo().isEmpty())
        DataStore.update { DataPrefs() }
        // Auto-download follows the presets: the engine option, then Wi-Fi photos off for private chats.
        assertTrue(bob.applyAutoDownload())
        assertEquals("wifi+mobile:15360k", bob.state.value.features.first { it.key == "user.auto_download" }.option)
        bob.setNetwork(uniffi.tree_ffi.NetworkKind.WIFI)
        val photo = msg.copy(size = 1000u)
        assertTrue(bob.autoDownloadWanted(g, photo))
        DataStore.update { it.withPreset(DataRules.NET_WIFI, it.wifi.copy(mask = it.wifi.mask.map { m -> m and DataRules.PHOTO.inv() })) }
        assertFalse(bob.autoDownloadWanted(g, photo))
        DataStore.roaming = true
        bob.setNetwork(uniffi.tree_ffi.NetworkKind.MOBILE)
        assertTrue(bob.autoDownloadWanted(g, photo), "roaming: the low preset (photos)")
        DataStore.roaming = false
        DataStore.update { DataPrefs() }

        // Devices: this device describes itself; "if inactive for" from the reference choices.
        bob.sessions.thisDevice = ThisDevice("Test PC", "Linux", "6.8", "Secretgram Desktop", "1.0.0")
        bob.syncNow()
        bob.sessions.load()
        val s = bob.sessions.state.value
        assertEquals(1, s.devices.size)
        assertTrue(s.devices[0].current)
        assertEquals("Test PC", s.devices[0].model)
        assertEquals(183, s.ttlDays)
        assertEquals(listOf(7, 90, 183, 365), bob.sessions.choices())
        assertTrue(bob.sessions.setTtl(90))
        assertEquals(90, bob.sessions.state.value.ttlDays)
        assertFalse(bob.sessions.setTtl(30))
        bob.clearMessages()
        assertEquals(0, bob.sessions.terminateOthers())

        // Contacts know when their 1:1 chat last saw them.
        alice.announceSeen(); bob.syncNow()
        bob.loadContacts()
        assertTrue(bob.state.value.contacts.any { it.account == alice.state.value.account })
        alice.stop(); bob.stop()
    }

    // --- screens ---

    private class Phone(d: DesktopPlatform, override val profilePath: String) : TreePlatform by d {
        override val isPhone = true
    }

    private fun shot(name: String, model: AppModel, platform: TreePlatform, nav: TreeNav, dark: Boolean) {
        ImageComposeScene(width = 412 * 2, height = 900 * 2, density = Density(2f)) { TreeUi(model, platform, nav, dark) }.use { scene ->
            scene.render(0)
            Thread.sleep(300)
            scene.render(500_000_000L)
            Thread.sleep(150)
            val png = scene.render(1_000_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes
            File(out, "$name.png").writeBytes(png)
            assertTrue(png.size > 1000, name)
        }
    }

    @Test
    fun screens() = runBlocking {
        val url = url ?: return@runBlocking
        Strings.lang = Lang.KO
        val scope = CoroutineScope(Dispatchers.IO)
        val alice = AppModel(this, Dispatchers.IO)
        val bob = AppModel(this, Dispatchers.IO)
        assertTrue(alice.createAccount("$dir/s-alice.db", "pw", "정원", url, 8u))
        assertTrue(bob.createAccount("$dir/s-bob.db", "pw", "민준", url, 8u))
        val g = assertNotNull(alice.newChat())
        assertTrue(alice.invite(g, bob.state.value.account))
        bob.syncNow(); bob.accept(g); alice.syncNow()
        assertTrue(bob.send(g, "안녕하세요"))
        alice.syncNow()
        val grp = assertNotNull(alice.newChat())
        alice.renameGroup(grp, "주말 등산 모임")
        alice.invite(grp, bob.state.value.account)
        bob.syncNow(); bob.accept(grp); alice.syncNow()
        alice.sessions.thisDevice = ThisDevice("정원의 노트북", "Linux", "6.8", "Secretgram Desktop", "1.0.0")
        alice.syncNow()
        val platform = Phone(DesktopPlatform(alice, scope), "$dir/phone.db")
        Notifies.open("$dir/phone.db"); DataStore.open("$dir/phone.db"); AutoLock.open("$dir/phone.db")
        Notifies.resetAll()
        // One exception, so the type screen lists it.
        Notifies.update { it.withChat(grp) { c -> c.copy(custom = true, sound = Notify.SOUND_NONE) } }
        alice.mute(g, 3600)
        assertTrue(alice.setFeature("user.app_lock", true, "passphrase"))
        alice.loadFeatures()

        fun at(vararg pages: String): TreeNav = TreeNav().also { n -> n.tab = Tab.SETTINGS; pages.forEach { n.push(Route.Settings(it)) } }
        val pages = listOf(
            "b5-notifications" to arrayOf("notifications"),
            "b5-notify-group" to arrayOf("notifications", "notify/group"),
            "b5-notify-stories" to arrayOf("notifications", "notify/stories"),
            "b5-notify-chat" to arrayOf("notifications", "notify-chat/$g"),
            "b5-data" to arrayOf("data"),
            "b5-storage" to arrayOf("data", "data/storage"),
            "b5-autodownload-wifi" to arrayOf("data", "data/auto/1"),
            "b5-gallery" to arrayOf("data", "data/gallery/0"),
            "b5-power" to arrayOf("power"),
            "b5-devices" to arrayOf("devices"),
            "b5-security" to arrayOf("security"),
        )
        for ((name, path) in pages) for (dark in listOf(false, true)) shot("$name-${if (dark) "night" else "day"}", alice, platform, at(*path), dark)
        alice.loadContacts()
        for (dark in listOf(false, true)) shot("b5-contacts-${if (dark) "night" else "day"}", alice, platform, TreeNav().also { it.tab = Tab.CONTACTS }, dark)
        AutoLock.set(AutoLock.DEFAULT)
        alice.stop(); bob.stop()
    }
}
