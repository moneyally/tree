package app.tree.shared.webapp

/**
 * ThemeParams for mini apps, as the reference builds them
 * (`ui/bots/BotWebViewSheet.java:1340-1371` makeThemeParams): every colour
 * blended over the dialog background, `#RRGGBB`. The colours are the
 * reference theme's (day: `ActionBar/ThemeColors.java`, night:
 * `assets/night.attheme`), the same values the app's Theme.kt uses.
 */
object WebAppTheme {
    // ThemeColors.java: TELEGRAM_COLOR (:14), TELEGRAM_COLOR_TEXT (:15), DEFAULT_BLACK_TEXT (:16).
    private const val BLUE = 0xFF229AF0.toInt()
    private const val BLUE_TEXT = 0xFF298ACF.toInt()
    private const val BLACK_TEXT = 0xFF1A1D21.toInt()

    /** Reference theme keys the params read: day, night. */
    private val day = mapOf(
        "dialogBackground" to 0xFFFFFFFF.toInt(), // ThemeColors.java:24
        "windowBackgroundWhite" to 0xFFFFFFFF.toInt(), // :79
        "windowBackgroundGray" to 0xFFF1F1F3.toInt(), // :133
        "windowBackgroundWhiteBlackText" to BLACK_TEXT, // :107
        "windowBackgroundWhiteHintText" to 0xFFA8A8A8.toInt(), // :108
        "windowBackgroundWhiteLinkText" to BLUE_TEXT, // :110
        "featuredStickers_addButton" to BLUE, // :639
        "featuredStickers_buttonText" to 0xFFFFFFFF.toInt(), // :643
        "actionBarDefault" to 0xFFFFFFFF.toInt(), // :192
        "windowBackgroundWhiteBlueText4" to 0xFF1C93E3.toInt(), // :88
        "windowBackgroundWhiteBlueHeader" to BLUE_TEXT, // :112
        "windowBackgroundWhiteGrayText2" to 0xFF82868A.toInt(), // :100
        "text_RedRegular" to 0xFFCC2929.toInt(), // :96
        "divider" to 0xFFD9D9D9.toInt(), // :136
    )
    private val night = day + mapOf(
        "dialogBackground" to -14803426, // night.attheme:137
        "windowBackgroundWhite" to -15198183, // :235
        "windowBackgroundGray" to -16777216, // :61
        "windowBackgroundWhiteBlackText" to -1, // :88
        "windowBackgroundWhiteHintText" to -8553091, // :406
        "windowBackgroundWhiteLinkText" to -11032608, // :209
        "actionBarDefault" to -14474458, // :359
        "windowBackgroundWhiteBlueText4" to -10177041, // :436
        "windowBackgroundWhiteBlueHeader" to -9652488, // :93
        "windowBackgroundWhiteGrayText2" to 1862139391, // :462 (alpha: blended)
        "text_RedRegular" to -1152913, // :145
        "divider" to -16777216, // :101
        // featuredStickers_addButton / buttonText: not in night.attheme, the defaults apply.
    )

    /** A colour of the reference theme by key. */
    fun color(key: String, dark: Boolean): Int = (if (dark) night else day).getValue(key)

    /** Theme.blendOver(a, b): b over a. */
    fun blendOver(a: Int, b: Int): Int {
        val ba = (b ushr 24) / 255f
        if (ba >= 1f) return b
        val aa = (a ushr 24) / 255f
        val outA = ba + aa * (1 - ba)
        if (outA == 0f) return 0
        fun ch(sh: Int): Int {
            val x = (a shr sh) and 0xFF; val y = (b shr sh) and 0xFF
            return ((y * ba + x * aa * (1 - ba)) / outA).toInt().coerceIn(0, 255)
        }
        return ((outA * 255).toInt() shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** The 15 ThemeParams (BOTFATHER_SPEC 3.6) in the reference's order. */
    fun params(dark: Boolean): Map<String, String> {
        val c = { k: String -> color(k, dark) }
        val bg = blendOver(0xFF000000.toInt(), c("dialogBackground"))
        val w = { x: Int -> WebAppBridge.hex(blendOver(bg, x)).uppercase() }
        return linkedMapOf(
            "bg_color" to w(bg),
            "section_bg_color" to w(c("windowBackgroundWhite")),
            "secondary_bg_color" to w(c("windowBackgroundGray")),
            "text_color" to w(c("windowBackgroundWhiteBlackText")),
            "hint_color" to w(c("windowBackgroundWhiteHintText")),
            "link_color" to w(c("windowBackgroundWhiteLinkText")),
            "button_color" to w(c("featuredStickers_addButton")),
            "button_text_color" to w(c("featuredStickers_buttonText")),
            "header_bg_color" to w(c("actionBarDefault")),
            "accent_text_color" to w(c("windowBackgroundWhiteBlueText4")),
            "section_header_text_color" to w(c("windowBackgroundWhiteBlueHeader")),
            "subtitle_text_color" to w(c("windowBackgroundWhiteGrayText2")),
            "destructive_text_color" to w(c("text_RedRegular")),
            "section_separator_color" to w(c("divider")),
            "bottom_bar_bg_color" to w(c("windowBackgroundGray")),
        )
    }
}
