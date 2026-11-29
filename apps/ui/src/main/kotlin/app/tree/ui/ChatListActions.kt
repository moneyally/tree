package app.tree.ui

import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Note
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.luminance
import app.tree.shared.AppModel
import app.tree.shared.Chat
import app.tree.shared.Looks
import app.tree.shared.UiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** What a swipe does: label, icon, colour (reference SwipeGestureSettingsView). */
internal fun swipeLabel(key: String): String = when (key) {
    "pin" -> t("고정", "Pin")
    "read" -> t("읽음", "Read")
    "mute" -> t("알림 끄기", "Mute")
    "delete" -> t("삭제", "Delete")
    "folders" -> t("폴더 바꾸기", "Change folder")
    else -> t("보관", "Archive")
}

private fun swipeIcon(key: String): ImageVector = when (key) {
    "pin" -> Icons.Rounded.PushPin
    "read" -> Icons.Rounded.DoneAll
    "mute" -> Icons.Rounded.NotificationsOff
    "delete" -> Icons.Rounded.Delete
    "folders" -> Icons.Rounded.Folder
    else -> Icons.Rounded.Archive
}

@Composable
private fun swipeColor(key: String): Color = when (key) {
    "delete" -> extra.danger
    "pin" -> TreeColors.TileGreen
    "read" -> MaterialTheme.colorScheme.primary
    "mute" -> TreeColors.TileOrange
    else -> TreeColors.TileGrey
}

/**
 * A chat row that slides left: the action shows behind it and runs when
 * let go past a third of the width, as the reference chat list does.
 */
@Composable
internal fun SwipeToAct(enabled: Boolean, onAct: () -> Unit, content: @Composable () -> Unit) {
    val action = Looks.state.collectAsState().value.swipeAction
    var dx by remember { mutableFloatStateOf(0f) }
    var width by remember { mutableFloatStateOf(1f) }
    val scope = rememberCoroutineScope()
    Box(Modifier.fillMaxWidth().onSizeChanged { width = it.width.toFloat().coerceAtLeast(1f) }) {
        if (dx < 0f) {
            Row(
                Modifier.matchParentSize().background(swipeColor(action)).padding(end = 22.dp),
                horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(swipeIcon(action), null, tint = Color.White)
                    Text(swipeLabel(action), color = Color.White, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        Box(
            Modifier.offset { IntOffset(dx.roundToInt(), 0) }.background(if (MaterialTheme.colorScheme.background.luminance() < 0.4f) MaterialTheme.colorScheme.background else androidx.compose.ui.graphics.Color.White)
                .draggable(
                    rememberDraggableState { d -> dx = (dx + d).coerceIn(-width, 0f) }, Orientation.Horizontal, enabled = enabled,
                    onDragStopped = {
                        val hit = dx < -width / 3
                        scope.launch { animate(dx, if (hit) -width else 0f) { v, _ -> dx = v } }
                        if (hit) { onAct(); scope.launch { delay(250); animate(dx, 0f) { v, _ -> dx = v } } }
                    },
                ),
        ) { content() }
    }
}

/** The top bar while chats are picked: count, pin, mute, archive, delete, more (reference DialogsActivity action mode). */
@Composable
internal fun ChatSelectionBar(
    model: AppModel, state: UiState, picked: List<Chat>, onClose: () -> Unit,
    onMute: () -> Unit, onDelete: () -> Unit, onClear: () -> Unit, onFolder: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var more by remember { mutableStateOf(false) }
    val allPinned = picked.all { it.pinned }
    val allMuted = picked.all { it.muted }
    val allArchived = picked.all { it.archived }
    Row(Modifier.fillMaxWidth().height(Dims.actionBar).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, t("닫기", "Close")) }
        Text(picked.size.toString(), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).padding(start = 8.dp))
        IconButton(onClick = { scope.launch { picked.forEach { model.pin(it.id, !allPinned) }; onClose() } }) { Icon(Icons.Rounded.PushPin, if (allPinned) t("고정 해제", "Unpin") else t("고정", "Pin")) }
        IconButton(onClick = { if (allMuted) scope.launch { picked.forEach { model.unmute(it.id) }; onClose() } else onMute() }) { Icon(Icons.Rounded.NotificationsOff, if (allMuted) t("알림 켜기", "Unmute") else t("알림 끄기", "Mute")) }
        IconButton(onClick = { scope.launch { picked.forEach { model.archive(it.id, !allArchived) }; onClose() } }) {
            Icon(if (allArchived) Icons.Rounded.Unarchive else Icons.Rounded.Archive, if (allArchived) t("보관 해제", "Unarchive") else t("보관", "Archive"))
        }
        IconButton(onClick = onDelete) { Icon(Icons.Rounded.Delete, t("삭제", "Delete")) }
        Box {
            IconButton(onClick = { more = true }) { Icon(Icons.Rounded.MoreVert, t("더 보기", "More")) }
            DropdownMenu(more, { more = false }) {
                val anyUnread = picked.any { it.unread > 0 || it.markedUnread }
                DropdownMenuItem({ Text(if (anyUnread) t("읽음으로 표시", "Mark as read") else t("안 읽음으로 표시", "Mark as unread")) }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Note, null) }, onClick = {
                    more = false
                    scope.launch { picked.forEach { if (anyUnread) model.markChatRead(it.id) else model.markUnread(it.id, true) }; onClose() }
                })
                if (state.folders.any { it.kind == "user" }) DropdownMenuItem({ Text(t("폴더에 넣기", "Add to folder")) }, leadingIcon = { Icon(Icons.Rounded.Folder, null) }, onClick = { more = false; onFolder() })
                state.folder?.let { f -> state.folders.firstOrNull { it.name == f && it.kind == "user" } }?.let { f ->
                    DropdownMenuItem({ Text(t("폴더에서 빼기", "Remove from folder")) }, leadingIcon = { Icon(Icons.Rounded.Folder, null) }, onClick = {
                        more = false; scope.launch { picked.forEach { model.fileChat(f.name, it.id, false) }; onClose() }
                    })
                }
                DropdownMenuItem({ Text(t("기록 지우기", "Clear history")) }, leadingIcon = { Icon(Icons.Rounded.Delete, null) }, onClick = { more = false; onClear() })
            }
        }
    }
}

/**
 * Delete chats or clear their history (reference AlertsCreator): in a 1:1
 * chat a check "also for <name>"; the action itself waits behind an undo bar.
 */
@Composable
internal fun DeleteChatsDialog(chats: List<Chat>, clearOnly: Boolean, onDismiss: () -> Unit, onConfirm: (forEveryone: Boolean) -> Unit) {
    var both by remember { mutableStateOf(false) }
    val one = chats.singleOrNull()
    val canBoth = one != null && one.others == 1 && !one.channel
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(when {
                clearOnly -> t("기록을 지울까요?", "Clear history?")
                one != null -> t("${one.title} 대화를 삭제할까요?", "Delete the chat with ${one.title}?")
                else -> t("대화 ${chats.size}개를 삭제할까요?", "Delete ${chats.size} chats?")
            })
        },
        text = {
            Column {
                Text(
                    if (clearOnly) t("이 대화의 메시지를 이 기기에서 지워요.", "Messages in this chat are deleted from this device.")
                    else t("기록을 지우고 대화에서 나가요. 되돌릴 수 없어요.", "History is deleted and you leave the chat. This cannot be undone."),
                    color = extra.muted,
                )
                if (canBoth) Row(Modifier.fillMaxWidth().clickable { both = !both }.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(both, { both = it })
                    Text(t("${one!!.title}에게서도 삭제", "Also delete for ${one!!.title}"))
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(both) }) { Text(if (clearOnly) t("지우기", "Clear") else t("삭제", "Delete"), color = extra.danger, fontWeight = FontWeight.Medium) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("취소", "Cancel")) } },
    )
}

/** An action waiting a few seconds behind the undo bar (reference UndoView). */
internal class Pending(val text: String, val commit: suspend () -> Unit, val undo: suspend () -> Unit = {})

@Composable
internal fun UndoBar(pending: Pending?, onGone: () -> Unit, modifier: Modifier) {
    val p = pending ?: return
    val scope = rememberCoroutineScope()
    var left by remember(p) { mutableStateOf(5) }
    LaunchedEffect(p) {
        while (left > 0) { delay(1000); left-- }
        p.commit(); onGone()
    }
    Row(
        modifier.navigationBarsPadding().padding(start = 12.dp, end = 12.dp, bottom = Dims.mainTabs + 24.dp).fillMaxWidth()
            .clip(RoundedCornerShape(12.dp)).background(Color(0xF0232326)).padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(left.toString(), color = Color.White, style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.width(14.dp))
        Text(p.text, color = Color.White, modifier = Modifier.weight(1f))
        TextButton(onClick = { scope.launch { p.undo(); onGone() } }) { Text(t("되돌리기", "Undo"), color = Color(0xFF64B5EF), fontWeight = FontWeight.Medium) }
    }
}

/**
 * Folder tab long press, in the reference order (DialogsActivity.java:3721-3751): reorder (here:
 * move left / right), edit folder (All Chats: edit folders), mute / unmute all, mark all as read,
 * delete. "Share" needs folder invite links (not yet, see PARITY_SCREENS §20).
 */
@Composable
internal fun FolderTabMenu(model: AppModel, state: UiState, name: String?, open: Boolean, onDismiss: () -> Unit, onEdit: (String?) -> Unit) {
    val scope = rememberCoroutineScope()
    val user = state.folders.firstOrNull { it.name == name && it.kind == "user" }
    val ids = if (name == null) state.chats.map { it.id } else state.folders.firstOrNull { it.name == name }?.chats.orEmpty()
    val chats = state.chats.filter { it.id in ids && !it.archived }
    DropdownMenu(open, onDismiss) {
        if (user != null) {
            val users = state.folders.filter { it.kind == "user" }.map { it.name }
            val i = users.indexOf(user.name)
            if (i > 0) DropdownMenuItem({ Text(t("순서: 왼쪽으로", "Reorder: move left")) }, onClick = {
                onDismiss(); scope.launch { model.setFolderOrder(users.toMutableList().apply { removeAt(i); add(i - 1, user.name) }) }
            })
            if (i in 0 until users.lastIndex) DropdownMenuItem({ Text(t("순서: 오른쪽으로", "Reorder: move right")) }, onClick = {
                onDismiss(); scope.launch { model.setFolderOrder(users.toMutableList().apply { removeAt(i); add(i + 1, user.name) }) }
            })
        }
        DropdownMenuItem({ Text(if (name == null) t("폴더 편집", "Edit folders") else t("폴더 편집", "Edit folder")) }, leadingIcon = { Icon(Icons.Rounded.Edit, null) }, onClick = { onDismiss(); onEdit(name) })
        if (name != null && chats.isNotEmpty()) {
            val muteAll = chats.any { !it.muted }
            DropdownMenuItem({ Text(if (muteAll) t("모두 알림 끄기", "Mute All") else t("모두 알림 켜기", "Unmute All")) }, leadingIcon = { Icon(Icons.Rounded.NotificationsOff, null) }, onClick = {
                onDismiss(); scope.launch { chats.forEach { if (muteAll) model.mute(it.id, null) else model.unmute(it.id) } }
            })
        }
        if (chats.any { it.unread > 0 || it.markedUnread }) DropdownMenuItem({ Text(t("모두 읽음으로 표시", "Mark all as read")) }, leadingIcon = { Icon(Icons.Rounded.DoneAll, null) }, onClick = {
            onDismiss(); scope.launch { chats.filter { it.unread > 0 || it.markedUnread }.forEach { model.markChatRead(it.id) } }
        })
        if (user != null) DropdownMenuItem({ Text(t("삭제", "Delete"), color = extra.danger) }, leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = extra.danger) }, onClick = {
            onDismiss(); scope.launch { model.deleteFolder(user.name); model.showFolder(null) }
        })
    }
}

/** 대화 설정 → 밀기: what swiping a chat left does. */
@Composable
internal fun SwipeSettingCard() {
    val look by Looks.state.collectAsState()
    CardGroup(title = t("대화 목록 밀기", "Chat list swipe gesture")) {
        app.tree.shared.Look.SWIPES.forEach { k ->
            Row(Modifier.fillMaxWidth().clickable { Looks.update { it.copy(swipeAction = k) } }.height(Dims.settingsRow).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(swipeIcon(k), null, tint = swipeColor(k), modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(18.dp))
                Text(swipeLabel(k), style = TgText.settingsTitle, modifier = Modifier.weight(1f))
                androidx.compose.material3.RadioButton(look.swipeAction == k, { Looks.update { it.copy(swipeAction = k) } })
            }
        }
    }
}
