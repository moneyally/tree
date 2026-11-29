package app.tree.ui

import androidx.compose.runtime.Composable
import app.tree.shared.AppModel
import app.tree.shared.NotifyType
import app.tree.shared.UiState

/**
 * The settings pages of wave B5, reached as `Route.Settings(page)`:
 * `notifications`, `notify/<type>`, `notify-chat/<chat id>[?new]`, `data`,
 * `data/storage`, `data/usage`, `data/auto/<0|1|2>`, `data/gallery/<0|1|2>`,
 * `power`, `devices`.
 */
internal object B5Pages {
    fun handles(page: String): Boolean =
        page in setOf("notifications", "data", "power", "devices") || page.startsWith("notify/") || page.startsWith("notify-chat/") || page.startsWith("data/")

    @Composable
    fun Show(model: AppModel, nav: TreeNav, state: UiState, page: String) {
        when {
            page == "notifications" -> NotificationsPage(model, nav, state)
            page.startsWith("notify/") -> NotifyType.entries.firstOrNull { it.key == page.removePrefix("notify/") }?.let { NotifyTypePage(model, nav, state, it) }
            page.startsWith("notify-chat/") -> {
                val rest = page.removePrefix("notify-chat/")
                ChatNotifyPage(model, nav, state, rest.substringBefore('?'), adding = rest.endsWith("?new"))
            }
            page == "data" -> DataPage(model, nav, state)
            page == "data/storage" -> StoragePage(model, state)
            page == "data/usage" -> DataUsagePage()
            page.startsWith("data/auto/") -> page.removePrefix("data/auto/").toIntOrNull()?.coerceIn(0, 2)?.let { AutoDownloadPage(model, it) }
            page.startsWith("data/gallery/") -> page.removePrefix("data/gallery/").toIntOrNull()?.coerceIn(0, 2)?.let { SaveGalleryPage(it) }
            page == "power" -> LiteModePage()
            page == "devices" -> SessionsPage(model, nav, state)
        }
    }
}

/** Titles of the B5 pages (the reference's action bar titles). */
internal fun b5Title(p: String): String? = when {
    p == "notifications" -> t("알림과 소리", "Notifications and Sounds")
    p.startsWith("notify/") -> t("알림", "Notifications")
    p.startsWith("notify-chat/") -> if (p.endsWith("?new")) t("새 예외", "New Exception") else t("사용자 지정 알림", "Custom Notifications")
    p == "data/storage" -> t("저장 공간 사용량", "Storage Usage")
    p == "data/usage" -> t("데이터 사용량", "Data Usage")
    p == "data/auto/0" -> t("모바일 데이터에서", "On Mobile Data")
    p == "data/auto/1" -> t("와이파이에서", "On Wi-Fi")
    p == "data/auto/2" -> t("로밍 중에", "When Roaming")
    p == "data/gallery/0" -> t("개인 대화", "Private Chats")
    p == "data/gallery/1" -> t("그룹", "Groups")
    p == "data/gallery/2" -> t("채널", "Channels")
    p == "power" -> t("전력 사용", "Power Usage")
    else -> null
}
