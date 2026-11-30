package app.tree.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import app.tree.shared.*
import app.tree.ui.LocalAccounts
import app.tree.ui.Route
import app.tree.ui.Tab
import app.tree.ui.TreeNav
import app.tree.ui.TreePlatform
import app.tree.ui.TreeUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
 * Several accounts on one device (Accounts.kt, reference UserConfig / MainTabsActivity
 * openAccountSelector / SettingsActivity AccountCell / UserInfoActivity): adding up to 3
 * (4 with Premium), switching, no data of one account in another, notifications labelled
 * per account and "All Accounts", unlocking after a restart, log out to the next account.
 * Then screenshots day and night.
 */
class AccountsTest {
    private val out = File(System.getenv("TREE_SHOTS") ?: "build/screenshots").apply { mkdirs() }
    private val url = System.getenv("TREE_URL")!!

    private class Phone(d: DesktopPlatform, override val profilePath: String) : TreePlatform by d {
        override val isPhone = true
    }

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

    private suspend fun until(what: String, check: suspend () -> Boolean) {
        repeat(60) { if (check()) return; delay(250) }
        error("timed out: $what")
    }

    @Test
    fun severalAccountsStaySeparate() = runBlocking {
        val dir = Files.createTempDirectory("tree-accounts").toFile()
        val shown = mutableListOf<Triple<String, String?, String?>>()
        val acc = Accounts(this, dir, Dispatchers.IO) { m -> m.accountNotifier = { t, x, a -> shown += Triple(t, x, a) } }
        try {
            // First run: slot 0 signs up like before (Onboarding), and is an account.
            val first = acc.active.value
            assertEquals(dir.resolve("profile.db").path, acc.pathOf(0))
            assertTrue(first.createAccount(acc.pathOf(0), "same pass", "Minjun Kim", url, 8u))
            until("first row") { acc.state.value.rows.size == 1 }
            assertTrue(acc.canShowAdd)

            // Add Account → a new slot with its own file; the screens show its sign-up.
            assertEquals(1, acc.startAdding())
            val second = acc.active.value
            assertTrue(second !== first)
            assertFalse(second.state.value.signedIn)
            // Add Account screenshot: the sign-up screens with a back arrow.
            val ap = Phone(DesktopPlatform(second, kotlinx.coroutines.GlobalScope, acc.pathOf(1)), acc.pathOf(1))
            for (dark in listOf(false, true)) render("acc06_add_${if (dark) "night" else "day"}") { CompositionLocalProvider(LocalAccounts provides acc) { TreeUi(second, ap, TreeNav(), dark) } }
            // Back before signing up: the first account again, no slot used.
            acc.cancelAdding()
            assertTrue(acc.active.value === first)
            assertEquals(1, acc.startAdding())
            val work = acc.active.value
            assertTrue(work.createAccount(acc.pathOf(1), "same pass", "Seoyeon Lee", url, 8u))
            until("second account") { acc.state.value.rows.size == 2 && acc.state.value.adding == null }
            assertEquals(1, acc.state.value.active)
            assertTrue(acc.active.value === work)

            // Third, then the limit: 3 without Premium (UserConfig.java:28-29).
            assertEquals(2, acc.startAdding())
            val third = acc.active.value
            assertTrue(third.createAccount(acc.pathOf(2), "other pass", "Third", url, 8u))
            until("third") { acc.state.value.rows.size == 3 && acc.state.value.adding == null }
            assertTrue(acc.canShowAdd, "the row shows (fewer than 4), the limit sheet answers")
            assertNull(acc.startAdding(), "3 accounts without Premium")

            // Nothing of one account in another: a chat made in the first is not in the second.
            acc.switchTo(0)
            assertTrue(acc.active.value === first)
            val g = assertNotNull(first.newChat())
            work.refresh()
            assertTrue(work.state.value.chats.none { it.id == g })
            assertTrue(first.state.value.account != work.state.value.account)
            assertEquals("Minjun Kim", first.state.value.name)
            assertEquals("Seoyeon Lee", work.state.value.name)
            // The profiles are separate encrypted files.
            assertTrue(File(acc.pathOf(0)).exists() && File(acc.pathOf(1)).exists() && File(acc.pathOf(2)).exists())
            val index = File(dir, Accounts.INDEX).readText()
            assertFalse(index.contains("Minjun") || index.contains(first.state.value.account), "the index holds no names or ids")

            // A message to the second account while the first is shown: labelled with the account's first name.
            val friend = AppModel(this, Dispatchers.IO)
            assertTrue(friend.createAccount("${dir.path}/friend.db", "pw", "Friend", url, 8u))
            val fg = assertNotNull(friend.newChat())
            assertTrue(friend.invite(fg, work.state.value.account))
            work.syncNow()
            work.accept(fg)
            friend.syncNow()
            assertTrue(friend.send(fg, "hello work"))
            work.syncNow()
            until("labelled notification") { shown.any { it.third == "Seoyeon" } }
            // "All Accounts" off: the account not shown stays quiet (NotificationsController.java:385).
            acc.setAllAccounts(false)
            shown.clear()
            assertTrue(friend.send(fg, "second"))
            work.syncNow()
            delay(500)
            assertTrue(shown.isEmpty(), "inactive accounts are quiet: $shown")
            acc.setAllAccounts(true)

            // Restart: the profiles open again; the passphrase that opened one opens those that share it.
            acc.close()
            friend.stop()
            val again = Accounts(this, dir, Dispatchers.IO)
            try {
                assertEquals(0, again.state.value.active)
                assertEquals(3, again.state.value.rows.size)
                assertTrue(again.state.value.rows.none { it.unlocked })
                assertTrue(again.active.value.openProfile(again.pathOf(0), "same pass"))
                assertEquals(1, again.unlockOthers("same pass"))
                until("unlocked rows") { again.state.value.rows.count { it.unlocked } == 2 }
                assertFalse(again.state.value.rows.first { it.slot == 2 }.unlocked, "another passphrase stays locked")
                assertFalse(again.unlock(2, "wrong"))
                assertTrue(again.unlock(2, "other pass"))
                until("third open") { again.state.value.rows.all { it.unlocked } }
                // Log out of the shown account: the next open one is shown (LogoutActivity → switchToAccount).
                again.switchTo(2)
                again.active.value.logOut()
                until("next account") { again.active.value.state.value.signedIn }
                assertTrue(again.state.value.active != 2)
                // Screenshots of the switcher places, day and night.
                again.switchTo(0)
                shots(again)
            } finally { again.close() }
        } finally {
            acc.close()
        }
    }

    private suspend fun shots(acc: Accounts) {
        val model = acc.active.value
        model.refresh()
        val d = DesktopPlatform(model, kotlinx.coroutines.GlobalScope, acc.pathOf(0))
        val p = Phone(d, acc.pathOf(0))
        for (dark in listOf(false, true)) {
            val n = if (dark) "night" else "day"
            val home = TreeNav().apply { tab = Tab.SETTINGS }
            render("acc01_settings_$n", 1100) { CompositionLocalProvider(LocalAccounts provides acc) { TreeUi(model, p, home, dark) } }
            val account = TreeNav().apply { tab = Tab.SETTINGS; push(Route.Settings("account")) }
            render("acc02_account_$n", 1500) { CompositionLocalProvider(LocalAccounts provides acc) { TreeUi(model, p, account, dark) } }
            val notif = TreeNav().apply { tab = Tab.SETTINGS; push(Route.Settings("notifications")) }
            render("acc03_notifications_$n", 900) { CompositionLocalProvider(LocalAccounts provides acc) { TreeUi(model, p, notif, dark) } }
            val logout = TreeNav().apply { tab = Tab.SETTINGS; push(Route.Settings("logout")) }
            render("acc04_logout_$n", 800) { CompositionLocalProvider(LocalAccounts provides acc) { TreeUi(model, p, logout, dark) } }
            render("acc05_selector_$n", 800) {
                CompositionLocalProvider(LocalAccounts provides acc) {
                    app.tree.ui.TreeTheme(dark = dark, font = p.font) { app.tree.ui.AccountSelectorPreview(TreeNav()) }
                }
            }
        }
    }
}
