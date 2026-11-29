package app.tree.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.tree.shared.AppModel
import app.tree.shared.Chat
import app.tree.shared.UiState
import app.tree.shared.addTodoTasks
import app.tree.shared.createTodo
import app.tree.shared.markTodo
import app.tree.shared.sendContact
import kotlinx.coroutines.launch
import uniffi.tree_ffi.Message
import uniffi.tree_ffi.TodoInfo

/*
 * Chat-screen extras, as the reference app has them: quoting a part of a
 * message, the delete dialog with "also delete for", reporting with a
 * reason, who read a message, checklists and contact cards.
 */

/** Pick the part of [text] to quote: select it (all of it if nothing is selected). */
@Composable
internal fun QuoteDialog(text: String, onClose: () -> Unit, onQuote: (String) -> Unit) {
    var v by remember { mutableStateOf(TextFieldValue(text, TextRange(0, text.length))) }
    val part = v.text.substring(v.selection.min, v.selection.max).trim().ifEmpty { text.trim() }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(t("인용할 부분 고르기", "Select a quote")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // Read-only: only the selection changes.
                OutlinedTextField(v, { n -> v = n.copy(text = text) }, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp))
                Text(t("인용할 부분을 끌어서 고르세요.", "Drag to select the part to quote."), style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
        },
        confirmButton = { TextButton(onClick = { onQuote(part.take(1024)) }) { Text(t("인용", "Quote"), fontWeight = FontWeight.Medium) } },
        dismissButton = { TextButton(onClick = onClose) { Text(t("취소", "Cancel")) } },
    )
}

/**
 * The reference delete dialog: "Delete message", and for my own sent
 * message a box to also delete it for the others (on by default).
 */
@Composable
internal fun DeleteMessageDialog(mine: Boolean, sent: Boolean, others: String?, onClose: () -> Unit, onDelete: (forAll: Boolean) -> Unit) {
    var forAll by remember { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(t("메시지 삭제", "Delete message")) },
        text = {
            Column {
                Text(t("이 메시지를 삭제할까요?", "Are you sure you want to delete this message?"), style = MaterialTheme.typography.bodyMedium)
                if (mine && sent) Row(Modifier.padding(top = 8.dp).clip(RoundedCornerShape(8.dp)).clickable { forAll = !forAll }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(forAll, { forAll = it })
                    Text(others?.let { t("${it}에게서도 삭제", "Also delete for $it") } ?: t("모두에게서도 삭제", "Delete for everyone"), style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = { TextButton(onClick = { onDelete(mine && sent && forAll) }) { Text(t("삭제", "Delete"), color = extra.danger, fontWeight = FontWeight.Medium) } },
        dismissButton = { TextButton(onClick = onClose) { Text(t("취소", "Cancel")) } },
    )
}

/** Reasons as in the reference report sheet; the server gets the code. */
internal val REPORT_REASONS = listOf(
    "spam" to ("스팸" to "Spam"),
    "violence" to ("폭력" to "Violence"),
    "child_abuse" to ("아동 학대" to "Child Abuse"),
    "illegal_drugs" to ("불법 약물" to "Illegal Drugs"),
    "personal_details" to ("개인 정보 노출" to "Personal Details"),
    "pornography" to ("음란물" to "Pornography"),
    "other" to ("기타" to "Other"),
)

@Composable
internal fun ReportDialog(onClose: () -> Unit, onReport: (String) -> Unit) {
    var other by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(t("신고", "Report")) },
        text = {
            Column {
                if (other == null) REPORT_REASONS.forEach { (code, label) ->
                    Text(t(label.first, label.second), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                        .clickable { if (code == "other") other = "" else onReport(code) }.padding(vertical = 12.dp, horizontal = 6.dp))
                } else OutlinedTextField(other!!, { other = it.take(300) }, placeholder = { Text(t("설명", "Description")) }, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { if (other != null) TextButton(onClick = { onReport("other: " + other!!.trim()) }, enabled = other!!.isNotBlank()) { Text(t("신고", "Report"), color = extra.danger, fontWeight = FontWeight.Medium) } },
        dismissButton = { TextButton(onClick = onClose) { Text(t("취소", "Cancel")) } },
    )
}

/** Who read my message (their devices told this one; hidden for those who turned read receipts off). */
@Composable
internal fun ReadByDialog(model: AppModel, state: UiState, group: String, id: String, onClose: () -> Unit) {
    var who by remember { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(id) { who = model.readBy(group, id) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(t("읽은 사람", "Seen by")) },
        text = {
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                val list = who
                when {
                    list == null -> Text("…", color = extra.muted)
                    list.isEmpty() -> Text(t("아직 읽은 사람이 없어요", "Nobody has seen it yet"), color = extra.muted, style = MaterialTheme.typography.bodyMedium)
                    else -> list.forEach { m ->
                        val name = state.names[m] ?: state.members.firstOrNull { it.id == m }?.name ?: m.take(6)
                        Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Avatar(name, m, size = 36.dp)
                            Spacer(Modifier.width(12.dp))
                            Text(name, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(t("닫기", "Close")) } },
    )
}

// --- checklists ---

/** A new checklist: title, tasks, and what the others may do (reference "New Checklist"). */
@Composable
internal fun TodoDialog(model: AppModel, chat: Chat, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf("") }
    val tasks = remember { mutableStateListOf("") }
    var othersMark by remember { mutableStateOf(true) }
    var othersAdd by remember { mutableStateOf(true) }
    val ok = title.isNotBlank() && tasks.any { it.isNotBlank() }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(t("새 체크리스트", "New checklist")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it.take(200) }, placeholder = { Text(t("제목", "Title")) }, singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
                tasks.forEachIndexed { i, v ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(v, { tasks[i] = it.take(200) }, placeholder = { Text(t("할 일", "Task")) }, singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f))
                        if (tasks.size > 1) IconButton(onClick = { tasks.removeAt(i) }) { Icon(Icons.Rounded.Remove, t("빼기", "Remove"), tint = extra.muted) }
                    }
                }
                if (tasks.size < 30) TextButton(onClick = { tasks.add("") }) {
                    Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("할 일 추가", "Add a task"))
                }
                SwitchRow(t("다른 사람도 완료 표시", "Allow others to mark as done"), null, othersMark) { othersMark = it }
                SwitchRow(t("다른 사람도 할 일 추가", "Allow others to add tasks"), null, othersAdd) { othersAdd = it }
            }
        },
        confirmButton = { TextButton(onClick = { scope.launch { model.createTodo(chat.id, title, tasks, othersAdd, othersMark); onDone() } }, enabled = ok) { Text(t("보내기", "Send"), fontWeight = FontWeight.Medium) } },
        dismissButton = { TextButton(onClick = onDone) { Text(t("취소", "Cancel")) } },
    )
}

/** A checklist in its bubble: tick what is done, add tasks where allowed. */
@Composable
internal fun TodoContent(model: AppModel, state: UiState, group: String, todo: TodoInfo, textColor: Color, accent: Color) {
    val scope = rememberCoroutineScope()
    val me = model.session?.memberId()
    val mayMark = todo.creator == me || todo.othersMark
    val mayAdd = (todo.creator == me || todo.othersAdd) && todo.tasks.size < 30
    var adding by remember { mutableStateOf<String?>(null) }
    val done = todo.tasks.count { it.doneBy != null }
    Column(Modifier.width(260.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(todo.title, color = textColor, style = MaterialTheme.typography.titleSmall)
        Text(t("체크리스트 · ${todo.tasks.size}개 중 ${done}개 완료", "Checklist · $done of ${todo.tasks.size} done"), color = textColor.copy(alpha = 0.6f), style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.size(4.dp))
        todo.tasks.forEachIndexed { i, task ->
            val ticked = task.doneBy != null
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled = mayMark) { scope.launch { model.markTodo(group, todo.id, i, !ticked) } }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(if (ticked) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank, null, tint = if (ticked) accent else textColor.copy(alpha = 0.5f), modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(task.text, color = textColor, style = MaterialTheme.typography.bodyMedium, textDecoration = if (ticked) TextDecoration.LineThrough else null)
                    task.doneBy?.takeIf { state.members.size > 2 }?.let { by ->
                        Text(if (by == me) t("내가 완료", "Done by you") else t("${state.names[by] ?: by.take(6)} 완료", "Done by ${state.names[by] ?: by.take(6)}"), color = textColor.copy(alpha = 0.55f), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        if (mayAdd) {
            val a = adding
            if (a == null) Text(t("할 일 추가", "Add a task"), color = accent, style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { adding = "" }.padding(vertical = 6.dp))
            else Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(a, { adding = it.take(200) }, singleLine = true, placeholder = { Text(t("할 일", "Task")) }, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f))
                TextButton(onClick = { scope.launch { if (a.isNotBlank()) model.addTodoTasks(group, todo.id, listOf(a)); adding = null } }) { Text(t("추가", "Add")) }
            }
        }
    }
}

// --- contact cards ---

/** Share one of my contacts in the chat. */
@Composable
internal fun ContactPickDialog(model: AppModel, state: UiState, chat: Chat, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(t("연락처 보내기", "Share contact")) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                if (state.contacts.isEmpty()) Text(t("연락처가 없어요", "No contacts yet"), color = extra.muted)
                state.contacts.filter { !it.blocked }.forEach { c ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { scope.launch { model.sendContact(chat.id, c.account, c.name); onDone() } }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Avatar(c.name, c.account, size = 40.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(c.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDone) { Text(t("취소", "Cancel")) } },
    )
}

/** A contact card: avatar, the name the sender gave, and a button to message them. */
@Composable
internal fun ContactContent(model: AppModel, m: Message, textColor: Color, accent: Color) {
    val scope = rememberCoroutineScope()
    val name = m.text ?: t("연락처", "Contact")
    val account = m.contactAccount
    Column(Modifier.width(240.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(name, account ?: m.id, size = 44.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(name, color = textColor, style = TgText.dialogName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(t("연락처", "Contact"), color = textColor.copy(alpha = 0.6f), style = MaterialTheme.typography.bodySmall)
            }
        }
        if (account != null && account != model.state.value.account) {
            HorizontalDivider(Modifier.padding(top = 8.dp), color = textColor.copy(alpha = 0.12f))
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { scope.launch { model.chatWith(account) } }.padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                Text(t("메시지 보내기", "Message"), color = accent, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/** Quiz mode in the poll dialog: pick the right answer with the radio next to each option. */
@Composable
internal fun QuizRadio(selected: Boolean, onClick: () -> Unit) = RadioButton(selected, onClick)

/** Pick a chat to answer this message in (reference "Reply in Another Chat"). */
@Composable
internal fun ChatPickDialog(state: UiState, title: String, except: String, onClose: () -> Unit, onPick: (Chat) -> Unit) {
    val targets = state.chats.filter { it.status == "accepted" && it.id != except }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                targets.forEach { c ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onPick(c) }.padding(vertical = 8.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(c.title, c.peer ?: c.id, size = 40.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(c.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onClose) { Text(t("취소", "Cancel")) } },
    )
}

/** A reply to a message of another chat: name (and chat), and the copied text, above the answer. */
@Composable
internal fun ExtReplyQuote(x: uniffi.tree_ffi.ExtReplyInfo, mine: Boolean) {
    val accent = if (mine) extra.replyMineLine else MaterialTheme.colorScheme.primary
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.4f
    Row(Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 4.dp).clip(RoundedCornerShape(topStart = 5.dp, topEnd = 4.dp, bottomEnd = 4.dp, bottomStart = 5.dp))
        .background(accent.copy(alpha = if (mine && dark) 0.12f else 0.10f)).height(androidx.compose.foundation.layout.IntrinsicSize.Min)) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(accent))
        Column(Modifier.padding(start = 8.dp, end = 8.dp, top = 3.dp, bottom = 5.dp)) {
            Text(x.name + (x.chat?.let { " · $it" } ?: ""), color = if (mine) extra.replyMineName else accent, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(x.text, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 5, overflow = TextOverflow.Ellipsis, color = if (mine) extra.replyMineText else extra.replyTheirsText)
        }
    }
}
