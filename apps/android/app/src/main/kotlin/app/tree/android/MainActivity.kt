package app.tree.android

import app.tree.shared.webapp.miniApps
import android.Manifest
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.tree.ui.TreeNav
import app.tree.ui.TreeUi
import androidx.lifecycle.lifecycleScope
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import app.tree.shared.AppModel
import app.tree.shared.DeviceProtection
import app.tree.shared.UiState
import app.tree.shared.cameBack
import app.tree.shared.inFront
import app.tree.shared.wentAway
import kotlinx.coroutines.launch
import uniffi.tree_ffi.NetworkKind

class MainActivity : ComponentActivity() {
    private var pendingLink: String? = null
    private val app get() = application as TreeApplication
    private val model: AppModel get() = app.model
    private var inBackground = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingLink = intent?.dataString
        enableEdgeToEdge()
        setContent {
            // The selected account (Accounts.kt): a switch gives the screens another model and a fresh stack.
            val model by app.accounts.active.collectAsState()
            val profile = androidx.compose.runtime.remember(model) { app.accounts.pathOf(app.accounts.slotOf(model) ?: 0) }
            val platform = androidx.compose.runtime.remember(model) { AndroidPlatform(this, model, profile) }
            val nav = androidx.compose.runtime.remember(model) { TreeNav() }
            val state by model.state.collectAsState()
            // Screenshots and the recent-apps preview (APP_PROTOCOL.md 6.3).
            LaunchedEffect(state.screenshotBlocked, state.features) { applyWindow(state) }
            LaunchedEffect(state.signedIn) {
                if (state.signedIn) {
                    model.downloadDir = cacheDir.resolve("downloads")
                    // Devices screen: what this phone is (Sessions.kt).
                    model.sessions.thisDevice = app.tree.shared.ThisDevice(Build.MODEL ?: "Android", "Android", Build.VERSION.RELEASE ?: "", "Secretgram Android", "1.0.0")
                    // Power Saving → Low power mode reads the battery (LiteMode.kt).
                    app.tree.shared.LiteMode.battery = { (getSystemService(BATTERY_SERVICE) as? android.os.BatteryManager)?.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 } }
                    model.setNetwork(networkKind())
                    model.loadFeatures()
                    askForNotifications()
                    // Push wake-ups: the endpoint the distributor gave earlier, or ask now.
                    Push.endpoint(this@MainActivity)?.let { model.device.registerPushEndpoint(it) } ?: Push.register(this@MainActivity)
                    pendingLink?.let { link -> lifecycleScope.launch { if (link.startsWith("tree://app/")) model.miniApps.openLink(link) else model.joinLink(link) }; pendingLink = null }
                }
            }
            // An unlock method no longer chosen leaves no wrapped key behind.
            LaunchedEffect(state.signedIn, state.features) {
                if (state.signedIn && state.features.isNotEmpty()) {
                    val m = DeviceProtection.lockMethod(state.features)
                    if (m != "bio") BiometricUnlock.disable(profile)
                    if (m != "pin") DeviceSecret.forget(profile)
                }
            }
            // user.incognito_keyboard: every text field asks the keyboard not to learn.
            IncognitoKeyboard(DeviceProtection.incognitoKeyboard(state)) {
                platform.Launchers()
                // The system back button walks back through the app's screens.
                androidx.activity.compose.BackHandler(enabled = nav.canPop) { nav.pop() }
                androidx.compose.runtime.CompositionLocalProvider(app.tree.ui.LocalAccounts provides app.accounts) { TreeUi(model, platform, nav) }
            }
        }
    }

    /**
     * `chat.screenshot_block` (or the user's block of the open chat): the
     * secure flag while that chat is open. `user.app_switcher_blur`: no
     * content in the recent-apps view; on Android 13+ through the recents
     * snapshot switch, below that by the secure flag while in the background.
     */
    private fun applyWindow(state: UiState) {
        val w = DeviceProtection.androidWindow(state, inBackground, Build.VERSION.SDK_INT)
        if (w.secure) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!w.hideFromRecents)
    }

    private fun askForNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    /** Unmetered (Wi-Fi, wired) or metered (mobile) for user.auto_download. */
    private fun networkKind(): NetworkKind {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return NetworkKind.NONE
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return NetworkKind.NONE
        return if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)) NetworkKind.WIFI else NetworkKind.MOBILE
    }

    override fun onResume() {
        super.onResume()
        inBackground = false
        applyWindow(model.state.value)
        model.foreground = true
        lifecycleScope.launch { model.setNetwork(networkKind()); model.announceSeen() }
    }

    // Older Android takes the recent-apps snapshot when the app leaves the
    // foreground: the secure flag must be on by then.
    override fun onPause() {
        inBackground = true
        applyWindow(model.state.value)
        super.onPause()
    }

    // App lock: away for the Auto-lock time closes the profile when user.app_lock
    // is on (reference PasscodeActivity / LaunchActivity.java:8434-8438: a timer
    // while in the background, checked again on return).
    override fun onStop() {
        super.onStop()
        model.foreground = false
        model.wentAway()
        val s = app.tree.shared.AutoLock.state.value
        if (s > 0) lifecycleScope.launch { kotlinx.coroutines.delay(s * 1000L + 1000); model.cameBack() }
    }

    override fun onStart() {
        super.onStart()
        lifecycleScope.launch { model.cameBack(); model.inFront() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        pendingLink = intent.dataString
    }
}
