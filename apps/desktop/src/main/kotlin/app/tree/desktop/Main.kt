package app.tree.desktop

import androidx.compose.ui.graphics.toAwtImage
import app.tree.ui.drawLogoMark
import androidx.compose.ui.graphics.drawscope.translate

import app.tree.shared.*

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application

fun main() = application {
    Window(
        onCloseRequest = ::exitApplication, title = Strings.t("app"), icon = AppIcon,
        state = androidx.compose.ui.window.rememberWindowState(width = 1180.dp, height = 800.dp),
    ) {
        val scope = rememberCoroutineScope()
        // Every account on this computer is its own encrypted profile and model (Accounts.kt);
        // the screens show the selected one, with a fresh screen stack after a switch.
        val accounts = remember { Accounts(scope, java.io.File(profilePath()).parentFile) { m -> m.notifier = ::notify; m.accountNotifier = ::notifyFor; m.calls.devices = DesktopCallDevices(); m.calls.recordDir = java.io.File(System.getProperty("user.home"), "Secretgram") } }
        val model by accounts.active.collectAsState()
        val state by model.state.collectAsState()
        // Out of screen captures where the system allows it
        // (user.pc_screen_security, or an open chat that blocks screenshots).
        val excluded = DeviceProtection.desktopCaptureExcluded(state)
        LaunchedEffect(excluded) { DesktopProtection.apply(window, excluded) }
        // App lock: away (no focus) for the Auto-lock time closes the profile
        // (reference PasscodeActivity, AndroidUtilities.java:3568; Sessions.kt AutoLock).
        val focused = LocalWindowInfo.current.isWindowFocused
        LaunchedEffect(focused) {
            model.foreground = focused
            if (focused) { model.cameBack(); model.inFront(); model.announceSeen() }
            if (!focused) {
                model.wentAway()
                val s = AutoLock.state.value
                if (s > 0) { delay(s * 1000L + 1000); model.cameBack() }
            }
        }
        val platform = remember(model) { DesktopPlatform(model, scope, accounts.pathOf(accounts.slotOf(model) ?: 0)) }
        val nav = remember(model) { app.tree.ui.TreeNav() }
        // Downloads and the network kind, once a profile is open.
        LaunchedEffect(model, state.signedIn) { if (state.signedIn) desktopMedia(model) }
        androidx.compose.runtime.CompositionLocalProvider(app.tree.ui.LocalAccounts provides accounts) {
            app.tree.ui.TreeUi(model, platform, nav)
        }
    }
}

/** A system notification through the tray, where the desktop has one. */
private val tray: java.awt.TrayIcon? by lazy {
    if (!java.awt.SystemTray.isSupported()) return@lazy null
    val img = appIconImage(16)
    runCatching { java.awt.TrayIcon(img, Strings.t("app")).also { java.awt.SystemTray.getSystemTray().add(it) } }.getOrNull()
}

/**
 * Shows what the model decided (DeviceSafety.notify): the chat's name, and
 * the text only where user.notification_content allows it.
 */
private fun notify(title: String, text: String?) {
    tray?.displayMessage(title, text ?: "", java.awt.TrayIcon.MessageType.NONE)
}

/** With several accounts open, the account's name before the text (NotificationsController.java:4341-4345 "Name・"). */
private fun notifyFor(title: String, text: String?, account: String?) =
    notify(title, if (account != null) "$account・${text ?: ""}" else text)

/** The app icon: the logo's mark on its tile, drawn once (window and tray). */
private object AppIcon : androidx.compose.ui.graphics.painter.Painter() {
    override val intrinsicSize = androidx.compose.ui.geometry.Size(256f, 256f)
    override fun androidx.compose.ui.graphics.drawscope.DrawScope.onDraw() {
        val w = size.minDimension
        drawRoundRect(
            androidx.compose.ui.graphics.Brush.linearGradient(listOf(androidx.compose.ui.graphics.Color(0xFF3D6BF0), androidx.compose.ui.graphics.Color(0xFF6A3FD3))),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.3f),
        )
        translate(w * 0.19f, w * 0.19f) { drawLogoMark(w * 0.62f, androidx.compose.ui.graphics.Color.White, androidx.compose.ui.graphics.Color(0xFF5458E0)) }
    }
}

private fun appIconImage(px: Int): java.awt.image.BufferedImage {
    val bmp = androidx.compose.ui.graphics.ImageBitmap(px, px)
    androidx.compose.ui.graphics.drawscope.CanvasDrawScope().draw(
        androidx.compose.ui.unit.Density(1f), androidx.compose.ui.unit.LayoutDirection.Ltr,
        androidx.compose.ui.graphics.Canvas(bmp), androidx.compose.ui.geometry.Size(px.toFloat(), px.toFloat()),
    ) { with(AppIcon) { draw(size) } }
    return bmp.toAwtImage()
}
