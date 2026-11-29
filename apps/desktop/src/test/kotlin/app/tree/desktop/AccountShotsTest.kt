package app.tree.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import app.tree.shared.AccountPrivacy
import app.tree.shared.AppModel
import app.tree.shared.Lang
import app.tree.shared.Strings
import app.tree.ui.Route
import app.tree.ui.Tab
import app.tree.ui.TreeNav
import app.tree.ui.TreePlatform
import app.tree.ui.TreeUi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import uniffi.tree_ffi.BirthdayDate
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Wave B4 (account and privacy): the model against a real server, and
 * screenshots of every new screen, day and night (AccountScreens.kt,
 * SearchAndMedia.kt).
 */
class AccountShotsTest {
    private val url = System.getenv("TREE_URL")!!
    private val out = File(System.getenv("TREE_SHOTS") ?: "build/screenshots").apply { mkdirs() }

    private class Phone(d: DesktopPlatform, override val profilePath: String) : TreePlatform by d {
        override val isPhone = true
    }

    private fun shot(name: String, model: AppModel, platform: TreePlatform, nav: () -> TreeNav, dark: Boolean? = null) {
        for (d in if (dark == null) listOf(false, true) else listOf(dark)) {
            ImageComposeScene(width = 412 * 2, height = 900 * 2, density = Density(2f)) { TreeUi(model, platform, nav(), d) }.use { scene ->
                scene.render(0)
                Thread.sleep(500)
                scene.render(500_000_000L)
                Thread.sleep(300)
                val img = scene.render(1_000_000_000L)
                val png = img.encodeToData(EncodedImageFormat.PNG)!!.bytes
                File(out, "b4-$name-${if (d) "night" else "day"}.png").writeBytes(png)
                assertTrue(png.size > 1000, name)
            }
        }
    }

    @Test
    fun labelsFollowTheReference() {
        Strings.lang = Lang.EN
        // LocaleController.formatTTLString.
        assertEquals("1 day", AccountPrivacy.ttlLabel(86400))
        assertEquals("1 week", AccountPrivacy.ttlLabel(7 * 86400))
        assertEquals("1 week 3 days", AccountPrivacy.ttlLabel(10 * 86400))
        assertEquals("1 month", AccountPrivacy.ttlLabel(31 * 86400))
        assertEquals("1 year", AccountPrivacy.ttlLabel(365 * 86400))
        assertEquals("Never", AccountPrivacy.pickerLabel(0))
        assertEquals("3 weeks", AccountPrivacy.pickerLabel(21 * 86400))
        // PrivacySettingsActivity.formatRulesString.
        val r = { a: String, plus: Int, minus: Int -> uniffi.tree_ffi.PrivacyRuleInfo("bio", a, List(plus) { "p$it" }, List(minus) { "m$it" }, true) }
        assertEquals("Everybody", AccountPrivacy.ruleLabel(r("everybody", 0, 0)))
        assertEquals("Everybody (-2)", AccountPrivacy.ruleLabel(r("everybody", 0, 2)))
        assertEquals("My Contacts (-1, +3)", AccountPrivacy.ruleLabel(r("contacts", 3, 1)))
        assertEquals("Nobody (+1)", AccountPrivacy.ruleLabel(r("nobody", 1, 0)))
        // UserInfoActivity.birthdayString.
        assertEquals("Mar 5, 1990", AccountPrivacy.birthdayLabel(BirthdayDate(5u, 3u, 1990u)))
        assertEquals("Mar 5", AccountPrivacy.birthdayLabel(BirthdayDate(5u, 3u, null)))
        assertEquals(29, AccountPrivacy.daysIn(2, null))
        assertEquals(28, AccountPrivacy.daysIn(2, 2023))
        assertEquals("7d", AccountPrivacy.ttlOption(7 * 86400))
        assertEquals(31 * 86400L, AccountPrivacy.optionSeconds("31d"))
        Strings.lang = Lang.KO
        assertEquals("1990년 3월 5일", AccountPrivacy.birthdayLabel(BirthdayDate(5u, 3u, 1990u)))
        assertEquals("내 연락처 (+1)", AccountPrivacy.ruleLabel(r("contacts", 1, 0)))
    }

    @Test
    fun accountPrivacyScreens() = runBlocking {
        Strings.lang = Lang.KO
        val dir = Files.createTempDirectory("tree-b4").toString()
        val scope = CoroutineScope(Dispatchers.IO)
        val alice = AppModel(this, Dispatchers.IO)
        val bob = AppModel(this, Dispatchers.IO)
        assertTrue(alice.createAccount("$dir/a.db", "pw", "정원", url, 8u))
        assertTrue(bob.createAccount("$dir/b.db", "pw", "민준", url, 8u))

        // A 1:1 chat; the default auto-delete timer reaches chats Alice starts.
        assertTrue(alice.account.setDefaultTtl(AccountPrivacy.WEEK))
        val dm = alice.newChat()!!
        alice.openChat(dm)
        val ttl = alice.state.value.chatFeatures.first { it.key == "chat.disappearing" }
        assertTrue(ttl.applied); assertEquals("7d", ttl.option)
        assertTrue(alice.account.setDefaultTtl(null))
        alice.account.load(); assertNull(alice.account.state.value.defaultTtl)
        alice.invite(dm, bob.state.value.account)
        bob.syncNow(); bob.accept(dm); alice.syncNow()
        alice.send(dm, "자료는 https://example.org/hike 에 있어요")
        bob.syncNow()
        bob.send(dm, "고마워요!")
        alice.syncNow()
        // A turned-off timer in the 1:1 chat again (the per-chat popup).
        assertTrue(alice.account.setChatTtl(dm, null))

        // Bob's profile: names, bio, birthday; Alice is his contact, so she gets the birthday.
        bob.loadContacts()
        assertFalse(bob.account.saveProfile("", "", "", null), "the first name is required")
        assertTrue(bob.account.saveProfile("민준", "김", "등산 좋아하는 개발자", BirthdayDate(5u, 3u, 1990u)))
        assertEquals("민준 김", bob.state.value.name)
        bob.account.load()
        assertEquals("등산 좋아하는 개발자", bob.account.state.value.profile?.bio)
        // Bio: everybody; birthday: everybody too (so a non-contact sees it here).
        assertTrue(bob.account.setRule("birthday", "everybody", emptyList(), emptyList()))
        bob.syncNow(); alice.syncNow(); bob.syncNow(); alice.syncNow()
        alice.openChat(dm)
        val bobMember = alice.state.value.members.first { it.account == bob.state.value.account }
        val about = alice.account.memberAbout(dm, bobMember.id)
        assertNotNull(about)
        assertEquals("등산 좋아하는 개발자", about.bio)
        assertEquals(1990.toUShort(), about.birthday?.year)

        // Alice: her own profile, rules with exceptions, recent searches.
        assertTrue(alice.account.saveProfile("정원", "", "Secretgram 만드는 중", BirthdayDate(12u, 11u, null)))
        assertTrue(alice.account.setRule("last_seen", "contacts", emptyList(), listOf(bob.state.value.account)))
        alice.account.load()
        assertEquals("내 연락처 (-1)", AccountPrivacy.ruleLabel(alice.account.state.value.rules["last_seen"]))
        assertTrue(alice.state.value.features.first { it.key == "user.last_seen" }.applied)
        alice.account.noteRecent(dm)
        assertEquals(listOf(dm), alice.account.state.value.recent)

        val pa = Phone(DesktopPlatform(alice, scope), "$dir/phone.db")
        alice.loadContacts(); alice.loadFeatures(); alice.loadDevices()
        shot("account", alice, pa, { TreeNav().apply { tab = Tab.SETTINGS; push(Route.Settings("account")) } })
        shot("privacy", alice, pa, { TreeNav().apply { tab = Tab.SETTINGS; push(Route.Settings("privacy")) } })
        shot("rule-lastseen", alice, pa, { TreeNav().apply { tab = Tab.SETTINGS; push(Route.Account("rule:last_seen")) } })
        shot("rule-birthday", alice, pa, { TreeNav().apply { tab = Tab.SETTINGS; push(Route.Account("rule:birthday")) } })
        shot("rule-forwards", alice, pa, { TreeNav().apply { tab = Tab.SETTINGS; push(Route.Account("rule:forwards")) } })
        shot("rule-invites", alice, pa, { TreeNav().apply { tab = Tab.SETTINGS; push(Route.Account("rule:invites")) } })
        shot("autodelete", alice, pa, { TreeNav().apply { tab = Tab.SETTINGS; push(Route.Account("autodelete")) } })
        shot("blocked", alice, pa, { TreeNav().apply { tab = Tab.SETTINGS; push(Route.Account("blocked")) } })
        shot("username", alice, pa, { TreeNav().apply { tab = Tab.SETTINGS; push(Route.Account("username")) } })
        shot("ttlchats", alice, pa, { TreeNav().apply { tab = Tab.SETTINGS; push(Route.Account("ttlchats:604800")) } })
        alice.openChat(dm)
        shot("dm-info", alice, pa, { TreeNav().apply { push(Route.ChatInfo(dm)) } })
        alice.openChat(null)
        shot("search-recent", alice, pa, { TreeNav().apply { startSearch = "" } })
        shot("search-query", alice, pa, { TreeNav().apply { startSearch = "고마" } })
        alice.stop(); bob.stop()
    }
}
