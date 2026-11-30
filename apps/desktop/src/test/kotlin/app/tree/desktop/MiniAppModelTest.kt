package app.tree.desktop

import app.tree.shared.*
import app.tree.shared.webapp.LaunchKind
import app.tree.shared.webapp.MiniJson
import app.tree.shared.webapp.miniApps
import app.tree.ui.openGame
import app.tree.ui.openWebAppButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import uniffi.tree_ffi.BotButton
import uniffi.tree_ffi.BotEdit
import uniffi.tree_ffi.TreeEvent
import uniffi.tree_ffi.TreeSession
import java.math.BigInteger
import java.net.URLDecoder
import java.nio.file.Files
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.EdECPoint
import java.security.spec.EdECPublicKeySpec
import java.security.spec.NamedParameterSpec
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Mini apps through the app model against a real server: a direct link and
 * the main app open the sheet with initData the server signed (checked
 * here with the JDK's own Ed25519, as a bot's server would), a web_app
 * button reaches the person, BotFather's /setattach, sendData, storage.
 */
class MiniAppModelTest {
    private val url = System.getenv("TREE_URL")!!
    private val dir = Files.createTempDirectory("tree-miniapp").toString()

    /** RFC 8032 public key bytes to a JDK key. */
    private fun edKey(raw: ByteArray): java.security.PublicKey {
        val b = raw.reversedArray()
        val odd = (b[0].toInt() and 0x80) != 0
        b[0] = (b[0].toInt() and 0x7f).toByte()
        return KeyFactory.getInstance("Ed25519").generatePublic(EdECPublicKeySpec(NamedParameterSpec.ED25519, EdECPoint(odd, BigInteger(1, b))))
    }

    /** The third-party validation of the Mini Apps documentation. */
    private fun verify(initData: String, bot: String, key: ByteArray): Map<String, String>? {
        val f = initData.split('&').associate { URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
        val sig = Base64.getUrlDecoder().decode(f["signature"] ?: return null)
        val check = "$bot:WebAppData\n" + f.filterKeys { it != "hash" && it != "signature" }.toSortedMap().map { "${it.key}=${it.value}" }.joinToString("\n")
        val v = Signature.getInstance("Ed25519").apply { initVerify(edKey(key)); update(check.toByteArray()) }
        return if (v.verify(sig)) f else null
    }

    @Test
    fun openSignVerifyAndTalk() = runBlocking {
        val alice = AppModel(this, Dispatchers.IO)
        assertTrue(alice.createAccount("$dir/ma-alice.db", "pw", "Alice Kim", url, 8u))
        assertTrue(alice.createBot("ma_shop_bot"))
        val (botAccount, token) = assertNotNull(alice.state.value.bots.token)
        alice.dismissToken()
        assertTrue(alice.editBot(botAccount, BotEdit(mainAppUrl = "https://shop.example.com/app", mainAppMode = "compact", menuType = "web_app", menuText = "Shop", menuUrl = "https://shop.example.com/menu")))
        assertTrue(alice.putBotApp(botAccount, uniffi.tree_ffi.BotAppInfo("app", "menu", "Menu", "The menu", null, null, "https://shop.example.com/direct")))
        val key = java.util.HexFormat.of().parseHex(alice.session!!.webappPublicKey())

        // A direct link: the page URL carries initData the server signed for this bot.
        assertTrue(alice.miniApps.openLink("tree://app/ma_shop_bot/menu?startapp=promo1"))
        val p = assertNotNull(alice.miniApps.page.value)
        assertEquals(LaunchKind.DIRECT, p.kind)
        assertTrue(p.url.startsWith("https://shop.example.com/direct?tgWebAppStartParam=promo1#tgWebAppData="), p.url)
        val f = assertNotNull(verify(p.initData, botAccount, key), "the server's signature checks with the JDK")
        assertEquals("promo1", f["start_param"])
        assertEquals("sender", f["chat_type"])
        val user = MiniJson.obj(f["user"])
        assertEquals(alice.state.value.account, user["id"])
        assertEquals("Alice", user["first_name"])
        assertEquals("Kim", user["last_name"])
        assertEquals(null, f["query_id"], "a direct link cannot be answered")
        assertEquals(null, verify(p.initData.replace("promo1", "promo2"), botAccount, key))
        alice.miniApps.close()

        // The main app ("Open App"), compact as BotFather set it.
        assertTrue(alice.miniApps.openLink("tree://app/ma_shop_bot"))
        assertEquals("compact", alice.miniApps.page.value!!.mode)
        alice.miniApps.close()

        // The bot in a chat: a web_app button reaches the person; the menu button opens with a query id.
        val bot = TreeSession.createBotDevice("$dir/ma-bot.db", "pw", url, token)
        val g = assertNotNull(alice.newChat())
        assertTrue(alice.addBot(g, "@ma_shop_bot"))
        bot.sync(0u)
        bot.sendButtons(g, "Open the shop", listOf(listOf(BotButton(text = "Shop", data = "", kind = "web_app", url = "https://shop.example.com/btn"))), null)
        var seen = false
        repeat(40) { if (!seen) { alice.syncNow(); seen = alice.session!!.history(g, 20u).any { it.buttons.any { r -> r.any { b -> b.kind == "web_app" && b.url == "https://shop.example.com/btn" } } } } }
        assertTrue(seen, "the web_app button arrived")
        val info = assertNotNull(alice.session!!.botInfo(botAccount))
        assertTrue(alice.miniApps.open(info, "https://shop.example.com/btn", LaunchKind.INLINE_BUTTON, group = g, buttonText = "Shop"))
        val q = assertNotNull(alice.miniApps.page.value!!.queryId)
        assertEquals(q, verify(alice.miniApps.page.value!!.initData, botAccount, key)!!["query_id"])
        alice.miniApps.close()

        // A reply keyboard's web_app button: no query id (sendData answers instead).
        assertTrue(alice.openWebAppButton(botAccount, "https://shop.example.com/kb", g, "Order", LaunchKind.KEYBOARD))
        assertEquals(null, alice.miniApps.page.value!!.queryId)
        assertEquals("Order", alice.miniApps.page.value!!.buttonText)
        alice.miniApps.close()
        // The inline mode's results button: no chat.
        assertTrue(alice.openWebAppButton(botAccount, "https://shop.example.com/inline", null, "Open", LaunchKind.INLINE_MODE))
        assertEquals(null, verify(alice.miniApps.page.value!!.initData, botAccount, key)!!["chat_instance"])
        alice.miniApps.close()
        // A game's URL (answerCallbackQuery url) opens in the sheet, unsigned; not http.
        assertTrue(alice.openGame(botAccount, "https://games.example.com/play", g))
        assertEquals(LaunchKind.GAME, alice.miniApps.page.value!!.kind)
        assertEquals("", alice.miniApps.page.value!!.initData)
        alice.miniApps.close()
        assertTrue(!alice.openGame(botAccount, "http://games.example.com/play", g))

        // BotFather /setattach (needs the main app); the flag reaches people's apps.
        assertTrue(alice.editBot(botAccount, BotEdit(settingsOn = listOf("attach_menu"))))
        assertTrue("attach_menu" in alice.session!!.botInfo(botAccount)!!.settings || "attach_menu" in alice.state.value.bots.mine.single().bot.settings)

        // DeviceStorage and CloudStorage of this bot, from the app's side.
        val s = alice.session!!
        s.webappLocalSet(false, botAccount, "k", "v")
        assertEquals("v", s.webappLocalGet(false, botAccount, "k"))
        s.webappCloudSet(botAccount, "theme", "dark")
        assertEquals(listOf("dark"), s.webappCloudGet(botAccount, listOf("theme")))
        assertEquals(listOf("theme"), s.webappCloudKeys(botAccount))

        // sendData from a keyboard mini app reaches the bot as web_app_data.
        s.webappSendData(g, botAccount, "{\"size\":\"L\"}", "Order")
        var got: TreeEvent.WebApp? = null
        repeat(40) { if (got == null) got = bot.sync(1u).filterIsInstance<TreeEvent.WebApp>().firstOrNull() }
        assertEquals("data", got?.kind)
        assertEquals("{\"size\":\"L\"}", MiniJson.obj(got!!.json)["data"])
    }
}
