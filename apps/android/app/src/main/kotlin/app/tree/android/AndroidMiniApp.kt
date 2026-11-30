package app.tree.android

import android.annotation.SuppressLint
import android.app.Activity
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.os.CancellationSignal
import android.os.Environment
import android.os.VibrationEffect
import android.os.Vibrator
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import app.tree.shared.webapp.MiniAppDevice
import app.tree.shared.webapp.MiniAppPage
import app.tree.shared.webapp.WebAppBridge
import app.tree.shared.webapp.WebAppNames
import java.security.MessageDigest

/**
 * The phone's mini app WebView (android.webkit.WebView with androidx.webkit),
 * as the reference's BotWebViewContainer: the bridge is a WebMessageListener
 * (`TelegramWebviewProxyMessage`) with a document-start shim, never
 * addJavascriptInterface (which cannot tell frames or origins apart,
 * BotWebViewContainer.java:523-541, 1450-1490), and fails closed where the
 * WebView lacks those features.
 *
 * Isolation (BOTFATHER_SPEC 7.2): https only (http to this machine for
 * development); no file or content access; no mixed content; one WebView
 * profile per bot where the WebView supports profiles (MULTI_PROFILE) so
 * cookies and storage stay apart; messages only from the top frame of the
 * mini app's origin; camera, microphone and geolocation of the page refused
 * (location goes through LocationManager and the app's own dialog); new
 * windows go to the browser.
 *
 * NOT COMPILED in the build container (no Android SDK): reviewed by hand.
 */
private const val SHIM =
    "window.${WebAppNames.PROXY}={postEvent:function(t,d){window.${WebAppNames.CHANNEL}.postMessage(JSON.stringify({eventType:t,eventData:d}));}};"

private fun bridgeScript(ctx: Context): String {
    val raw = WebAppBridge::class.java.getResourceAsStream("/webapp/bridge.js")?.readBytes()?.toString(Charsets.UTF_8) ?: ""
    return raw.replace("__COMPAT__", WebAppNames.COMPAT).replace("__VERSION__", WebAppNames.VERSION).replace("__PLATFORM__", "android")
}

private fun profileName(bot: String): String =
    "bot_" + MessageDigest.getInstance("SHA-256").digest(bot.toByteArray()).joinToString("") { "%02x".format(it) }.take(24)

@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility", "RequiresFeature")
private fun makeWebView(activity: Activity, page: MiniAppPage, openExternal: (String) -> Unit): WebView? {
    if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) || !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return null
    val origin = WebAppBridge.origin(page.url) ?: return null
    val wv = WebView(activity)
    if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
        val name = profileName(page.bot.account)
        ProfileStore.getInstance().getOrCreateProfile(name)
        WebViewCompat.setProfile(wv, name)
    }
    wv.settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        allowFileAccess = false
        allowContentAccess = false
        @Suppress("DEPRECATION") allowFileAccessFromFileURLs = false
        @Suppress("DEPRECATION") allowUniversalAccessFromFileURLs = false
        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        setSupportMultipleWindows(false)
        javaScriptCanOpenWindowsAutomatically = false
        safeBrowsingEnabled = true
        mediaPlaybackRequiresUserGesture = true
    }
    page.bridge.trustedOrigin = origin
    WebViewCompat.addWebMessageListener(wv, WebAppNames.CHANNEL, setOf(origin)) { view, message, sourceOrigin, isMainFrame, _ ->
        // Top frame only (7.2.3), and the document must still be the mini app's.
        if (isMainFrame) page.bridge.onMessage(WebAppBridge.origin(sourceOrigin.toString()), WebAppBridge.origin(view.url), message.data)
    }
    WebViewCompat.addDocumentStartJavaScript(wv, SHIM + bridgeScript(activity), setOf(origin))
    wv.webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val u = request.url.toString()
            if (WebAppBridge.allowedUrl(u)) return false
            if (u.startsWith("tree://") || u.startsWith("mailto:") || u.startsWith("tel:")) openExternal(u)
            return true
        }
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val s = request.url.scheme?.lowercase()
            return if (s == "file" || s == "content") WebResourceResponse("text/plain", "utf-8", 403, "Forbidden", emptyMap(), null) else null
        }
    }
    wv.webChromeClient = object : WebChromeClient() {
        override fun onPermissionRequest(request: PermissionRequest) = request.deny()
        override fun onGeolocationPermissionsShowPrompt(o: String?, callback: GeolocationPermissions.Callback) = callback.invoke(o, false, false)
        override fun onJsAlert(view: WebView?, url: String?, message: String?, result: android.webkit.JsResult): Boolean {
            result.confirm()
            page.bridge.postEvent("web_app_open_popup", app.tree.shared.webapp.MiniJson.write(mapOf("title" to "", "message" to (message ?: ""), "buttons" to listOf(mapOf("id" to "", "type" to "close")))))
            return true
        }
        override fun onJsConfirm(view: WebView?, url: String?, message: String?, result: android.webkit.JsResult): Boolean { result.cancel(); return true }
        override fun onJsPrompt(view: WebView?, url: String?, message: String?, defaultValue: String?, result: android.webkit.JsPromptResult): Boolean { result.cancel(); return true }
    }
    wv.setOnTouchListener { _, e -> if (e.action == android.view.MotionEvent.ACTION_DOWN) page.bridge.userGesture(); false }
    wv.addOnLayoutChangeListener { v, _, top, _, bottom, _, _, _, _ ->
        page.bridge.viewport((bottom - top) / v.resources.displayMetrics.density, true, page.bridge.ui.value.expanded)
    }
    if (WebAppBridge.allowedUrl(page.url)) wv.loadUrl(page.url)
    return wv
}

@Composable
fun AndroidMiniAppWebView(activity: Activity, page: MiniAppPage, modifier: Modifier, setRunner: ((String) -> Unit) -> Unit, unavailable: @Composable (Modifier) -> Unit) {
    val wv = remember(page.bot.account, page.url, page.reloads) { makeWebView(activity, page) { u -> runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) } } }
    if (wv == null) { unavailable(modifier); return }
    DisposableEffect(wv) {
        setRunner { js -> wv.post { wv.evaluateJavascript(js, null) } }
        onDispose { setRunner {}; wv.destroy() }
    }
    AndroidView(factory = { wv }, modifier = modifier)
}

/** Haptics (BotWebViewVibrationEffect), sensors (BotSensors), biometrics (BotBiometry), shortcuts, downloads. */
class AndroidMiniAppDevice(private val activity: Activity, private val locate: ((Triple<Double, Double, Int?>?) -> Unit) -> Unit) : MiniAppDevice() {
    override val platform: String = "android"
    private val sensors = activity.getSystemService(SensorManager::class.java)
    private val listeners = HashMap<String, SensorEventListener>()

    override fun haptic(type: String, style: String?) {
        if (android.os.Build.VERSION.SDK_INT < 29) return // predefined effects (API 29)
        val v = activity.getSystemService(Vibrator::class.java) ?: return
        val effect = when (type) {
            "impact" -> when (style) { "heavy", "rigid" -> VibrationEffect.EFFECT_HEAVY_CLICK; "light", "soft" -> VibrationEffect.EFFECT_TICK; else -> VibrationEffect.EFFECT_CLICK }
            "notification" -> if (style == "error") VibrationEffect.EFFECT_DOUBLE_CLICK else VibrationEffect.EFFECT_CLICK
            else -> VibrationEffect.EFFECT_TICK
        }
        runCatching { v.vibrate(VibrationEffect.createPredefined(effect)) }
    }

    override fun biometryType(): String? = if (android.os.Build.VERSION.SDK_INT >= 28 && BiometricUnlock.available(activity)) "finger" else null

    override fun biometryAuth(reason: String?, done: (Boolean) -> Unit) {
        if (android.os.Build.VERSION.SDK_INT < 28) { done(false); return }
        val p = BiometricPrompt.Builder(activity).setTitle(reason?.takeIf { it.isNotEmpty() } ?: activity.getString(android.R.string.ok))
            .setNegativeButton(activity.getString(android.R.string.cancel), activity.mainExecutor) { _, _ -> done(false) }.build()
        p.authenticate(CancellationSignal(), activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = done(true)
            override fun onAuthenticationError(code: Int, msg: CharSequence) = done(false)
        })
    }

    override fun startSensor(kind: String, refreshMs: Long, absolute: Boolean, out: (Map<String, Any?>) -> Unit): Boolean {
        val type = when (kind) {
            "accelerometer" -> Sensor.TYPE_ACCELEROMETER
            "gyroscope" -> Sensor.TYPE_GYROSCOPE
            else -> if (absolute) Sensor.TYPE_ROTATION_VECTOR else Sensor.TYPE_GAME_ROTATION_VECTOR
        }
        val sm = sensors ?: return false
        val s = sm.getDefaultSensor(type) ?: return false
        stopSensor(kind)
        var last = 0L
        val l = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val now = System.currentTimeMillis()
                if (now - last < refreshMs) return
                last = now
                out(when (kind) {
                    // BotSensors.java:281-283 (accelerometer negated), :326-328.
                    "accelerometer" -> mapOf("x" to -e.values[0], "y" to -e.values[1], "z" to -e.values[2])
                    "gyroscope" -> mapOf("x" to e.values[0], "y" to e.values[1], "z" to e.values[2])
                    else -> {
                        val r = FloatArray(9); val o = FloatArray(3)
                        SensorManager.getRotationMatrixFromVector(r, e.values); SensorManager.getOrientation(r, o)
                        mapOf("absolute" to absolute, "alpha" to -o[0], "beta" to -o[1], "gamma" to o[2]) // :384-387
                    }
                })
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        listeners[kind] = l
        return sm.registerListener(l, s, (refreshMs * 1000).toInt())
    }

    override fun stopSensor(kind: String): Boolean {
        val l = listeners.remove(kind) ?: return false
        sensors?.unregisterListener(l)
        return true
    }

    override fun homeScreenStatus(bot: String): String {
        val sm = activity.getSystemService(ShortcutManager::class.java) ?: return "unsupported"
        if (!sm.isRequestPinShortcutSupported) return "unsupported"
        return if (sm.pinnedShortcuts.any { it.id == "miniapp_$bot" }) "added" else "missed"
    }

    override fun addToHomeScreen(bot: String, name: String, link: String, done: (Boolean) -> Unit) {
        val sm = activity.getSystemService(ShortcutManager::class.java)
        if (sm == null || !sm.isRequestPinShortcutSupported) { done(false); return }
        val info = ShortcutInfo.Builder(activity, "miniapp_$bot").setShortLabel(name)
            .setIcon(Icon.createWithResource(activity, R.mipmap.ic_launcher))
            .setIntent(Intent(Intent.ACTION_VIEW, Uri.parse(link)).setPackage(activity.packageName)).build()
        done(runCatching { sm.requestPinShortcut(info, null) }.getOrDefault(false))
    }

    override fun download(url: String, fileName: String, done: (Boolean) -> Unit) {
        if (!url.startsWith("https://")) { done(false); return }
        val dm = activity.getSystemService(DownloadManager::class.java) ?: return done(false)
        val req = DownloadManager.Request(Uri.parse(url)).setTitle(fileName)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName.replace(Regex("[\\\\/:*?\"<>|]"), "_"))
        done(runCatching { dm.enqueue(req) }.isSuccess)
    }

    override fun hasLocation(): Boolean = true
    override fun location(done: (Triple<Double, Double, Int?>?) -> Unit) = locate(done)
}
