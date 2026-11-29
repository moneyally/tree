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

    // Icon tiles in settings (white symbol on these).
    val TileBlue = Color(0xFF3E9BEA)
    val TileAmber = Color(0xFFF5A623)
    val TileGreen = Color(0xFF4CC35A)
    val TileRed = Color(0xFFEB5545)
    val TileIndigo = Color(0xFF5D6FE6)
    val TileSky = Color(0xFF36A9E0)
    val TileTeal = Color(0xFF2EB8A6)
    val TileOrange = Color(0xFFF08A31)
    val TileViolet = Color(0xFFA071E6)
    val TilePink = Color(0xFFE85D8F)
    val TileGrey = Color(0xFF8E8E93)

    /** Avatars without a photo: the reference theme's seven avatar colours. */
    val Avatars = listOf(
        Color(0xFFFF845E), Color(0xFFFEBB5B), Color(0xFFB694F9), Color(0xFF9AD164),
        Color(0xFF5BCBE3), Color(0xFF5CAFFA), Color(0xFFFF8AAC),
    )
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
)

private val DarkScheme: ColorScheme = darkColorScheme(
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

private val LightScheme: ColorScheme = lightColorScheme(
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

private val DarkExtra = TreeExtra(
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

private val LightExtra = TreeExtra(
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
)

val LocalTreeExtra = staticCompositionLocalOf { DarkExtra }

/** The type scale, in the app's font (Pretendard, OFL; bundled) with slightly tight tracking. */
private fun treeTypography(f: FontFamily?): Typography {
    fun st(size: Int, weight: FontWeight, line: Int? = null, track: Float = -0.2f) = TextStyle(
        fontFamily = f, fontSize = size.sp, fontWeight = weight, letterSpacing = track.sp,
        lineHeight = line?.sp ?: androidx.compose.ui.unit.TextUnit.Unspecified,
    )
    return Typography(
        headlineLarge = st(30, FontWeight.Bold, 38, -0.6f),
        headlineMedium = st(26, FontWeight.Bold, 32, -0.5f),
        titleLarge = st(22, FontWeight.Bold, 28, -0.4f),
        titleMedium = st(17, FontWeight.SemiBold, 22, -0.3f),
        titleSmall = st(15, FontWeight.SemiBold, 20),
        bodyLarge = st(16, FontWeight.Normal, 23),
        bodyMedium = st(15, FontWeight.Normal, 21),
        bodySmall = st(13, FontWeight.Normal, 18, -0.1f),
        labelLarge = st(15, FontWeight.SemiBold, 20),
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
fun TreeTheme(dark: Boolean = isSystemInDarkTheme(), font: FontFamily? = null, content: @Composable () -> Unit) {
    val typography = androidx.compose.runtime.remember(font) { treeTypography(font) }
    CompositionLocalProvider(LocalTreeExtra provides if (dark) DarkExtra else LightExtra) {
        MaterialTheme(
            colorScheme = if (dark) DarkScheme else LightScheme,
            typography = typography,
            shapes = TreeShapes,
            content = content,
        )
    }
}

/** Shortcut: `extra.muted`, `extra.card`, ... */
val extra: TreeExtra @Composable get() = LocalTreeExtra.current
