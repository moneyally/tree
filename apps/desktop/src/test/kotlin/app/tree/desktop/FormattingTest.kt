package app.tree.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import app.tree.shared.AppModel
import app.tree.shared.Lang
import app.tree.shared.Strings
import app.tree.shared.forward
import app.tree.ui.EK
import app.tree.ui.RSpan
import app.tree.ui.Rich
import app.tree.ui.RichClipboard
import app.tree.ui.RichEditorPreview
import app.tree.ui.RichText
import app.tree.ui.Route
import app.tree.ui.TreeNav
import app.tree.ui.TreePlatform
import app.tree.ui.TreeTheme
import app.tree.ui.TreeUi
import app.tree.ui.toEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The rich editor and formatted messages: the logic, a real server round trip, and screenshots. */
class FormattingTest {
    private val url = System.getenv("TREE_URL")
    private val out = File(System.getenv("TREE_SHOTS") ?: "build/screenshots").apply { mkdirs() }

    private fun s(kind: String, a: Int, b: Int, url: String? = null, language: String? = null) = RSpan(kind, a, b, url = url, language = language)

    @Test
    fun typingMovesRangesAsTheReference() {
        val bold = listOf(s(EK.BOLD, 0, 5))
        // Typed inside: grows; at its end or start: stays outside (SPAN_EXCLUSIVE_EXCLUSIVE).
        assertEquals(listOf(s(EK.BOLD, 0, 6)), RichText.adjust("hello", "helxlo", bold))
        assertEquals(bold, RichText.adjust("hello", "hello!", bold))
        assertEquals(listOf(s(EK.BOLD, 1, 6)), RichText.adjust("hello", ">hello", bold))
        // Deleted: shrinks, and goes when empty.
        assertEquals(listOf(s(EK.BOLD, 0, 3)), RichText.adjust("hello world", "helworld", listOf(s(EK.BOLD, 0, 5))))
        assertEquals(emptyList(), RichText.adjust("hello", "", bold))
        // A quote takes text typed at its end, not a new line.
        val q = listOf(s(EK.QUOTE, 0, 5))
        assertEquals(listOf(s(EK.QUOTE, 0, 6)), RichText.adjust("hello\n", "hello!\n", q))
        assertEquals(q, RichText.adjust("hello\n", "hello\n\n", q))
        // Pasting what was copied in the app brings its formatting.
        RichClipboard.last = Rich("big", listOf(s(EK.BOLD, 0, 3)))
        assertEquals(listOf(s(EK.BOLD, 3, 6)), RichText.adjust("hi ", "hi big", emptyList()))
        RichClipboard.last = null
    }

    @Test
    fun menuActionsFollowEditTextCaption() {
        val r = Rich("hello brave world")
        // Bold then italic over part: both kept; mono excludes the other styles.
        var x = RichText.addStyle(r, EK.BOLD, 0, 11)
        x = RichText.addStyle(x, EK.ITALIC, 6, 17)
        assertEquals(setOf(s(EK.BOLD, 0, 11), s(EK.ITALIC, 6, 17)), x.spans.toSet())
        val mono = RichText.addStyle(x, EK.CODE, 6, 11)
        assertEquals(setOf(s(EK.BOLD, 0, 6), s(EK.ITALIC, 11, 17), s(EK.CODE, 6, 11)), mono.spans.toSet())
        // Link replaces other formatting there; Regular takes styles, code and links away.
        val link = RichText.addLink(x, "https://example.com", 0, 5)
        assertEquals(setOf(s(EK.LINK, 0, 5, url = "https://example.com"), s(EK.BOLD, 5, 11), s(EK.ITALIC, 6, 17)), link.spans.toSet())
        assertEquals(emptyList(), RichText.regular(link, 0, 17).spans)
        // Quote: new lines around the selection, the cursor after it.
        val (q, cursor) = RichText.quote(Rich("say hello now"), 4, 9)
        assertEquals("say \nhello\n now", q.text)
        assertEquals(listOf(s(EK.QUOTE, 5, 10)), q.spans)
        assertEquals(11, cursor)
        // The sent entities never overlap partly (Bot API rules): runs as the reference's.
        val ents = RichText.entities(x)
        assertTrue(ents.all { a -> ents.all { b -> RichText.compatible(a, b) } }, "$ents")
        assertEquals(setOf(s(EK.BOLD, 0, 11), s(EK.ITALIC, 6, 11), s(EK.ITALIC, 11, 17)).size, ents.size)
    }

    @Test
    fun markdownShortcutsConvertOnSend() {
        // MediaDataController.getEntities: **bold**, __italic__, ||spoiler||, ~~strike~~, `code`, ```lang blocks.
        val r = RichText.prepare(Rich("  **bold** __it__ ||hid|| ~~no~~ `x=1` "))
        assertEquals("bold it hid no x=1", r.text)
        assertEquals(setOf(s(EK.BOLD, 0, 4), s(EK.ITALIC, 5, 7), s(EK.SPOILER, 8, 11), s(EK.STRIKE, 12, 14), s(EK.CODE, 15, 18)), r.spans.toSet())
        val pre = RichText.prepare(Rich("look ```kotlin\nval a = 1\n``` done"))
        assertEquals("look\nval a = 1\ndone", pre.text)
        assertEquals(listOf(s(EK.PRE, 5, 14, language = "kotlin")), pre.spans)
        // Marks inside code stay; a bare address becomes a url entity and keeps its marks.
        val code = RichText.prepare(Rich("`**a**` see https://ex.com/a__b__c"))
        assertEquals("**a** see https://ex.com/a__b__c", code.text)
        assertEquals(setOf(s(EK.CODE, 0, 5), s(EK.URL, 10, 32)), code.spans.toSet())
        // Formatting released: the text as typed.
        assertEquals("**a**", RichText.prepare(Rich(" **a** "), markdown = false).text)
    }

    @Test
    fun datesShowAsTheReference() {
        Strings.lang = Lang.EN
        val unix = java.time.LocalDateTime.of(2027, 3, 17, 22, 45).atZone(java.time.ZoneId.systemDefault()).toEpochSecond()
        assertEquals(null, RichText.formatDate(unix, ""))
        assertEquals("Wednesday, March 17, 2027 at 10:45 PM", RichText.formatDate(unix, "wDt"))
        assertEquals("17.03.27", RichText.formatDate(unix, "d"))
        assertEquals("17 Mar 2027 at 10:45 PM", RichText.formatDate(unix, "", full = true))
        assertEquals("in 3 days", RichText.relative(3 * 86400))
        assertEquals("5 minutes ago", RichText.relative(-300))
        Strings.lang = Lang.KO
    }

    @Test
    fun entitiesGoThroughTheServerAndSurviveEdits() = runBlocking {
        val url = url ?: return@runBlocking
        val dir = Files.createTempDirectory("tree-fmt").toString()
        val alice = AppModel(this, Dispatchers.IO)
        val bob = AppModel(this, Dispatchers.IO)
        alice.createAccount("$dir/a.db", "pw", "A", url, 8u)
        bob.createAccount("$dir/b.db", "pw", "B", url, 8u)
        val g = alice.newChat()!!
        alice.invite(g, bob.state.value.account)
        bob.syncNow(); bob.accept(g); alice.syncNow()

        val r = RichText.prepare(RichText.addLink(RichText.addStyle(Rich("**hi** there friend"), EK.ITALIC, 7, 12), "https://example.com", 13, 19))
        assertEquals("hi there friend", r.text)
        val ents = RichText.entities(r).map { it.toEntity() }
        assertTrue(alice.send(g, r.text, entities = ents))
        bob.syncNow(); bob.openChat(g)
        val m = bob.state.value.messages.first { it.text == "hi there friend" }
        assertEquals(setOf(EK.BOLD, EK.ITALIC, EK.LINK), m.entities.map { it.kind }.toSet())
        assertTrue(!m.formatted)
        assertEquals("https://example.com", m.entities.first { it.kind == EK.LINK }.url)

        // Edit keeps formatting.
        alice.openChat(g)
        val mine = alice.state.value.messages.first { it.text == "hi there friend" }
        val edited = RichText.addStyle(RichText.ofMessage(mine.text!!, mine.entities), EK.UNDERLINE, 3, 8)
        assertTrue(alice.editRich(g, mine.id, edited.text, RichText.entities(edited).map { it.toEntity() }))
        bob.syncNow(); bob.openChat(g)
        val after = bob.state.value.messages.first { it.id == m.id }
        assertTrue(after.entities.any { it.kind == EK.UNDERLINE && it.offset == 3u && it.length == 5u }, "${after.entities}")
        assertTrue(after.entities.any { it.kind == EK.BOLD })

        // Forwarding keeps it too.
        val notes = bob.openNotes()!!
        bob.openChat(g)
        bob.forward(g, m.id, notes)
        bob.openChat(notes)
        assertTrue(bob.state.value.messages.first { it.forwarded }.entities.any { it.kind == EK.UNDERLINE })
        alice.stop(); bob.stop()
    }

    // --- screenshots -------------------------------------------------------

    private class Phone(d: DesktopPlatform, override val profilePath: String) : TreePlatform by d {
        override val isPhone = true
    }

    private fun png(name: String, w: Int, h: Int, content: @androidx.compose.runtime.Composable () -> Unit) {
        ImageComposeScene(width = w * 2, height = h * 2, density = Density(2f)) { content() }.use { scene ->
            scene.render(0); Thread.sleep(300); scene.render(500_000_000L); Thread.sleep(200)
            val bytes = scene.render(1_000_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes
            File(out, "$name.png").writeBytes(bytes)
            assertTrue(bytes.size > 1000, name)
        }
    }

    @Test
    fun editorShots() = runBlocking {
        Strings.lang = Lang.KO
        val model = AppModel(this, Dispatchers.IO)
        val font = DesktopPlatform(model, CoroutineScope(Dispatchers.IO)).font
        // Every style in the field, a quote, and the format menu over a selection.
        var r = Rich("굵게 기울임 고정폭 취소선 밑줄 스포일러 링크 날짜\n인용한 줄이에요\n그리고 계속")
        fun at(w: String) = r.text.indexOf(w).let { it to it + w.length }
        for ((w, k) in listOf("굵게" to EK.BOLD, "기울임" to EK.ITALIC, "고정폭" to EK.CODE, "취소선" to EK.STRIKE, "밑줄" to EK.UNDERLINE, "스포일러" to EK.SPOILER)) {
            val (a, b) = at(w); r = RichText.addStyle(r, k, a, b)
        }
        at("링크").let { (a, b) -> r = RichText.addLink(r, "https://example.com", a, b) }
        at("날짜").let { (a, b) -> r = RichText.addDate(r, 1_800_000_000, a, b) }
        at("인용한 줄이에요").let { (a, b) -> r = RichText.quote(r, a, b).first }
        for (dark in listOf(false, true)) {
            val tag = if (dark) "dark" else "light"
            png("fmt-editor-$tag", 412, 260) {
                TreeTheme(dark = dark, font = font) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(top = 40.dp)) {
                        RichEditorPreview(r, TextRange(r.text.length), menu = false)
                    }
                }
            }
            png("fmt-menu-$tag", 412, 680) {
                TreeTheme(dark = dark, font = font) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(top = 60.dp)) {
                        RichEditorPreview(Rich("이 부분을 고르면 서식 메뉴"), TextRange(0, 6), menu = true)
                    }
                }
            }
        }
        model.stop()
    }

    @Test
    fun bubbleShots() = runBlocking {
        val url = url ?: return@runBlocking
        Strings.lang = Lang.KO
        val dir = Files.createTempDirectory("tree-fmt-shots").toString()
        val scope = CoroutineScope(Dispatchers.IO)
        val alice = AppModel(this, Dispatchers.IO)
        val bob = AppModel(this, Dispatchers.IO)
        alice.createAccount("$dir/a.db", "pw", "정원", url, 8u)
        bob.createAccount("$dir/b.db", "pw", "민준", url, 8u)
        val g = alice.newChat()!!
        alice.invite(g, bob.state.value.account)
        bob.syncNow(); bob.accept(g); alice.syncNow()

        suspend fun rich(who: AppModel, r: Rich) { assertTrue(who.send(g, RichText.prepare(r).text, entities = RichText.entities(RichText.prepare(r)).map { it.toEntity() })); }
        fun styled(text: String, vararg marks: Pair<String, String>): Rich {
            var r = Rich(text)
            for ((w, k) in marks) { val a = r.text.indexOf(w); r = RichText.addStyle(r, k, a, a + w.length) }
            return r
        }
        rich(bob, styled("굵게, 기울임, 밑줄, 취소선, 그리고 스포일러가 있어요", "굵게" to EK.BOLD, "기울임" to EK.ITALIC, "밑줄" to EK.UNDERLINE, "취소선" to EK.STRIKE, "스포일러" to EK.SPOILER))
        rich(bob, Rich("코드는 `val x = 42` 이렇게, 링크는 [여기]가 아니라 이렇게: https://example.com"))
        var linked = Rich("자세한 건 여기를 눌러요")
        linked = RichText.addLink(linked, "https://example.com/docs", 6, 8)
        rich(bob, linked)
        rich(bob, Rich("```kotlin\nfun main() {\n    // 인사\n    println(\"안녕\") // 42\n    val list = listOf(1, 2, 3).map { it * 2 }\n}\n```"))
        var quoted = Rich("이렇게 말했어요\n아주 길고 긴 인용입니다 첫 줄\n둘째 줄도 있고\n셋째 줄도 있어요\n넷째 줄은 접혀요\n다섯째 줄\n좋죠?")
        quoted = RichText.quote(quoted, 9, quoted.text.indexOf("\n좋죠?"), collapsed = true).first
        rich(alice, quoted)
        var q2 = Rich("짧은 인용\n답장이에요")
        q2 = RichText.quote(q2, 0, 5).first
        rich(alice, RichText.addStyle(q2, EK.BOLD, 6, 9))
        rich(alice, RichText.addDate(Rich("모임은 다음 주 토요일 오후 3시예요"), 1_800_000_000, 4, 21))
        alice.syncNow(); bob.syncNow()
        alice.openChat(g)
        val pa = Phone(DesktopPlatform(alice, scope), "$dir/phone.db")
        for (dark in listOf(false, true)) {
            val tag = if (dark) "dark" else "light"
            ImageComposeScene(width = 412 * 2, height = 900 * 2, density = Density(2f)) { TreeUi(alice, pa, TreeNav().apply { push(Route.Chat(g)) }, dark) }.use { scene ->
                scene.render(0); Thread.sleep(400); scene.render(500_000_000L); Thread.sleep(200)
                val bytes = scene.render(1_000_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes
                File(out, "fmt-bubbles-$tag.png").writeBytes(bytes)
            }
        }
        alice.stop(); bob.stop()
    }
}
