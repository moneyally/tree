package app.tree.shared.webapp

/**
 * A small JSON reader and writer for the mini app bridge (event payloads
 * are a few hundred bytes; the shared code has no JSON library and both
 * apps must agree byte for byte). Objects keep their key order.
 *
 * Values: `null`, Boolean, Double (numbers), String, `List<Any?>`,
 * `Map<String, Any?>` (a LinkedHashMap).
 */
object MiniJson {
    class Bad(msg: String) : Exception(msg)

    fun parse(s: String): Any? {
        val p = P(s)
        p.ws()
        val v = p.value()
        p.ws()
        if (p.i != s.length) throw Bad("trailing data at ${p.i}")
        return v
    }

    /** Parses, or null when the text is not JSON. */
    fun parseOrNull(s: String?): Any? = try { if (s == null) null else parse(s) } catch (_: Exception) { null }

    @Suppress("UNCHECKED_CAST")
    fun obj(s: String?): Map<String, Any?> = (parseOrNull(s) as? Map<String, Any?>) ?: emptyMap()

    fun write(v: Any?): String = StringBuilder().also { w(it, v) }.toString()

    private fun w(b: StringBuilder, v: Any?) {
        when (v) {
            null -> b.append("null")
            is Boolean -> b.append(v)
            is Int, is Long -> b.append(v)
            is Float -> num(b, v.toDouble())
            is Double -> num(b, v)
            is Number -> num(b, v.toDouble())
            is String -> str(b, v)
            is Map<*, *> -> {
                b.append('{')
                var first = true
                for ((k, x) in v) {
                    if (!first) b.append(',')
                    first = false
                    str(b, k.toString()); b.append(':'); w(b, x)
                }
                b.append('}')
            }
            is Iterable<*> -> {
                b.append('[')
                var first = true
                for (x in v) {
                    if (!first) b.append(',')
                    first = false
                    w(b, x)
                }
                b.append(']')
            }
            is Array<*> -> w(b, v.toList())
            else -> str(b, v.toString())
        }
    }

    private fun num(b: StringBuilder, d: Double) {
        if (d.isNaN() || d.isInfinite()) b.append("null")
        else if (d == Math.rint(d) && kotlin.math.abs(d) < 1e15) b.append(d.toLong()) else b.append(d)
    }

    fun str(b: StringBuilder, s: String) {
        b.append('"')
        for (c in s) when {
            c == '"' -> b.append("\\\"")
            c == '\\' -> b.append("\\\\")
            c == '\n' -> b.append("\\n")
            c == '\r' -> b.append("\\r")
            c == '\t' -> b.append("\\t")
            // Line and paragraph separators break a JS string literal in older engines.
            c < ' ' || c == ' ' || c == ' ' || c == '<' -> b.append("\\u%04x".format(c.code))
            else -> b.append(c)
        }
        b.append('"')
    }

    fun quote(s: String): String = StringBuilder().also { str(it, s) }.toString()

    private class P(val s: String) {
        var i = 0
        fun ws() { while (i < s.length && s[i] in " \t\r\n") i++ }
        fun value(): Any? {
            if (i >= s.length) throw Bad("end of input")
            return when (val c = s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> string()
                't' -> lit("true", true)
                'f' -> lit("false", false)
                'n' -> lit("null", null)
                else -> if (c == '-' || c.isDigit()) number() else throw Bad("unexpected '$c' at $i")
            }
        }
        fun lit(w: String, v: Any?): Any? { if (!s.startsWith(w, i)) throw Bad("bad literal at $i"); i += w.length; return v }
        fun obj(): Map<String, Any?> {
            val m = LinkedHashMap<String, Any?>()
            i++; ws()
            if (i < s.length && s[i] == '}') { i++; return m }
            while (true) {
                ws()
                if (i >= s.length || s[i] != '"') throw Bad("key expected at $i")
                val k = string(); ws()
                if (i >= s.length || s[i] != ':') throw Bad("':' expected at $i")
                i++; ws()
                m[k] = value(); ws()
                if (i < s.length && s[i] == ',') { i++; continue }
                if (i < s.length && s[i] == '}') { i++; return m }
                throw Bad("',' or '}' expected at $i")
            }
        }
        fun arr(): List<Any?> {
            val l = ArrayList<Any?>()
            i++; ws()
            if (i < s.length && s[i] == ']') { i++; return l }
            while (true) {
                ws(); l.add(value()); ws()
                if (i < s.length && s[i] == ',') { i++; continue }
                if (i < s.length && s[i] == ']') { i++; return l }
                throw Bad("',' or ']' expected at $i")
            }
        }
        fun string(): String {
            val b = StringBuilder()
            i++
            while (true) {
                if (i >= s.length) throw Bad("unterminated string")
                val c = s[i++]
                when (c) {
                    '"' -> return b.toString()
                    '\\' -> {
                        if (i >= s.length) throw Bad("bad escape")
                        when (val e = s[i++]) {
                            '"' -> b.append('"'); '\\' -> b.append('\\'); '/' -> b.append('/')
                            'b' -> b.append('\b'); 'f' -> b.append('\u000C'); 'n' -> b.append('\n')
                            'r' -> b.append('\r'); 't' -> b.append('\t')
                            'u' -> {
                                if (i + 4 > s.length) throw Bad("bad \\u")
                                b.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4
                            }
                            else -> throw Bad("bad escape \\$e")
                        }
                    }
                    else -> b.append(c)
                }
            }
        }
        fun number(): Double {
            val st = i
            if (s[i] == '-') i++
            while (i < s.length && (s[i].isDigit() || s[i] in ".eE+-")) i++
            return s.substring(st, i).toDoubleOrNull() ?: throw Bad("bad number at $st")
        }
    }
}

// Typed reads of a parsed object, as the reference's JSONObject.opt* calls.
fun Map<String, Any?>.optString(k: String, def: String? = null): String? = when (val v = this[k]) { null -> def; is String -> v; is Double -> if (v == Math.rint(v)) v.toLong().toString() else v.toString(); else -> v.toString() }
fun Map<String, Any?>.optBool(k: String, def: Boolean = false): Boolean = when (val v = this[k]) { is Boolean -> v; is String -> v == "true"; else -> def }
fun Map<String, Any?>.optDouble(k: String): Double? = when (val v = this[k]) { is Double -> v; is String -> v.toDoubleOrNull(); else -> null }
@Suppress("UNCHECKED_CAST")
fun Map<String, Any?>.optObj(k: String): Map<String, Any?>? = this[k] as? Map<String, Any?>
@Suppress("UNCHECKED_CAST")
fun Map<String, Any?>.optList(k: String): List<Any?>? = this[k] as? List<Any?>
