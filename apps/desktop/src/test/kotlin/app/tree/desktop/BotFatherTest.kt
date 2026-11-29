package app.tree.desktop

import app.tree.shared.AppModel
import app.tree.shared.Lang
import app.tree.shared.Strings
import app.tree.shared.loadBots
import app.tree.ui.botFatherMatches
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** @BotFather, the app's own helper: bots and sticker packs by commands, on a real server. */
class BotFatherTest {
    private val url = System.getenv("TREE_URL")!!

    @Test
    fun botsAndPacksByCommands() = runBlocking {
        Strings.lang = Lang.KO
        val dir = Files.createTempDirectory("tree-botFather").toString()
        val a = AppModel(this, Dispatchers.IO)
        val b = AppModel(this, Dispatchers.IO)
        a.createAccount("$dir/a.db", "pw", "A", url, 8u)
        b.createAccount("$dir/b.db", "pw", "B", url, 8u)
        val g = a.botFather
        g.greet()
        assertTrue(g.lines.value.single().fromBot)

        // A new bot: asked for a name, then a username; the token is shown once, as a secret.
        g.send("/newbot")
        g.send("Weather")
        g.send("weathertest_bot")
        val made = g.lines.value.last()
        assertNotNull(made.secret, made.text)
        assertTrue(made.text.contains("@weathertest_bot"))
        assertEquals(null, a.state.value.bots.token)

        // The reserved names are refused by the server (and asked again).
        g.send("/newbot")
        g.send("Helper")
        g.send("botfather_helperbot")
        assertEquals(null, g.lines.value.last().secret)
        g.send("treehelpbot")
        assertEquals(null, g.lines.value.last().secret)
        g.send("/cancel")

        g.send("/mybots")
        assertEquals("@weathertest_bot", g.lines.value.last().inline.single().single().text)
        g.send("/setdescription")
        g.send("@weathertest_bot")
        g.send("오늘 날씨를 알려줘요")
        assertTrue(g.lines.value.last().text.startsWith(Strings.t("g_ok_description")), g.lines.value.last().text)
        a.loadBots()
        assertEquals("오늘 날씨를 알려줘요", a.state.value.bots.mine.single().bot.description)
        g.send("/token @weathertest_bot")
        assertNotNull(g.lines.value.last().secret)

        // A sticker pack: title, a picture, its emoji, publish; another account adds it by link.
        val png = java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(java.awt.image.BufferedImage(8, 8, java.awt.image.BufferedImage.TYPE_INT_ARGB), "png", it) }.toByteArray()
        g.send("/newpack")
        g.send("산 스티커")
        g.sendImage(png, "image/png")
        g.send("🌲")
        g.send("/publish")
        val link = assertNotNull(g.lines.value.last().secret)
        b.botFather.send("/addpack $link")
        assertEquals(Strings.t("g_pack_installed"), b.botFather.lines.value.last().text)
        assertTrue(b.rich.state.value.packs.any { it.title == "산 스티커" })
        b.botFather.send("/delpack 산 스티커")
        assertFalse(b.rich.state.value.packs.any { it.title == "산 스티커" })

        // Delete needs the confirmation sentence typed back.
        g.send("/deletebot")
        g.send("@weathertest_bot")
        g.send("아니")
        a.loadBots(); assertEquals(1, a.state.value.bots.mine.size)
        g.send("/deletebot @weathertest_bot")
        g.send(Strings.t("g_sure_phrase"))
        a.loadBots(); assertEquals(0, a.state.value.bots.mine.size)
        a.stop(); b.stop()
    }

    @Test
    fun searchFindsIt() {
        assertTrue(botFatherMatches("@BotFather"))
        assertTrue(botFatherMatches("botfa"))
        assertTrue(botFatherMatches("BotFa"))
        assertFalse(botFatherMatches("민준"))
        assertFalse(botFatherMatches("g"))
    }
}
