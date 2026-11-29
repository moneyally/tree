package app.tree.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.tree.shared.AppModel
import app.tree.shared.Chat
import app.tree.shared.UiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.tree_ffi.Message

/*
 * Sending pictures as the reference gallery does: several at once (up to
 * 10), a caption, and the "more" options Send as file (original, not
 * compressed), Send without grouping, Hide with spoiler. Received albums
 * show as one grid; spoiler pictures stay blurred until tapped.
 */

/** The send sheet for picked pictures. `onEdit`: open the editor for a single picture. */
@Composable
fun SendMediaSheet(model: AppModel, platform: TreePlatform, state: UiState, chat: Chat, picked: List<PickedPhoto>, onEdit: (PickedPhoto) -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val items = remember(picked) { mutableStateListOf(*picked.toTypedArray()) }
    val caption = remember { RichFieldState(Rich("")) }
    var asFile by remember { mutableStateOf(false) }
    var grouped by remember { mutableStateOf(true) }
    var spoiler by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    val formatting = state.chatFeatures.none { it.key == "chat.formatting" && !it.applied }
    val thumbs = remember(items.toList()) { items.map { platform.rasterBitmap(it.raster) } }
    AlertDialog(
        onDismissRequest = { if (!sending) onClose() },
        title = { Text(if (items.size == 1) t("사진 1장", "1 photo") else t("사진 ${items.size}장", "${items.size} photos")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items.forEachIndexed { i, p ->
                        Box(Modifier.size(if (items.size == 1) 220.dp else 96.dp).clip(RoundedCornerShape(10.dp))) {
                            thumbs.getOrNull(i)?.let { b -> Image(b, p.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().let { if (spoiler) it.blur(16.dp) else it }) }
                            // The reference numbers the picks; tap × to drop one.
                            Box(Modifier.align(Alignment.TopEnd).padding(4.dp).size(22.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)).clickable {
                                items.removeAt(i); if (items.isEmpty()) onClose()
                            }, contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Close, t("빼기", "Remove"), tint = Color.White, modifier = Modifier.size(14.dp)) }
                            if (items.size > 1) Text("${i + 1}", color = Color.White, style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.align(Alignment.TopStart).padding(4.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary).padding(horizontal = 7.dp, vertical = 1.dp))
                            if (items.size == 1) Box(Modifier.align(Alignment.BottomEnd).padding(6.dp).size(30.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)).clickable { onEdit(p) },
                                contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Edit, t("편집", "Edit"), tint = Color.White, modifier = Modifier.size(16.dp)) }
                        }
                    }
                }
                // The caption is rich text too (entities, as the reference's caption field).
                RichInputBox(caption, formatting, placeholder = t("설명 추가…", "Add a caption..."), maxLines = 4, limit = 1024)
                // Reference "more" menu of the send button.
                SwitchRow(if (items.size > 1) t("파일로 보내기(원본)", "Send as files") else t("압축 없이 보내기", "Send without compression"), null, asFile) { asFile = it; if (it) spoiler = false }
                if (items.size > 1) SwitchRow(t("묶어서 보내기", "Group items"), null, grouped) { grouped = it }
                if (!asFile) SwitchRow(t("스포일러로 가리기", "Hide with spoiler"), null, spoiler, Icons.Rounded.Visibility, TreeColors.TileViolet) { spoiler = it }
            }
        },
        confirmButton = {
            TextButton(enabled = !sending && items.isNotEmpty(), onClick = {
                sending = true
                scope.launch {
                    val album = if (grouped && items.size > 1) uniffi.tree_ffi.newAlbumId() else null
                    val prepared = RichText.prepare(caption.rich, markdown = formatting)
                    val cap = prepared.text.takeIf { it.isNotEmpty() }
                    val capEnts = if (formatting) RichText.entities(prepared).map { it.toEntity() } else emptyList()
                    items.toList().forEachIndexed { i, p ->
                        // The caption goes with the first item (it shows under the album).
                        val c = if (i == 0) cap else null
                        val orig = p.original
                        if (asFile && orig != null) {
                            model.sendMedia(chat.id, orig, p.originalName ?: "${p.name}.jpg", p.originalMime ?: "application/octet-stream",
                                AppModel.plainFile().copy(caption = c, captionEntities = if (c != null) capEnts else emptyList(), album = album))
                        } else {
                            val out = withContext(Dispatchers.Default) { export(platform, p.raster) } ?: return@forEachIndexed
                            model.sendMedia(chat.id, out.first, "${p.name}.jpg", "image/jpeg",
                                AppModel.picture(p.raster.width, p.raster.height, out.third).copy(caption = c, captionEntities = if (c != null) capEnts else emptyList(), album = album, spoiler = spoiler))
                        }
                    }
                    onClose()
                }
            }) {
                Icon(Icons.AutoMirrored.Rounded.Send, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                Text(t("보내기", "Send"), fontWeight = FontWeight.Medium)
            }
        },
        dismissButton = { TextButton(onClick = onClose, enabled = !sending) { Text(t("취소", "Cancel")) } },
    )
}

/** A picture that may be covered (spoiler): blurred with a label until tapped, then opens as usual. */
@Composable
fun SpoilerImage(bitmap: ImageBitmap, name: String, spoiler: Boolean, modifier: Modifier, onOpen: () -> Unit) {
    var shown by remember(bitmap) { mutableStateOf(!spoiler) }
    Box(modifier.clickable { if (shown) onOpen() else shown = true }, contentAlignment = Alignment.Center) {
        Image(bitmap, name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().let { if (!shown) it.blur(24.dp) else it })
        if (!shown) Text(t("눌러서 보기", "Tap to reveal"), color = Color.White, style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.45f)).padding(horizontal = 12.dp, vertical = 6.dp))
    }
}

/**
 * Files sent together, as one grid (reference grouped media): one row of 1–2,
 * then rows of up to 3; the first row taller. Files without a preview show
 * as file rows below.
 */
@Composable
fun AlbumContent(platform: TreePlatform, state: UiState, album: List<Message>) {
    val pics = album.filter { (it.file ?: state.files[it.id])?.let { f -> f.mime.startsWith("image/") && f.thumbnail != null } == true }
    val rows = buildList {
        var rest = pics
        val first = if (rest.size == 3 || rest.size == 1) 1 else 2
        add(rest.take(first)); rest = rest.drop(first)
        while (rest.isNotEmpty()) { val n = if (rest.size == 4) 2 else minOf(3, rest.size); add(rest.take(n)); rest = rest.drop(n) }
    }
    Column(Modifier.width(280.dp).clip(RoundedCornerShape(12.dp)), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        rows.forEachIndexed { ri, row ->
            Row(Modifier.fillMaxWidth().height(if (ri == 0 && row.size == 1) 200.dp else if (ri == 0) 150.dp else 100.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                row.forEach { m ->
                    val f = m.file ?: state.files[m.id]!!
                    val bmp = remember(m.id) { f.thumbnail?.let { platform.decodeImage(it) } }
                    Box(Modifier.weight(1f).fillMaxSize().background(extra.muted.copy(alpha = 0.2f))) {
                        if (bmp != null) SpoilerImage(bmp, f.name, f.spoiler, Modifier.fillMaxSize()) { platform.saveAs(m.id, f.name) }
                    }
                }
            }
        }
        album.filterNot { it in pics }.forEach { m ->
            val f = m.file ?: state.files[m.id]
            Text("📎 " + (f?.name ?: m.text ?: ""), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp).clickable { f?.let { platform.saveAs(m.id, it.name) } })
        }
    }
}
