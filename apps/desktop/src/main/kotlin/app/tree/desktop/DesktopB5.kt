package app.tree.desktop

import app.tree.shared.AppModel
import app.tree.shared.LiteMode
import app.tree.shared.Notifies
import app.tree.shared.Notify
import app.tree.shared.ThisDevice
import kotlinx.coroutines.flow.combine
import java.io.File

/** What this computer is, for the Devices screen of the account's other devices. */
fun thisComputer(): ThisDevice {
    val os = System.getProperty("os.name") ?: ""
    val platform = when {
        os.startsWith("Windows", ignoreCase = true) -> "Windows"
        os.startsWith("Mac", ignoreCase = true) -> "macOS"
        os.startsWith("Linux", ignoreCase = true) -> "Linux"
        else -> os
    }
    val host = runCatching { java.net.InetAddress.getLocalHost().hostName }.getOrNull()?.takeIf { it.isNotBlank() && it != "localhost" }
    return ThisDevice(host ?: "$platform PC", platform, System.getProperty("os.version") ?: "", "Secretgram Desktop", "1.0.0")
}

/** The laptop battery (Linux: /sys/class/power_supply/BAT0/capacity and the like); null on mains or elsewhere. */
fun laptopBattery(): Int? = runCatching {
    File("/sys/class/power_supply").listFiles { f -> f.name.startsWith("BAT") }?.firstOrNull()?.resolve("capacity")?.readText()?.trim()?.toInt()
}.getOrNull()?.takeIf { it in 0..100 }

/**
 * Settings wave B5 on the computer: the device description, the battery for
 * Low power mode, notifications with their sound (a system beep for
 * "Default", none for "No sound"), and the badge on the taskbar icon where
 * the system has one. Runs while signed in.
 */
suspend fun desktopB5(model: AppModel) {
    model.sessions.thisDevice = thisComputer()
    LiteMode.battery = ::laptopBattery
    LiteMode.checkBattery()
    model.notifyOut = { out ->
        if (out.banner) model.notifier?.invoke(out.title, out.text)
        if (out.sound) runCatching { java.awt.Toolkit.getDefaultToolkit().beep() }
    }
    val bar = runCatching { java.awt.Taskbar.getTaskbar() }.getOrNull()?.takeIf { java.awt.Taskbar.isTaskbarSupported() && it.isSupported(java.awt.Taskbar.Feature.ICON_BADGE_NUMBER) }
    combine(model.state, Notifies.state) { s, p -> Notify.badge(p, s.chats) }.collect { n ->
        bar?.let { b -> runCatching { b.setIconBadge(if (n > 0) n.toString() else null) } }
        LiteMode.checkBattery()
    }
}
