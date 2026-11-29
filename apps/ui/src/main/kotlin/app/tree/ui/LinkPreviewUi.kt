package app.tree.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.KeyboardDoubleArrowDown
import androidx.compose.material.icons.rounded.KeyboardDoubleArrowUp
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.ZoomInMap
import androidx.compose.material.icons.rounded.ZoomOutMap
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import app.tree.shared.AppModel
import app.tree.shared.LinkDraft
import uniffi.tree_ffi.Preview

/**
 * The panel above the input while the text has a link (ChatActivity.java:15991-16033,
 * fieldPanelShown 4): link icon (filled_link), name = site name, else title, else
 * "Link preview"; second line = title, else description, else the address; while
 * fetching "Getting Link Info..." and the link. Close = "Do Not Preview"; a tap
 * opens the link options (MessagePreviewView TAB_LINK).
 */
@Composable
internal fun LinkTopPanel(g: Glass, d: LinkDraft, onOpen: () -> Unit, onClose: () -> Unit) {
    val i = d.info
    val name = if (d.loading) t("링크 정보를 가져오는 중...", "Getting Link Info...") else i?.site ?: i?.title ?: t("링크 미리보기", "Link preview")
    val body = if (d.loading) d.url else i?.title?.takeIf { i.site != null } ?: i?.description ?: d.url
    Row(Modifier.fillMaxWidth().height(48.dp)) {
        Box(Modifier.width(52.dp).height(46.dp), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Link, null, tint = g.replyIcon, modifier = Modifier.size(24.dp)) }
        Column(Modifier.weight(1f).padding(top = 6.dp).clickable(enabled = !d.loading, onClick = onOpen)) {
            Text(name, color = g.replyName, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, lineHeight = 18.sp)
            Text(body.replace('\n', ' '), color = g.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, lineHeight = 18.sp)
        }
        Box(Modifier.width(52.dp).height(46.dp).clip(CircleShape).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Close, t("미리보기 안 함", "Do Not Preview"), tint = g.icon, modifier = Modifier.size(24.dp))
        }
    }
}

/**
 * A link preview inside a bubble (ChatMessageCell webpage layout): a 3 dp line in the
 * accent, a tinted rounded block; site name and title in the reply-name paint (14 sp
 * bold), description in the reply-text paint (14 sp); the picture large under the text,
 * or "small" 48 dp at the top right with a 10 dp margin (smallImageSide / smallSideMargin, 7347).
 */
@Composable
internal fun LinkPreviewCard(p: Preview, accent: Color, textColor: Color, picture: androidx.compose.ui.graphics.ImageBitmap?, onOpen: () -> Unit) {
    Row(
        Modifier.padding(top = 6.dp, bottom = 2.dp).widthIn(max = 320.dp).height(IntrinsicSize.Min)
            .clip(RoundedCornerShape(5.dp)).background(accent.copy(alpha = 0.10f)).clickable(onClick = onOpen),
    ) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(accent))
        Column(Modifier.padding(start = 8.dp, end = 8.dp, top = 5.dp, bottom = 6.dp)) {
            Row {
                Column(Modifier.weight(1f, fill = false)) {
                    p.site?.let { Text(it, color = accent, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, lineHeight = 18.sp) }
                    if (p.title.isNotBlank()) Text(p.title, color = textColor, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 18.sp)
                    p.description?.let { Text(it, color = textColor, fontSize = 14.sp, maxLines = if (picture != null && !p.small) 3 else 6, overflow = TextOverflow.Ellipsis, lineHeight = 18.sp) }
                }
                if (picture != null && p.small) {
                    Spacer(Modifier.width(10.dp))
                    Image(picture, null, Modifier.size(48.dp).clip(RoundedCornerShape(6.dp)), contentScale = ContentScale.Crop)
                }
            }
            if (picture != null && !p.small) {
                val ratio = p.image?.let { (it.width.toFloat() / it.height.toFloat()).coerceIn(0.75f, 2.2f) } ?: 1.6f
                Image(picture, null, Modifier.padding(top = 6.dp).fillMaxWidth().aspectRatio(ratio).clip(RoundedCornerShape(6.dp)), contentScale = ContentScale.Crop)
            }
        }
    }
}

/** A message's preview with its picture loaded from the Tree server (never from the site). */
@Composable
internal fun MessageLinkPreview(model: AppModel, platform: TreePlatform, p: Preview, accent: Color, textColor: Color, onOpen: () -> Unit) {
    val picture by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, p.image?.blob) {
        value = model.links.image(p)?.let { platform.decodeImage(it, 640) }
    }
    LinkPreviewCard(p, accent, textColor, picture, onOpen)
}

/**
 * "Link Preview" options (MessagePreviewView TAB_LINK 1110-1205, title MessageOptionsLinkTitle,
 * subtitle MessageOptionsLinkSubtitle): the message as it will look, then Move Up / Move Down,
 * Enlarge / Shrink Photo (half transparent without a picture, gone for a single link without one),
 * a gap, Apply Changes, Do Not Preview (red).
 */
@Composable
internal fun LinkOptionsSheet(model: AppModel, platform: TreePlatform, chat: String, d: LinkDraft, text: String, onDismiss: () -> Unit) {
    val info = d.info ?: return
    val picture = remember(info.image) { info.image?.let { platform.decodeImage(it, 640) } }
    val preview = Preview(info.url, info.title, info.description, info.site, null, d.above, d.small)
    Dialog(onDismissRequest = onDismiss) { LinkOptionsContent(model, chat, d, text, picture, preview, onDismiss) }
}

/** The sheet's content (drawn inline for screenshots: dialogs are not drawn there). */
@Composable
internal fun LinkOptionsContent(model: AppModel, chat: String, d: LinkDraft, text: String, picture: androidx.compose.ui.graphics.ImageBitmap?, preview: Preview, onDismiss: () -> Unit) {
    run {
        Column(Modifier.widthIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                Text(t("링크 미리보기", "Link Preview"), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Medium)
                Text(t("링크를 원하는 대로 바꿀 수 있어요", "You can customize your link"), color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp)
            }
            // The message as it will be sent (an outgoing bubble).
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                Column(Modifier.widthIn(max = 320.dp).clip(RoundedCornerShape(17.dp)).background(extra.bubbleMine).padding(horizontal = 10.dp, vertical = 7.dp)) {
                    val accent = extra.replyMineLine
                    if (d.above) LinkPreviewCard(preview.copy(image = null), accent, extra.bubbleMineText, picture) {}
                    Text(text, color = extra.bubbleMineText, fontSize = 16.sp)
                    if (!d.above) LinkPreviewCard(preview.copy(image = null), accent, extra.bubbleMineText, picture) {}
                }
            }
            Column(Modifier.width(250.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surface)) {
                OptionRow(if (d.above) Icons.Rounded.KeyboardDoubleArrowDown else Icons.Rounded.KeyboardDoubleArrowUp, if (d.above) t("아래로 옮기기", "Move Down") else t("위로 옮기기", "Move Up")) { model.links.setAbove(chat, !d.above) }
                if (d.hasMedia) OptionRow(if (d.small) Icons.Rounded.ZoomOutMap else Icons.Rounded.ZoomInMap, if (d.small) t("사진 크게", "Enlarge Photo") else t("사진 작게", "Shrink Photo")) { model.links.setSmall(chat, !d.small) }
                Box(Modifier.fillMaxWidth().height(8.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)))
                OptionRow(Icons.Rounded.Check, t("변경 적용", "Apply Changes"), onClick = onDismiss)
                OptionRow(Icons.Rounded.Delete, t("미리보기 안 함", "Do Not Preview"), color = extra.danger) { model.links.remove(chat); onDismiss() }
            }
        }
    }
}

@Composable
private fun OptionRow(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, color: Color = MaterialTheme.colorScheme.onSurface, enabled: Boolean = true, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).alpha(if (enabled) 1f else 0.5f).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = if (color == MaterialTheme.colorScheme.onSurface) extra.muted else color, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(18.dp))
        Text(text, color = color, fontSize = 16.sp)
    }
}

/**
 * Before sending, the page's picture is drawn again as a JPEG of at most 1280 px
 * (no metadata kept); the original never leaves the device.
 */
internal fun linkShrink(platform: TreePlatform): (ByteArray) -> Triple<ByteArray, Int, Int>? = { raw ->
    platform.decodeImage(raw, 1280)?.let { bmp ->
        val px = IntArray(bmp.width * bmp.height)
        bmp.readPixels(px)
        platform.encodeJpeg(app.tree.shared.media.Raster(bmp.width, bmp.height, px), 0.87f)?.let { Triple(it, bmp.width, bmp.height) }
    }
}
