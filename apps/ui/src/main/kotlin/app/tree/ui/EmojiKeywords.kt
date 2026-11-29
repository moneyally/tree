package app.tree.ui

import app.tree.shared.Lang
import app.tree.shared.Strings

/**
 * Emoji search by keyword (the reference's EmojiView search,
 * MediaDataController.getEmojiSuggestions, MediaDataController.java:9203-9340):
 * a keyword starting with the words typed finds its emoji; recently used
 * ones first, then the shorter keyword. The reference downloads its keyword
 * lists from its servers; here they are the Unicode CLDR annotations (ko,
 * en), bundled (`resources/emoji/keywords-*.tsv`, Unicode License v3,
 * scripts/gen_emoji_data.py).
 */
internal object EmojiKeywords {
    /** emoji -> keywords, per language. */
    private val tables = HashMap<String, List<Pair<String, List<String>>>>()

    private fun table(lang: String): List<Pair<String, List<String>>> = synchronized(tables) {
        tables.getOrPut(lang) {
            val stream = EmojiKeywords::class.java.getResourceAsStream("/emoji/keywords-$lang.tsv") ?: return@getOrPut emptyList()
            stream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.mapNotNull { l -> l.indexOf('\t').takeIf { it > 0 }?.let { l.substring(0, it) to l.substring(it + 1).split('|') } }.toList()
            }
        }
    }

    /** The app's language first, then English (the reference searches the input languages). */
    private fun langs(): List<String> = listOf(if (Strings.lang == Lang.KO) "ko" else "en", "en").distinct()

    /** Emoji (as the grid keeps them, without U+FE0F) whose keyword starts with `query`. */
    fun search(query: String, recent: List<String>): List<String> {
        val key = query.trim().lowercase()
        if (key.isEmpty()) return emptyList()
        val found = LinkedHashMap<String, String>()
        for (lang in langs()) for ((emoji, words) in table(lang)) {
            if (emoji in found) continue
            words.filter { it.startsWith(key) }.minByOrNull { it.length }?.let { found[emoji] = it }
        }
        val recentStripped = recent.map { it.replace("\uFE0F", "") }
        // MediaDataController.java:9310-9338: by place in Recent, then by keyword length.
        return found.entries.sortedWith(
            compareBy<Map.Entry<String, String>> { e -> recentStripped.indexOf(e.key).let { if (it < 0) Int.MAX_VALUE else it } }.thenBy { it.value.length },
        ).map { it.key }
    }
}
