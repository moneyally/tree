package app.tree.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import app.tree.shared.AppModel
import app.tree.shared.Looks
import app.tree.shared.RichState
import java.text.BreakIterator

/** Types `s` where the cursor is (replacing a selection), as the reference's EmojiView delegate does. */
internal fun insertAtCursor(f: TextFieldValue, s: String): TextFieldValue {
    val a = f.selection.min.coerceIn(0, f.text.length)
    val b = f.selection.max.coerceIn(0, f.text.length)
    val text = f.text.substring(0, a) + s + f.text.substring(b)
    return TextFieldValue(text, TextRange(a + s.length))
}

/** The panel's backspace (EmojiView backspaceButton → KEYCODE_DEL): one whole emoji or letter before the cursor. */
internal fun backspace(f: TextFieldValue): TextFieldValue {
    if (!f.selection.collapsed) return insertAtCursor(f, "")
    val end = f.selection.start.coerceIn(0, f.text.length)
    if (end == 0) return f
    val chars = BreakIterator.getCharacterInstance()
    chars.setText(f.text)
    val start = chars.preceding(end).takeIf { p -> p != BreakIterator.DONE } ?: (end - 1)
    return TextFieldValue(f.text.substring(0, start) + f.text.substring(end), TextRange(start))
}

private fun bare(e: String) = SKIN_TONES.fold(e.replace("\uFE0F", "")) { c, t -> c.replace(t, "") }

/**
 * Suggest stickers by emoji (StickersActivity "Suggest stickers by emoji",
 * SharedConfig.suggestStickers): when the text is one emoji, the stickers
 * of this device's packs drawn for it, in a row above the field. "All Sets"
 * would add the reference server's sets; here both choices use the packs on
 * this device, "None" turns it off.
 */
@Composable
internal fun StickerSuggestions(model: AppModel, platform: TreePlatform, media: RichState, text: String, onPick: (String, Int) -> Unit) {
    val look by Looks.state.collectAsState()
    if (look.suggestStickers == 2) return
    val v = text.trim()
    if (v.isEmpty() || v.length > 16) return
    val chars = BreakIterator.getCharacterInstance().apply { setText(v) }
    if (chars.next() != v.length || v.codePointAt(0) < 0x2000) return
    val key = bare(v)
    val hits = media.packs.filter { !it.emojiPack && !it.archived }.flatMap { p ->
        p.items.withIndex().filter { (_, s) -> bare(s.emoji) == key }.map { (i, s) -> Triple(p.id, i, s.emoji) }
    }
    if (hits.isEmpty()) return
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        hits.forEach { (pack, i, e) ->
            Box(Modifier.clip(RoundedCornerShape(10.dp)).clickable { onPick(pack, i) }.padding(3.dp)) {
                PackSticker(model, platform, pack, i, e, 64.dp)
            }
        }
    }
}
