package app.tree.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import app.tree.shared.AppModel
import app.tree.shared.Lang
import app.tree.shared.Strings
import app.tree.shared.addBot
import app.tree.shared.createBot
import app.tree.shared.dismissToken
import app.tree.shared.editBot
import app.tree.shared.inlinePrefix
import app.tree.shared.putBotApp
import app.tree.shared.setBotFeature
import app.tree.ui.Route
import app.tree.ui.Tab
import app.tree.ui.TreeNav
import app.tree.ui.TreePlatform
import app.tree.ui.TreeUi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import uniffi.tree_ffi.BotAppInfo
import uniffi.tree_ffi.BotButton
import uniffi.tree_ffi.BotEdit
import uniffi.tree_ffi.TreeEvent
import uniffi.tree_ffi.TreeSession
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Bots on the people's side (BotKit.kt, BotKeyboards.kt) against a real
 * server: every inline button kind, the reply keyboard and ForceReply,
 * inline mode ("@bot query" → results → sent "via @bot"), a game and dice;
 * then the screens day and night.
 */
class BotKitTest {
    private val url = System.getenv("TREE_URL")!!
    private val out = File(System.getenv("TREE_SHOTS") ?: "build/screenshots").apply { mkdirs() }

    private class Phone(d: DesktopPlatform, override val profilePath: String) : TreePlatform by d {
        override val isPhone = true
    }

    private fun shot(name: String, model: AppModel, platform: TreePlatform, nav: TreeNav, dark: Boolean, h: Int = 900) {
        ImageComposeScene(width = 412 * 2, height = h * 2, density = Density(2f)) { TreeUi(model, platform, nav, dark) }.use { scene ->
            scene.render(0)
            Thread.sleep(600)
            scene.render(500_000_000L)
            Thread.sleep(500)
            scene.render(900_000_000L)
            Thread.sleep(300)
            val img = scene.render(1_200_000_000L)
            val png = img.encodeToData(EncodedImageFormat.PNG)!!.bytes
            File(out, "$name.png").writeBytes(png)
            assertTrue(png.size > 1000, name)
        }
    }

    @Test
    fun inlinePrefixParses() {
        assertEquals("kit_bot" to "cats", inlinePrefix("@kit_bot cats"))
        assertEquals("kit_bot" to "", inlinePrefix("@kit_bot "))
        assertNull(inlinePrefix("@kit_bot"))
        assertNull(inlinePrefix("hello @kit_bot x"))
    }

    @Test
    fun botsOnThePeoplesSide() = runBlocking {
        Strings.lang = Lang.KO
        val dir = Files.createTempDirectory("tree-botkit").toString()
        val alice = AppModel(this, Dispatchers.IO)
        assertTrue(alice.createAccount("$dir/a.db", "pw", "정원", url, 8u))
        assertTrue(alice.createBot("kit_bot"))
        val (botAccount, token) = assertNotNull(alice.state.value.bots.token)
        alice.dismissToken()
        assertTrue(alice.setBotFeature(botAccount, "bot.inline", true))
        assertTrue(alice.editBot(botAccount, BotEdit(inlinePlaceholder = "검색…", inlineFeedback = 1u)))
        assertTrue(alice.putBotApp(botAccount, BotAppInfo("game", "snake", "Snake", "사과를 먹어요", null, null, "https://snake.example")))
        val bot = TreeSession.createBotDevice("$dir/bot.db", "pw", url, token)
        val g = assertNotNull(alice.newChat())
        assertTrue(alice.addBot(g, "@kit_bot"))
        bot.sync(0u)

        // Every inline button kind, and a one-time reply keyboard with a placeholder.
        val kinds = listOf(
            listOf(BotButton("투표", "v"), BotButton("사이트", "", kind = "url", url = "https://example.com")),
            listOf(BotButton("공유", "", kind = "switch", query = "고양이"), BotButton("여기서", "", kind = "switch", query = "강아지", current = true)),
            listOf(BotButton("코드 복사", "", kind = "copy", copy = "PROMO-1")),
        )
        val markup = """{"k":"keyboard","rows":[[{"text":"빨강"},{"text":"초록"}],[{"text":"위치 보내기","req":{"r":"location"}},{"text":"친구 고르기","req":{"r":"users","id":7,"max":2}}]],"resize":true,"one_time":true,"ph":"색을 고르세요"}"""
        bot.botSendMarkup(g, "무엇을 할까요?", kinds, null, null)
        bot.botSendMarkup(g, "좋아하는 색은?", emptyList(), markup, null)
        alice.syncNow()
        alice.openChat(g)
        val msg = alice.state.value.messages.single { it.text == "무엇을 할까요?" }
        assertEquals(listOf("callback", "url", "switch", "switch", "copy"), msg.buttons.flatten().map { it.kind })
        alice.botKit.load(g)
        val kb = assertNotNull(alice.botKit.state.value.keyboard)
        assertEquals(listOf("빨강", "초록"), kb.rows[0].map { it.text })
        assertEquals("users", kb.rows[1][1].request)
        assertTrue(alice.botKit.state.value.keyboardOpen, "a new keyboard opens by itself")
        // The switch button in this chat puts "@bot query" into the input.
        val sw = alice.botKit.press(alice.state.value, g, msg, msg.buttons[1][1])
        assertEquals(app.tree.shared.BotKit.Press.Switch("@kit_bot 강아지", false, null), sw)
        val copy = alice.botKit.press(alice.state.value, g, msg, msg.buttons[2][0])
        assertEquals(app.tree.shared.BotKit.Press.Copied("PROMO-1"), copy)

        // Shots: the buttons and the open keyboard.
        val scope = CoroutineScope(Dispatchers.IO)
        val phone = Phone(DesktopPlatform(alice, scope), "$dir/phone.db")
        for (dark in listOf(false, true)) shot("bot01-keyboard-${if (dark) "night" else "day"}", alice, phone, TreeNav().apply { tab = Tab.CHATS; push(Route.Chat(g)) }, dark)

        // A text button: its text goes to the bot; one-time: the keyboard hides.
        assertTrue(alice.botKit.pressKey(g, 0, 1))
        assertTrue(bot.sync(0u).any { it is TreeEvent.Text && it.text == "초록" })
        assertTrue(alice.botKit.state.value.keyboard!!.used)
        // request_users: the picked accounts reach the bot.
        assertTrue(alice.botKit.shareUsers(g, 7, listOf("c".repeat(32)), listOf("서연")))
        val shared = bot.sync(0u).filterIsInstance<TreeEvent.Shared>().single()
        assertEquals(listOf("c".repeat(32)), shared.users)

        // ForceReply: the reply opens with the bot's placeholder.
        bot.botSendMarkup(g, "이름이 뭐예요?", emptyList(), """{"k":"force","ph":"이름"}""", null)
        alice.syncNow(); alice.openChat(g); alice.botKit.load(g)
        assertEquals("이름", alice.botKit.state.value.force?.placeholder)

        // Inline mode: the bot answers on its device.
        val answering = launch(Dispatchers.IO) {
            repeat(80) {
                val q = bot.sync(1u).filterIsInstance<TreeEvent.InlineQuery>().firstOrNull()
                if (q != null) {
                    val results = """[
                      {"id":"a1","kind":"article","title":"고양이 사실","desc":"하루 16시간 자요","msg":{"c":"text","text":"고양이는 하루 16시간 자요"},"kb":[[{"text":"더 보기","data":"","url":"https://cats.example"}]]},
                      {"id":"a2","kind":"article","title":"고양이 사진","desc":"귀여운 사진 모음","url":"https://cats.example/photos","msg":{"c":"text","text":"https://cats.example/photos"}},
                      {"id":"v1","kind":"venue","title":"고양이 카페","desc":"서울 중구","msg":{"c":"location","id":"","lat_e7":375665000,"lon_e7":1269780000,"label":"고양이 카페","venue":{"addr":"서울 중구"}}}
                    ]"""
                    bot.botAnswerInline(q.id, results, null)
                    return@launch
                }
                delay(100)
            }
        }
        alice.botKit.onInput(g, "@kit_bot 고양이")
        answering.join()
        val inl = assertNotNull(alice.botKit.state.value.inline)
        val ans = assertNotNull(inl.answer, "the answer reached the asker")
        assertEquals(listOf("a1", "a2", "v1"), ans.results.map { it.id })
        alice.saveDraft(g, "@kit_bot 고양이")
        alice.refresh()
        for (dark in listOf(false, true)) shot("bot02-inline-${if (dark) "night" else "day"}", alice, phone, TreeNav().apply { tab = Tab.CHATS; push(Route.Chat(g)) }, dark)
        assertTrue(alice.botKit.choose(ans.results[0], null))
        alice.saveDraft(g, "")
        val via = alice.state.value.messages.last { it.text == "고양이는 하루 16시간 자요" }
        assertEquals(botAccount, via.via)
        assertEquals("url", via.buttons.single().single().kind)
        // inline_feedback 1: the bot hears which result was chosen.
        var chosen: TreeEvent.InlineChosen? = null
        repeat(20) { if (chosen == null) chosen = bot.sync(1u).filterIsInstance<TreeEvent.InlineChosen>().firstOrNull() }
        assertEquals("a1", chosen?.result)

        // A game with its Play button, a score, and dice.
        val game = bot.botSendGame(g, "snake")
        alice.syncNow(); alice.openChat(g)
        val gm = alice.state.value.messages.single { it.id == game }
        assertEquals("game", gm.buttons.single().single().kind)
        val press = alice.botKit.press(alice.state.value, g, gm, gm.buttons[0][0])
        assertEquals(app.tree.shared.BotKit.Press.Sent, press)
        val cq = bot.sync(1u).filterIsInstance<TreeEvent.CallbackQuery>().single()
        assertEquals("snake", cq.game)
        bot.botAnswerGame(g, cq.id, "https://snake.example/play")
        alice.syncNow()
        assertEquals("https://snake.example/play", alice.state.value.bots.openUrl)
        bot.botSetGameScore(g, game, alice.session!!.memberId(), 120)
        bot.sendDice(g, "🎲")
        assertTrue(alice.botKit.sendDice(g, "🎯"))
        alice.syncNow(); alice.openChat(g)
        assertEquals(listOf(120L), alice.botKit.game(g, game, fresh = true)!!.scores.map { it.score })
        val dice = alice.state.value.messages.filter { it.kind == "dice" }
        assertEquals(2, dice.size)
        assertTrue(alice.botKit.dice(g, dice[0].id)!!.verified)
        alice.saveDraft(g, "")
        alice.refresh()
        for (dark in listOf(false, true)) shot("bot03-game-dice-${if (dark) "night" else "day"}", alice, phone, TreeNav().apply { tab = Tab.CHATS; push(Route.Chat(g)) }, dark)
        alice.stop()
    }
}
