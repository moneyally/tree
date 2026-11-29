package app.tree.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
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
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The Secretgram Premium screens (PremiumScreen.kt, PeerColor.kt), day and night:
 * the screen, a tall shot with the whole feature list, the feature sheets, the
 * limits page and the name colour screen, for a member without and with premium.
 */
class PremiumShotsTest {
    private val url = System.getenv("TREE_URL")!!
    private val out = File(System.getenv("TREE_SHOTS") ?: "build/screenshots").apply { mkdirs() }

    private class Phone(d: DesktopPlatform, override val profilePath: String) : TreePlatform by d {
        override val isPhone = true
    }

    /** Phone 412 × [h] dp; `pc`: computer 1180 × 760. */
    private fun shot(name: String, model: AppModel, platform: TreePlatform, nav: TreeNav, dark: Boolean, h: Int = 900, pc: Boolean = false) {
        val (w, hh, d) = if (pc) Triple(1180, 760, 1f) else Triple(412 * 2, h * 2, 2f)
        ImageComposeScene(width = w, height = hh, density = Density(d)) { TreeUi(model, platform, nav, dark) }.use { scene ->
            scene.render(0)
            Thread.sleep(400)
            scene.render(500_000_000L)
            Thread.sleep(300)
            scene.render(900_000_000L)
            val img = scene.render(1_000_000_000L)
            val png = img.encodeToData(EncodedImageFormat.PNG)!!.bytes
            File(out, "$name.png").writeBytes(png)
            assertTrue(png.size > 1000, name)
        }
    }

    private fun nav(vararg r: Route) = TreeNav().apply { tab = Tab.SETTINGS; r.forEach { push(it) } }

    @Test
    fun premiumScreens() = runBlocking {
        Strings.lang = Lang.KO
        val dir = Files.createTempDirectory("tree-premium-shots").toString()
        val scope = CoroutineScope(Dispatchers.IO)
        fun phone(m: AppModel) = Phone(DesktopPlatform(m, scope), "$dir/phone.db")

        val alice = AppModel(this, Dispatchers.IO)
        val carol = AppModel(this, Dispatchers.IO)
        alice.createAccount("$dir/a.db", "pw", "정원", url, 8u)
        carol.createAccount("$dir/c.db", "pw", "서연", url, 8u)
        alice.refreshPremium()
        System.getenv("TREE_ADMIN")?.let { admin ->
            val c = java.net.URI("$url/v1/accounts/${carol.state.value.account}/premium").toURL().openConnection() as java.net.HttpURLConnection
            c.requestMethod = "POST"; c.doOutput = true
            c.setRequestProperty("X-Tree-Admin", admin); c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write("""{"until": ${System.currentTimeMillis() / 1000 + 30 * 86400}}""".toByteArray()) }
            assertTrue(c.responseCode == 200)
            carol.refreshPremium()
            assertTrue(carol.setPremiumLook(uniffi.tree_ffi.PremiumLook(4u, "🌲", "⛰️", null)))
        }
        assertTrue(alice.state.value.premium?.active != true)

        for (dark in listOf(false, true)) {
            val m = if (dark) "night" else "day"
            shot("p01-settings-$m", alice, phone(alice), TreeNav().apply { tab = Tab.SETTINGS }, dark, h = 1400)
            shot("p02-premium-$m", alice, phone(alice), nav(Route.Settings("premium")), dark)
            shot("p03-premium-all-$m", alice, phone(alice), nav(Route.Settings("premium")), dark, h = 2900)
            shot("p04-premium-member-$m", carol, phone(carol), nav(Route.Settings("premium")), dark)
            shot("p05-sheet-status-$m", alice, phone(alice), nav(Route.Settings("premium:emoji_status")), dark)
            shot("p06-sheet-stories-$m", alice, phone(alice), nav(Route.Settings("premium:stories")), dark)
            shot("p07-sheet-limits-$m", alice, phone(alice), nav(Route.Settings("premium:double_limits")), dark)
            shot("p08-color-$m", alice, phone(alice), nav(Route.Settings("chats"), Route.Settings("peer_color")), dark)
            shot("p09-color-member-$m", carol, phone(carol), nav(Route.Settings("chats"), Route.Settings("peer_color")), dark)
            shot("p10-premium-pc-$m", alice, DesktopPlatform(alice, scope), nav(Route.Settings("premium")), dark, pc = true)
        }
        shot("p11-chat-settings-day", alice, phone(alice), nav(Route.Settings("chats")), false)
        shot("p12-sheet-member-night", carol, phone(carol), nav(Route.Settings("premium:wallpapers")), true)
        shot("p13-sheet-pc-day", alice, DesktopPlatform(alice, scope), nav(Route.Settings("premium:peer_colors")), false, pc = true)
        shot("p14-profile-member-day", carol, phone(carol), TreeNav().apply { tab = Tab.PROFILE }, false)
        alice.stop(); carol.stop()
    }
}
