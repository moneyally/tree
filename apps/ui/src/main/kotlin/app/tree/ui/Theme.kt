package app.tree.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The look: the reference messenger's default day and night themes (colour
 * values from its open source theme files), so the app inside looks the
 * same; only the name and logo are Secretgram's own.
 */
object TreeColors {
    /** The accent ("TELEGRAM_COLOR" in the reference theme). */
    val Blue = Color(0xFF229AF0)
    val BlueNight = Color(0xFF5EA0DB)

    // Settings icon tiles: top colours of the reference app's
    // IconBackgroundColors; [tileBottom] gives each gradient's bottom.
    val TileBlue = Color(0xFF1CA5ED)
    val TileAmber = Color(0xFFF09F1B)
    val TileGreen = Color(0xFF55CA47)
    val TileRed = Color(0xFFF45255)
    val TileIndigo = Color(0xFF4F85F6)
    val TileSky = Color(0xFF1BA4ED)
    val TileTeal = Color(0xFF32C0CE)
    val TileOrange = Color(0xFFF28B31)
    val TileViolet = Color(0xFFC46EF4)
    val TilePink = Color(0xFFB659FF)
    val TileGrey = Color(0xFF8699AA)

    private val bottoms = mapOf(
        TileBlue to Color(0xFF1488E1), TileAmber to Color(0xFFE18A11), TileGreen to Color(0xFF27B434),
        TileRed to Color(0xFFDF3955), TileIndigo to Color(0xFF3568E8), TileSky to Color(0xFF1387E1),
        TileTeal to Color(0xFF1D9CC6), TileOrange to Color(0xFFE26314), TileViolet to Color(0xFF9F55DF),
        TilePink to Color(0xFF617CFF), TileGrey to Color(0xFF6E8397),
    )

    /** The gradient's bottom colour for a tile colour (a darker shade for any other). */
    fun tileBottom(top: Color): Color = bottoms[top] ?: top.copy(red = top.red * 0.85f, green = top.green * 0.85f, blue = top.blue * 0.85f)

    /**
     * Avatars without a photo: the reference theme's seven avatar gradients
     * (avatar_background* top, avatar_background2* bottom), in its order:
     * red, orange, violet, green, cyan, blue, pink.
     */
    val Avatars = listOf(
        Color(0xFFFF845E), Color(0xFFFEBB5B), Color(0xFFB694F9), Color(0xFF9AD164),
        Color(0xFF5BCBE3), Color(0xFF5CAFFA), Color(0xFFFF8AAC),
    )
    val Avatars2 = listOf(
        Color(0xFFD45246), Color(0xFFF68136), Color(0xFF6C61DF), Color(0xFF46BA43),
        Color(0xFF359AD4), Color(0xFF408ACF), Color(0xFFD95574),
    )

    /** Sender names in groups (avatar_nameInMessage*), same order; day and night. */
    val NamesDay = listOf(
        Color(0xFFCC5049), Color(0xFFD67722), Color(0xFF955CDB), Color(0xFF40A920),
        Color(0xFF309EBA), Color(0xFF368AD1), Color(0xFFC7508B),
    )
    val NamesNight = listOf(
        Color(0xFFE88878), Color(0xFFE8AB5A), Color(0xFF8C8DEA), Color(0xFF7DD071),
        Color(0xFF53CCC6), Color(0xFF5CADEA), Color(0xFFE8749A),
    )

    /** The colour slot (0..6) of an id, as the reference picks one by id. */
    fun slot(seed: String): Int = (seed.hashCode() and 0x7fffffff) % 7
}

/** Colours the Material scheme does not name. */
@Immutable
data class TreeExtra(
    val chatBackground: Color,
    val bubbleMine: Color,
    val bubbleMineText: Color,
    val bubbleTheirs: Color,
    val bubbleTheirsText: Color,
    val bubbleMeta: Color,
    val muted: Color,
    val divider: Color,
    val card: Color,
    val navBar: Color,
    val badgeMuted: Color,
    val danger: Color,
    val publicBadge: Color,
    val botBadge: Color,
    val warning: Color,
    /** The faint drawings on the chat wallpaper. */
    val wallpaperInk: Color = Color(0x1A9FC4E6),
    /** Floating bars over the chat (top bar, composer). */
    val floating: Color = Color(0xFA232326),
    /** Time and ticks in my bubbles (they have their own colour in the reference theme). */
    val bubbleMineMeta: Color = Color(0xFF94D3F6),
    /** Read ticks in my bubbles. */
    val readTick: Color = Color(0xFFC9F0FF),
    /** The online dot on avatars. */
    val online: Color = Color(0xFF37A4F9),
    /** Reply quote inside my bubble: line, name, text (reference theme chat_outReply*). */
    val replyMineLine: Color = Color(0xFF7ECEFF),
    val replyMineName: Color = Color(0xFF9FD9FF),
    val replyMineText: Color = Color(0xFFFFFFFF),
    /** Reply quote text inside others' bubbles. */
    val replyTheirsText: Color = Color(0xFFFFFFFF),
    /** Sender name colours (7 slots). */
    val names: List<Color> = TreeColors.NamesNight,
    /** The archive row's picture (avatar_backgroundArchived). */
    val archive: Color = Color(0xFF3C3C3C),
    /** A dark theme (Dark Blue, Night). */
    val dark: Boolean = true,
    /** Folder tabs (FilterTabsView): actionBarTabActiveText, actionBarTabUnactiveText, actionBarTabLine. */
    val tabActive: Color = Color(0xFF5CC1FF),
    val tabInactive: Color = Color(0xFF8E8E8F),
    val tabLine: Color = Color(0xFF43B7FF),
)

internal val DarkScheme: ColorScheme = darkColorScheme(
    primary = TreeColors.BlueNight,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF1F3A55),
    onPrimaryContainer = Color(0xFFCFE6FA),
    secondary = Color(0xFF64B5EF),
    background = Color(0xFF181819),
    onBackground = Color(0xFFF1F1F1),
    surface = Color(0xFF181819),
    onSurface = Color(0xFFF1F1F1),
    surfaceVariant = Color(0xFF232326),
    onSurfaceVariant = Color(0xFF828282),
    surfaceContainer = Color(0xFF232326),
    surfaceContainerHigh = Color(0xFF2C2C2F),
    outline = Color(0xFF3A3A3D),
    outlineVariant = Color(0xFF2A2A2D),
    error = Color(0xFFEF5B5B),
)

internal val LightScheme: ColorScheme = lightColorScheme(
    primary = TreeColors.Blue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6ECFC),
    onPrimaryContainer = Color(0xFF0B3A5C),
    secondary = Color(0xFF4092CD),
    background = Color(0xFFF1F1F3),
    onBackground = Color(0xFF1A1D21),
    surface = Color(0xFFF1F1F3),
    onSurface = Color(0xFF1A1D21),
    surfaceVariant = Color(0xFFFFFFFF),
    onSurfaceVariant = Color(0xFF75787A),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFE9E9EC),
    outline = Color(0xFFD9D9D9),
    outlineVariant = Color(0xFFE6E6E8),
    error = Color(0xFFE53935),
)

internal val DarkExtra = TreeExtra(
    chatBackground = Color(0xFF0F0F10),
    bubbleMine = Color(0xFF366CAF),
    bubbleMineText = Color(0xFFFAFAFA),
    bubbleTheirs = Color(0xFF1F2123),
    bubbleTheirsText = Color(0xFFFAFAFA),
    bubbleMeta = Color(0xFF7D7F81),
    bubbleMineMeta = Color(0xFF94D3F6),
    readTick = Color(0xFFC9F0FF),
    muted = Color(0xFF828282),
    divider = Color(0xFF2A2A2D),
    card = Color(0xFF232326),
    navBar = Color(0xF2232326),
    badgeMuted = Color(0xFF454545),
    danger = Color(0xFFEF5B5B),
    publicBadge = Color(0xFFF0A04B),
    botBadge = Color(0xFF64B5EF),
    warning = Color(0xFFF5B942),
    online = Color(0xFF37A4F9),
)

internal val LightExtra = TreeExtra(
    chatBackground = Color(0xFFD5E3C7),
    wallpaperInk = Color(0x2E6E9A55),
    floating = Color(0xFCFFFFFF),
    bubbleMine = Color(0xFFEFFFDE),
    bubbleMineText = Color(0xFF000000),
    bubbleTheirs = Color(0xFFFFFFFF),
    bubbleTheirsText = Color(0xFF000000),
    bubbleMeta = Color(0xFFA1AAB3),
    bubbleMineMeta = Color(0xFF70B15C),
    readTick = Color(0xFF5DB050),
    muted = Color(0xFF75787A),
    divider = Color(0xFFD9D9D9),
    card = Color(0xFFFFFFFF),
    navBar = Color(0xF2FFFFFF),
    badgeMuted = Color(0xFFBEC3C7),
    danger = Color(0xFFE53935),
    publicBadge = Color(0xFFC46E12),
    botBadge = Color(0xFF3886C7),
    warning = Color(0xFF9A6A00),
    online = Color(0xFF4BCB1C),
    replyMineLine = Color(0xFF6EB969),
    replyMineName = Color(0xFF55AB4F),
    replyMineText = Color(0xFF000000),
    replyTheirsText = Color(0xFF000000),
    names = TreeColors.NamesDay,
    archive = Color(0xFFB8C2CC),
    dark = false,
)

/**
 * Sizes taken from the reference app's cells (DialogCell, TextCell,
 * HeaderCell, ChatMessageCell, Theme.java), so the screens line up with it.
 */
object Dims {
    val dialogRow = 70.dp
    val dialogAvatar = 52.dp
    val settingsRow = 50.dp
    val headerRow = 40.dp
    val actionBar = 56.dp
    /** Bottom tabs (DialogsActivity.MAIN_TABS_HEIGHT), 8 dp margin around. */
    val mainTabs = 56.dp
    /** Message bubble corner (SharedConfig.bubbleRadius): the 대화 설정 "Message corners" value, 0..17, default 17. */
    val bubbleRadius: androidx.compose.ui.unit.Dp get() = app.tree.shared.Looks.state.value.bubbleRadius.dp
    val hairline = 0.5.dp
}

/**
 * Text sizes of the reference app (its dp as sp, at its default message size
 * 16), in the app's own font: built on the theme's styles so the font family
 * is kept.
 */
object TgText {
    @Composable private fun t(size: Int, w: FontWeight = FontWeight.Normal) =
        MaterialTheme.typography.bodyLarge.copy(fontSize = size.sp, fontWeight = w, lineHeight = (size * 1.35f).sp)
    val dialogName: TextStyle @Composable get() = t(16, FontWeight.Medium)
    val dialogMessage: TextStyle @Composable get() = t(15)
    val dialogTime: TextStyle @Composable get() = t(12)
    val badge: TextStyle @Composable get() = t(12, FontWeight.Medium)
    val settingsTitle: TextStyle @Composable get() = t(16)
    val settingsValue: TextStyle @Composable get() = t(13)
    val header: TextStyle @Composable get() = t(14, FontWeight.Medium)
    /** Message text: the 대화 설정 size (SharedConfig.fontSize, 12..30, default 16; Theme.java:8133). */
    val message: TextStyle @Composable get() = MaterialTheme.typography.bodyLarge.copy(fontSize = LocalMessageSize.current.sp, fontWeight = FontWeight.Normal, lineHeight = (LocalMessageSize.current * 1.35f).sp)
    /** Sender name and reply quote: (2 × size + 10) / 3, 14 at 16 (Theme.java:8136). */
    val messageSmall: TextStyle @Composable get() = ((2 * LocalMessageSize.current + 10) / 3f).let { s ->
        MaterialTheme.typography.bodyLarge.copy(fontSize = s.sp, fontWeight = FontWeight.Medium, lineHeight = (s * 1.35f).sp)
    }
    val messageTime: TextStyle @Composable get() = t(12)
    val tabLabel: TextStyle @Composable get() = t(12, FontWeight.Medium)
}

val LocalTreeExtra = staticCompositionLocalOf { DarkExtra }

/** Message text size in sp (Look.fontSize). */
val LocalMessageSize = androidx.compose.runtime.compositionLocalOf { 16 }

/** The type scale. Bold is Medium (500) everywhere, as in the reference app; no extra tracking. */
private fun treeTypography(f: FontFamily?): Typography {
    fun st(size: Int, weight: FontWeight, line: Int? = null, track: Float = 0f) = TextStyle(
        fontFamily = f, fontSize = size.sp, fontWeight = weight, letterSpacing = track.sp,
        lineHeight = line?.sp ?: androidx.compose.ui.unit.TextUnit.Unspecified,
    )
    return Typography(
        headlineLarge = st(30, FontWeight.Medium, 38),
        headlineMedium = st(26, FontWeight.Medium, 32),
        titleLarge = st(22, FontWeight.Medium, 28),
        titleMedium = st(17, FontWeight.Medium, 22),
        titleSmall = st(15, FontWeight.Medium, 20),
        bodyLarge = st(16, FontWeight.Normal, 23),
        bodyMedium = st(15, FontWeight.Normal, 21),
        bodySmall = st(13, FontWeight.Normal, 18, -0.1f),
        labelLarge = st(15, FontWeight.Medium, 20),
        labelMedium = st(13, FontWeight.Medium, 17, -0.1f),
        labelSmall = st(11, FontWeight.Medium, 14, 0f),
    )
}

private val TreeShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun TreeTheme(dark: Boolean = isSystemInDarkTheme(), font: FontFamily? = null, theme: String? = null, accent: Int? = null, content: @Composable () -> Unit) {
    val typography = androidx.compose.runtime.remember(font) { treeTypography(font) }
    // A built-in theme and accent (Themes.kt); without one, the app's own day / night (Classic / Night).
    val key = theme?.takeIf { Themes.info(it).dark == dark } ?: if (dark) "Night" else "Blue"
    val (scheme, ex) = androidx.compose.runtime.remember(key, accent) { Themes.palette(key, accent) }
    CompositionLocalProvider(LocalTreeExtra provides ex) {
        MaterialTheme(
            colorScheme = scheme,
            typography = typography,
            shapes = TreeShapes,
            content = content,
        )
    }
}

/** Shortcut: `extra.muted`, `extra.card`, ... */
val extra: TreeExtra @Composable get() = LocalTreeExtra.current
