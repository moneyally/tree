package app.tree.desktop

import app.tree.shared.Look
import app.tree.shared.Looks
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/** The device's screen settings: saved, read back, bad lines ignored. */
class LookTest {
    @Test
    fun roundTrip() {
        val l = Look(theme = "light", textScale = 1.3f, wallpaper = false, compact = true, bigEmoji = false, swipeReply = false, enterSends = false, lang = "en", recentEmoji = listOf("🌱", "👍"))
        assertEquals(l, Look.parse(Look.format(l)))
        assertEquals(Look(), Look.parse(Look.format(Look())))
    }

    @Test
    fun badValuesKeepDefaults() {
        val l = Look.parse("theme=neon\ntextScale=9\nwallpaper=maybe\nlang=fr\nnonsense\n=x\ncompact=true")
        assertEquals("system", l.theme)
        assertEquals(1.4f, l.textScale) // clamped to the largest
        assertEquals(true, l.wallpaper)
        assertEquals(null, l.lang)
        assertEquals(true, l.compact)
    }

    @Test
    fun recentEmojiNewestFirstNoRepeats() {
        var l = Look()
        listOf("👍", "🔥", "👍").forEach { l = l.usedEmoji(it) }
        assertEquals(listOf("👍", "🔥"), l.recentEmoji)
        repeat(40) { l = l.usedEmoji("e$it") }
        assertEquals(Look.MAX_RECENT, l.recentEmoji.size)
        assertEquals("e39", l.recentEmoji.first())
    }

    @Test
    fun savedBesideTheProfile() {
        val dir = Files.createTempDirectory("tree-look").toString()
        Looks.open("$dir/p.db")
        Looks.update { it.copy(theme = "dark") }
        Looks.open("$dir/other.db")
        assertEquals("system", Looks.state.value.theme)
        Looks.open("$dir/p.db")
        assertEquals("dark", Looks.state.value.theme)
    }
}

class MarkupPreviewTest {
    @Test
    fun stripsMarkupForPreviews() {
        assertEquals("저도 갈게요. 김밥 싸 갈게요 @정원 참치로요", app.tree.ui.Format.stripMarkup("저도 갈게요. **김밥** 싸 갈게요 @정원 _참치로요_"))
        assertEquals("a ▒▒▒ c code", app.tree.ui.Format.stripMarkup("a ||abc|| ~~c~~ `code`"))
        assertEquals("snake_case_name", app.tree.ui.Format.stripMarkup("snake_case_name"))
        assertEquals("밑줄 and 여기 링크", app.tree.ui.Format.stripMarkup("__밑줄__ and [여기 링크](https://example.com/a)"))
        assertEquals("[x](javascript:alert(1))", app.tree.ui.Format.stripMarkup("[x](javascript:alert(1))"))
    }

    @Test
    fun formatBarWrapsTheSelection() {
        val v = androidx.compose.ui.text.input.TextFieldValue("say hello now", androidx.compose.ui.text.TextRange(3, 10))
        val b = app.tree.ui.wrapSelection(v, "**", "**")
        assertEquals("say **hello** now", b.text)
        assertEquals("hello", b.text.substring(b.selection.min, b.selection.max))
        assertEquals("say hello now", app.tree.ui.plainSelection(b.copy(selection = androidx.compose.ui.text.TextRange(0, b.text.length))).text)
        val l = app.tree.ui.wrapLink(v.copy(selection = androidx.compose.ui.text.TextRange(4, 9)), "https://example.com")
        assertEquals("say [hello](https://example.com) now", l.text)
        assertEquals("> a\n> b", app.tree.ui.quoteLines(androidx.compose.ui.text.input.TextFieldValue("a\nb", androidx.compose.ui.text.TextRange(0, 3))).text)
        assertEquals("https://example.com", app.tree.ui.cleanUrl("example.com"))
        assertEquals(null, app.tree.ui.cleanUrl("javascript:alert(1)"))
        assertEquals(null, app.tree.ui.cleanUrl("file:///etc/passwd"))
    }
}
