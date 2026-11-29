package app.tree.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AddReaction
import androidx.compose.material.icons.rounded.AmpStories
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.BusinessCenter
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.KeyboardVoice
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mood
import androidx.compose.material.icons.rounded.Paid
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tree.shared.AppModel
import app.tree.shared.UiState
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/*
 * Secretgram Premium screens, laid out after the reference app's
 * PremiumPreviewFragment / PremiumFeatureBottomSheet / DoubledLimitsBottomSheet
 * (docs/WALLPAPER_PREMIUM_SPEC.md part B). Paths below are short for
 * TMessagesProj/src/main/java/org/telegram/ui/…; "TC" is
 * ui/ActionBar/ThemeColors.java, "night" assets/night.attheme.
 * The reference's 3D star (OpenGL model + texture) is its own art: we draw
 * our own star on a Canvas. Icons are Material symbols.
 */

/** Theme values these screens use, day (TC) and night (night.attheme). */
internal class PremiumTheme(val dark: Boolean) {
    val white = if (dark) Color(0xFF181819) else Color(0xFFFFFFFF) // windowBackgroundWhite TC:79, night:235
    val gray = if (dark) Color(0xFF000000) else Color(0xFFF1F1F3) // windowBackgroundGray TC:133, night:61
    val dialog = if (dark) Color(0xFF1E1E1E) else Color(0xFFFFFFFF) // dialogBackground TC:24, night:137
    val black = if (dark) Color(0xFFFFFFFF) else Color(0xFF1A1D21) // windowBackgroundWhiteBlackText TC:107/16, night:88
    val grayText = if (dark) Color(0x6EFFFFFF) else Color(0xFF808384) // windowBackgroundWhiteGrayText TC:99, night:353
    val grayText2 = if (dark) Color(0x6EFDFDFF) else Color(0xFF82868A) // windowBackgroundWhiteGrayText2 TC:100, night:462
    val switchTrack = if (dark) Color(0xFF606060) else Color(0xFFA6ADB3) // switchTrack TC:115, night:31
    val divider = if (dark) Color(0xFF000000) else Color(0xFFD9D9D9) // divider TC:136, night:101
    val dialogText = if (dark) Color(0xFFF6F6F6) else Color(0xFF1A1D21) // dialogTextBlack TC:26, night:358
    val dotOff = if (dark) Color(0xFF454545) else Color(0xFFBEC3C7) // chats_unreadCounterMuted TC:231, night:321
    val dotOn = if (dark) Color(0xFF5EA0DB) else Color(0xFF65A9E0) // chats_actionBackground TC:273, night:192
    val radio = if (dark) Color(0xFF606060) else Color(0xFFB3B3B3) // radioBackground TC:131, night:202
    val radioOn = if (dark) Color(0xFF48A6EF) else Color(0xFF229AF0) // radioBackgroundChecked TC:132, night:13
    val blueText4 = if (dark) Color(0xFF64B5EF) else Color(0xFF1C93E3) // windowBackgroundWhiteBlueText4 TC:88, night:436
    val blueIcon = Color(0xFF379DE5) // windowBackgroundWhiteBlueIcon TC:93 (night: not overridden)
    val actionBar = if (dark) Color(0xFF232326) else Color(0xFFFFFFFF) // actionBarDefault TC:192, night:359
    val actionBarIcon = if (dark) Color(0xFFFFFFFF) else Color(0xFF1A1D21) // actionBarDefaultIcon TC:193, night:2
    val button = Color(0xFF229AF0) // featuredStickers_addButton TC:639 (TELEGRAM_COLOR TC:14)
    /** premiumGradientBackground1..4 TC:852-855; night:289,290,287,288. */
    val background = if (dark) listOf(Color(0xFF03080F), Color(0xFF020207), Color(0xFF000000), Color(0xFF000000)) else PremiumGradients.main
    /** premiumStarGradient1/2 TC:857-858, night:291-292 (our drawn star uses them). */
    val star = if (dark) listOf(Color(0xFFDC40EA), Color(0xFF6784FF)) else listOf(Color(0xFFFFFFFF), Color(0xFFE3ECFA))
    /** premiumStartSmallStarsColor TC:861 (white, alpha 90), night:379. */
    val smallStars = if (dark) Color(0xFF8180FF) else Color(0x5AFFFFFF)
}

@Composable
internal fun rememberPremiumTheme(): PremiumTheme {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return remember(dark) { PremiumTheme(dark) }
}

internal object PremiumGradients {
    /** premiumGradient1..4 TC:847-850. */
    val main = listOf(Color(0xFF55A5FF), Color(0xFFA767FF), Color(0xFFDB5C9D), Color(0xFFF38926))
    /** The feature icons' list gradient: premiumGradient4,3,2,1,0 at 0/.32/.5/.7/1 (PremiumPreviewFragment.java:530-543, TC:846-850). */
    val list = arrayOf(0f to Color(0xFFF38926), 0.32f to Color(0xFFDB5C9D), 0.5f to Color(0xFFA767FF), 0.7f to Color(0xFF55A5FF), 1f to Color(0xFF4ACD43))
    /** premiumGradientBottomSheet1..3 TC:863-865 (feature sheet top). */
    val sheet = listOf(Color(0xFF5B9DE7), Color(0xFFAB87DD), Color(0xFFE794BE))

    /** PremiumGradientTools stops: 2 → 0,1; 3 → 0,.5,1; 4 → 0,.5,.78,1 (Components/Premium/PremiumGradient.java:254-261). */
    fun stops(colors: List<Color>): Array<Pair<Float, Color>> {
        val at = when (colors.size) { 2 -> listOf(0f, 1f); 3 -> listOf(0f, 0.5f, 1f); else -> listOf(0f, 0.5f, 0.78f, 1f) }
        return colors.mapIndexed { i, c -> at[i] to c }.toTypedArray()
    }

    /**
     * PremiumGradientTools.gradientMatrix, not "exactly" (PremiumGradient.java:169, 211-221):
     * the line (0,100)→(150,0) of a 100 box, scaled by (w/100, 2h/100) about (75, 50) px and
     * moved by (xOffset, −2h). In px, as the reference does it.
     */
    fun drifting(colors: List<Color>, w: Float, h: Float, xOffset: Float): Brush {
        val sx = w / 100f; val sy = 2 * h / 100f
        fun map(px: Float, py: Float) = Offset(75f + (px - 75f) * sx + xOffset, 50f + (py - 50f) * sy - 2 * h)
        return Brush.linearGradient(*stops(colors), start = map(0f, 100f), end = map(150f, 0f))
    }

    /** gradientMatrix with `exactly` (PremiumGradient.java:200-209): scaled by (w/100, h/100) about (100cx, 100cy). */
    fun exactly(colors: List<Color>, w: Float, h: Float, x1: Float, y1: Float, x2: Float, y2: Float, cx: Float = 0.5f, cy: Float = 0.5f): Brush {
        val sx = w / 100f; val sy = h / 100f
        fun map(px: Float, py: Float) = Offset(100 * cx + (px - 100 * cx) * sx, 100 * cy + (py - 100 * cy) * sy)
        return Brush.linearGradient(*stops(colors), start = map(100 * x1, 100 * y1), end = map(100 * x2, 100 * y2))
    }
}

/**
 * The drift of the premium gradients: `progress` goes 1 → 3 → 1 by 16/1000 a frame
 * (PremiumPreviewFragment.java:657-668, PremiumButtonView.java:274-287), ≈2.08 s each way at 60 fps.
 */
@Composable
internal fun rememberPremiumDrift(): androidx.compose.runtime.State<Float> {
    val tr = rememberInfiniteTransition(label = "premium")
    return tr.animateFloat(1f, 3f, infiniteRepeatable(tween(2083, easing = LinearEasing), RepeatMode.Reverse), label = "drift")
}

internal enum class Have { YES, SOON, MONEY }

/** One feature row (PremiumPreviewFragment.PremiumFeatureData). */
internal class PremiumFeature(val key: String, val icon: ImageVector, val title: String, val description: String, val have: Have)

// Reference default limits (msg/MessagesController.java:1642-1665, 1760-1761; msg/UserConfig.java:28-29).
private const val CHANNELS = 500; private const val CHANNELS_P = 1000
private const val PINS = 5; private const val PINS_P = 10
private const val LINKS = 10; private const val LINKS_P = 20
private const val GIFS = 200; private const val GIFS_P = 400
private const val FAVED = 5; private const val FAVED_P = 200
private const val BIO = 70; private const val BIO_P = 140
private const val CAPTION = 1024; private const val CAPTION_P = 4096
private const val FOLDERS = 10; private const val FOLDERS_P = 20
private const val FOLDER_CHATS = 100; private const val FOLDER_CHATS_P = 200
private const val ACCOUNTS = 3; private const val ACCOUNTS_P = 4
private const val SIMILAR = 10; private const val SIMILAR_P = 100

/**
 * The feature list in the reference's default order (PremiumPreviewFragment.fillPremiumFeaturesList,
 * :993-1019; strings.xml lines per row in docs/WALLPAPER_PREMIUM_SPEC.md B.2). The server re-sorts it there
 * (`premium_promo_order`); we have no such server list, so the default order stays.
 * [Have] says what Secretgram has: SOON rows open their sheet marked "준비 중". YES for things it has for
 * everyone: no ads at all, any emoji as a reaction, ghost mode (hide yours, still see others'),
 * chat.screenshot_block + chat.forwarding (docs/PARITY_SCREENS.md 24).
 */
internal fun premiumFeatures(): List<PremiumFeature> = listOf(
    PremiumFeature("double_limits", Icons.Rounded.Layers, t("한도 2배", "Doubled limits"),
        t("채널 ${CHANNELS_P}개, 폴더 ${FOLDERS_P}개, 고정 ${PINS_P}개, 공개 링크 ${LINKS_P}개, 계정 ${ACCOUNTS_P}개까지 등.",
            "Up to $CHANNELS_P channels, $FOLDERS_P folders, $PINS_P pins, $LINKS_P public links, $ACCOUNTS_P accounts and more."), Have.SOON),
    PremiumFeature("stories", Icons.Rounded.AmpStories, t("업그레이드된 스토리", "Upgraded Stories"),
        t("우선 순서, 스텔스 모드, 영구 조회 기록 등.", "Priority order, stealth mode, permanent views history and more."), Have.SOON),
    PremiumFeature("more_upload", Icons.Rounded.CloudUpload, t("4GB 업로드", "4Gb Upload Size"),
        t("문서 한 개 업로드 크기를 2GB에서 4GB로 늘리고, 전체 저장 공간은 무제한.", "Increased upload size from 2Gb to 4Gb per document, unlimited storage overall."), Have.SOON),
    PremiumFeature("faster_download", Icons.Rounded.Speed, t("더 빠른 다운로드", "Faster Download Speed"),
        t("미디어와 문서를 내려받는 속도에 더 이상 제한이 없어요.", "No more limits on the speed with which media and documents are downloaded."), Have.SOON),
    PremiumFeature("voice_to_text", Icons.Rounded.KeyboardVoice, t("음성을 글로 바꾸기", "Voice-to-Text Conversion"),
        t("받은 음성 메시지를 글로 읽을 수 있어요.", "Ability to read the transcript of any incoming voice message."), Have.SOON),
    PremiumFeature("no_ads", Icons.Rounded.Block, t("광고 없음", "No Ads"),
        t("Secretgram이 가끔 광고를 보여 주는 공개 채널에서 광고가 사라져요.", "No more ads in public channels where Secretgram sometimes shows ads."), Have.YES),
    PremiumFeature("infinite_reactions", Icons.Rounded.Favorite, t("무한 반응", "Infinite Reactions"),
        t("수천 개의 이모지로, 메시지 하나에 반응을 여러 개 남겨요.", "React with thousands of emoji — with multiple reactions per message."), Have.YES),
    PremiumFeature("premium_stickers", Icons.Rounded.EmojiEmotions, t("프리미엄 스티커", "Premium Stickers"),
        t("추가 효과가 들어간 큰 전용 스티커, 매달 새로 나와요.", "Exclusive enlarged stickers featuring additional effects, updated monthly."), Have.SOON),
    PremiumFeature("animated_emoji", Icons.Rounded.AddReaction, t("움직이는 이모지", "Animated Emoji"),
        t("여러 세트의 움직이는 이모지를 보내는 모든 메시지에 넣어요.", "Include animated emoji from different emoji sets in any message you send."), Have.SOON),
    PremiumFeature("advanced_chat_management", Icons.Rounded.Build, t("고급 대화 관리", "Advanced Chat Management"),
        t("기본 폴더 정하기, 자동 보관, 연락처가 아닌 사람의 새 대화 숨기기 도구.", "Tools to set the default folder, auto-archive and hide new chats from non-contacts."), Have.YES),
    PremiumFeature("profile_badge", Icons.Rounded.Verified, t("프로필 배지", "Profile Badge"),
        t("Secretgram을 응원하고 있다는 배지가 이름 옆에 붙어요.", "A badge next to your name showing that you are helping support Secretgram."), Have.YES),
    PremiumFeature("message_privacy", Icons.Rounded.Paid, t("유료 메시지", "Paid Messages"),
        t("연락처가 아닌 사람이나 처음 보내는 사람의 메시지에 요금을 받아요.", "Charge a fee for messages from non-contacts or new senders."), Have.MONEY),
    PremiumFeature("animated_userpics", Icons.Rounded.Face, t("움직이는 프로필 사진", "Animated Profile Pictures"),
        t("대화 목록과 대화에서 움직이는 영상 프로필로 나를 더 드러내요.", "Video avatars animated in chat lists and chats to allow for additional self-expression."), Have.SOON),
    PremiumFeature("saved_tags", Icons.Rounded.Sell, t("저장한 메시지 태그", "Tags in Saved Messages"),
        t("저장한 메시지를 태그로 정리해 더 빨리 찾아요.", "Organize your Saved Messages with tags for quicker access."), Have.SOON),
    PremiumFeature("app_icons", Icons.Rounded.Apps, t("프리미엄 앱 아이콘", "Premium App Icon"),
        t("홈 화면에 둘 Secretgram 앱 아이콘을 여러 개 중에서 골라요.", "Choose from a selection of Secretgram app icons for your homescreen."), Have.SOON),
    PremiumFeature("emoji_status", Icons.Rounded.Mood, t("이모지 상태", "Emoji Status"),
        t("수천 개의 이모지 중 하나를 이름 옆에 달아 지금 하는 일을 보여 줘요.", "Add any of thousands emojis next to your name to display current activity."), Have.YES),
    PremiumFeature("translations", Icons.Rounded.Translate, t("실시간 번역", "Real-Time Translation"),
        t("채널과 대화를 다른 언어로 실시간 번역해요.", "Real-time translation of channels and chats into other languages."), Have.SOON),
    PremiumFeature("wallpapers", Icons.Rounded.Wallpaper, t("양쪽 모두에 배경화면", "Wallpaper for Both Sides"),
        t("나와 대화 상대 모두에게 배경화면을 정해요.", "Set custom wallpapers for you and your chat partner."), Have.YES),
    PremiumFeature("peer_colors", Icons.Rounded.Palette, t("이름과 프로필 색", "Name and Profile Colors"),
        t("프로필과 내 메시지에 단 답장에 쓸 색과 로고를 골라요.", "Choose a color and logo for your profile and replies to your messages."), Have.YES),
    PremiumFeature("last_seen", Icons.Rounded.Visibility, t("마지막 접속 시간", "Last Seen Times"),
        t("내 기록을 숨겨도 다른 사람의 마지막 접속·읽은 시간을 봐요.", "View the last seen and read times of others even if you hide yours."), Have.YES),
    PremiumFeature("business", Icons.Rounded.BusinessCenter, t("Secretgram 비즈니스", "Secretgram Business"),
        t("위치, 영업시간, 빠른 답장 같은 비즈니스 기능으로 계정을 업그레이드해요.", "Upgrade your account with business features such as location, opening hours and quick replies."), Have.SOON),
    PremiumFeature("effects", Icons.Rounded.AutoAwesome, t("메시지 효과", "Message Effects"),
        t("1:1 메시지에 500개가 넘는 움직이는 효과를 더해요.", "Add over 500 animated effects to private messages."), Have.SOON),
    PremiumFeature("todo", Icons.Rounded.Checklist, t("체크리스트", "Checklists"),
        t("할 일을 계획하고, 맡기고, 끝내요 –\n매끄럽고 효율적으로.", "Plan, assign, and complete tasks –\nseamlessly and efficiently."), Have.YES),
    PremiumFeature("pm_noforwards", Icons.Rounded.LinkOff, t("공유 막기", "Disable Sharing"),
        t("1:1 대화에서 화면 캡처, 저장, 메시지 전달을 막아요.", "Disable screenshots, saving and forwarding messages in private chats."), Have.YES),
    PremiumFeature("ai_compose", Icons.Rounded.AutoFixHigh, t("AI 도구", "AI Tools"),
        t("메시지와 대화 전체를 원하는 말투와 언어로 바꿔요.", "Transform your messages and entire chats in your preferred style and language."), Have.SOON),
    PremiumFeature("rich_formatting", Icons.Rounded.TextFields, t("서식 더하기", "Rich Formatting"),
        t("메시지에 제목, 표, 목록, AI, 인라인 미디어를 넣어요.", "Add headers, tables, lists, AI and inline media to messages."), Have.SOON),
)

/** `**bold**` as the reference's replaceTags does it; bold is Medium in this app. */
internal fun boldTags(s: String): AnnotatedString = buildAnnotatedString {
    var bold = false
    s.split("**").forEach { part ->
        if (bold) { pushStyle(SpanStyle(fontWeight = FontWeight.Medium)); append(part); pop() } else append(part)
        bold = !bold
    }
}

/** The subscribe button's text (PremiumPreviewFragment.getPremiumButtonText :1300-1408): no store prices here → "Subscribe". */
internal fun subscribeText() = t("구독하기", "Subscribe") // SubscribeToPremiumNoPrice strings:5694

/** The purchase path we have: no store or PG is connected (⛔ 정원 결정 필요 + 변호사 확인 필요). */
internal fun buyPremium(model: AppModel) = model.notice(t("결제는 아직 준비 중이에요", "Payments are not available yet"))

/** A reference tier row (PremiumTierCell): 12, 6 and 1 months. Prices come from the store, which we do not have. */
private val TIERS = listOf(12, 6, 1)

/**
 * 설정 → Secretgram Premium (PremiumPreviewFragment). [openFeature]: a feature's server key whose sheet
 * shows at once (as when another screen opens PremiumFeatureBottomSheet for a locked feature).
 */
@Composable
internal fun PremiumScreen(model: AppModel, nav: TreeNav, state: UiState, openFeature: String? = null) {
    LaunchedEffect(Unit) { model.refreshPremium() }
    val th = rememberPremiumTheme()
    val drift = rememberPremiumDrift()
    val density = LocalDensity.current
    val features = remember(app.tree.shared.Strings.lang) { premiumFeatures() }
    val premium = state.premium?.active == true
    var sheet by remember { mutableStateOf(openFeature?.let { k -> features.indexOfFirst { it.key == k }.takeIf { it >= 0 } }) }
    var tier by remember { mutableIntStateOf(0) } // the 12-month tier is selected by default (:2056-2068)
    val scroll = rememberScrollState()
    var headerH by remember { mutableFloatStateOf(0f) }
    var cardTop by remember { mutableFloatStateOf(0f) }
    var titleTop by remember { mutableFloatStateOf(0f) }
    var titleH by remember { mutableFloatStateOf(0f) }
    var titleLeft by remember { mutableFloatStateOf(0f) }
    var blockH by remember { mutableFloatStateOf(0f) }

    BoxWithConstraints(Modifier.fillMaxSize().drawBehind {
        // The full-screen background (:731-741).
        drawRect(PremiumGradients.drifting(th.background, size.width, size.height, -size.width * 0.1f * drift.value))
    }) {
        val vw = maxWidth; val vh = maxHeight
        val bar = 56.dp // ActionBar height; the list is clipped from its bottom + 12 (:760-766)
        val barPx = with(density) { bar.toPx() }
        // firstViewHeight = header + 8 (:1540-1548); progress to the action bar (:676-680).
        val firstView = headerH + with(density) { 8.dp.toPx() }
        val hTop = barPx + with(density) { 16.dp.toPx() }
        val total = if (firstView > hTop) (scroll.value / (firstView - hTop)).coerceIn(0f, 1f) else 0f
        val showTiers = !premium // hidden when ≤1 tier or already premium (:2083-2085, :1988-2010)
        Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
            // The header (BackgroundView :1748-1960). It moves with the list until its title sits in the
            // action bar (:701-707), then stays.
            val toTranslation = (barPx - titleH) / 2f - titleTop
            Column(
                Modifier.fillMaxWidth().onSizeChanged { headerH = it.height.toFloat() }
                    .graphicsLayer { translationY = max(0f, toTranslation + scroll.value) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val s = 0.6f + (1f - total) * 0.4f
                val a = 1f - (if (total > 0.5f) (total - 0.5f) / 0.5f else 0f)
                Box(Modifier.size(190.dp)) { // 190×190 (:1760-1762)
                    StarParticles(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - total }, th.smallStars) // :716
                    // The icon sits 16 + 16 dp lower than its frame at rest (:709-710).
                    PremiumStar(th, Modifier.fillMaxSize().graphicsLayer {
                        // iconTranslationsY = −translationsY / 4 + 16, then + 16 (:705-710).
                        translationY = -max(toTranslation, -scroll.value.toFloat()) / 4f + 32.dp.toPx()
                        scaleX = s; scaleY = s; alpha = a
                    })
                }
                // Title 22 bold, L16 T20 R16 (:1789-1793); it slides to x = 72 in the bar (:719-721).
                val f = if (total > 0.3f) (total - 0.3f) / 0.7f else 0f
                val toX = with(density) { 72.dp.toPx() } - titleLeft
                Text(
                    "Secretgram Premium", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(start = 16.dp, top = 20.dp, end = 16.dp)
                        .onGloballyPositioned { titleTop = it.positionInParent().y; titleH = it.size.height.toFloat(); titleLeft = it.positionInParent().x }
                        .graphicsLayer { translationX = toX * (1f - easeOutQuint(1f - f)) },
                )
                // Subtitle 14, +2 line spacing, L16 T7 R16, width ≤ screen − 42 in two even halves (:1795-1799, 2077-2082).
                val sub = boldTags(
                    if (premium) t("**Secretgram Premium**을 구독해 줘서 고마워요.\n이제 열린 기능이에요.", "Thank you for subscribing to **Secretgram Premium**.\nHere’s what is now unlocked.")
                    else t("**한계를 넘어** 전용 기능을 쓰고, **Secretgram Premium**을 구독해 우리를 응원해 주세요.", "Go **beyond the limits**, get exclusive features and support us by subscribing to **Secretgram Premium**."),
                )
                val style = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, color = Color.White, textAlign = TextAlign.Center)
                Text(sub, style = style, modifier = Modifier.padding(start = 16.dp, top = 7.dp, end = 16.dp).width(fancyHalf(sub, style, vw - 42.dp)).graphicsLayer { alpha = a })
                if (showTiers) TierCard(th, tier, { tier = it }, Modifier.padding(start = 12.dp, top = 16.dp, end = 12.dp, bottom = 4.dp).graphicsLayer { alpha = a })
            }
            Spacer(Modifier.height(8.dp))
            // The features, the status row and the bottom padding, inside the list's outline
            // roundRect(12, bar + 12, w − 12, …, r 16) (:760-766), on a section card (RecyclerListView.setSections: 12, r 16).
            val clipTop = barPx + with(density) { 12.dp.toPx() }
            Column(
                Modifier.padding(horizontal = 12.dp).fillMaxWidth()
                    .onGloballyPositioned { cardTop = it.positionInParent().y }
                    .drawWithContent {
                        val top = clipTop - (cardTop - scroll.value)
                        val r = 16.dp.toPx()
                        val p = Path().apply { addRoundRect(RoundRect(0f, top, size.width, size.height + r, CornerRadius(r, r))) }
                        clipPath(p) { this@drawWithContent.drawContent() }
                    },
            ) {
                Column(Modifier.onSizeChanged { blockH = it.height.toFloat() }) {
                FeatureCard(th, features) { sheet = it }
                // Status row: the server's status_text there (:1618-1640); ours says what the server knows. White 75 %.
                val status = buildString {
                    if (premium) append(t("${Format.day(state.premium!!.until)}까지 이용 중이에요. ", "Active until ${Format.day(state.premium!!.until)}. "))
                    append(t("결제와 환불은 준비 중이에요. 꾸미기는 대화 안에서만 끝단 암호화돼 전해지고, 서버는 누가 언제까지 이용하는지만 알아요.",
                        "Payments are coming. Your look travels end-to-end encrypted inside chats; the server knows only who subscribes until when."))
                }
                Text(status, color = Color.White.copy(alpha = 0.75f), fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.padding(start = 9.dp, end = 9.dp, top = 10.dp, bottom = 17.dp))
                }
                // lastPaddingRow: at least the button's 68 (:615-617), and enough to scroll the card up to the bar.
                Spacer(Modifier.height(maxOf(68.dp, vh - 72.dp - with(density) { blockH.toDp() })))
            }
        }
        // Action bar: back arrow in white (premiumGradientBackgroundOverlay TC:856, :2225-2229).
        IconButton(onClick = { nav.pop() }, modifier = Modifier.padding(start = 4.dp, top = 4.dp)) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, t("뒤로", "Back"), tint = Color.White)
        }
        if (!premium) PremiumBottomButton(th, subscribeText(), Modifier.align(Alignment.BottomCenter)) { buyPremium(model) }
        sheet?.let { start ->
            PremiumFeatureSheet(model, state, features, start, onDismiss = { sheet = null })
        }
    }
}

private fun easeOutQuint(x: Float) = 1f - (1f - x).pow(5)

/** HintView2.cutInFancyHalf: the narrowest width that keeps the text in as few lines as the full width gives. */
@Composable
private fun fancyHalf(text: AnnotatedString, style: TextStyle, max: Dp): Dp {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(text, style, max) {
        val maxPx = with(density) { max.roundToPx() }
        val full = measurer.measure(text, style, constraints = Constraints(maxWidth = maxPx))
        val lines = full.lineCount
        if (lines < 2) return@remember max
        var lo = maxPx / 2; var hi = maxPx
        while (lo < hi) {
            val mid = (lo + hi) / 2
            if (measurer.measure(text, style, constraints = Constraints(maxWidth = mid)).lineCount <= lines) hi = mid else lo = mid + 1
        }
        with(density) { (hi + 2).toDp() }
    }
}

/** The plan picker: a rounded-16 card in dialogBackground (:1801-1819); PremiumTierCell rows. */
@Composable
private fun TierCard(th: PremiumTheme, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(th.dialog)) {
        TIERS.forEachIndexed { i, months ->
            val title = when (months) { 12 -> t("연간", "Annual"); 6 -> t("6개월", "Semiannual"); else -> t("월간", "Monthly") } // strings:5760-5762
            // Height 58, 50 without the per-year line (PremiumTierCell.java:218-233); padding 4/8/4/8; no store price → no second line.
            Row(
                Modifier.fillMaxWidth().height(50.dp).clickable { onSelect(i) }.padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(Modifier.width(8.dp)) // leftPaddingToCheckboxDp
                TierCheck(th, i == selected)
                Spacer(Modifier.width(12.dp)) // leftPaddingToTextDp
                Text(title, color = th.black, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.weight(1f))
                // PricePerMonthMe 15sp, 16 from the right: the price comes from the store (none here).
            }
            if (i < TIERS.lastIndex) Box(Modifier.fillMaxWidth().padding(start = 52.dp).height(1.dp).background(th.divider.copy(alpha = if (th.dark) 0.6f else 1f)))
        }
    }
}

/** CheckBox2 24 in a 28 box, drawn as an arc check (PremiumTierCell.java:65-68); checked it fills with the tiers gradient. */
@Composable
private fun TierCheck(th: PremiumTheme, on: Boolean) {
    Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(24.dp)) {
            if (on) {
                // tiersGradientTools premiumGradient1→2, vertical (:506-513).
                drawCircle(Brush.verticalGradient(listOf(PremiumGradients.main[0], PremiumGradients.main[1])))
            } else drawCircle(th.radio, style = Stroke(2.dp.toPx()))
        }
        if (on) Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(16.dp))
    }
}

/** The feature rows on one section card (PremiumFeatureCell), icon tiles sampling one gradient over all rows. */
@Composable
private fun FeatureCard(th: PremiumTheme, features: List<PremiumFeature>, onOpen: (Int) -> Unit) {
    val tops = remember { mutableStateMapOf<Int, Float>() }
    var total by remember { mutableFloatStateOf(1f) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(th.white).onSizeChanged { total = it.height.toFloat() }) {
        features.forEachIndexed { i, f ->
            FeatureRow(th, f, last = i == features.lastIndex, yOffset = tops[i] ?: 0f, total = total,
                modifier = Modifier.onGloballyPositioned { tops[i] = it.positionInParent().y }) { onOpen(i) }
        }
    }
}

@Composable
private fun FeatureRow(th: PremiumTheme, f: PremiumFeature, last: Boolean, yOffset: Float, total: Float, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.fillMaxWidth().clickable(onClick = onClick).drawBehind {
        if (!last) drawRect(th.divider, Offset(62.dp.toPx(), size.height - 1f), Size(size.width - 62.dp.toPx(), 1f)) // :143-145
    }) {
        // Icon 28×28 at (18, 12), r 10, filled from the list gradient at this row's height (:1561-1568).
        Box(Modifier.padding(start = 18.dp, top = 12.dp).size(28.dp).drawBehind {
            val y0 = yOffset + 12.dp.toPx()
            val r = 10.dp.toPx()
            drawRoundRect(Brush.verticalGradient(*PremiumGradients.list, startY = -y0, endY = total - y0), cornerRadius = CornerRadius(r, r))
            if (th.dark) {
                // Night: a 1 dp stroke white 0x4D → 0 → 0x1A over 28 dp (:527-529, 1570-1580).
                val sw = 1.dp.toPx()
                drawRoundRect(Brush.verticalGradient(0f to Color(0x4DFFFFFF), 0.5f to Color.Transparent, 1f to Color(0x1AFFFFFF), endY = 28.dp.toPx()),
                    topLeft = Offset(sw / 2, sw / 2), size = Size(size.width - sw, size.height - sw), cornerRadius = CornerRadius(r, r), style = Stroke(sw))
            }
        }, contentAlignment = Alignment.Center) {
            Icon(f.icon, null, tint = Color.White, modifier = Modifier.size(20.dp))
        }
        // Text block L62 T8 R48 B9: title 15 bold, description 14 gray, +2 spacing, 1 dp apart (PremiumFeatureCell.java:56-68).
        Column(Modifier.padding(start = 62.dp, top = 8.dp, end = 48.dp, bottom = 9.dp)) {
            Text(f.title, color = th.black, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(1.dp))
            Text(f.description, color = th.grayText, fontSize = 14.sp, lineHeight = 19.sp)
        }
        // Chevron 24, 18 from the right, tinted switchTrack (:74-78).
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = th.switchTrack,
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 18.dp).size(24.dp))
    }
}

/**
 * The sticky button: a 64 container (48 + 8 + 8, margins 4) on a glass r 28 inset 5 (:919-937,
 * BlurredBackgroundProviderImpl.premiumButton :374-384: dialogBackground × 0.78, a 0.67 stroke,
 * white on top by day), holding PremiumButtonView (r 8, the drifting main gradient, white 14 bold).
 */
@Composable
internal fun PremiumBottomButton(th: PremiumTheme, text: String, modifier: Modifier, locked: Boolean = false, filled: Color? = null, round: Dp = 8.dp, onClick: () -> Unit) {
    Box(modifier.fillMaxWidth().padding(horizontal = 4.dp).height(64.dp).drawBehind {
        val inset = 5.dp.toPx()
        val r = 28.dp.toPx()
        val tl = Offset(inset, inset); val sz = Size(size.width - 2 * inset, size.height - 2 * inset)
        if (!th.dark) drawRoundRect(Color(0x48000000), tl + Offset(0f, 0.67f.dp.toPx()), sz, CornerRadius(r, r), alpha = 0.25f)
        drawRoundRect(th.dialog.copy(alpha = 0.78f), tl, sz, CornerRadius(r, r))
        val top = if (th.dark) Color(0x20FFFFFF) else Color(0xFFFFFFFF)
        val bottom = if (th.dark) Color(0x20FFFFFF) else Color(0x00FFFFFF)
        drawRoundRect(Brush.verticalGradient(listOf(top, bottom), startY = inset, endY = size.height - inset), tl, sz, CornerRadius(r, r), style = Stroke(0.67f.dp.toPx()))
    }.padding(8.dp)) {
        PremiumButton(text, Modifier.fillMaxSize(), locked, filled, round, onClick)
    }
}

/** PremiumButtonView (Components/Premium/PremiumButtonView.java:69-113, 255-301). */
@Composable
internal fun PremiumButton(text: String, modifier: Modifier, locked: Boolean = false, filled: Color? = null, round: Dp = 8.dp, onClick: () -> Unit) {
    val drift = rememberPremiumDrift()
    Box(
        modifier.clip(RoundedCornerShape(round)).drawBehind {
            if (filled != null) drawRect(filled)
            else drawRect(PremiumGradients.drifting(PremiumGradients.main, size.width, size.height, -size.width * 0.1f * drift.value))
        }.clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (locked) { Icon(Icons.Rounded.Lock, null, tint = Color.White, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)) }
            Text(text, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        }
    }
}

/** Our own star (the reference's is a bundled 3D model): five points, the premiumStarGradient colours. */
@Composable
internal fun PremiumStar(th: PremiumTheme, modifier: Modifier) {
    Canvas(modifier) {
        val c = Offset(size.width / 2, size.height / 2)
        val outer = size.minDimension * 0.36f
        val inner = outer * 0.47f
        val path = Path()
        for (i in 0 until 10) {
            val r = if (i % 2 == 0) outer else inner
            val a = -PI / 2 + i * PI / 5
            val p = Offset(c.x + (r * cos(a)).toFloat(), c.y + (r * sin(a)).toFloat())
            if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
        }
        path.close()
        val brush = Brush.linearGradient(th.star, start = Offset(c.x - outer, c.y - outer), end = Offset(c.x + outer, c.y + outer))
        drawPath(path, brush)
        // A soft rounded rim so the points do not look cut.
        drawPath(path, brush, style = Stroke(width = outer * 0.16f, join = androidx.compose.ui.graphics.StrokeJoin.Round))
        // A light face on the upper half, as a lit surface.
        drawPath(path, Brush.verticalGradient(listOf(Color.White.copy(alpha = if (th.dark) 0.28f else 0.55f), Color.Transparent), startY = c.y - outer, endY = c.y + inner))
    }
}

/**
 * StarParticlesView with the default settings (Components/Premium/StarParticlesView.java:69-136, 258-760):
 * 100 particles (the reference uses 200/100/50 by device class), born in a 140 dp circle about the centre,
 * moving outward at 4 dp per 660 ms, living 2000 + rand(1000) ms, alpha 50..100 %, 200 ms grow-in,
 * 150 ms fade-out; 4-point stars of 4, 12 and 10 dp (k = .98). Our own drawing.
 */
@Composable
internal fun StarParticles(modifier: Modifier, color: Color, count: Int = 100) {
    val sim = remember { ParticleSim(count) }
    var now by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { while (true) withFrameNanos { now = it / 1_000_000 } }
    Canvas(modifier) {
        sim.step(this, now)
        sim.draw(this, color)
    }
}

private class ParticleSim(val count: Int) {
    private val rnd = java.util.Random(7)
    private class P { var x = 0f; var y = 0f; var vx = 0f; var vy = 0f; var born = 0L; var life = 0L; var alpha = 1f; var kind = 0; var inP = 0f }
    private val ps = List(count) { P() }
    private var last = -1L
    private var started = false

    private fun gen(p: P, d: DrawScope, time: Long, w: Float) {
        p.kind = rnd.nextInt(3)
        p.life = time + 2000 + rnd.nextInt(1000)
        p.born = time
        val cx = d.size.width / 2; val cy = d.size.height / 2
        val r = rnd.nextInt(1000) / 1000f * w
        val a = Math.toRadians(rnd.nextInt(360).toDouble())
        p.x = cx + (r * sin(a)).toFloat(); p.y = cy + (r * cos(a)).toFloat()
        val dir = atan2(p.y - cy, p.x - cx)
        p.vx = cos(dir); p.vy = sin(dir)
        p.alpha = (50 + rnd.nextInt(50)) / 100f
        p.inP = 0f
    }

    fun step(d: DrawScope, time: Long) {
        val w = with(d) { 140.dp.toPx() }
        if (!started) { started = true; ps.forEach { gen(it, d, time - rnd.nextInt(2000), w); it.inP = 1f }; last = time; return }
        val dt = (time - last).coerceIn(0, 64).toFloat()
        last = time
        val speed = with(d) { 4.dp.toPx() } * (dt / 660f)
        val pad = with(d) { 15.dp.toPx() }
        ps.forEach { p ->
            p.x += p.vx * speed; p.y += p.vy * speed
            if (p.inP < 1f) p.inP = (p.inP + dt / 200f).coerceAtMost(1f)
            if (time > p.life || p.x < -pad || p.y < -pad || p.x > d.size.width + pad || p.y > d.size.height + pad) gen(p, d, time, w)
        }
    }

    fun draw(d: DrawScope, color: Color) = with(d) {
        val now = last
        ps.forEach { p ->
            val sz = when (p.kind) { 0 -> 4.dp; 1 -> 12.dp; else -> 10.dp }.toPx()
            val out = if (p.life - now < 200) (1f - (p.life - now) / 150f).coerceIn(0f, 1f) else 0f
            val s = overshoot(p.inP) * (1f - out)
            if (s <= 0f) return@forEach
            val h = sz / 2 * s
            val i = h - h * 0.98f // sizeHalf − mid, k = .98 (:118)
            // The 4-point star of StarParticlesView.generateBitmaps (:446-457), centred on the particle.
            val path = Path().apply {
                moveTo(p.x - h, p.y); lineTo(p.x - i, p.y - i)
                lineTo(p.x, p.y - h); lineTo(p.x + i, p.y - i)
                lineTo(p.x + h, p.y); lineTo(p.x + i, p.y + i)
                lineTo(p.x, p.y + h); lineTo(p.x - i, p.y + i); close()
            }
            drawPath(path, color.copy(alpha = color.alpha * p.alpha))
        }
    }

    private fun overshoot(x: Float): Float { val t = x - 1f; return t * t * (3f * t + 2f) + 1f } // OvershootInterpolator(2)
}

// --- Feature sheet (PremiumFeatureBottomSheet) ---

/**
 * The sheet a feature row opens (ui/Components/Premium/PremiumFeatureBottomSheet.java): a pager over every
 * feature from the tapped one, on a top area painted with the bottom-sheet gradient (r 24, :170-192),
 * close 24 in 52×52 at the top right (:198-202, 313), page dots 11·n × 5 (:399-402), the button
 * 48 with margins 16 in a 68 strip (:448-451). Rows we do not have yet are marked "준비 중".
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PremiumFeatureSheet(model: AppModel, state: UiState, features: List<PremiumFeature>, start: Int, onDismiss: () -> Unit, single: Boolean = false, onAbout: (() -> Unit)? = null) {
    val th = rememberPremiumTheme()
    val premium = state.premium?.active == true
    val shown = if (single) listOf(features[start]) else features
    val pager = rememberPagerState(initialPage = if (single) 0 else start) { shown.size }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0x66000000)).clickable(remember { MutableInteractionSource() }, null, onClick = onDismiss)) {
        val w = min(maxWidth.value, 480f).dp
        // contentHeight = width in portrait, else 0.8 · min(w, h) (:128-134).
        val content = if (maxHeight > maxWidth) w else (min(w.value, maxHeight.value) * 0.8f).dp.coerceAtMost(maxHeight - 260.dp).coerceAtLeast(200.dp)
        Column(
            Modifier.align(Alignment.BottomCenter).width(w).clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)).background(th.dialog)
                .clickable(remember { MutableInteractionSource() }, null) {},
        ) {
            Box(Modifier.fillMaxWidth()) {
                // The gradient behind the pages; full-height list pages (limits) fade it out (:383-386).
                val page = shown[pager.currentPage]
                Box(Modifier.padding(top = 16.dp).fillMaxWidth().height(content + 2.dp).graphicsLayer { alpha = if (page.key == "double_limits") 0f else 1f }.drawBehind {
                    val r = 24.dp.toPx() - 1
                    clipPath(Path().apply { addRoundRect(RoundRect(0f, 2.dp.toPx(), size.width, size.height + 18.dp.toPx(), CornerRadius(r, r))) }) {
                        drawRect(PremiumGradients.exactly(PremiumGradients.sheet, size.width, size.height, 0f, 1.1f, 1.5f, -0.2f))
                    }
                })
                HorizontalPager(pager, Modifier.padding(top = 18.dp).fillMaxWidth()) { i ->
                    val f = shown[i]
                    if (f.key == "double_limits") LimitsPage(th, Modifier.height(content + 114.dp))
                    else Column(Modifier.fillMaxWidth()) {
                        FeaturePreview(th, f, Modifier.fillMaxWidth().height(content))
                        // Title 20 bold, 21/20/21; description 15, 21/10/21/16, two lines (:695-702).
                        Text(f.title, color = th.dialogText, fontSize = 20.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(start = 21.dp, top = 20.dp, end = 21.dp))
                        Text(f.description, color = th.dialogText, fontSize = 15.sp, lineHeight = 20.sp, textAlign = TextAlign.Center, minLines = 2, maxLines = 2,
                            modifier = Modifier.fillMaxWidth().padding(start = 21.dp, top = 10.dp, end = 21.dp, bottom = 16.dp))
                    }
                }
                if (shown[pager.currentPage].have != Have.YES) SoonTag(Modifier.padding(start = 16.dp, top = 34.dp))
                // Close: 24 in a 52 frame, top 24, on white α40 (pressed α100), r 12 (:198-202).
                Box(Modifier.align(Alignment.TopEnd).padding(top = 24.dp).size(52.dp).clickable(onClick = onDismiss), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(24.dp).clip(RoundedCornerShape(12.dp)).background(Color(0x28FFFFFF)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Close, t("닫기", "Close"), tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                }
            }
            if (!single) PageDots(th, shown.size, pager.currentPage, Modifier.align(Alignment.CenterHorizontally).padding(bottom = 10.dp))
            Box(Modifier.fillMaxWidth().height(68.dp).background(th.dialog), contentAlignment = Alignment.Center) {
                // Premium members see "OK" (:454-456); else the subscribe text, or "About Secretgram Premium" when opened from elsewhere (:569-578).
                val text = when { premium -> t("확인", "OK"); single -> t("Secretgram Premium 알아보기", "About Secretgram Premium"); else -> subscribeText() }
                PremiumButton(text, Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(48.dp)) {
                    // onlySelectedType opens the Premium screen (:399-425); else it buys (our path: no store yet).
                    when { premium -> onDismiss(); single -> { onDismiss(); onAbout?.invoke() }; else -> buyPremium(model) }
                }
            }
        }
    }
}

@Composable
private fun SoonTag(modifier: Modifier) {
    Text(t("준비 중", "Coming soon"), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium,
        modifier = modifier.clip(RoundedCornerShape(10.dp)).background(Color(0x33000000)).padding(horizontal = 10.dp, vertical = 3.dp))
}

/** BottomPagesView: dots in 11 dp steps, 5 tall, unreadCounterMuted / actionBackground (:399-402). */
@Composable
private fun PageDots(th: PremiumTheme, n: Int, at: Int, modifier: Modifier) {
    Canvas(modifier.width((11 * n).dp).height(5.dp)) {
        val step = 11.dp.toPx(); val r = 2.5f.dp.toPx()
        for (i in 0 until n) drawCircle(if (i == at) th.dotOn else th.dotOff, r, Offset(step * i + step / 2, size.height / 2))
    }
}

/**
 * The page's top: the reference plays the server's promo video in a phone frame (VideoScreenPreview);
 * we have no videos, so the frame holds the feature's symbol (our own drawing).
 */
@Composable
private fun FeaturePreview(th: PremiumTheme, f: PremiumFeature, modifier: Modifier) {
    BoxWithConstraints(modifier.clip(RoundedCornerShape(0.dp))) {
        val phoneW = maxWidth * 0.56f
        val mh = maxHeight
        Box(
            Modifier.align(Alignment.TopCenter).offset(y = mh * 0.12f).width(phoneW).height(mh)
                .clip(RoundedCornerShape(phoneW * 0.14f)).background(Color.White.copy(alpha = 0.22f)).padding(5.dp)
                .clip(RoundedCornerShape(phoneW * 0.12f)).background(th.dialog),
            contentAlignment = Alignment.TopCenter,
        ) {
            Box(Modifier.padding(top = mh * 0.2f).size(84.dp).clip(RoundedCornerShape(24.dp))
                .background(Brush.linearGradient(PremiumGradients.main)), contentAlignment = Alignment.Center) {
                Icon(f.icon, null, tint = Color.White, modifier = Modifier.size(52.dp))
            }
        }
    }
}

/** DoubleLimitsPageView / DoubledLimitsBottomSheet: the title and the eleven limits (:278-331). */
@Composable
private fun LimitsPage(th: PremiumTheme, modifier: Modifier) {
    val limits = listOf(
        Triple(t("그룹과 채널", "Groups and Channels"), t("채널과 큰 그룹에 ${CHANNELS_P}개까지 들어가요", "Join up to $CHANNELS_P channels and large groups"), CHANNELS to CHANNELS_P),
        Triple(t("고정한 대화", "Pinned Chats"), t("대화 목록에 대화를 ${PINS_P}개까지 고정해요", "Pin up to $PINS_P chats in your main chat list"), PINS to PINS_P),
        Triple(t("공개 링크", "Public Links"), t("공개 링크를 ${LINKS_P}개까지 잡아 둬요", "Reserve up to $LINKS_P public links"), LINKS to LINKS_P),
        Triple(t("저장한 GIF", "Saved GIFs"), t("즐겨찾는 GIF에 ${GIFS_P}개까지 저장해요", "Save up to $GIFS_P GIFs in your Favorite GIFs"), GIFS to GIFS_P),
        Triple(t("즐겨찾는 스티커", "Favorite Stickers"), t("즐겨찾는 스티커에 ${FAVED_P}개까지 저장해요", "Save up to $FAVED_P stickers in your Favorite stickers"), FAVED to FAVED_P),
        Triple(t("소개", "Bio"), t("소개에 글자를 더 쓰고 링크도 넣어요.", "Add more symbols and use links in your bio."), BIO to BIO_P),
        Triple(t("설명", "Captions"), t("사진과 영상에 더 긴 설명을 달아요", "Use longer descriptions for your photos and videos"), CAPTION to CAPTION_P),
        Triple(t("폴더", "Folders"), t("대화를 폴더 ${FOLDERS_P}개로 정리해요", "Organize your chats into $FOLDERS_P folders"), FOLDERS to FOLDERS_P),
        Triple(t("폴더마다 대화", "Chats per Folder"), t("폴더마다 대화를 ${FOLDER_CHATS_P}개까지 넣어요", "Add up to $FOLDER_CHATS_P chats into each of your folders"), FOLDER_CHATS to FOLDER_CHATS_P),
        Triple(t("연결된 계정", "Connected Accounts"), t("계정을 ${ACCOUNTS_P}개까지 연결해요", "Connect $ACCOUNTS_P accounts with different mobile numbers"), ACCOUNTS to ACCOUNTS_P),
        Triple(t("비슷한 채널", "Similar Channels"), t("비슷한 채널을 ${SIMILAR_P}개까지 봐요", "View up to $SIMILAR_P similar channels"), SIMILAR to SIMILAR_P),
    )
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        // The header: the title "Doubled Limits" 20 bold (DoubledLimitsBottomSheet.java:67-69, strings:5781).
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Layers, null, tint = PremiumGradients.main[1], modifier = Modifier.size(28.dp))
            Spacer(Modifier.width(6.dp))
            Text(t("한도 2배", "Doubled Limits"), color = th.black, fontSize = 20.sp, fontWeight = FontWeight.Medium)
        }
        // The premium halves sample premiumGradient1..4 top to bottom over all rows (Adapter gradientTools :268-274).
        limits.forEachIndexed { i, (title, sub, v) -> LimitCell(th, title, sub, v.first, v.second, sampleMain(i / (limits.size - 1f))) }
    }
}

/** LimitCell (DoubledLimitsBottomSheet.java:197-229) with LimitPreviewView (icon 0, half and half, 30 tall, r 6, margins 14). */
@Composable
private fun LimitCell(th: PremiumTheme, title: String, sub: String, free: Int, premium: Int, tint: Color) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
        Text(title, color = th.black, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 16.dp))
        Text(sub, color = th.grayText, fontSize = 14.sp, modifier = Modifier.padding(start = 16.dp, top = 1.dp, end = 16.dp))
        Row(Modifier.padding(start = 14.dp, top = 8.dp, end = 14.dp, bottom = 21.dp).fillMaxWidth().height(30.dp).clip(RoundedCornerShape(6.dp))) {
            Row(Modifier.weight(1f).fillMaxSize().background(th.gray).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(t("무료", "Free"), color = th.black, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f)) // LimitFree strings:5663
                Text("$free", color = th.black, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
            Row(Modifier.weight(1f).fillMaxSize().background(tint)
                .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(t("프리미엄", "Premium"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f)) // LimitPremium strings:5664
                Text("$premium", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

/** The main gradient (stops 0, .5, .78, 1) at [t]. */
internal fun sampleMain(t: Float): Color {
    val st = PremiumGradients.stops(PremiumGradients.main)
    val x = t.coerceIn(0f, 1f)
    for (k in 1 until st.size) if (x <= st[k].first) {
        val (a, ca) = st[k - 1]; val (b, cb) = st[k]
        return androidx.compose.ui.graphics.lerp(ca, cb, (x - a) / (b - a))
    }
    return st.last().second
}
