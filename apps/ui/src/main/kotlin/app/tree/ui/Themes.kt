package app.tree.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * The reference app's five built-in themes and their accent colours
 * (Theme.java:3979-4115, setAccentColorOptions), with the colours of each
 * theme file (assets/bluebubbles|day|darkblue|night|arctic.attheme, missing
 * keys from ThemeColors.java), and the accent recolouring of
 * Theme.changeColorAccent / ThemeAccent.fillAccentColors. Values only; the
 * code is our own.
 */
object Themes {
    /** One accent: its id (Theme.java ids), colour, my-messages colour and its first gradient colour (0: none). */
    data class Accent(val id: Int, val color: Int, val myMessages: Int, val myGradient: Int)

    data class Info(val key: String, val dark: Boolean, val previewBg: Int, val previewIn: Int, val previewOut: Int, val home: Int?)

    /** In sortIndex order (Blue 1, Day 2, Dark Blue 3, Night 4, Arctic Blue 5), preview colours from Theme.java. */
    val all = listOf(
        Info("Blue", false, 0xFF95BEEC.toInt(), 0xFFFFFFFF.toInt(), 0xFFD0E6FF.toInt(), 99),
        Info("Day", false, 0xFFFFFFFF.toInt(), 0xFFEBEEF4.toInt(), 0xFF7CB2FE.toInt(), 9),
        Info("Dark Blue", true, 0xFF5F6E82.toInt(), 0xFF76869C.toInt(), 0xFF82A8E3.toInt(), 0),
        Info("Night", true, 0xFF535659.toInt(), 0xFF747A84.toInt(), 0xFF75A2E6.toInt(), 0),
        Info("Arctic Blue", false, 0xFFE1E9F0.toInt(), 0xFFFFFFFF.toInt(), 0xFF6CA1EB.toInt(), null),
    )

    fun info(key: String): Info = all.firstOrNull { it.key == key } ?: all[0]

    /** ThemeInfo.getName(): Blue → Classic, Dark Blue → Dark, Arctic Blue → Arctic. */
    fun name(key: String): String = when (key) {
        "Blue" -> t("클래식", "Classic")
        "Dark Blue" -> t("어두운", "Dark")
        "Arctic Blue" -> t("북극", "Arctic")
        "Day" -> t("낮", "Day")
        "Night" -> t("밤", "Night")
        else -> key
    }

    /** The accents in the order the list shows them (Theme.sortAccents: the home one first, then by id, highest first). */
    val accents: Map<String, List<Accent>> = mapOf(
        "Blue" to listOf(
            Accent(99, 0xFF5890C5.toInt(), 0xFFB8E18D.toInt(), 0x00000000.toInt()),
            Accent(14, 0xFF8854B4.toInt(), 0xFFFCF6D8.toInt(), 0xFFFCF7B6.toInt()),
            Accent(13, 0xFF299C2F.toInt(), 0xFFFFFAC9.toInt(), 0xFFFDEDB4.toInt()),
            Accent(12, 0xFF2491AD.toInt(), 0xFFD1BD1B.toInt(), 0x00000000.toInt()),
            Accent(11, 0xFF7F63C3.toInt(), 0xFFC14F6E.toInt(), 0x00000000.toInt()),
            Accent(10, 0xFFCE5E82.toInt(), 0xFFFFF9DC.toInt(), 0xFFFBF4DF.toInt()),
            Accent(9, 0xFF239853.toInt(), 0xFFFAFBCC.toInt(), 0xFFF2FBC9.toInt()),
            Accent(8, 0xFF7B88AB.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(7, 0xFFD3AE40.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(6, 0xFFCE4E57.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(5, 0xFF8366CC.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(4, 0xFFD28036.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(3, 0xFFCD5F93.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(2, 0xFF52AC44.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(1, 0xFF43ACC7.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(0, 0xFF328ACF.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
        ),
        "Dark Blue" to listOf(
            Accent(0, 0xFF3685FA.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(18, 0xFF66BAED.toInt(), 0xFF597563.toInt(), 0xFF5E7370.toInt()),
            Accent(17, 0xFF7082E9.toInt(), 0xFF36576F.toInt(), 0xFF376E87.toInt()),
            Accent(16, 0xFF2990EA.toInt(), 0xFF335D82.toInt(), 0xFF317A98.toInt()),
            Accent(15, 0xFF69B955.toInt(), 0xFF4A7034.toInt(), 0xFF275D3B.toInt()),
            Accent(14, 0xFF7B71D1.toInt(), 0xFFAD6426.toInt(), 0xFF99354E.toInt()),
            Accent(13, 0xFF23A7F0.toInt(), 0xFF31818B.toInt(), 0xFF1B6080.toInt()),
            Accent(12, 0xFF698AFB.toInt(), 0xFF635545.toInt(), 0xFF685D4C.toInt()),
            Accent(11, 0xFF927BD4.toInt(), 0xFF9D5C99.toInt(), 0xFF604DA8.toInt()),
            Accent(9, 0xFF3581E3.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(8, 0xFF7F8FAB.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(7, 0xFFEEBD34.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(6, 0xFFD34324.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(5, 0xFFA281F0.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(4, 0xFFEE902A.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(3, 0xFFEB7CB1.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(2, 0xFF64AC5F.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(1, 0xFF46C8ED.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
        ),
        "Arctic Blue" to listOf(
            Accent(14, 0xFFCC6189.toInt(), 0xFF7871CD.toInt(), 0xFFBE6EAF.toInt()),
            Accent(13, 0xFFDE8534.toInt(), 0xFFC95870.toInt(), 0xFFD87047.toInt()),
            Accent(12, 0xFF57A3EB.toInt(), 0xFF3085D3.toInt(), 0xFF48C2D8.toInt()),
            Accent(11, 0xFFCE8C20.toInt(), 0xFF8C5A3F.toInt(), 0xFF9E563C.toInt()),
            Accent(10, 0xFF41B05D.toInt(), 0xFF28A359.toInt(), 0xFF6BBC59.toInt()),
            Accent(9, 0xFF40B1E2.toInt(), 0xFF319FCA.toInt(), 0xFF4EBEE2.toInt()),
            Accent(8, 0xFF7B88AB.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(7, 0xFFD3AE40.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(6, 0xFFCE4E57.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(5, 0xFF8366CC.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(4, 0xFFD28036.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(3, 0xFFCD5F93.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(2, 0xFF52AC44.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(1, 0xFF43ACC7.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(0, 0xFF3490EB.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
        ),
        "Day" to listOf(
            Accent(9, 0xFF56A2C9.toInt(), 0xFF6580DC.toInt(), 0xFF3EC1D6.toInt()),
            Accent(13, 0xFF867CD2.toInt(), 0xFF5C8EDF.toInt(), 0xFF51B5CB.toInt()),
            Accent(12, 0xFFCC6462.toInt(), 0xFFC34A4A.toInt(), 0xFFD08E3B.toInt()),
            Accent(11, 0xFFD08E47.toInt(), 0xFFCB5481.toInt(), 0xFFDBA12F.toInt()),
            Accent(10, 0xFFCC6E83.toInt(), 0xFF6C6DD2.toInt(), 0xFFC86994.toInt()),
            Accent(8, 0xFF7B88AB.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(7, 0xFFD79144.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(6, 0xFF9B7BD2.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(5, 0xFFCC6E83.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(4, 0xFFCC6462.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(3, 0xFFD9BF3F.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(2, 0xFF54B169.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(1, 0xFF57B4D9.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(0, 0xFF4C91DF.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
        ),
        "Night" to listOf(
            Accent(0, 0xFF3E88F7.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(13, 0xFFDBC11A.toInt(), 0xFF744EB7.toInt(), 0xFF298B95.toInt()),
            Accent(12, 0xFF5977E8.toInt(), 0xFF266E8D.toInt(), 0xFF2F919D.toInt()),
            Accent(11, 0xFFDE5E7E.toInt(), 0xFFAF4F6F.toInt(), 0xFF62499C.toInt()),
            Accent(10, 0xFF8D78E3.toInt(), 0xFFB46C1B.toInt(), 0xFFA53B4A.toInt()),
            Accent(9, 0xFF6ABE3F.toInt(), 0xFF8A5294.toInt(), 0xFF6855BB.toInt()),
            Accent(8, 0xFF7988A3.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(7, 0xFFE8AE1C.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(6, 0xFFD04336.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(5, 0xFF936CDA.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(4, 0xFFE27D2B.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(3, 0xFFD95576.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(2, 0xFF4AB841.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
            Accent(1, 0xFF4AB5D3.toInt(), 0x00000000.toInt(), 0x00000000.toInt()),
        ),
    )

    /** The accent a theme uses when none is picked (currentAccentId: DEFALT 99 for Blue, else 0; Day's home 9). */
    fun defaultAccent(key: String): Int = when (key) { "Blue" -> 99; "Day" -> 9; else -> 0 }

    /** accentBaseColor = the accent with id 0 (Theme.java:1822). */
    private fun base(key: String): Int = accents.getValue(key).first { it.id == 0 }.color

    private val keys: Map<String, Map<String, Int>> = mapOf(
        "Blue" to mapOf(
            "windowBackgroundWhite" to 0xFFFFFFFF.toInt(),
            "windowBackgroundGray" to 0xFFF1F1F3.toInt(),
            "chats_name" to 0xFF1A1D21.toInt(),
            "chats_message" to 0xFF75787A.toInt(),
            "windowBackgroundWhiteBlueText4" to 0xFF1C93E3.toInt(),
            "chats_actionBackground" to 0xFF61AADF.toInt(),
            "telegram_color" to 0xFF229AF0.toInt(),
            "chat_wallpaper" to 0xFF5390D1.toInt(),
            "chat_inBubble" to 0xFFFFFFFF.toInt(),
            "chat_outBubble" to 0xFFE6F2FC.toInt(),
            "chat_messageTextIn" to 0xFF000000.toInt(),
            "chat_messageTextOut" to 0xFF000000.toInt(),
            "chat_inTimeText" to 0xFFA1AAB3.toInt(),
            "chat_outTimeText" to 0xF78CAABD.toInt(),
            "chat_outSentCheckRead" to 0xFF1B9BE6.toInt(),
            "divider" to 0xFFD9D9D9.toInt(),
            "chats_unreadCounterMuted" to 0xFFBEC3C7.toInt(),
            "avatar_backgroundArchived" to 0xFFB3BBC1.toInt(),
            "chats_onlineCircle" to 0xFF36B0F4.toInt(),
            "chat_outReplyLine" to 0xFF379AE3.toInt(),
            "chat_outReplyNameText" to 0xFF2489CE.toInt(),
            "chat_outReplyMessageText" to 0xFF000000.toInt(),
            "chat_inReplyMessageText" to 0xFF000000.toInt(),
            "actionBarDefault" to 0xFFFFFFFF.toInt(),
            "actionBarTabActiveText" to 0xFF298ACF.toInt(),
            "actionBarTabUnactiveText" to 0xFF838C96.toInt(),
            "actionBarTabLine" to 0xFF298ACF.toInt()
        ),
        "Day" to mapOf(
            "windowBackgroundWhite" to 0xFFFFFFFF.toInt(),
            "windowBackgroundGray" to 0xFFF1F1F3.toInt(),
            "chats_name" to 0xFF1A1D21.toInt(),
            "chats_message" to 0xFF75787A.toInt(),
            "windowBackgroundWhiteBlueText4" to 0xFF3E96E8.toInt(),
            "chats_actionBackground" to 0xFF51A2E8.toInt(),
            "telegram_color" to 0xFF229AF0.toInt(),
            "chat_wallpaper" to 0xFFFFFFFF.toInt(),
            "chat_inBubble" to 0xFFF0F0F0.toInt(),
            "chat_outBubble" to 0xFF2D7ED5.toInt(),
            "chat_messageTextIn" to 0xFF000000.toInt(),
            "chat_messageTextOut" to 0xFFFFFFFF.toInt(),
            "chat_inTimeText" to 0xFF939599.toInt(),
            "chat_outTimeText" to 0xFFC7E6FF.toInt(),
            "chat_outSentCheckRead" to 0xF5FFFFFF.toInt(),
            "divider" to 0xFFE6E6E6.toInt(),
            "chats_unreadCounterMuted" to 0xFFBEC3C7.toInt(),
            "avatar_backgroundArchived" to 0xFFB8C2CC.toInt(),
            "chats_onlineCircle" to 0xFF29A8E7.toInt(),
            "chat_outReplyLine" to 0xFFFFFFFF.toInt(),
            "chat_outReplyNameText" to 0xFFFFFFFF.toInt(),
            "chat_outReplyMessageText" to 0xFFFFFFFF.toInt(),
            "chat_inReplyMessageText" to 0xFF000000.toInt(),
            "actionBarDefault" to 0xFFFFFFFF.toInt(),
            "actionBarTabActiveText" to 0xFF298ACF.toInt(),
            "actionBarTabUnactiveText" to 0xFF777C7F.toInt(),
            "actionBarTabLine" to 0xFF298ACF.toInt()
        ),
        "Dark Blue" to mapOf(
            "windowBackgroundWhite" to 0xFF1D2733.toInt(),
            "windowBackgroundGray" to 0xFF151E27.toInt(),
            "chats_name" to 0xFFE9EEF4.toInt(),
            "chats_message" to 0xFF7D8B99.toInt(),
            "windowBackgroundWhiteBlueText4" to 0xFF64B5EF.toInt(),
            "chats_actionBackground" to 0xFF5FA3DE.toInt(),
            "telegram_color" to 0xFF229AF0.toInt(),
            "chat_wallpaper" to 0xFF151E27.toInt(),
            "chat_inBubble" to 0xFF232E3B.toInt(),
            "chat_outBubble" to 0xFF3E618A.toInt(),
            "chat_messageTextIn" to 0xFFFAFAFA.toInt(),
            "chat_messageTextOut" to 0xFFFAFAFA.toInt(),
            "chat_inTimeText" to 0xD98091A0.toInt(),
            "chat_outTimeText" to 0xFF8FBCDF.toInt(),
            "chat_outSentCheckRead" to 0xFF87C7FF.toInt(),
            "divider" to 0x95000000.toInt(),
            "chats_unreadCounterMuted" to 0xFF3E5263.toInt(),
            "avatar_backgroundArchived" to 0xFF384B5A.toInt(),
            "chats_onlineCircle" to 0xFF64B5EF.toInt(),
            "chat_outReplyLine" to 0xFF9ACDFF.toInt(),
            "chat_outReplyNameText" to 0xFF9ACDFF.toInt(),
            "chat_outReplyMessageText" to 0xFFFFFFFF.toInt(),
            "chat_inReplyMessageText" to 0xFFFFFFFF.toInt(),
            "actionBarDefault" to 0xFF242D39.toInt(),
            "actionBarTabActiveText" to 0xFF6ABFFF.toInt(),
            "actionBarTabUnactiveText" to 0xFF8B97A2.toInt(),
            "actionBarTabLine" to 0xFF64ADFF.toInt()
        ),
        "Night" to mapOf(
            "windowBackgroundWhite" to 0xFF181819.toInt(),
            "windowBackgroundGray" to 0xFF000000.toInt(),
            "chats_name" to 0xFFF1F1F1.toInt(),
            "chats_message" to 0xFF828282.toInt(),
            "windowBackgroundWhiteBlueText4" to 0xFF64B5EF.toInt(),
            "chats_actionBackground" to 0xFF5EA0DB.toInt(),
            "telegram_color" to 0xFF229AF0.toInt(),
            "chat_wallpaper" to 0xFF0F0F10.toInt(),
            "chat_inBubble" to 0xFF1F2123.toInt(),
            "chat_outBubble" to 0xFF366CAF.toInt(),
            "chat_messageTextIn" to 0xFFFAFAFA.toInt(),
            "chat_messageTextOut" to 0xFFFAFAFA.toInt(),
            "chat_inTimeText" to 0xFF7D7F81.toInt(),
            "chat_outTimeText" to 0xFF94D3F6.toInt(),
            "chat_outSentCheckRead" to 0xE1C9F0FF.toInt(),
            "divider" to 0xFF000000.toInt(),
            "chats_unreadCounterMuted" to 0xFF454545.toInt(),
            "avatar_backgroundArchived" to 0xFF3C3C3C.toInt(),
            "chats_onlineCircle" to 0xFF37A4F9.toInt(),
            "chat_outReplyLine" to 0xFF7ECEFF.toInt(),
            "chat_outReplyNameText" to 0xFF9FD9FF.toInt(),
            "chat_outReplyMessageText" to 0xFFFFFFFF.toInt(),
            "chat_inReplyMessageText" to 0xFFFFFFFF.toInt(),
            "actionBarDefault" to 0xFF232326.toInt(),
            "actionBarTabActiveText" to 0xFF5CC1FF.toInt(),
            "actionBarTabUnactiveText" to 0xFF8E8E8F.toInt(),
            "actionBarTabLine" to 0xFF43B7FF.toInt()
        ),
        "Arctic Blue" to mapOf(
            "windowBackgroundWhite" to 0xFFFFFFFF.toInt(),
            "windowBackgroundGray" to 0xFFF1F1F3.toInt(),
            "chats_name" to 0xFF1A1D21.toInt(),
            "chats_message" to 0xFF75787A.toInt(),
            "windowBackgroundWhiteBlueText4" to 0xFF3E96E8.toInt(),
            "chats_actionBackground" to 0xFF50A4F5.toInt(),
            "telegram_color" to 0xFF229AF0.toInt(),
            "chat_wallpaper" to 0xFFD8E4F3.toInt(),
            "chat_inBubble" to 0xFFFFFFFF.toInt(),
            "chat_outBubble" to 0xFF3490EB.toInt(),
            "chat_messageTextIn" to 0xFF000000.toInt(),
            "chat_messageTextOut" to 0xFFFFFFFF.toInt(),
            "chat_inTimeText" to 0xFFA1AAB3.toInt(),
            "chat_outTimeText" to 0xC0FFFFFF.toInt(),
            "chat_outSentCheckRead" to 0xC7FFFFFF.toInt(),
            "divider" to 0xFFE6E6E6.toInt(),
            "chats_unreadCounterMuted" to 0xFFBEC3C7.toInt(),
            "avatar_backgroundArchived" to 0xFFB8C2CC.toInt(),
            "chats_onlineCircle" to 0xFF4BCB1C.toInt(),
            "chat_outReplyLine" to 0xFFFFFFFF.toInt(),
            "chat_outReplyNameText" to 0xFFFFFFFF.toInt(),
            "chat_outReplyMessageText" to 0xFFFFFFFF.toInt(),
            "chat_inReplyMessageText" to 0xFF000000.toInt(),
            "actionBarDefault" to 0xFFFFFFFF.toInt(),
            "actionBarTabActiveText" to 0xFF309EED.toInt(),
            "actionBarTabUnactiveText" to 0xFF8B929A.toInt(),
            "actionBarTabLine" to 0xFF2FA2F7.toInt()
        ),
    )

    // ---- colour maths (android.graphics.Color.colorToHSV / HSVToColor) ----
    private fun hsv(c: Int): FloatArray {
        val r = (c shr 16 and 255) / 255f; val g = (c shr 8 and 255) / 255f; val b = (c and 255) / 255f
        val mx = max(r, max(g, b)); val mn = min(r, min(g, b)); val d = mx - mn
        val h = when {
            d == 0f -> 0f
            mx == r -> 60f * (((g - b) / d) % 6f)
            mx == g -> 60f * ((b - r) / d + 2f)
            else -> 60f * ((r - g) / d + 4f)
        }.let { if (it < 0) it + 360f else it }
        return floatArrayOf(h, if (mx == 0f) 0f else d / mx, mx)
    }

    private fun fromHsv(alpha: Int, h0: Float, s0: Float, v0: Float): Int {
        val h = ((h0 % 360f) + 360f) % 360f; val s = s0.coerceIn(0f, 1f); val v = v0.coerceIn(0f, 1f)
        val c = v * s; val x = c * (1 - abs((h / 60f) % 2f - 1)); val m = v - c
        val (r, g, b) = when ((h / 60f).toInt()) {
            0 -> Triple(c, x, 0f); 1 -> Triple(x, c, 0f); 2 -> Triple(0f, c, x)
            3 -> Triple(0f, x, c); 4 -> Triple(x, 0f, c); else -> Triple(c, 0f, x)
        }
        fun ch(f: Float) = Math.round((f + m) * 255f).coerceIn(0, 255)
        return (alpha shl 24) or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
    }

    private fun brightness(c: Int) = ((c shr 16 and 255) * 0.2126f + (c shr 8 and 255) * 0.7152f + (c and 255) * 0.0722f) / 255f

    /** Theme.changeColorAccent(baseHsv, accentHsv, color, isDark, fallback) (Theme.java:6279-6307). */
    internal fun changeColorAccent(base: FloatArray, accent: FloatArray, color: Int, dark: Boolean): Int {
        val c = hsv(color)
        val diffH = min(abs(c[0] - base[0]), abs(c[0] - base[0] - 360f))
        if (diffH > 30f) return color
        val dist = min(1.5f * c[1] / base[1], 1f)
        val h = c[0] + accent[0] - base[0]
        val s = c[1] * accent[1] / base[1]
        val v = c[2] * (1f - dist + dist * accent[2] / base[2])
        var out = fromHsv(color ushr 24, h, s, v)
        val ob = brightness(color); val nb = brightness(out)
        if (if (dark) ob > nb else ob < nb) {
            val amount = (1f - 0.6f) * ob / nb + 0.6f
            fun ch(v: Int) = (v * amount).toInt().coerceIn(0, 255)
            out = (out and 0xFF000000.toInt()) or (ch(out shr 16 and 255) shl 16) or (ch(out shr 8 and 255) shl 8) or ch(out and 255)
        }
        return out
    }

    /** Theme.getAccentColor(baseHsv, baseColor, elementColor) (Theme.java:6250-6266). */
    private fun accentColor(base: FloatArray, baseColor: Int, element: Int): Int {
        val b = hsv(baseColor); val e = hsv(element)
        val dist = min(1.5f * b[1] / base[1], 1f)
        val h = e[0] - b[0] + base[0]
        val s = e[1] * base[1] / b[1]
        val v = (e[2] / b[2] + dist - 1f) * base[2] / dist
        if (v < 0.3f) return element
        return fromHsv(255, h, s, v)
    }

    /** Theme.useBlackText (Theme.java:6013-6027). */
    private fun useBlackText(c1: Int, c2: Int): Boolean {
        fun mix(sh: Int) = ((c1 shr sh and 255) * 0.5f + (c2 shr sh and 255) * 0.5f) / 255f
        val l = 0.2126f * mix(16) + 0.7152f * mix(8) + 0.0722f * mix(0)
        return l > 0.705f || brightness(c1) > 0.705f
    }

    private val myMessageKeys = setOf("chat_outBubble", "chat_messageTextOut", "chat_outTimeText", "chat_outSentCheckRead", "chat_outReplyLine", "chat_outReplyNameText", "chat_outReplyMessageText")

    /** The theme's colours after its accent (ThemeAccent.fillAccentColors, the keys this app uses). */
    fun colors(key: String, accentId: Int?): Map<String, Int> {
        val info = info(key)
        val raw = keys.getValue(info.key)
        val list = accents.getValue(info.key)
        val a = list.firstOrNull { it.id == (accentId ?: defaultAccent(info.key)) } ?: list.first { it.id == defaultAccent(info.key) }
        // Blue's default accent is no accent at all (getAccent → null for firstAccentIsDefault, Theme.java:1599).
        if (info.key == "Blue" && a.id == 99) return raw
        // Our deviation: the reference overrides the Dark Blue / Night home accent's own bubbles with a 4-colour
        // gradient (Theme.java:1806-1811); bubbles here are one colour, so the home accent keeps the theme file's.
        if (info.dark && a.id == 0) return raw
        val baseColor = base(info.key)
        val baseHsv = hsv(baseColor)
        val accHsv = hsv(a.color)
        val out = raw.toMutableMap()
        if (a.color != baseColor) raw.forEach { (k, v) -> out[k] = changeColorAccent(baseHsv, accHsv, v, info.dark) }
        var myAcc = a.myMessages
        if ((a.myMessages != 0 || a.color != 0) && a.myGradient != 0) {
            myAcc = accentColor(baseHsv, raw.getValue("chat_outBubble"), if (a.myMessages != 0) a.myMessages else a.color)
        }
        if (myAcc != 0 && (myAcc != baseColor || a.color != myAcc)) {
            val myHsv = hsv(myAcc)
            myMessageKeys.forEach { k -> out[k] = changeColorAccent(baseHsv, myHsv, raw.getValue(k), info.dark) }
        }
        if (a.myGradient != 0 && a.myMessages != 0) {
            // A gradient accent: the bubble starts at the accent's own colour; text black or white by brightness (Theme.java:700-790).
            out["chat_outBubble"] = a.myMessages
            val ink = if (useBlackText(a.myMessages, a.myGradient)) 0xFF212121.toInt() else 0xFFFFFFFF.toInt()
            listOf("chat_messageTextOut", "chat_outTimeText", "chat_outSentCheckRead", "chat_outReplyLine", "chat_outReplyNameText", "chat_outReplyMessageText").forEach { out[it] = ink }
        }
        return out
    }

    /** The colour that marks an accent in the picker: the accent itself (ThemeAccentsListAdapter shows accentColor). */
    fun swatch(a: Accent): Color = Color(a.color)

    private fun mix(a: Int, b: Int, f: Float): Color {
        fun ch(sh: Int) = ((a shr sh and 255) * (1 - f) + (b shr sh and 255) * f) / 255f
        return Color(ch(16), ch(8), ch(0))
    }

    /** The Material scheme and our extra colours for a theme and accent. */
    fun palette(key: String, accentId: Int?): Pair<ColorScheme, TreeExtra> {
        val info = info(key)
        val c = colors(info.key, accentId)
        fun k(n: String) = Color(c.getValue(n))
        val dark = info.dark
        val card = if (dark) c.getValue("actionBarDefault") else c.getValue("windowBackgroundWhite")
        val ink = c.getValue("chats_name")
        val primary = if (dark) k("chats_actionBackground") else k("telegram_color")
        val bg = if (dark) k("windowBackgroundWhite") else k("windowBackgroundGray")
        // The two themes the app was first drawn in (Night, Classic) keep their hand-matched in-between shades.
        val own = info.key == "Night" || info.key == "Blue"
        val start = if (dark) DarkScheme else LightScheme
        val scheme = start.copy(
            primary = primary,
            secondary = k("windowBackgroundWhiteBlueText4"),
            background = bg, onBackground = Color(ink), surface = bg, onSurface = Color(ink),
            surfaceVariant = Color(card), onSurfaceVariant = k("chats_message"), surfaceContainer = Color(card),
        ).let { sc ->
            if (own) sc else sc.copy(
                primaryContainer = mix(card, primary.toArgb(), if (dark) 0.25f else 0.18f),
                surfaceContainerHigh = mix(card, ink, if (dark) 0.04f else 0.09f),
                outline = if (dark) mix(card, ink, 0.12f) else k("divider"),
                outlineVariant = mix(card, ink, if (dark) 0.04f else 0.1f),
            )
        }
        val base = if (dark) DarkExtra else LightExtra
        val extra = base.copy(
            dark = dark,
            // Blue's chat_wallpaper key is only a fallback for its default gradient; the plain background keeps our light green.
            chatBackground = if (info.key == "Blue") base.chatBackground else k("chat_wallpaper"),
            bubbleMine = k("chat_outBubble"), bubbleMineText = k("chat_messageTextOut"),
            bubbleTheirs = k("chat_inBubble"), bubbleTheirsText = k("chat_messageTextIn"),
            bubbleMeta = k("chat_inTimeText"), bubbleMineMeta = k("chat_outTimeText"), readTick = k("chat_outSentCheckRead"),
            muted = k("chats_message"),
            divider = if (own) base.divider else if (dark) mix(card, ink, 0.04f) else k("divider"),
            card = Color(card), navBar = Color(card).copy(alpha = 0.95f),
            floating = Color(card).copy(alpha = if (dark) 0.98f else 0.99f),
            badgeMuted = k("chats_unreadCounterMuted"), online = k("chats_onlineCircle"),
            replyMineLine = k("chat_outReplyLine"), replyMineName = k("chat_outReplyNameText"),
            replyMineText = k("chat_outReplyMessageText"), replyTheirsText = k("chat_inReplyMessageText"),
            archive = k("avatar_backgroundArchived"),
            tabActive = k("actionBarTabActiveText"), tabInactive = k("actionBarTabUnactiveText"), tabLine = k("actionBarTabLine"),
        )
        return scheme to extra
    }
}
