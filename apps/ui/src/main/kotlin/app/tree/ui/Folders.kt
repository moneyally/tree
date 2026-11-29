package app.tree.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PersonOff
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.SmartToy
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tree.shared.AppModel
import app.tree.shared.Looks
import app.tree.shared.UiState
import kotlinx.coroutines.launch
import uniffi.tree_ffi.FolderRules

/** The reference folder limit (dialogFiltersLimitDefault 10; premium 20 in the reference, one limit here). */
private const val FOLDER_LIMIT = 10

private fun noRules() = FolderRules(false, false, false, false, false, false, false, false, emptyList())

/** A folder's line under its name (FiltersSetupActivity.java:491-549): its chat types, exceptions, or "No Chats". */
internal fun folderSummary(r: FolderRules?, hand: Int): String {
    val r0 = r ?: noRules()
    val all = r0.contacts && r0.nonContacts && r0.groups && r0.channels && r0.bots
    val parts = if (all) listOf(t("모든 대화", "All Chats")) else listOfNotNull(
        t("연락처", "Contacts").takeIf { r0.contacts }, t("연락처 아님", "Non Contacts").takeIf { r0.nonContacts }, t("그룹", "Groups").takeIf { r0.groups },
        t("채널", "Channels").takeIf { r0.channels }, t("봇", "Bots").takeIf { r0.bots },
    )
    val ex = hand + r0.excluded.size
    val text = (parts + listOfNotNull(if (ex > 0) t("예외 ${ex}개", if (ex == 1) "1 exception" else "$ex exceptions") else null)).joinToString(", ")
    return text.ifEmpty { t("대화 없음", "No Chats") }
}

/**
 * 대화 폴더 (reference FiltersSetupActivity, rows at FiltersSetupActivity.java:656-691): the hint,
 * recommended folders, the folders (tap to edit, ⋮ Edit / Delete, reorder), Create New Folder,
 * Show Folder Tags. Secretgram's own folder switches follow below.
 */
@Composable
internal fun FiltersSetupPage(model: AppModel, nav: TreeNav, state: UiState, extraRows: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val look by Looks.state.collectAsState()
    val mine = state.folders.filter { it.kind == "user" }
    var rules by remember { mutableStateOf<Map<String, Pair<FolderRules?, Int>>>(emptyMap()) }
    LaunchedEffect(mine.map { it.name }, state.chats.size) {
        rules = mine.associate { f -> f.name to (model.folderRules(f.name) to model.folderHandChats(f.name).size) }
    }
    var deleting by remember { mutableStateOf<String?>(null) }
    // Hint: picture and CreateNewFilterInfo.
    Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(84.dp).clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Folder, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(44.dp))
        }
        Spacer(Modifier.height(12.dp))
        Text(t("대화를 묶어 폴더를 만들고 빠르게 오가세요.", "Create folders for different groups of chats and quickly switch between them."),
            textAlign = TextAlign.Center, fontSize = 14.sp, color = extra.muted)
    }
    // Recommended (the reference gets them from its server; here the two whose names it carries: Unread, Not Muted).
    val suggestions = listOf(
        t("안 읽음", "Unread") to FolderRules(true, true, true, true, true, false, true, false, emptyList()),
        t("알림 켠 대화", "Not Muted") to FolderRules(true, true, true, true, true, true, false, false, emptyList()),
    ).filter { (n, _) -> mine.none { it.name == n } }
    if (suggestions.isNotEmpty() && mine.size < FOLDER_LIMIT) CardGroup(title = t("추천 폴더", "Recommended Folders")) {
        suggestions.forEach { (n, r) ->
            SettingsRow(n, folderSummary(r, 0), trailing = {
                Box(Modifier.height(28.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.primary).clickable {
                    scope.launch { if (model.createFolder(n)) model.setFolderRules(n, r) }
                }.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) { Text(t("추가", "Add"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium) }
            })
        }
    }
    CardGroup(title = if (mine.isNotEmpty()) t("폴더", "Folders") else null) {
        mine.forEachIndexed { i, f ->
            var more by remember { mutableStateOf(false) }
            val (r, hand) = rules[f.name] ?: (null to 0)
            Box {
                SettingsRow(f.name, folderSummary(r, hand), Icons.Rounded.Folder, TreeColors.TileSky, onClick = { nav.push(Route.FolderEdit(f.name)) }, trailing = {
                    IconButton(onClick = { more = true }) { Icon(Icons.Rounded.MoreVert, t("더 보기", "More"), tint = extra.muted) }
                })
                DropdownMenu(more, { more = false }) {
                    val names = mine.map { it.name }
                    DropdownMenuItem({ Text(t("편집", "Edit")) }, leadingIcon = { Icon(Icons.Rounded.Edit, null) }, onClick = { more = false; nav.push(Route.FolderEdit(f.name)) })
                    if (i > 0) DropdownMenuItem({ Text(t("위로", "Move up")) }, onClick = { more = false; scope.launch { model.setFolderOrder(names.toMutableList().apply { removeAt(i); add(i - 1, f.name) }) } })
                    if (i < mine.lastIndex) DropdownMenuItem({ Text(t("아래로", "Move down")) }, onClick = { more = false; scope.launch { model.setFolderOrder(names.toMutableList().apply { removeAt(i); add(i + 1, f.name) }) } })
                    DropdownMenuItem({ Text(t("삭제", "Delete"), color = extra.danger) }, leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = extra.danger) }, onClick = { more = false; deleting = f.name })
                }
            }
        }
        if (mine.size < FOLDER_LIMIT) SettingsRow(t("새 폴더 만들기", "Create New Folder"), null, Icons.Rounded.Add, TreeColors.TileBlue, titleColor = MaterialTheme.colorScheme.primary, onClick = { nav.push(Route.FolderEdit("")) })
        else Caption(t("폴더는 ${FOLDER_LIMIT}개까지 만들 수 있어요.", "You can have up to $FOLDER_LIMIT folders."))
    }
    // Show Folder Tags (premium in the reference: FolderShowTagsInfoPremium).
    val premium = state.premium?.active == true
    CardGroup {
        SwitchRow(t("폴더 태그 보이기", "Show Folder Tags"), null, look.folderTags && premium) { on ->
            if (!premium) nav.push(Route.Settings("premium")) else Looks.update { it.copy(folderTags = on) }
        }
    }
    Caption(if (premium) t("대화 목록에서 대화마다 폴더 이름을 보여 줘요.", "Display folder names for each chat in the chat list.")
        else t("대화 목록에서 대화마다 폴더 이름을 보여 줘요. Secretgram Premium에서 쓸 수 있어요.", "Display folder names for each chat in the chat list. Available with Secretgram Premium."))
    extraRows()
    deleting?.let { n ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(t("폴더 삭제", "Delete Folder")) },
            text = { Text(t("이 폴더를 삭제할까요?", "Are you sure you want to delete this folder?")) },
            confirmButton = { TextButton(onClick = { deleting = null; scope.launch { model.deleteFolder(n); if (state.folder == n) model.showFolder(null) } }) { Text(t("삭제", "Delete"), color = extra.danger, fontWeight = FontWeight.Medium) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(t("취소", "Cancel")) } },
        )
    }
}

private data class ChatType(val key: String, val label: String, val icon: ImageVector, val tile: Color)

private fun includeTypes() = listOf(
    ChatType("contacts", t("연락처", "Contacts"), Icons.Rounded.Person, TreeColors.TileBlue),
    ChatType("non_contacts", t("연락처 아님", "Non Contacts"), Icons.Rounded.PersonOff, TreeColors.TileGreen),
    ChatType("groups", t("그룹", "Groups"), Icons.Rounded.Group, TreeColors.TileOrange),
    ChatType("channels", t("채널", "Channels"), Icons.Rounded.Campaign, TreeColors.TileTeal),
    ChatType("bots", t("봇", "Bots"), Icons.Rounded.SmartToy, TreeColors.TileViolet),
)

private fun excludeTypes() = listOf(
    ChatType("muted", t("알림 끔", "Muted"), Icons.Rounded.NotificationsOff, TreeColors.TileRed),
    ChatType("read", t("읽음", "Read"), Icons.Rounded.DoneAll, TreeColors.TileGreen),
    ChatType("archived", t("보관됨", "Archived"), Icons.Rounded.Archive, TreeColors.TileSky),
)

private fun FolderRules.has(k: String) = when (k) {
    "contacts" -> contacts; "non_contacts" -> nonContacts; "groups" -> groups; "channels" -> channels; "bots" -> bots
    "muted" -> excludeMuted; "read" -> excludeRead; "archived" -> excludeArchived; else -> false
}

private fun FolderRules.with(k: String, on: Boolean) = when (k) {
    "contacts" -> copy(contacts = on); "non_contacts" -> copy(nonContacts = on); "groups" -> copy(groups = on); "channels" -> copy(channels = on); "bots" -> copy(bots = on)
    "muted" -> copy(excludeMuted = on); "read" -> copy(excludeRead = on); "archived" -> copy(excludeArchived = on); else -> this
}

/**
 * The folder editor (reference FilterCreateActivity, rows at FilterCreateActivity.java:279-389):
 * name; Included Chats (Add Chats, chosen types, chats); Excluded Chats (Remove Chats, Muted /
 * Read / Archived, chats); folder colour; Delete Folder. [name] "" makes a new folder ("New Folder").
 */
@Composable
internal fun FolderEditScreen(model: AppModel, nav: TreeNav, state: UiState, name: String) {
    val scope = rememberCoroutineScope()
    val look by Looks.state.collectAsState()
    val isNew = name.isEmpty()
    var title by remember { mutableStateOf(name) }
    var rules by remember { mutableStateOf<FolderRules?>(if (isNew) noRules() else null) }
    var hand by remember { mutableStateOf<Set<String>>(emptySet()) }
    var handAtStart by remember { mutableStateOf<Set<String>>(emptySet()) }
    var color by remember { mutableStateOf(if (isNew) (0..6).random() else look.folderColors[name] ?: TreeColors.slot(name)) }
    var picking by remember { mutableStateOf<Boolean?>(null) }
    var deleting by remember { mutableStateOf(false) }
    LaunchedEffect(name) {
        if (!isNew) {
            rules = model.folderRules(name) ?: noRules()
            hand = model.folderHandChats(name).toSet(); handAtStart = hand
        }
    }
    val r = rules ?: return
    val chats = state.chats.filter { it.status == "accepted" && it.id != state.notes }
    fun save() = scope.launch {
        val n = title.trim()
        if (n.isEmpty()) return@launch
        if (isNew) { if (!model.createFolder(n)) return@launch }
        else if (n != name && !model.renameFolder(name, n)) return@launch
        model.setFolderRules(n, r)
        (hand - handAtStart).forEach { model.fileChat(n, it, true) }
        (handAtStart - hand).forEach { model.fileChat(n, it, false) }
        Looks.update { l -> l.copy(folderColors = l.folderColors - name + (n to color)) }
        nav.pop()
    }
    picking?.let { include ->
        ChatPicker(include, r, if (include) hand else r.excluded.toSet(), chats.map { it.id to it.title }, onClose = { picking = null }) { nr, ids ->
            if (include) { rules = nr.copy(excluded = nr.excluded - ids); hand = ids }
            else { rules = nr.copy(excluded = ids.toList()); hand = hand - ids }
            picking = null
        }
        return
    }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        BackHeader(if (isNew) t("새 폴더", "New Folder") else t("폴더 편집", "Edit folder"), { nav.pop() }) {
            TextButton(onClick = { save() }, enabled = title.isNotBlank()) { Text(if (isNew) t("만들기", "Create") else t("저장", "Save"), fontWeight = FontWeight.Medium) }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 30.dp)) {
            CardGroup(title = t("폴더 이름", "Folder name")) {
                OutlinedTextField(title, { title = it.take(12) }, singleLine = true, placeholder = { Text(t("폴더 이름", "Folder name")) }, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp))
            }
            CardGroup(title = t("포함할 대화", "Included Chats")) {
                SettingsRow(t("대화 추가", "Add Chats"), null, Icons.Rounded.Add, TreeColors.TileBlue, titleColor = MaterialTheme.colorScheme.primary, onClick = { picking = true })
                includeTypes().filter { r.has(it.key) }.forEach { ty -> TypeRow(ty) { rules = r.with(ty.key, false) } }
                chats.filter { it.id in hand }.forEach { c -> ChatPickRow(c.title, c.peer ?: c.id) { hand = hand - c.id } }
            }
            Caption(t("이 폴더에 보일 대화와 대화 종류를 골라요.", "Choose chats and types of chats that will appear in this folder."))
            CardGroup(title = t("제외할 대화", "Excluded Chats")) {
                SettingsRow(t("대화 빼기", "Remove Chats"), null, Icons.Rounded.Remove, TreeColors.TileRed, titleColor = MaterialTheme.colorScheme.primary, onClick = { picking = false })
                excludeTypes().filter { r.has(it.key) }.forEach { ty -> TypeRow(ty) { rules = r.with(ty.key, false) } }
                chats.filter { it.id in r.excluded }.forEach { c -> ChatPickRow(c.title, c.peer ?: c.id) { rules = r.copy(excluded = r.excluded - c.id) } }
            }
            Caption(t("이 폴더에 보이지 않을 대화와 대화 종류를 골라요.", "Choose chats and types of chats that will not appear in this folder."))
            // FolderTagColor: a preview tag, the seven name colours and No Tag.
            // VIEW_TYPE_HEADER_COLOR_PREVIEW: the header with the tag as it will look, then the colours.
            CardGroup {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(t("대화 목록의 폴더 색", "Folder color in chat list"), style = TgText.header, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                    val tagInk = if (color < 0) extra.muted else extra.names[color]
                    Box(Modifier.height(18.dp).clip(RoundedCornerShape(4.dp)).background(tagInk.copy(alpha = if (isDarkTheme) 0.2f else 0.1f)).padding(horizontal = 5.dp), contentAlignment = Alignment.Center) {
                        Text(if (color < 0) t("태그 없음", "No Tag") else title.ifBlank { t("폴더", "Folder") }.uppercase(), fontSize = 10.sp, fontWeight = FontWeight.Medium, color = tagInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    (0..6).forEach { i ->
                        Box(Modifier.size(32.dp).clip(CircleShape).background(extra.names[i]).clickable { color = i }, contentAlignment = Alignment.Center) {
                            if (color == i) Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                    }
                    Box(Modifier.size(32.dp).clip(CircleShape).background(extra.divider).clickable { color = -1 }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Close, t("태그 없음", "No Tag"), tint = if (color == -1) MaterialTheme.colorScheme.primary else extra.muted, modifier = Modifier.size(18.dp))
                    }
                }
            }
            Caption(t("이 폴더 태그의 색을 골라요.", "Choose a color for the tag of this folder."))
            if (!isNew) CardGroup {
                SettingsRow(t("폴더 삭제", "Delete Folder"), null, titleColor = extra.danger, onClick = { deleting = true })
            }
        }
    }
    if (deleting) AlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text(t("폴더 삭제", "Delete Folder")) },
        text = { Text(t("이 폴더를 삭제할까요?", "Are you sure you want to delete this folder?")) },
        confirmButton = { TextButton(onClick = { deleting = false; scope.launch { model.deleteFolder(name); if (state.folder == name) model.showFolder(null); nav.pop() } }) { Text(t("삭제", "Delete"), color = extra.danger, fontWeight = FontWeight.Medium) } },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text(t("취소", "Cancel")) } },
    )
}

@Composable
private fun TypeRow(ty: ChatType, onRemove: () -> Unit) {
    SettingsRow(ty.label, null, ty.icon, ty.tile, trailing = { IconButton(onClick = onRemove) { Icon(Icons.Rounded.Close, t("빼기", "Remove"), tint = extra.muted) } })
}

@Composable
private fun ChatPickRow(title: String, seed: String, onRemove: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(58.dp).padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(title, seed, 40.dp)
        Spacer(Modifier.width(14.dp))
        Text(title, style = TgText.dialogName, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        IconButton(onClick = onRemove) { Icon(Icons.Rounded.Close, t("빼기", "Remove"), tint = extra.muted) }
    }
}

/** Add / Remove Chats (reference UsersSelectActivity for folders): "Chat types" with checks, then "Chats". */
@Composable
private fun ChatPicker(include: Boolean, r: FolderRules, chosen: Set<String>, chats: List<Pair<String, String>>, onClose: () -> Unit, onDone: (FolderRules, Set<String>) -> Unit) {
    var rr by remember { mutableStateOf(r) }
    var picked by remember { mutableStateOf(chosen) }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        BackHeader(if (include) t("포함할 대화", "Included Chats") else t("제외할 대화", "Excluded Chats"), onClose) {
            TextButton(onClick = { onDone(rr, picked) }) { Text(t("완료", "Done"), fontWeight = FontWeight.Medium) }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 30.dp)) {
            CardGroup(title = t("대화 종류", "Chat types")) {
                (if (include) includeTypes() else excludeTypes()).forEach { ty ->
                    Row(Modifier.fillMaxWidth().clickable { rr = rr.with(ty.key, !rr.has(ty.key)) }.height(Dims.settingsRow).padding(start = 18.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconTile(ty.icon, ty.tile)
                        Spacer(Modifier.width(18.dp))
                        Text(ty.label, style = TgText.settingsTitle, modifier = Modifier.weight(1f))
                        Checkbox(rr.has(ty.key), { rr = rr.with(ty.key, it) })
                    }
                }
            }
            CardGroup(title = t("대화", "Chats")) {
                if (chats.isEmpty()) Caption(t("대화가 없어요", "No chats found"))
                chats.forEach { (id, title) ->
                    Row(Modifier.fillMaxWidth().clickable { picked = if (id in picked) picked - id else picked + id }.height(58.dp).padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(title, id, 40.dp)
                        Spacer(Modifier.width(14.dp))
                        Text(title, style = TgText.dialogName, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Checkbox(id in picked, { on -> picked = if (on) picked + id else picked - id })
                    }
                }
            }
        }
    }
}
