package app.tree.desktop

import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import app.tree.shared.*
import app.tree.ui.Route
import app.tree.ui.Tab
import app.tree.ui.Themes
import app.tree.ui.TreeNav
import app.tree.ui.TreePlatform
import app.tree.ui.TreeUi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Chat settings (ThemeActivity), themes and accents, auto-night, the settings top, log out,
 * the chat list (folder tabs, three lines, folder tags) and folders (FiltersSetupActivity /
 * FilterCreateActivity): the values, then screenshots day and night.
 */
class LookShotsTest {
    private val out = File(System.getenv("TREE_SHOTS") ?: "build/screenshots").apply { mkdirs() }

    private class Phone(d: DesktopPlatform, override val profilePath: String) : TreePlatform by d {
        override val isPhone = true
    }

    /** A phone 412 dp wide; [tall] pages get a long canvas so every row shows. */
    private fun shot(name: String, model: AppModel, platform: TreePlatform, nav: TreeNav, dark: Boolean, tall: Int = 900) = render(name, tall) { TreeUi(model, platform, nav, dark) }

    private fun render(name: String, tall: Int = 900, content: @Composable () -> Unit) {
        ImageComposeScene(width = 412 * 2, height = tall * 2, density = Density(2f)) { content() }.use { scene ->
            scene.render(0)
            Thread.sleep(400)
            scene.render(500_000_000L)
            Thread.sleep(200)
            val png = scene.render(1_000_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes
            File(out, "$name.png").writeBytes(png)
            assertTrue(png.size > 1000, name)
        }
    }

    @Test
    fun lookValues() {
        // Old whole-app text size becomes the message size once; the new fields read back.
        assertEquals(21, Look.parse("textScale=1.3").fontSize)
        val l = Look(fontSize = 20, bubbleRadius = 6, threeLines = true, dayTheme = "Day", darkTheme = "Dark Blue", nightTheme = "Dark Blue",
            accents = mapOf("Day" to 13, "Dark Blue" to 11), nightMode = "scheduled", nightFrom = 21 * 60, nightTo = 7 * 60, nightByLocation = true,
            nightLat = 37.5, nightLon = 127.0, nightBrightness = 0.4f, distanceUnits = 2, folderTags = true, folderColors = mapOf("회사" to 3, "가족" to -1), archiveHidden = true)
        assertEquals(l, Look.parse(Look.format(l)))
        assertEquals(17, Look.parse("bubbleRadius=99").bubbleRadius)
        assertEquals("Blue", Look.parse("dayTheme=Night").dayTheme) // a dark theme can't be the day theme
        // theme=system (before auto-night) means following the system.
        assertEquals("system", Look.parse("theme=system").nightMode)
        assertEquals("none", Look.parse("theme=dark").nightMode)

        // Theme.needSwitchToTheme: a schedule across midnight, adaptive, none.
        val s = Look(nightMode = "scheduled")
        assertTrue(s.isNight(false, 23 * 60))
        assertTrue(s.isNight(false, 3 * 60))
        assertFalse(s.isNight(true, 12 * 60))
        assertTrue(Look(nightMode = "adaptive").isNight(false, 0, light = 0.1f))
        assertFalse(Look(nightMode = "adaptive").isNight(true, 0, light = null))
        assertTrue(Look(nightMode = "none", theme = "dark").isNight(false, 0))
        assertEquals("Dark Blue", Look(nightMode = "none", theme = "dark", darkTheme = "Dark Blue").currentTheme(true))
        assertEquals("Night", Look(nightMode = "system", nightTheme = "Night", darkTheme = "Dark Blue").currentTheme(true))

        // Sunrise / sunset in Seoul on 21 June: about 05:11 and 19:57 KST.
        val (rise, set) = SunTimes.minutes(37.5665, 126.978, LocalDate.of(2026, 6, 21), ZoneId.of("Asia/Seoul"))
        assertTrue(rise in 5 * 60..5 * 60 + 20, "sunrise $rise")
        assertTrue(set in 19 * 60 + 48..20 * 60 + 5, "sunset $set")
    }

    @Test
    fun accents() {
        // Classic's default accent and Night's home accent keep the theme files' colours.
        assertEquals(0xFFE6F2FC.toInt(), Themes.colors("Blue", null).getValue("chat_outBubble"))
        assertEquals(0xFF366CAF.toInt(), Themes.colors("Night", null).getValue("chat_outBubble"))
        // A green accent on Classic recolours the blue-ish keys (Theme.changeColorAccent), not the others.
        val green = Themes.colors("Blue", 2)
        assertNotEquals(0xFF229AF0.toInt(), green.getValue("telegram_color"))
        assertEquals(0xFFFFFFFF.toInt(), green.getValue("windowBackgroundWhite"))
        val h = FloatArray(3).also { java.awt.Color.RGBtoHSB(green.getValue("telegram_color") shr 16 and 255, green.getValue("telegram_color") shr 8 and 255, green.getValue("telegram_color") and 255, it) }
        assertTrue(h[0] * 360 in 90f..150f, "green hue ${h[0] * 360}")
        // Day's home accent has its own bubble colour 6580DC with a gradient: the bubble starts there, white text.
        val day = Themes.colors("Day", null)
        assertEquals(0xFF6580DC.toInt(), day.getValue("chat_outBubble"))
        assertEquals(0xFFFFFFFF.toInt(), day.getValue("chat_messageTextOut"))
        // Accent lists: home first, then by id, highest first (Theme.sortAccents).
        assertEquals(listOf(99, 14, 13), Themes.accents.getValue("Blue").take(3).map { it.id })
        assertEquals(0, Themes.accents.getValue("Night").first().id)
        Themes.all.forEach { Themes.palette(it.key, null); Themes.accents.getValue(it.key).forEach { a -> Themes.palette(it.key, a.id) } }
    }

    @Test
    fun screens() = runBlocking {
        val url = System.getenv("TREE_URL")!!
        Strings.lang = Lang.KO
        val dir = Files.createTempDirectory("tree-look-shots").toString()
        val scope = CoroutineScope(Dispatchers.IO)
        val alice = AppModel(this, Dispatchers.IO)
        val bob = AppModel(this, Dispatchers.IO)
        val carol = AppModel(this, Dispatchers.IO)
        alice.createAccount("$dir/a.db", "pw", "정원", url, 8u)
        bob.createAccount("$dir/b.db", "pw", "민준", url, 8u)
        carol.createAccount("$dir/c.db", "pw", "서연", url, 8u)
        val pa = Phone(DesktopPlatform(alice, scope), "$dir/phone.db")
        Looks.open("$dir/phone.db")
        Looks.update { Look() }

        val dm = alice.newChat()!!
        alice.invite(dm, bob.state.value.account); bob.syncNow(); bob.accept(dm); alice.syncNow()
        alice.send(dm, "내일 몇 시에 볼까?")
        bob.syncNow(); bob.send(dm, "3시 어때? 역 앞 카페에서 👍 그리고 가는 길에 꽃집도 들르자, 엄마 생신이잖아")
        val g = alice.newChat()!!
        alice.renameGroup(g, "주말 등산 모임 🌲")
        alice.invite(g, bob.state.value.account); alice.invite(g, carol.state.value.account)
        bob.syncNow(); bob.accept(g); carol.syncNow(); carol.accept(g); alice.syncNow()
        carol.send(g, "이번 주 토요일 북한산 어때요?")
        alice.syncNow()
        alice.loadContacts()
        // Alice has Secretgram Premium (folder tags need it, as in the reference).
        System.getenv("TREE_ADMIN")?.let { admin ->
            val c = java.net.URI("$url/v1/accounts/${alice.state.value.account}/premium").toURL().openConnection() as java.net.HttpURLConnection
            c.requestMethod = "POST"; c.doOutput = true
            c.setRequestProperty("X-Tree-Admin", admin); c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write("""{"until": ${System.currentTimeMillis() / 1000 + 30 * 86400}}""".toByteArray()) }
            assertEquals(200, c.responseCode)
            alice.refreshPremium()
        }

        // Folders: one made by hand with a chat and a kind, its hand-filed chats read back.
        assertTrue(alice.createFolder("친구"))
        assertTrue(alice.fileChat("친구", dm))
        assertTrue(alice.setFolderRules("친구", uniffi.tree_ffi.FolderRules(false, false, true, false, false, true, false, false, emptyList())))
        assertEquals(listOf(dm), alice.folderHandChats("친구"))
        assertTrue(dm in alice.state.value.folders.first { it.name == "친구" }.chats)
        assertTrue(alice.createFolder("회사"))
        Looks.update { it.copy(folderColors = mapOf("친구" to 3, "회사" to 5)) }

        // Chat settings, long page, day and night; the night page; browse themes.
        val settings = { p: String -> TreeNav().apply { tab = Tab.SETTINGS; push(Route.Settings(p)) } }
        shot("look-01-chat-settings-light", alice, pa, settings("chats"), dark = false, tall = 2900)
        shot("look-02-chat-settings-dark", alice, pa, settings("chats"), dark = true, tall = 2900)
        Looks.update { it.copy(nightMode = "scheduled") }
        shot("look-03-night-scheduled-light", alice, pa, settings("night"), dark = false, tall = 1300)
        Looks.update { it.copy(nightMode = "adaptive") }
        shot("look-04-night-adaptive-dark", alice, pa, settings("night"), dark = true, tall = 1300)
        Looks.update { it.copy(nightMode = "system") }
        shot("look-05-browse-themes-light", alice, pa, settings("themes"), dark = false)
        shot("look-06-browse-themes-dark", alice, pa, settings("themes"), dark = true)

        // Other themes and accents on a chat, and bigger text with tight corners.
        alice.openChat(g)
        Looks.update { it.copy(dayTheme = "Day") }
        shot("look-07-chat-day-theme", alice, pa, TreeNav().apply { push(Route.Chat(g)) }, dark = false)
        Looks.update { it.copy(dayTheme = "Arctic Blue", accents = mapOf("Arctic Blue" to 13)) }
        shot("look-08-chat-arctic-accent", alice, pa, TreeNav().apply { push(Route.Chat(g)) }, dark = false)
        Looks.update { it.copy(darkTheme = "Dark Blue", nightTheme = "Dark Blue", accents = mapOf("Dark Blue" to 11)) }
        shot("look-09-chat-darkblue-accent", alice, pa, TreeNav().apply { push(Route.Chat(g)) }, dark = true)
        shot("look-10-chats-darkblue", alice, pa, TreeNav(), dark = true)
        Looks.update { Look(fontSize = 22, bubbleRadius = 4) }
        shot("look-11-chat-size22-corners4", alice, pa, TreeNav().apply { push(Route.Chat(g)) }, dark = true)
        alice.openChat(null)

        // Chat list: folder tabs, three lines, folder tags (Show Folder Tags), day and night.
        Looks.update { Look(threeLines = true, folderTags = true, folderColors = mapOf("친구" to 3, "회사" to 5)) }
        shot("look-12-chats-three-lines-light", alice, pa, TreeNav(), dark = false)
        shot("look-13-chats-three-lines-dark", alice, pa, TreeNav(), dark = true)
        alice.showFolder("친구")
        shot("look-14-chats-folder-dark", alice, pa, TreeNav(), dark = true)
        alice.showFolder(null)
        Looks.update { Look() }

        // Folders and the editor.
        shot("look-15-folders-light", alice, pa, settings("folders"), dark = false, tall = 1300)
        shot("look-16-folders-dark", alice, pa, settings("folders"), dark = true, tall = 1300)
        shot("look-17-folder-edit-dark", alice, pa, TreeNav().apply { push(Route.FolderEdit("친구")) }, dark = true, tall = 1300)
        shot("look-18-folder-new-light", alice, pa, TreeNav().apply { push(Route.FolderEdit("")) }, dark = false, tall = 1300)

        // Settings: the top (big header), search, log out.
        shot("look-19-settings-light", alice, pa, TreeNav().apply { tab = Tab.SETTINGS }, dark = false)
        shot("look-20-settings-dark", alice, pa, TreeNav().apply { tab = Tab.SETTINGS }, dark = true)
        render("look-21-settings-search") { app.tree.ui.TreeTheme(dark = true, font = pa.font) { androidx.compose.material3.Surface(androidx.compose.ui.Modifier.fillMaxSize(), color = androidx.compose.material3.MaterialTheme.colorScheme.background) { androidx.compose.foundation.layout.Column { app.tree.ui.SettingsSearchResults(TreeNav(), "알림") } } } }
        assertTrue(app.tree.ui.settingsIndex().any { it.title == "자동 밤 모드" })
        shot("look-22-logout-dark", alice, pa, settings("logout"), dark = true)

        // Log out closes the profile; it opens again with its passphrase.
        alice.logOut()
        assertFalse(alice.state.value.signedIn)
        assertTrue(alice.openProfile("$dir/a.db", "pw"))
        assertTrue(alice.state.value.signedIn)
    }
}
