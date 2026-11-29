package app.tree.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tree.shared.AppModel
import app.tree.shared.Looks
import app.tree.shared.UiState
import app.tree.shared.Wallpaper
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

// Chat wallpapers, as the reference draws and picks them
// (docs/WALLPAPER_PREMIUM_SPEC.md A). The freeform gradient is its math
// (jni/image.cpp:1075-1211); the patterns are our own drawings.

/** The dark theme is on. */
val isDarkTheme: Boolean @Composable get() = LocalTreeExtra.current === DarkExtra

/** A photo chosen in the gallery, waiting for the preview screen. */
object WallpaperDraft {
    var photo: ByteArray? = null
}

// --- the freeform gradient (MotionBackgroundDrawable) ---

/** 8 anchor points (image.cpp:1113-1122), y flipped as there (:1083). */
private val ANCHORS = listOf(0.80f to 0.10f, 0.60f to 0.20f, 0.35f to 0.25f, 0.25f to 0.60f, 0.20f to 0.90f, 0.40f to 0.80f, 0.65f to 0.75f, 0.75f to 0.40f)
    .map { (x, y) -> x to 1f - y }

private fun positions(phase: Int): List<Pair<Float, Float>> = List(4) { i -> ANCHORS[(phase + 2 * i) % 8] }

/**
 * The gradient as a small bitmap (60×80, MotionBackgroundDrawable.java:111),
 * moving from phase [from] to [to] by [progress]; scaled up bilinearly.
 */
fun motionGradient(colors: List<Long>, from: Int, to: Int, progress: Float, w: Int = 60, h: Int = 80): ImageBitmap {
    val img = ImageBitmap(w, h)
    val canvas = androidx.compose.ui.graphics.Canvas(img)
    val a = positions(from)
    val b = positions(to)
    val pts = List(4) { i -> (a[i].first + (b[i].first - a[i].first) * progress) to (a[i].second + (b[i].second - a[i].second) * progress) }
    val cs = colors.take(4).map { Color(0xFF000000 or it) }
    val n = if (colors.size >= 4 && colors[3] != 0L) 4 else minOf(3, cs.size)
    val paint = Paint()
    for (y in 0 until h) for (x in 0 until w) {
        var dx = x / w.toFloat()
        var dy = y / h.toFloat()
        // The swirl (image.cpp:1162-1173).
        val d = sqrt((dx - 0.5f).pow(2) + (dy - 0.5f).pow(2))
        val theta = (0.35f * d).pow(2) * 0.8f * 8f
        val s = sin(theta)
        val c = cos(theta)
        val rx = 0.5f + (dx - 0.5f) * c - (dy - 0.5f) * s
        val ry = 0.5f + (dx - 0.5f) * s + (dy - 0.5f) * c
        dx = rx.coerceIn(0f, 1f); dy = ry.coerceIn(0f, 1f)
        var r = 0f; var g = 0f; var bl = 0f; var sum = 0f
        for (i in 0 until n) {
            val dist = sqrt((dx - pts[i].first).pow(2) + (dy - pts[i].second).pow(2))
            val wt = max(0f, 0.9f - dist).pow(4)
            r += wt * cs[i].red; g += wt * cs[i].green; bl += wt * cs[i].blue; sum += wt
        }
        paint.color = if (sum > 0f) Color(r / sum, g / sum, bl / sum) else cs[0]
        canvas.drawRect(Rect(x.toFloat(), y.toFloat(), x + 1f, y + 1f), paint)
    }
    return img
}

// --- our patterns ---

private class PatternTile(density: Float, val kind: Int) {
    val tile = 180f * density
    private val rnd = Random(7 + kind)
    val marks = List(if (kind == 3) 26 else 14) { floatArrayOf(rnd.nextFloat() * tile, rnd.nextFloat() * tile, rnd.nextInt(4).toFloat(), rnd.nextFloat() * 360f, 0.7f + rnd.nextFloat() * 0.6f) }
    val u = density
    val leaf = Path().apply { moveTo(0f, -9 * u); cubicTo(7 * u, -5 * u, 7 * u, 5 * u, 0f, 10 * u); cubicTo(-7 * u, 5 * u, -7 * u, -5 * u, 0f, -9 * u); close() }
    val sprout = Path().apply {
        moveTo(0f, 10 * u); lineTo(0f, -2 * u)
        moveTo(0f, 2 * u); cubicTo(-8 * u, 0f, -9 * u, -8 * u, -2 * u, -9 * u)
        moveTo(0f, -1 * u); cubicTo(7 * u, -3 * u, 9 * u, -10 * u, 3 * u, -11 * u)
    }
    val stroke = Stroke(width = 1.4f * u)

    fun DrawScope.draw(ink: Color, blend: BlendMode) {
        var ty = 0f
        while (ty < size.height) {
            var tx = 0f
            while (tx < size.width) {
                for (m in marks) {
                    val c = Offset(tx + m[0], ty + m[1])
                    // 1 leaves (all four marks, our default), 2 sprouts, 3 dots, 4 rings.
                    val k = when (kind) { 1 -> m[2].toInt(); 2 -> if (m[2] < 2f) 1 else 0; 3 -> 2; else -> 3 }
                    rotate(m[3], c) {
                        val sc = m[4]
                        when (k) {
                            0 -> drawPath(leaf.shifted(c, sc), ink, style = stroke, blendMode = blend)
                            1 -> drawPath(sprout.shifted(c, sc), ink, style = stroke, blendMode = blend)
                            2 -> drawCircle(ink, 2.2f * u * sc, c, blendMode = blend)
                            else -> drawCircle(ink, 5f * u * sc, c, style = stroke, blendMode = blend)
                        }
                    }
                }
                tx += tile
            }
            ty += tile
        }
    }

    private fun Path.shifted(c: Offset, s: Float): Path = Path().also { p ->
        p.addPath(this)
        p.transform(androidx.compose.ui.graphics.Matrix().apply { translate(c.x, c.y); scale(s, s) })
    }
}

/** Light gradients get a black pattern, dark ones white (MotionBackgroundDrawable.java:189-215). */
private fun darkColors(colors: List<Long>): Boolean {
    val cs = colors.map { Color(0xFF000000 or it) }
    val r = cs.map { it.red }.average(); val g = cs.map { it.green }.average(); val b = cs.map { it.blue }.average()
    return maxOf(r, g, b) < 0.3
}

/**
 * Draws a wallpaper behind [content]: the default or colours (solid,
 * linear at the rotation, or the freeform gradient that steps with
 * [phase]), our pattern at the intensity (soft light; negative: the
 * gradient seen only through the pattern on black), or a photo (blurred).
 */
@Composable
fun WallpaperBox(w: Wallpaper, photo: ImageBitmap?, modifier: Modifier = Modifier, phase: Int = 0, content: @Composable BoxScope.() -> Unit = {}) {
    // Power Saving → Animations in Chats → Background rotation (LiteMode.FLAG_CHAT_BACKGROUND), or our own "reduce animations".
    val lookNow = Looks.state.collectAsState().value
    val saving = app.tree.shared.LiteMode.saving.collectAsState().value
    val reduce = lookNow.reduceMotion || !app.tree.shared.LiteMode.on(lookNow, app.tree.shared.LiteMode.CHAT_BACKGROUND, saving)
    val anim = remember { Animatable(1f) }
    var from by remember { mutableStateOf(phase) }
    var to by remember { mutableStateOf(phase) }
    LaunchedEffect(phase) {
        if (phase == to) return@LaunchedEffect
        from = to; to = phase
        if (reduce) { anim.snapTo(1f); return@LaunchedEffect }
        anim.snapTo(0f)
        // 500 ms, CubicBezier(0.33, 0, 0, 1) (MotionBackgroundDrawable.java:60, 745).
        anim.animateTo(1f, tween(500, easing = CubicBezierEasing(0.33f, 0f, 0f, 1f)))
    }
    val progress = anim.value
    val stepped = (progress * 6).toInt() / 6f
    val gradient = remember(w.colors, from, to, stepped, w.isPhoto) {
        if (!w.isPhoto && w.colors.size >= 3) motionGradient(w.colors, from, to, stepped) else null
    }
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    val tile = remember(w.pattern, density) { if (w.pattern > 0) PatternTile(density, w.pattern) else null }
    Box(modifier) {
        Canvas(Modifier.fillMaxSize().let { if (w.isPhoto && w.blurred) it.blur(12.dp) else it }) {
            if (w.isPhoto) {
                if (photo != null) drawCover(photo) else drawRect(Color(0xFFD6E4EF))
                return@Canvas
            }
            val inverted = w.intensity < 0
            if (inverted) drawRect(Color.Black)
            else when {
                gradient != null -> drawCover(gradient, smooth = true)
                w.colors.size == 2 -> {
                    val a = Math.toRadians(w.rotation.toDouble())
                    val dx = sin(a).toFloat() * size.width / 2; val dy = -cos(a).toFloat() * size.height / 2
                    drawRect(Brush.linearGradient(listOf(Color(0xFF000000 or w.colors[0]), Color(0xFF000000 or w.colors[1])),
                        start = center - Offset(dx, dy), end = center + Offset(dx, dy)))
                }
                else -> drawRect(Color(0xFF000000 or w.colors.first()))
            }
            val t = tile ?: return@Canvas
            val alpha = abs(w.intensity) / 100f
            if (inverted) {
                // The gradient only through the pattern (DST_IN), at |intensity|.
                drawIntoCanvas { c ->
                    c.saveLayer(Rect(Offset.Zero, size), Paint())
                    with(t) { draw(Color.White, BlendMode.SrcOver) }
                    c.saveLayer(Rect(Offset.Zero, size), Paint().apply { blendMode = BlendMode.SrcIn; this.alpha = alpha })
                    if (gradient != null) drawCover(gradient, smooth = true) else drawRect(Color(0xFF000000 or w.colors.first()))
                    c.restore(); c.restore()
                }
            } else {
                val ink = (if (darkColors(w.colors)) Color.White else Color.Black).copy(alpha = alpha)
                with(t) { draw(ink, if (w.colors.size >= 3) BlendMode.Softlight else BlendMode.SrcOver) }
            }
        }
        content()
    }
}

private fun DrawScope.drawCover(img: ImageBitmap, smooth: Boolean = false) {
    val s = max(size.width / img.width, size.height / img.height)
    val dw = img.width * s; val dh = img.height * s
    drawImage(img, IntOffset.Zero, IntSize(img.width, img.height),
        IntOffset(((size.width - dw) / 2).toInt(), ((size.height - dh) / 2).toInt()), IntSize(dw.toInt() + 1, dh.toInt() + 1),
        filterQuality = if (smooth) FilterQuality.Low else FilterQuality.Medium)
}

/** The wallpaper a chat shows: its own, else the one set for the theme. */
@Composable
fun ChatWallpaper(model: AppModel, platform: TreePlatform, chat: String?, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val look by Looks.state.collectAsState()
    val dark = isDarkTheme
    val chats by model.wallpapers.chats.collectAsState()
    val phase by model.wallpapers.phase.collectAsState()
    val ver by Looks.version.collectAsState()
    LaunchedEffect(chat) { if (chat != null && chat !in chats) model.wallpapers.load(chat) }
    val own = chat?.let { chats[it] }
    if (!look.wallpaper && own == null) { Box(modifier.background(extra.chatBackground), content = content); return }
    val w = own?.wallpaper ?: look.wallpaper(dark)
    val bytes = remember(own, dark, ver, w) { own?.photo ?: if (w.isPhoto) Looks.wallpaperPhoto(dark) else null }
    val photo = rememberImage(platform, bytes?.let { "wp:${System.identityHashCode(it)}" }, 1600) { bytes }.value
    WallpaperBox(w, photo, modifier, if (w.motion || w.colors.size >= 3) phase else 0, content)
}

// --- Chat Background list (WallpapersListActivity) ---

@Composable
fun WallpapersScreen(model: AppModel, platform: TreePlatform, nav: TreeNav, state: UiState, chat: String?, colors: Boolean) {
    val dark = isDarkTheme
    val look by Looks.state.collectAsState()
    val current = chat?.let { model.wallpapers.chats.collectAsState().value[it]?.wallpaper } ?: look.wallpaper(dark)
    var reset by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().navigationBarsPadding()) {
        BackHeader(if (colors) t("색 고르기", "Select a color") else t("대화 배경", "Chat Background"), { nav.pop() })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            val items: List<Wallpaper>
            if (colors) {
                items = if (dark) Wallpaper.COLORS_NIGHT else Wallpaper.COLORS_DAY
            } else {
                Column(Modifier.background(extra.card)) {
                    SettingsRow(t("갤러리에서 고르기", "Select from gallery"), icon = Icons.Rounded.PhotoLibrary, tile = TreeColors.TileBlue, onClick = {
                        platform.pickImage { bytes, _ ->
                            WallpaperDraft.photo = bytes
                            nav.push(Route.WallpaperPreview(chat, Wallpaper("p", emptyList(), 0, 0, 0).spec()))
                        }
                    })
                    RowDivider()
                    SettingsRow(t("색 고르기", "Set a color"), icon = Icons.Rounded.Palette, tile = TreeColors.TileOrange, onClick = { nav.push(Route.Wallpapers(chat, colors = true)) })
                }
                val default = if (dark) Wallpaper.DEFAULT_NIGHT else Wallpaper.DEFAULT
                val presets = if (dark) Wallpaper.PRESETS_NIGHT else Wallpaper.PRESETS_DAY
                // The current one first if it is not in the list (WallpapersListActivity.java:1303-1338).
                items = (listOfNotNull(current.takeIf { c -> c != default && c !in presets }) + default + presets).distinct()
            }
            WallpaperGrid(items, current, square = colors) { w -> nav.push(Route.WallpaperPreview(chat, w.spec())) }
            if (!colors && chat == null) {
                Column(Modifier.background(extra.card)) {
                    SettingsRow(t("대화 배경 초기화", "Reset Chat Backgrounds"), onClick = { reset = true })
                }
                Caption(t("올린 배경을 모두 지우고 기본 배경으로 되돌려요.", "Remove all uploaded chat backgrounds and restore the pre-installed ones."))
            }
            if (!colors && chat != null && current != look.wallpaper(dark)) {
                Column(Modifier.background(extra.card)) {
                    val scope = rememberCoroutineScope()
                    SettingsRow(t("배경 지우기", "Remove Wallpaper"), titleColor = extra.danger, onClick = { scope.launch { model.wallpapers.set(chat, null, null, false) } })
                }
            }
        }
    }
    if (reset) AlertDialog(
        onDismissRequest = { reset = false },
        title = { Text(t("대화 배경 초기화", "Reset chat backgrounds")) },
        text = { Text(t("대화 배경을 모두 초기화할까요?", "Are you sure you want to reset all chat backgrounds?")) },
        confirmButton = { TextButton({ reset = false; Looks.setWallpaper(false, null); Looks.setWallpaper(true, null) }) { Text(t("초기화", "Reset"), color = extra.danger, fontWeight = FontWeight.Medium) } },
        dismissButton = { TextButton({ reset = false }) { Text(t("취소", "Cancel")) } },
    )
}

/**
 * The grid (WallpaperCell.java:377-412): 3 columns, 12 padding, 3 gaps,
 * items 180 high (square for colours), 16 corners on the grid's outer
 * corners only, the chosen one marked with a check in a 40 circle.
 */
@Composable
private fun WallpaperGrid(items: List<Wallpaper>, current: Wallpaper, square: Boolean, onPick: (Wallpaper) -> Unit) {
    val rows = items.chunked(3)
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        rows.forEachIndexed { r, row ->
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                for (c in 0 until 3) {
                    val w = row.getOrNull(c)
                    if (w == null) { Spacer(Modifier.weight(1f)); continue }
                    val big = 16.dp; val none = 0.dp
                    val shape = RoundedCornerShape(
                        topStart = if (r == 0 && c == 0) big else none, topEnd = if (r == 0 && c == 2) big else none,
                        bottomStart = if (r == rows.lastIndex && c == 0) big else none, bottomEnd = if (r == rows.lastIndex && (c == 2 || c == row.lastIndex)) big else none,
                    )
                    Box(
                        Modifier.weight(1f).let { if (square) it.aspectRatio(1f) else it.height(180.dp) }.clip(shape)
                            .border(1.dp, extra.divider, shape).clickable { onPick(w) },
                        contentAlignment = Alignment.Center,
                    ) {
                        WallpaperBox(w, null, Modifier.fillMaxSize())
                        if (w == current) Box(Modifier.size(40.dp).clip(CircleShape).background(Color(0x66000000)), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Check, null, tint = Color.White)
                        }
                    }
                }
            }
        }
    }
}

// --- the preview (ThemePreviewActivity) ---

@Composable
fun WallpaperPreviewScreen(model: AppModel, platform: TreePlatform, nav: TreeNav, state: UiState, chat: String?, spec: String) {
    val scope = rememberCoroutineScope()
    val dark = isDarkTheme
    var w by remember(spec) { mutableStateOf(Wallpaper.parse(spec) ?: Wallpaper.DEFAULT) }
    val photoBytes = remember(spec) { if (w.isPhoto) WallpaperDraft.photo else null }
    val photo = rememberImage(platform, photoBytes?.let { "draft:${System.identityHashCode(it)}" }, 1600) { photoBytes }.value
    var phase by remember { mutableStateOf(0) }
    var panel by remember { mutableStateOf<String?>(null) }
    var rot by remember { mutableStateOf(0f) }
    val c = chat?.let { id -> state.chats.firstOrNull { it.id == id } }
    val oneToOne = c != null && c.peer != null && !c.channel
    val premium = state.premium?.active == true
    fun done() { nav.pop(); if (nav.stack.lastOrNull() is Route.Wallpapers) nav.pop(); if (nav.stack.lastOrNull() is Route.Wallpapers) nav.pop() }
    fun apply(forBoth: Boolean) {
        if (chat == null) { Looks.setWallpaper(dark, w, photoBytes); done(); return }
        if (forBoth && !premium) { model.notice(t("상대방에게도 적용하려면 Secretgram 프리미엄이 필요해요", "Applying for both sides needs Secretgram Premium")); return }
        scope.launch { if (model.wallpapers.set(chat, w, photoBytes, forBoth)) done() }
    }
    WallpaperBox(w, photo, Modifier.fillMaxSize(), phase) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            BackHeader(t("배경 미리보기", "Wallpaper"), { nav.pop() })
            // Two sample messages (BackgroundColorSinglePreviewLine / BackgroundPreviewLine).
            Column(Modifier.weight(1f).fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.Bottom) {
                val (a, b) = if (w.isPhoto) t("힌트: 어떤 사진은 흐리게 하면 더 보기 좋아요.", "Hint: some background images look better when blurred.") to t("우와! 고마워요", "Woo-hoo! Thanks")
                    else if (chat != null) t("이 대화에 배경을 적용해요", "Apply the wallpaper in this chat") to t("보기 좋아요.", "Enjoy the view.")
                    else t("‘배경 설정’을 눌러 적용하세요.", "Press 'Set' to apply the background.") to t("보기 좋아요.", "Enjoy the view.")
                SampleBubble(a, mine = false)
                Spacer(Modifier.height(6.dp))
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) { SampleBubble(b, mine = true) }
            }
            // Chips (ThemePreviewActivity.java:1557-1735): photo: Blurred, Motion; colours: Colors, Pattern, Motion; default: none.
            if (!w.isDefault) Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                if (w.isPhoto) {
                    Chip(t("흐리게", "Blurred"), w.blurred) { w = w.copy(blurred = !w.blurred) }
                    Spacer(Modifier.width(10.dp))
                    Chip(t("움직임", "Motion"), w.motion) { w = w.copy(motion = !w.motion) }
                } else {
                    Chip(t("색", "Colors"), panel == "colors") { panel = if (panel == "colors") null else "colors" }
                    Spacer(Modifier.width(10.dp))
                    if (w.colors.size >= 3) {
                        // The ⟳ button: the colours take the next position (:1617-1640).
                        Box(Modifier.size(48.dp).clip(CircleShape).background(Color(0x66000000)).clickable { phase = (phase + 1) % 8; rot -= 45f }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Refresh, t("움직이기", "Animate"), tint = Color.White, modifier = Modifier.rotate(rot))
                        }
                        Spacer(Modifier.width(10.dp))
                    }
                    Chip(t("무늬", "Pattern"), panel == "pattern") { panel = if (panel == "pattern") null else "pattern" }
                    Spacer(Modifier.width(10.dp))
                    Chip(t("움직임", "Motion"), w.motion) { w = w.copy(motion = !w.motion) }
                }
            }
            when (panel) {
                "pattern" -> PatternPanel(w, dark) { w = it }
                "colors" -> ColorsPanel(w, dark) { w = it }
            }
            // Apply buttons (:1456-1483, 2414-2445): 48 high, max width 420.
            Column(Modifier.fillMaxWidth().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (chat == null) ApplyButton(t("배경 설정", "Set Background")) { apply(false) }
                else {
                    ApplyButton(t("나에게 적용", "Apply for Me")) { apply(false) }
                    if (oneToOne) ApplyButton(t("나와 ${c!!.title}에게 적용", "Apply for Me and ${c!!.title}"), locked = !premium) { apply(true) }
                }
            }
        }
    }
}

@Composable
private fun SampleBubble(text: String, mine: Boolean) {
    val shape = remember(mine) { BubbleShape(mine, first = true, last = true) }
    Text(text, style = MaterialTheme.typography.bodyLarge, color = if (mine) extra.bubbleMineText else extra.bubbleTheirsText,
        modifier = Modifier.widthIn(max = 280.dp).clip(shape).background(if (mine) extra.bubbleMine else extra.bubbleTheirs)
            .padding(start = 12.dp + if (mine) 0.dp else shape.tail, end = 12.dp + if (mine) shape.tail else 0.dp, top = 7.dp, bottom = 7.dp))
}

/** WallpaperCheckBoxView: 32 high, 14sp, an 18 check box, the service colour. */
@Composable
private fun Chip(label: String, on: Boolean, onClick: () -> Unit) {
    Row(Modifier.height(32.dp).clip(RoundedCornerShape(16.dp)).background(Color(0x66000000)).clickable(onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(18.dp).clip(RoundedCornerShape(5.dp)).let { if (on) it.background(Color.White) else it.border(2.dp, Color.White, RoundedCornerShape(5.dp)) },
            contentAlignment = Alignment.Center) { if (on) Icon(Icons.Rounded.Check, null, tint = Color(0xFF5B5B5B), modifier = Modifier.size(14.dp)) }
        Spacer(Modifier.width(8.dp))
        Text(label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun ApplyButton(label: String, locked: Boolean = false, onClick: () -> Unit) {
    Row(Modifier.widthIn(max = 420.dp).fillMaxWidth().height(48.dp).clip(RoundedCornerShape(10.dp)).background(Color(0x99000000)).clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        if (locked) { Icon(Icons.Rounded.Lock, null, tint = Color.White, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)) }
        Text(label, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

/** "Choose pattern" (ThemePreviewActivity.java:1985-2069): none + ours, 100 high, and the intensity slider. */
@Composable
private fun PatternPanel(w: Wallpaper, dark: Boolean, onChange: (Wallpaper) -> Unit) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(bottom = 8.dp)) {
        Text(t("무늬 고르기", "Choose pattern"), fontSize = 20.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 21.dp, top = 6.dp, end = 21.dp, bottom = 8.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for (p in 0..Wallpaper.PATTERNS.size) {
                Box(Modifier.size(width = 66.dp, height = 100.dp).clip(RoundedCornerShape(8.dp))
                    .border(if (w.pattern == p) 2.dp else 0.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp))
                    .clickable { onChange(w.copy(pattern = p, intensity = if (w.intensity == 0 && p > 0) 50 else w.intensity)) }) {
                    WallpaperBox(w.copy(pattern = p, intensity = if (p == 0) 0 else w.intensity.takeIf { it != 0 } ?: 50), null, Modifier.fillMaxSize())
                }
            }
        }
        Text(t("진하기", "Intensity"), fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 21.dp, top = 12.dp))
        // Two-sided (-1..1) only for 3-4 colours in a dark theme (:4416-4419).
        val twoSided = dark && w.colors.size >= 3
        Slider(w.intensity / 100f, { v -> onChange(w.copy(intensity = (v * 100).toInt())) }, valueRange = if (twoSided) -1f..1f else 0f..1f,
            enabled = w.pattern > 0, modifier = Modifier.padding(horizontal = 5.dp))
    }
}

/** Colours (ColorPicker): up to 4, from the "Set a color" palette. */
@Composable
private fun ColorsPanel(w: Wallpaper, dark: Boolean, onChange: (Wallpaper) -> Unit) {
    var slot by remember { mutableStateOf(0) }
    val palette = (if (dark) Wallpaper.COLORS_NIGHT else Wallpaper.COLORS_DAY).flatMap { it.colors }.distinct()
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(vertical = 10.dp)) {
        Row(Modifier.padding(horizontal = 21.dp), horizontalArrangement = Arrangement.spacedBy(13.dp), verticalAlignment = Alignment.CenterVertically) {
            w.colors.forEachIndexed { i, col ->
                Box(Modifier.size(30.dp).clip(CircleShape).border(3.dp, if (i == slot) MaterialTheme.colorScheme.primary else Color.Transparent, CircleShape)
                    .padding(5.dp).clip(CircleShape).background(Color(0xFF000000 or col)).clickable { slot = i })
            }
            if (w.colors.size < 4) Text("+", fontSize = 22.sp, color = MaterialTheme.colorScheme.primary, modifier = Modifier.clickable { onChange(w.copy(colors = w.colors + w.colors.last())); slot = w.colors.size })
            if (w.colors.size > 1) Text("−", fontSize = 22.sp, color = MaterialTheme.colorScheme.primary, modifier = Modifier.clickable { onChange(w.copy(colors = w.colors.dropLast(1))); slot = 0 })
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            palette.forEach { col ->
                Box(Modifier.size(30.dp).clip(CircleShape).background(Color(0xFF000000 or col)).clickable {
                    onChange(w.copy(kind = "c", colors = w.colors.toMutableList().also { l -> l[slot.coerceAtMost(l.lastIndex)] = col }))
                })
            }
        }
    }
}

@Suppress("unused")
private val keep = Size.Zero
