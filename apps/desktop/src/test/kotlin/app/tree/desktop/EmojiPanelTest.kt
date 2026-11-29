package app.tree.desktop

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import app.tree.shared.AppModel
import app.tree.shared.Lang
import app.tree.shared.Look
import app.tree.shared.Looks
import app.tree.shared.StickerLists
import app.tree.shared.Strings
import app.tree.shared.stickerLists
import app.tree.ui.EMOJI_COLORED
import app.tree.ui.EMOJI_DATA
import app.tree.ui.EmojiKeywords
import app.tree.ui.addColorToCode
import app.tree.ui.backspace
import app.tree.ui.codeToSend
import app.tree.ui.handshakeTones
import app.tree.ui.insertAtCursor
import app.tree.ui.qualifyEmoji
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The emoji / sticker / GIF panel (wave B3): reference data and rules, and the lists against a real server. */
class EmojiPanelTest {
    @Test
    fun categoriesAreTheReferenceOnes() {
        // EmojiData.dataColored: 8 groups in order, smileys first, flags last.
        assertEquals(8, EMOJI_DATA.size)
        assertEquals("😀", EMOJI_DATA[0].first())
        assertEquals("🐶", EMOJI_DATA[1].first())
        assertEquals("🍏", EMOJI_DATA[2].first())
        assertEquals("⚽", EMOJI_DATA[3].first())
        assertEquals("🚗", EMOJI_DATA[4].first())
        assertEquals("⌚", EMOJI_DATA[5].first())
        assertEquals("🩷", EMOJI_DATA[6].first())
        assertTrue("🇰🇷" in EMOJI_DATA[7] && "🏳‍🌈" in EMOJI_DATA[7])
        assertTrue(EMOJI_DATA.all { g -> g.none { it.isBlank() } })
        assertTrue("👍" in EMOJI_COLORED && "😀" !in EMOJI_COLORED)
    }

    @Test
    fun skinTonesFollowTheReference() {
        assertEquals("👍🏽", addColorToCode("👍", "🏽"))
        // A ZWJ ending: the tone goes before it (EmojiView.addColorToCode).
        assertEquals("👨🏿‍🦰", addColorToCode("👨‍🦰", "🏿"))
        assertEquals("🧑🏻‍🦱", addColorToCode("🧑‍🦱", "🏻"))
        // "Facing right": the arrow stays last.
        assertEquals("🏃🏼‍➡", addColorToCode("🏃‍➡", "🏼"))
        // The handshake: one tone for both hands, or one per hand.
        assertNotNull(handshakeTones("🤝"))
        assertEquals("🤝🏻", addColorToCode("🤝", "🏻"))
        assertEquals("🫱🏻‍🫲🏿", addColorToCode("🤝", "🏻‍🏿"))
        assertEquals(0 to 4, handshakeTones("🫱🏻‍🫲🏿"))
        assertEquals("🤝", addColorToCode("🫱🏻‍🫲🏿", null))
        // Saved per emoji; Recent keeps what was sent.
        val l = Look(emojiColor = mapOf("👍" to "🏾"))
        assertEquals("👍🏾", codeToSend("👍", l, recent = false))
        assertEquals("👍", codeToSend("👍", l, recent = true))
    }

    @Test
    fun emojiAreQualifiedForTheSystemFont() {
        assertEquals("❤️", qualifyEmoji("❤"))
        assertEquals("☺️", qualifyEmoji("☺"))
        assertEquals("☝🏻", qualifyEmoji("☝🏻"), "no U+FE0F before a skin tone")
        assertEquals("1️⃣", qualifyEmoji("1⃣"))
        assertEquals("🏳️‍🌈", qualifyEmoji("🏳‍🌈"))
        assertEquals("❤️‍🔥", qualifyEmoji("❤‍🔥"))
        assertEquals("😀", qualifyEmoji("😀"))
        assertEquals("❤️", qualifyEmoji("❤️"), "already qualified stays the same")
    }

    @Test
    fun recentEmojiCountLikeTheReference() {
        var l = Look()
        // Nothing picked yet: the reference's default Recent (Emoji.DEFAULT_RECENT, 34).
        assertEquals(Look.DEFAULT_RECENT, l.panelRecent)
        assertEquals(34, l.panelRecent.size)
        l = l.addRecentEmoji("🌳", sort = true)
        assertTrue(l.emojiFilledDefault)
        assertEquals("😂", l.panelRecent.first(), "the defaults keep their counts (34..1)")
        assertTrue("🌳" in l.panelRecent)
        // Used often: it climbs.
        repeat(40) { l = l.addRecentEmoji("🌳", sort = false) }
        assertEquals("😂", l.panelRecent.first(), "not sorted while the emoji page is open")
        l = l.sortEmoji()
        assertEquals("🌳", l.panelRecent.first())
        // At most 48: a new one takes the last place.
        var full = Look().clearRecentEmoji()
        assertTrue(full.panelRecent.isEmpty(), "cleared: no defaults again")
        (0 until Look.MAX_RECENT_PANEL).forEach { full = full.addRecentEmoji("e$it", sort = true) }
        assertEquals(Look.MAX_RECENT_PANEL, full.panelRecent.size)
        val last = full.panelRecent.last()
        full = full.addRecentEmoji("new", sort = false)
        assertEquals("new", full.panelRecent.last())
        assertFalse(last in full.emojiUse)
        assertEquals(Look.MAX_RECENT_PANEL, full.sortEmoji().panelRecent.size)
        // Kept in the device file.
        val saved = Look.parse(Look.format(full.copy(emojiColor = mapOf("👍" to "🏻", "🤝" to "🏻‍🏿"), suggestStickers = 1, dynamicPackOrder = false, panelPage = 2)))
        assertEquals(full.emojiUse, saved.emojiUse)
        assertEquals(full.emojiRecent, saved.emojiRecent)
        assertEquals(mapOf("👍" to "🏻", "🤝" to "🏻‍🏿"), saved.emojiColor)
        assertEquals(1, saved.suggestStickers)
        assertFalse(saved.dynamicPackOrder)
        assertEquals(2, saved.panelPage)
        assertTrue(saved.emojiFilledDefault)
        // The reaction row's list is left as it was.
        assertTrue(saved.recentEmoji.isEmpty())
    }

    @Test
    fun searchByKeyword() {
        Strings.lang = Lang.KO
        assertTrue("❤" in EmojiKeywords.search("하트", emptyList()))
        assertTrue("🇰🇷" in EmojiKeywords.search("대한민국", emptyList()), "flags have their country names")
        // English keywords too, whatever the app language.
        assertTrue("😂" in EmojiKeywords.search("joy", emptyList()))
        // Recent first (MediaDataController.getEmojiSuggestions sort).
        val plain = EmojiKeywords.search("heart", emptyList())
        val withRecent = EmojiKeywords.search("heart", listOf("💜"))
        assertTrue(plain.size > 3)
        assertEquals("💜", withRecent.first())
        assertTrue(EmojiKeywords.search("zzzqqq", emptyList()).isEmpty())
        Strings.lang = Lang.EN
        assertTrue("🐱" in EmojiKeywords.search("cat", emptyList()))
        Strings.lang = Lang.KO
    }

    @Test
    fun typingAtTheCursorAndBackspace() {
        val f = TextFieldValue("ab", TextRange(1))
        val g = insertAtCursor(f, "👍🏻")
        assertEquals("a👍🏻b", g.text)
        assertEquals(TextRange(1 + "👍🏻".length), g.selection)
        // One whole emoji (with its tone) goes.
        assertEquals(TextFieldValue("ab", TextRange(1)).text, backspace(g).text)
        assertEquals("a", backspace(TextFieldValue("a🫱🏻‍🫲🏿", TextRange("a🫱🏻‍🫲🏿".length))).text)
        assertEquals("", backspace(TextFieldValue("x", TextRange(1))).text)
        assertEquals("x", backspace(TextFieldValue("x", TextRange(0))).text)
        assertEquals("video/mp4", StickerLists.sniffMime(byteArrayOf(0, 0, 0, 0x18, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte())))
        assertEquals("image/gif", StickerLists.sniffMime("GIF89a".toByteArray()))
    }

    @Test
    fun stickerAndGifListsThroughTheModel() = runBlocking {
        val url = System.getenv("TREE_URL")!!
        val dir = Files.createTempDirectory("tree-emoji-panel").toString()
        Looks.open("$dir/a.db")
        val a = AppModel(this, Dispatchers.IO)
        val b = AppModel(this, Dispatchers.IO)
        assertTrue(a.createAccount("$dir/a.db", "pw", "a", url, 8u))
        assertTrue(b.createAccount("$dir/b.db", "pw", "b", url, 8u))
        val g = assertNotNull(a.newChat())
        assertTrue(a.invite(g, b.state.value.account))
        b.syncNow(); b.accept(g); a.syncNow()
        a.openChat(g)
        val png = java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(java.awt.image.BufferedImage(8, 8, java.awt.image.BufferedImage.TYPE_INT_ARGB), "png", it) }.toByteArray()
        fun item(i: Int) = uniffi.tree_ffi.NewStickerItem("s$i", "😀", "image/png", png + byteArrayOf(i.toByte()))
        assertNotNull(a.rich.createPack("One", (0 until 7).map { item(it) }))
        assertNotNull(a.rich.createPack("Two", (0 until 2).map { item(10 + it) }))
        a.refresh()
        val lists = a.stickerLists
        val (one, two) = a.rich.state.value.packs.let { p -> p.first { it.title == "One" }.id to p.first { it.title == "Two" }.id }

        // Sending: Recent, and with Dynamic Pack Order (on by default) the pack moves to the front.
        a.stickerLists.reorder(listOf(two, one))
        assertEquals(listOf(two, one), a.rich.state.value.packs.map { it.id })
        assertTrue(lists.send(g, one, 3))
        assertEquals(one, a.rich.state.value.packs.first().id)
        assertEquals(listOf(3u), lists.state.value.recent.map { it.index })
        // Off: the order stays.
        Looks.update { it.copy(dynamicPackOrder = false) }
        assertTrue(lists.send(g, two, 0))
        assertEquals(one, a.rich.state.value.packs.first().id)
        Looks.update { it.copy(dynamicPackOrder = true) }

        // Favourites: 5, then the oldest is replaced; Recent leaves out the favourites.
        assertEquals(5, lists.state.value.faveLimit)
        for (i in 0 until 5) assertEquals(false, lists.fave(one, i, remove = false))
        assertEquals(true, lists.fave(one, 6, remove = false))
        assertEquals(5, lists.state.value.faves.size)
        assertTrue(lists.isFave(one, 3))
        assertTrue(lists.state.value.recent.none { it.pack == one && it.index == 3u }, "a favourite is not repeated in Recent")
        lists.fave(one, 3, remove = true)
        assertFalse(lists.isFave(one, 3))
        lists.clearRecent()
        assertTrue(lists.state.value.recent.isEmpty())

        // Archive and back.
        assertTrue(lists.archive(two, true))
        assertTrue(a.rich.state.value.packs.first { it.id == two }.archived)
        assertTrue(lists.archive(two, false))
        assertFalse(a.rich.state.value.packs.first { it.id == two }.archived)

        // Saved GIFs work without the relay (this server has none).
        assertEquals(false, a.session!!.saveGif("GIF89a saved".toByteArray(), "image/gif", "saved", 120u, 90u))
        lists.load()
        val saved = lists.state.value.savedGifs.single()
        assertEquals("saved", saved.title)
        assertEquals("GIF89a saved", String(assertNotNull(lists.gifBytes(saved.id, true))))
        lists.removeSavedGif(saved.id)
        assertTrue(lists.state.value.savedGifs.isEmpty())
        assertNull(a.session!!.relayStatus().gif.takeIf { it })
        a.stop(); b.stop()
    }
}
