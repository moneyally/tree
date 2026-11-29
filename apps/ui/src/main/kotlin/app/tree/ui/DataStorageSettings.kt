package app.tree.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.Canvas
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material.icons.rounded.WebStories
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.tree.shared.AppModel
import app.tree.shared.DataPrefs
import app.tree.shared.DataRules
import app.tree.shared.DataStore
import app.tree.shared.DownloadPreset
import app.tree.shared.SaveGallery
import app.tree.shared.UiState
import app.tree.shared.applyAutoDownload
import app.tree.shared.applyKeepMedia
import app.tree.shared.cachedMediaInfo
import app.tree.shared.cleanStorage
import app.tree.shared.removeCachedMedia
import kotlinx.coroutines.launch
import uniffi.tree_ffi.CachedMediaInfo

// Data and Storage (DataSettingsActivity.updateRows:139-203), Storage Usage
// (CacheControlActivity), auto-download for one network
// (DataAutoDownloadActivity) and Save to Gallery for one kind of chat
// (SaveToGallerySettingsActivity).

private fun netTitle(n: Int) = when (n) {
    DataRules.NET_MOBILE -> t("모바일 데이터 사용 시", "When using mobile data")
    DataRules.NET_WIFI -> t("와이파이 연결 시", "When connected on Wi-Fi")
    else -> t("로밍 중일 때", "When roaming")
}

/** "Photos, Videos (10 MB), Files (1 MB)" or "No media" (DataSettingsActivity.java:818-858). */
private fun presetSummary(p: DownloadPreset): String {
    var photos = false; var videos = false; var files = false
    p.mask.forEach { m -> if (m and DataRules.PHOTO != 0) photos = true; if (m and DataRules.VIDEO != 0) videos = true; if (m and DataRules.DOCUMENT != 0) files = true }
    if (!p.enabled || !(photos || videos || files)) return t("미디어 없음", "No media")
    return listOfNotNull(
        if (photos) t("사진", "Photos") else null,
        if (videos) t("동영상", "Videos") + " (${Format.size(p.video)})" else null,
        if (files) t("파일", "Files") + " (${Format.size(p.document)})" else null,
    ).joinToString(", ")
}

private fun galleryTitle(i: Int) = when (i) { 0 -> t("개인 대화", "Private Chats"); 1 -> t("그룹", "Groups"); else -> t("채널", "Channels") }

/** "Photos, Videos (100 MB)" or "Off" (SaveToGallerySettingsHelper.createDescription). */
private fun gallerySummary(g: SaveGallery): String = if (!g.enabled) t("끔", "Off") else listOfNotNull(
    if (g.photo) t("사진", "Photos") else null,
    if (g.video) t("동영상", "Videos") + (if (g.limitVideo in 1 until 4L * 1000 * 1024 * 1024) " (${Format.size(g.limitVideo)})" else "") else null,
).joinToString(", ")

@Composable
internal fun DataPage(model: AppModel, nav: TreeNav, state: UiState) {
    val scope = rememberCoroutineScope()
    val d by DataStore.state.collectAsState()
    var usage by remember { mutableStateOf<Long?>(null) }
    var dialog by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { usage = model.cachedMediaInfo().sumOf { it.size.toLong() } }
    CardGroup(title = t("디스크와 네트워크 사용량", "Disk and network usage")) {
        // Tiles: storage 4F85F6→3568E8, data usage 55CA47→27B434 (DataSettingsActivity.java:666-683).
        SettingsRow(t("저장 공간 사용량", "Storage Usage"), null, Icons.Rounded.PieChart, TreeColors.TileIndigo, onClick = { nav.push(Route.Settings("data/storage")) },
            trailing = { usage?.takeIf { it > 0 }?.let { Text(Format.size(it), style = TgText.settingsTitle, color = MaterialTheme.colorScheme.primary) } })
        RowDivider()
        SettingsRow(t("데이터 사용량", "Data Usage"), null, Icons.Rounded.DataUsage, TreeColors.TileGreen, onClick = { nav.push(Route.Settings("data/usage")) })
    }
    CardGroup(title = t("미디어 자동 다운로드", "Automatic media download")) {
        listOf(DataRules.NET_MOBILE, DataRules.NET_WIFI, DataRules.NET_ROAMING).forEachIndexed { i, n ->
            if (i > 0) RowDivider(20.dp)
            val pr = d.preset(n)
            NotifyCheckRow(netTitle(n), presetSummary(pr), null, pr.enabled && pr.any, onOpen = { nav.push(Route.Settings("data/auto/$n")) }) { v ->
                DataStore.update { it.withPreset(n, pr.copy(enabled = v)) }
                scope.launch { model.applyAutoDownload() }
            }
        }
        if (!d.isDefaultDownload) {
            RowDivider(20.dp)
            SettingsRow(t("자동 다운로드 설정 초기화", "Reset Auto-Download Settings"), onClick = { dialog = "reset" })
        }
    }
    CardGroup(title = t("갤러리에 저장", "Save to Gallery")) {
        (0..2).forEach { i ->
            if (i > 0) RowDivider(20.dp)
            val g = d.gallery[i]
            NotifyCheckRow(galleryTitle(i), gallerySummary(g), null, g.enabled, onOpen = { nav.push(Route.Settings("data/gallery/$i")) }) { v ->
                DataStore.update { p -> p.copy(gallery = p.gallery.toMutableList().also { it[i] = if (v) g.copy(photo = true, video = true) else g.copy(photo = false, video = false) }) }
            }
        }
    }
    CardGroup(title = t("스트리밍", "Streaming")) {
        CheckRow(t("동영상·음악 스트리밍", "Stream Videos and Audio Files"), null, d.streaming) { v -> DataStore.update { it.copy(streaming = v) } }
    }
    CardGroup(title = t("통화", "Calls")) {
        ValueRow(t("통화할 때 데이터 적게 쓰기", "Use less data for calls"), lessDataLabel(d.lessDataCalls)) { dialog = "lessData" }
    }
    CardGroup(title = t("프록시", "Proxy")) {
        SettingsRow(t("프록시 설정", "Proxy Settings"), t("Secretgram 서버 하나만 써요 (준비 중)", "Secretgram uses its own server (not yet)"))
    }
    when (dialog) {
        "reset" -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(t("설정 초기화", "Reset settings")) },
            text = { Text(t("자동 다운로드 설정을 초기화할까요?", "Are you sure you want to reset auto-download settings?")) },
            confirmButton = { TextButton(onClick = { dialog = null; DataStore.update { it.copy(mobile = DataPrefs().mobile, wifi = DataPrefs().wifi, roaming = DataPrefs().roaming) }; scope.launch { model.applyAutoDownload() } }) { Text(t("초기화", "Reset"), color = extra.danger, fontWeight = FontWeight.Medium) } },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text(t("취소", "Cancel")) } },
        )
        // Order: Never, Only on mobile data... as listed (DataSettingsActivity.java:454-460), values 0, 1(mobile), 2(always), 3(roaming).
        "lessData" -> RadioDialog(t("통화할 때 데이터 적게 쓰기", "Use less data for calls"), listOf(0, 3, 1, 2).map(::lessDataLabel), listOf(0, 3, 1, 2).indexOf(d.lessDataCalls), { dialog = null }) { i -> DataStore.update { it.copy(lessDataCalls = listOf(0, 3, 1, 2)[i]) } }
    }
}

private fun lessDataLabel(v: Int) = when (v) { 1 -> t("모바일 데이터에서만", "Only on mobile data"); 2 -> t("항상", "Always"); 3 -> t("로밍 중일 때만", "Only while roaming"); else -> t("안 함", "Never") }

private fun keepLabel(v: Int) = when (v) {
    DataRules.KEEP_DAY -> t("1일", "1 day"); DataRules.KEEP_TWO_DAYS -> t("2일", "2 days"); DataRules.KEEP_WEEK -> t("1주", "1 week")
    DataRules.KEEP_MONTH -> t("1개월", "1 month"); else -> t("계속", "Forever")
}

private fun sectionName(s: DataRules.Section) = when (s) {
    DataRules.Section.PHOTOS -> t("사진", "Photos"); DataRules.Section.VIDEOS -> t("동영상", "Videos"); DataRules.Section.DOCUMENTS -> t("문서", "Documents")
    DataRules.Section.MUSIC -> t("음악", "Music"); DataRules.Section.VOICE -> t("음성 메시지", "Voice messages")
}

/** Chart colours: statisticChartLine_lightblue / blue / green / purple / lightgreen (ThemeColors.java:750-758; night.attheme:294-300). */
@Composable
private fun sectionColor(s: DataRules.Section): Color {
    val night = isDarkTheme
    return when (s) {
        DataRules.Section.PHOTOS -> Color(if (night) 0xFF3C78EC else 0xFF58A8ED)
        DataRules.Section.VIDEOS -> Color(if (night) 0xFF529FFF else 0xFF327FE5)
        DataRules.Section.DOCUMENTS -> Color(if (night) 0xFF3DC23F else 0xFF61C752)
        DataRules.Section.MUSIC -> Color(0xFF9F79E8)
        DataRules.Section.VOICE -> Color(0xFF8FCF39)
    }
}

/** Storage Usage (CacheControlActivity.updateRows:680-790). */
@Composable
internal fun StoragePage(model: AppModel, state: UiState) {
    val scope = rememberCoroutineScope()
    val d by DataStore.state.collectAsState()
    var files by remember { mutableStateOf<List<CachedMediaInfo>?>(null) }
    var picked by remember { mutableStateOf(DataRules.Section.entries.toSet()) }
    var confirm by remember { mutableStateOf(false) }
    var keepMenu by remember { mutableStateOf<Int?>(null) }
    var sizeChoice by remember { mutableStateOf(false) }
    suspend fun reload() { files = model.cachedMediaInfo() }
    LaunchedEffect(Unit) { reload() }
    val list = files
    val bySection = list.orEmpty().groupBy { DataRules.sectionOf(it) }.mapValues { (_, v) -> v.sumOf { it.size.toLong() } }.filterValues { it > 0 }
    val total = bySection.values.sum()
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(140.dp), contentAlignment = Alignment.Center) {
            val track = extra.divider
            val parts = DataRules.Section.entries.mapNotNull { s -> bySection[s]?.let { s to it } }.filter { it.first in picked }
            val colors = DataRules.Section.entries.associateWith { sectionColor(it) }
            Canvas(Modifier.size(140.dp)) {
                val stroke = Stroke(width = 18.dp.toPx())
                val inset = 9.dp.toPx()
                val sz = Size(size.width - 2 * inset, size.height - 2 * inset)
                val tl = androidx.compose.ui.geometry.Offset(inset, inset)
                drawArc(track, 0f, 360f, false, tl, sz, style = stroke)
                var start = -90f
                if (total > 0) parts.forEach { (s, v) -> val sweep = 360f * v / total; drawArc(colors.getValue(s), start, sweep, false, tl, sz, style = stroke); start += sweep }
            }
            Text(if (list == null) "…" else Format.size(total), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
        }
        Spacer(Modifier.height(10.dp))
        Text(t("저장 공간 사용량", "Storage Usage"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium)
        Text(
            if (list == null) t("캐시 크기를 계산하는 중…", "Calculating cache size...") else t("Secretgram이 기기 저장 공간을 ${Format.size(total)} 쓰고 있어요.", "Secretgram uses ${Format.size(total)} of your device storage."),
            style = TgText.settingsValue, color = extra.muted, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 30.dp, vertical = 4.dp),
        )
    }
    if (bySection.isNotEmpty()) {
        CardGroup {
            DataRules.Section.entries.filter { it in bySection }.sortedByDescending { bySection[it] }.forEachIndexed { i, s ->
                if (i > 0) RowDivider(20.dp)
                Row(Modifier.fillMaxWidth().clickable { picked = if (s in picked) picked - s else picked + s }.heightIn(min = 50.dp).padding(start = 8.dp, end = 21.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(s in picked, { picked = if (it) picked + s else picked - s }, colors = CheckboxDefaults.colors(checkedColor = sectionColor(s)))
                    Text(sectionName(s), style = TgText.settingsTitle, modifier = Modifier.weight(1f))
                    Text(if (total > 0) "${(100 * (bySection[s] ?: 0) / total)}%  " else "", style = TgText.settingsValue, color = extra.muted)
                    Text(Format.size(bySection[s] ?: 0), style = TgText.settingsTitle, color = MaterialTheme.colorScheme.primary)
                }
            }
            val chosen = bySection.filterKeys { it in picked }.values.sum()
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                PillButton(t("캐시 지우기", "Clear Cache") + if (chosen > 0) " ${Format.size(chosen)}" else "", { confirm = true }, enabled = chosen > 0, icon = Icons.Rounded.CleaningServices)
            }
        }
        Caption(t("모든 미디어는 서버에 남아 있는 동안 필요하면 다시 받을 수 있어요.", "All media can be downloaded again while the server keeps it."))
    }
    CardGroup(title = t("캐시된 미디어 자동 삭제", "Auto-remove cached media")) {
        // Tiles: CacheControlActivity.java:2632-2638.
        val rows = listOf(
            Triple(t("개인 대화", "Private Chats"), Icons.Rounded.Person, TreeColors.TileIndigo),
            Triple(t("그룹 대화", "Group Chats"), Icons.Rounded.Group, TreeColors.TileGreen),
            Triple(t("채널", "Channels"), Icons.Rounded.Campaign, TreeColors.TileAmber),
            Triple(t("스토리", "Stories"), Icons.Rounded.WebStories, TreeColors.TileRed),
        )
        rows.forEachIndexed { i, (name, icon, tile) ->
            if (i > 0) RowDivider()
            Box {
                SettingsRow(name, null, icon, tile, onClick = { keepMenu = i }, trailing = { Text(keepLabel(d.keepMedia[i]), style = TgText.settingsTitle, color = MaterialTheme.colorScheme.primary) })
                DropdownMenu(keepMenu == i, { keepMenu = null }) {
                    DataRules.KEEP.forEach { v ->
                        DropdownMenuItem({ Text(if (v == DataRules.KEEP_FOREVER) t("안 함", "Never") else keepLabel(v)) }, onClick = {
                            keepMenu = null
                            DataStore.update { p -> p.copy(keepMedia = p.keepMedia.toMutableList().also { it[i] = v }) }
                            scope.launch { model.applyKeepMedia(); reload() }
                        })
                    }
                }
            }
        }
    }
    Caption(t("이 기간 동안 열어 보지 않은 사진·동영상·파일은 저장 공간을 아끼려고 이 기기에서 지워요.", "Photos, videos and other files that you have not accessed during this period will be removed from this device to save disk space."))
    CardGroup(title = t("최대 캐시 크기", "Maximum cache size")) {
        val choices = DataRules.cacheChoices(deviceGb())
        StepSlider(choices.map { if (it == Int.MAX_VALUE) t("제한 없음", "No limit") else "$it GB" }, choices.indexOf(d.cacheLimitGb).let { if (it < 0) choices.lastIndex else it }) { i ->
            DataStore.update { it.copy(cacheLimitGb = choices[i]) }
            scope.launch { model.applyKeepMedia(); reload() }
        }
    }
    Caption(t("캐시가 이 크기를 넘으면 가장 오래된 미디어부터 이 기기에서 지워요.", "If your cache size exceeds this limit, the oldest media will be removed from the device."))
    // Secretgram's own: the engine's clean-up switch and "clean now" (user.storage_clean), kept from before.
    val f = state.features.firstOrNull { it.key == "user.storage_clean" }
    if (f != null) CardGroup(title = "Secretgram") {
        SwitchRow(t("저장 공간 자동 정리", "Auto clean storage"), t("오래된 받은 파일을 지워요", "Delete old downloads"), f.applied, Icons.Rounded.CleaningServices, TreeColors.TileOrange) { on -> scope.launch { model.setFeature(f.key, on) } }
        RowDivider()
        SettingsRow(t("지금 정리하기", "Clean up now"), t("오래된 받은 파일을 지워요", "Delete old downloads"), Icons.Rounded.CleaningServices, TreeColors.TileOrange, onClick = {
            scope.launch { model.cleanStorage()?.let { model.notice(t("정리했어요", "Cleaned up")) }; reload() }
        })
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(t("캐시 지우기", "Clear Cache")) },
        text = { Text(t("고른 미디어를 이 기기에서 지울까요? 서버에 남아 있는 동안 다시 받을 수 있어요.", "Remove the chosen media from this device? You can download it again while the server keeps it.")) },
        confirmButton = {
            TextButton(onClick = {
                confirm = false
                scope.launch {
                    val paths = list.orEmpty().filter { DataRules.sectionOf(it) in picked }.map { it.path }
                    model.removeCachedMedia(paths)?.let { r -> model.notice(t("기기에서 ${Format.size(r.bytes.toLong())}를 비웠어요!", "${Format.size(r.bytes.toLong())} freed on your device!")) }
                    reload()
                }
            }) { Text(t("지우기", "Clear"), color = extra.danger, fontWeight = FontWeight.Medium) }
        },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(t("취소", "Cancel")) } },
    )
}

/** The device's total size in GB (decides the cache size choices). */
private fun deviceGb(): Float = runCatching { java.io.File(System.getProperty("user.home") ?: "/").totalSpace / 1024f / 1024f / 1000f }.getOrDefault(64f)

/** SlideChooseView: a slider with labelled stops. */
@Composable
internal fun StepSlider(labels: List<String>, index: Int, onPick: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 21.dp, vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            labels.forEachIndexed { i, l -> Text(l, style = TgText.settingsValue, color = if (i == index) MaterialTheme.colorScheme.primary else extra.muted) }
        }
        Slider(index.toFloat(), { v -> val i = Math.round(v); if (i != index) onPick(i) }, valueRange = 0f..(labels.size - 1).coerceAtLeast(1).toFloat(), steps = (labels.size - 2).coerceAtLeast(0),
            colors = SliderDefaults.colors(thumbColor = MaterialTheme.colorScheme.primary, activeTrackColor = MaterialTheme.colorScheme.primary))
    }
}

/** Auto-download on one network (DataAutoDownloadActivity.updateRows:632-656). */
@Composable
internal fun AutoDownloadPage(model: AppModel, network: Int) {
    val scope = rememberCoroutineScope()
    val d by DataStore.state.collectAsState()
    val pr = d.preset(network)
    var editing by remember { mutableStateOf<Int?>(null) }
    fun save(p: DownloadPreset) { DataStore.update { it.withPreset(network, p) }; scope.launch { model.applyAutoDownload() } }
    CardGroup {
        CheckRow(t("미디어 자동 다운로드", "Auto-Download Media"), null, pr.enabled) { v -> save(pr.copy(enabled = v)) }
    }
    if (!pr.enabled) {
        Caption(when (network) {
            DataRules.NET_MOBILE -> t("모바일 데이터에서 미디어를 자동으로 받으려면 켜세요.", "Turn this ON if you want media to be automatically downloaded on mobile data.")
            DataRules.NET_WIFI -> t("와이파이에서 미디어를 자동으로 받으려면 켜세요.", "Turn this ON if you want media to be automatically downloaded on Wi-Fi.")
            else -> t("로밍 중에 미디어를 자동으로 받으려면 켜세요.", "Turn this ON if you want media to be automatically downloaded when roaming.")
        })
        return
    }
    CardGroup(title = t("데이터 사용량", "Data usage")) {
        // Low / Medium / High, and Custom when the preset is none of them (DataAutoDownloadActivity.java:905-920).
        val idx = DownloadPreset.PRESETS.indexOfFirst { it.sameAs(pr) }
        val labels = listOf(t("낮음", "Low"), t("보통", "Medium"), t("높음", "High")) + if (idx < 0) listOf(t("사용자 지정", "Custom")) else emptyList()
        StepSlider(labels, if (idx < 0) 3 else idx) { i -> if (i < 3) save(DownloadPreset.PRESETS[i].copy(enabled = true)) }
    }
    CardGroup(title = t("미디어 종류", "Types of media")) {
        listOf(DataRules.PHOTO to t("사진", "Photos"), DataRules.VIDEO to t("동영상", "Videos"), DataRules.DOCUMENT to t("파일", "Files")).forEachIndexed { i, (type, name) ->
            if (i > 0) RowDivider(20.dp)
            val kinds = (0..3).filter { pr.mask[it] and type != 0 }
            val max = when (type) { DataRules.PHOTO -> pr.photo; DataRules.VIDEO -> pr.video; else -> pr.document }
            val who = kinds.joinToString(", ") { kindShort(it) }
            val value = when {
                kinds.isEmpty() -> t("끔", "Off")
                kinds.size == 4 -> if (type == DataRules.PHOTO) t("모든 대화에서 켬", "On in all chats") else t("모든 대화에서 ${Format.size(max)}까지", "Up to ${Format.size(max)} in all chats")
                type == DataRules.PHOTO -> t("$who 켬", "On for $who")
                else -> t("$who ${Format.size(max)}까지", "Up to ${Format.size(max)} for $who")
            }
            NotifyCheckRow(name, value, null, kinds.isNotEmpty(), onOpen = { editing = type }) { v ->
                save(pr.copy(mask = pr.mask.map { m -> if (v) m or type else m and type.inv() }))
            }
        }
        RowDivider(20.dp)
        CheckRow(t("스토리", "Stories"), if (pr.preloadStories) t("켬", "On") else t("끔", "Off"), pr.preloadStories) { v -> save(pr.copy(preloadStories = v)) }
    }
    Caption(t("음성 메시지는 아주 작아서 항상 자동으로 받아요.", "Voice messages are tiny, so they're always downloaded automatically."))
    Caption(t("Secretgram은 연락처와 내 기기에서 온 파일만 자동으로 받아요 (모르는 사람의 파일은 눌러야 받아요).", "Secretgram only downloads files from your contacts and your own devices by itself; a stranger's file waits for a tap."))
    editing?.let { type -> TypeDialog(pr, type, { editing = null }) { save(it) } }
}

private fun kindShort(k: Int) = when (k) { 0 -> t("연락처", "Contacts"); 1 -> t("개인 대화", "PM"); 2 -> t("그룹", "Groups"); else -> t("채널", "Channels") }

/** One type's sheet: kinds of chat, maximum size, preload (DataAutoDownloadActivity.java:318-520). */
@Composable
private fun TypeDialog(pr: DownloadPreset, type: Int, onDismiss: () -> Unit, onSave: (DownloadPreset) -> Unit) {
    var mask by remember { mutableStateOf(pr.mask) }
    var size by remember { mutableStateOf(when (type) { DataRules.PHOTO -> pr.photo; DataRules.VIDEO -> pr.video; else -> pr.document }) }
    var preload by remember { mutableStateOf(if (type == DataRules.VIDEO) pr.preloadVideo else pr.preloadMusic) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(when (type) { DataRules.PHOTO -> t("사진 자동 다운로드", "Auto-download photos"); DataRules.VIDEO -> t("동영상·GIF 자동 다운로드", "Auto-download videos and GIFs"); else -> t("파일·음악 자동 다운로드", "Auto-download files and music") }) },
        text = {
            Column {
                listOf(t("연락처", "Contacts"), t("개인 대화", "Private Chats"), t("그룹 대화", "Group Chats"), t("채널", "Channels")).forEachIndexed { k, name ->
                    Row(Modifier.fillMaxWidth().clickable { mask = mask.toMutableList().also { it[k] = it[k] xor type } }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(mask[k] and type != 0, { on -> mask = mask.toMutableList().also { it[k] = if (on) it[k] or type else it[k] and type.inv() } }, colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.primary))
                        Text(name, style = TgText.settingsTitle)
                    }
                }
                if (type != DataRules.PHOTO) {
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth()) {
                        Text(if (type == DataRules.VIDEO) t("최대 동영상 크기", "Maximum video size") else t("최대 파일 크기", "Maximum file size"), style = TgText.settingsTitle, modifier = Modifier.weight(1f))
                        Text(t("${Format.size(size)}까지", "up to ${Format.size(size)}"), style = TgText.settingsValue, color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(DataRules.sliderProgress(size), { size = DataRules.sliderSize(it) }, colors = SliderDefaults.colors(thumbColor = MaterialTheme.colorScheme.primary, activeTrackColor = MaterialTheme.colorScheme.primary))
                    Row(Modifier.fillMaxWidth().clickable { preload = !preload }, verticalAlignment = Alignment.CenterVertically) {
                        Text(if (type == DataRules.VIDEO) t("큰 동영상 미리 받기", "Preload larger videos") else t("다음 곡 미리 받기", "Preload next track"), style = TgText.settingsTitle, modifier = Modifier.weight(1f))
                        androidx.compose.material3.Switch(preload, { preload = it }, colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = MaterialTheme.colorScheme.primary))
                    }
                    Text(if (type == DataRules.VIDEO) t("${Format.size(size)}보다 큰 동영상은 앞부분(1~2MB)을 미리 받아 바로 틀어요.", "Preload the first few seconds (1-2 MB) of videos larger than ${Format.size(size)} for instant playback.")
                        else t("음악을 듣는 동안 다음 곡을 미리 받아요.", "Start downloading the next track while you are listening to an audio file."), style = TgText.settingsValue, color = extra.muted)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(when (type) {
                    DataRules.PHOTO -> pr.copy(mask = mask)
                    DataRules.VIDEO -> pr.copy(mask = mask, video = size, preloadVideo = preload)
                    else -> pr.copy(mask = mask, document = size, preloadMusic = preload)
                })
                onDismiss()
            }) { Text(t("저장", "Save"), fontWeight = FontWeight.Medium) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("취소", "Cancel")) } },
    )
}

/** Save to Gallery for private chats / groups / channels (SaveToGallerySettingsActivity.updateRows:313-362). */
@Composable
internal fun SaveGalleryPage(kind: Int) {
    val d by DataStore.state.collectAsState()
    val g = d.gallery[kind]
    fun save(n: SaveGallery) = DataStore.update { p -> p.copy(gallery = p.gallery.toMutableList().also { it[kind] = n }) }
    CardGroup(title = t("갤러리에 저장", "Save to gallery")) {
        CheckRow(t("사진", "Photos"), null, g.photo) { save(g.copy(photo = it)) }
        RowDivider(20.dp)
        CheckRow(t("동영상", "Videos"), null, g.video) { save(g.copy(video = it)) }
    }
    Caption(when (kind) {
        0 -> t("개인 대화의 새 미디어를 모두 갤러리에 자동으로 저장해요.", "Automatically save all new media from private chats to your phone's gallery.")
        1 -> t("그룹의 새 미디어를 모두 갤러리에 자동으로 저장해요.", "Automatically save all new media from groups to your phone's gallery.")
        else -> t("채널의 새 미디어를 모두 갤러리에 자동으로 저장해요.", "Automatically save all new media from channels to your phone's gallery.")
    })
    if (g.video) {
        CardGroup(title = t("최대 동영상 크기", "Maximum video size")) {
            // 512 KB … 100 MB over 70 % of the bar, then up to 4000 MB (SaveToGallerySettingsActivity.java:460-475).
            val max = 4L * 1000 * 1024 * 1024
            val ext = 100L * 1024 * 1024
            val progress = if (g.limitVideo > ext) 0.7f + 0.3f * (g.limitVideo - ext) / (max - ext) else 0.7f * (g.limitVideo - 512 * 1024f) / (ext - 512 * 1024f)
            Row(Modifier.fillMaxWidth().padding(horizontal = 21.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(Format.size(512 * 1024), style = TgText.settingsValue, color = extra.muted)
                Text(t("${Format.size(g.limitVideo)}까지", "up to ${Format.size(g.limitVideo)}"), style = TgText.settingsValue, color = MaterialTheme.colorScheme.primary)
                Text(Format.size(max), style = TgText.settingsValue, color = extra.muted)
            }
            Slider(progress.coerceIn(0f, 1f), { p ->
                val v = if (p > 0.7f) (ext + (max - ext) * ((p - 0.7f) / 0.3f)).toLong() else (512 * 1024 + (ext - 512 * 1024) * (p / 0.7f)).toLong()
                save(g.copy(limitVideo = v))
            }, modifier = Modifier.padding(horizontal = 12.dp), colors = SliderDefaults.colors(thumbColor = MaterialTheme.colorScheme.primary, activeTrackColor = MaterialTheme.colorScheme.primary))
        }
        Caption(when (kind) {
            0 -> t("개인 대화에서 고른 크기보다 작은 동영상은 모두 갤러리에 저장해요.", "All videos in private chats less than the selected size will be saved to your gallery.")
            1 -> t("그룹에서 고른 크기보다 작은 동영상은 모두 갤러리에 저장해요.", "All videos in groups less than the selected size will be saved to your gallery.")
            else -> t("채널에서 고른 크기보다 작은 동영상은 모두 갤러리에 저장해요.", "All videos in channels less than the selected size will be saved to your gallery.")
        })
    }
    Caption(t("갤러리 저장은 안드로이드에서 동작해요. PC에서는 설정만 저장돼요.", "Saving to the gallery works on Android; on a computer the choice is only kept."))
}

/** Data Usage (DataUsage2Activity): not counted yet. */
@Composable
internal fun DataUsagePage() {
    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(84.dp).clip(CircleShape).background(TreeColors.TileGreen.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
            androidx.compose.material3.Icon(Icons.Rounded.DataUsage, null, tint = TreeColors.TileGreen, modifier = Modifier.size(44.dp))
        }
        Spacer(Modifier.height(12.dp))
        Text(t("데이터 사용량", "Data Usage"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium)
        Text(t("망별(모바일·와이파이·로밍) 보내고 받은 양은 아직 세지 않아요.", "Sent and received bytes per network (mobile, Wi-Fi, roaming) are not counted yet."), style = TgText.settingsValue, color = extra.muted, textAlign = TextAlign.Center)
    }
}
