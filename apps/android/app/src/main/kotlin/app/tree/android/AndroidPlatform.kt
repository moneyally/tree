package app.tree.android

import app.tree.shared.webapp.miniApps
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import app.tree.shared.AppModel
import app.tree.shared.exportChat
import app.tree.shared.qr.CodeKind
import app.tree.ui.AttachKind
import app.tree.ui.TreePlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/**
 * The phone's side of the shared screens: the camera scanner, system file
 * pickers, PIN and biometric unlock. The pickers are registered by
 * [Launchers], which the activity puts in its content once.
 */
// Mini apps' model: app.tree.shared.webapp.miniApps.
class AndroidPlatform(private val activity: ComponentActivity, private val model: AppModel, override val profilePath: String) : TreePlatform {
    override val isPhone = true
    override val defaultServer: String = BuildConfig.TREE_SERVER

    /** The bundled font (apps/ui/res/font). */
    // The system font, as the reference app uses (Roboto and the phone's Korean font).
    override val font: androidx.compose.ui.text.font.FontFamily? = null

    // Mini apps (AndroidMiniApp.kt).
    @androidx.compose.runtime.Composable
    override fun MiniAppWebView(page: app.tree.shared.webapp.MiniAppPage, covered: Boolean, modifier: androidx.compose.ui.Modifier) =
        AndroidMiniAppWebView(activity, page, modifier, setRunner = { r -> model.miniApps.runScript = r }, unavailable = { m -> app.tree.ui.MiniAppUnavailable(m) })

    override val miniAppDevice: app.tree.shared.webapp.MiniAppDevice by lazy { AndroidMiniAppDevice(activity) { done -> currentLocation(done) } }
    /** Passkeys through Credential Manager on Android 9+ (PrivacySettingsActivity.java:732: SDK 28+). */
    override val passkeyProvider: app.tree.shared.PasskeyProvider? =
        if (android.os.Build.VERSION.SDK_INT >= 28) AndroidPasskeys(activity) else null

    private var pickPhoto: ((String) -> Unit)? = null
    private var pickFile: ((String) -> Unit)? = null
    private var createDoc: ((String) -> Unit)? = null
    private var pendingGroup: String? = null
    private var pendingKind: AttachKind = AttachKind.FILE
    private var pendingImage: ((ByteArray, String) -> Unit)? = null
    private var pendingEdit: ((app.tree.shared.media.Raster, String) -> Unit)? = null
    private var pendingSave: String? = null
    private var askLocation: (() -> Unit)? = null
    private var askMic: (() -> Unit)? = null
    private var pendingMic: ((Boolean) -> Unit)? = null
    private var pendingLocation: ((Triple<Double, Double, Int?>?) -> Unit)? = null
    // Story camera (StoryRecorder): the system camera's preview picture.
    private var shoot: (() -> Unit)? = null
    private var pendingShot: ((app.tree.shared.media.Raster?) -> Unit)? = null

    /** Registers the system pickers; call once inside the activity's content. */
    @Composable
    fun Launchers() {
        val open = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) picked(uri) }
        val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
            val id = pendingSave
            pendingSave = null
            if (uri != null && id != null) activity.lifecycleScopeLaunch {
                val bytes = model.fileBytes(id) ?: return@lifecycleScopeLaunch
                withContext(Dispatchers.IO) { activity.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } }
                model.notice(app.tree.ui.t("저장했어요", "Saved"))
            }
        }
        val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
            val cb = pendingLocation
            pendingLocation = null
            if (cb != null) { if (granted.values.any { it }) locate(cb) else cb(null) }
        }
        val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            val cb = pendingMic
            pendingMic = null
            cb?.invoke(ok && AndroidAudio.start())
        }
        val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bmp ->
            val cb = pendingShot
            pendingShot = null
            cb?.invoke(bmp?.let { toRaster(it) })
        }
        SideEffect {
            shoot = { camera.launch(null) }
            askMic = { mic.launch(android.Manifest.permission.RECORD_AUDIO) }
            askLocation = { perm.launch(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION)) }
            pickPhoto = { open.launch("image/*") }
            pickFile = { open.launch("*/*") }
            createDoc = { name -> save.launch(name) }
        }
    }

    private fun picked(uri: Uri) {
        val image = pendingImage
        val edit = pendingEdit
        pendingEdit = null
        val group = pendingGroup
        val kind = pendingKind
        pendingImage = null
        pendingGroup = null
        activity.lifecycleScopeLaunch {
            val r = activity.contentResolver
            val name = withContext(Dispatchers.IO) { displayName(uri) } ?: "file"
            val mime = r.getType(uri) ?: "application/octet-stream"
            val bytes = withContext(Dispatchers.IO) { r.openInputStream(uri)?.use { it.readBytes() } } ?: return@lifecycleScopeLaunch
            when {
                edit != null -> {
                    val r = withContext(Dispatchers.Default) { decode(bytes, 2560)?.let { bmp -> toRaster(bmp).also { bmp.recycle() } } }
                    if (r == null) model.notice(app.tree.ui.t("이 사진은 열 수 없어요", "Can't open this picture")) else edit(r, name.substringBeforeLast('.'))
                }
                image != null -> withContext(Dispatchers.Default) { reencode(bytes, 1024) }?.let { (jpeg, _) -> image(jpeg, "image/jpeg") }
                group == null -> {}
                kind != AttachKind.FILE && kind != AttachKind.MUSIC && mime.startsWith("image/") -> {
                    // Re-encoded here, so the original's metadata (place, camera) stays on the phone.
                    val out = withContext(Dispatchers.Default) { reencode(bytes, 2560) }
                    if (out == null) { if (kind == AttachKind.PHOTO) model.sendBytes(group, bytes, name, mime) }
                    else {
                        val (jpeg, bmp) = out
                        val once = kind == AttachKind.PHOTO_ONCE
                        // A view-once picture carries no preview: nothing to see before it is opened.
                        val thumb = if (once) null else withContext(Dispatchers.Default) { thumbnail(bmp) }
                        model.sendMedia(group, jpeg, name.substringBeforeLast('.') + ".jpg", "image/jpeg",
                            AppModel.picture(bmp.width, bmp.height, thumb).copy(viewOnce = once))
                        bmp.recycle()
                    }
                }
                else -> model.sendBytes(group, bytes, name, mime)
            }
        }
    }

    private fun displayName(uri: Uri): String? =
        activity.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }

    /** The picture at most [maxSide] px, as a fresh JPEG without metadata; the bitmap is the caller's to recycle. */
    private fun reencode(bytes: ByteArray, maxSide: Int): Pair<ByteArray, Bitmap>? {
        val bmp = decode(bytes, maxSide) ?: return null
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 86, out)
        return out.toByteArray() to bmp
    }

    /** The preview sent with a picture: at most 320 px and 32 KiB. */
    private fun thumbnail(bmp: Bitmap): ByteArray {
        var side = 320
        while (true) {
            val scale = side.toFloat() / maxOf(bmp.width, bmp.height)
            val small = if (scale < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt().coerceAtLeast(1), (bmp.height * scale).toInt().coerceAtLeast(1), true) else bmp
            for (q in listOf(70, 50, 30)) {
                val out = ByteArrayOutputStream()
                small.compress(Bitmap.CompressFormat.JPEG, q, out)
                if (out.size() <= 32 * 1024) {
                    if (small !== bmp) small.recycle()
                    return out.toByteArray()
                }
            }
            if (small !== bmp) small.recycle()
            side /= 2
        }
    }

    /** Decodes with the largest power-of-two step that keeps [maxSide], then scales the rest. */
    private fun decode(bytes: ByteArray, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        if (maxSide > 0) while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val longer = maxOf(bmp.width, bmp.height)
        if (maxSide <= 0 || longer <= maxSide) return bmp
        val s = maxSide.toFloat() / longer
        val scaled = Bitmap.createScaledBitmap(bmp, (bmp.width * s).toInt().coerceAtLeast(1), (bmp.height * s).toInt().coerceAtLeast(1), true)
        if (scaled !== bmp) bmp.recycle()
        return scaled
    }

    @Composable
    override fun Scanner(kind: CodeKind, onClose: () -> Unit) = ScanScreen(model, kind, onClose)

    @Composable
    override fun UnlockOptions(onOpen: () -> Unit) = app.tree.android.UnlockOptions(model, profilePath, onOpen)

    @Composable
    override fun AppLockSettings() {
        val state by model.state.collectAsState()
        Box(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) { app.tree.android.AppLockSettings(model, state, profilePath) }
    }

    override fun pickAndSend(group: String, kind: AttachKind) {
        pendingGroup = group
        pendingKind = kind
        (if (kind == AttachKind.FILE || kind == AttachKind.MUSIC) pickFile else pickPhoto)?.invoke("")
    }

    override fun pickImage(onPicked: (ByteArray, String) -> Unit) {
        pendingGroup = null
        pendingImage = onPicked
        pickPhoto?.invoke("")
    }

    override val hasCamera: Boolean get() = activity.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_CAMERA_ANY)

    override fun takePhoto(onTaken: (app.tree.shared.media.Raster?) -> Unit) {
        pendingShot = onTaken
        shoot?.invoke() ?: onTaken(null)
    }

    override fun pickPhotoToEdit(onPicked: (app.tree.shared.media.Raster, String) -> Unit) {
        pendingGroup = null
        pendingImage = null
        pendingEdit = onPicked
        pickPhoto?.invoke("")
    }

    private fun toRaster(b: Bitmap): app.tree.shared.media.Raster {
        val r = app.tree.shared.media.Raster(b.width, b.height)
        b.getPixels(r.pixels, 0, b.width, 0, 0, b.width, b.height)
        return r
    }

    private fun toBitmap(r: app.tree.shared.media.Raster): Bitmap = Bitmap.createBitmap(r.pixels, r.width, r.height, Bitmap.Config.ARGB_8888)

    override fun rasterBitmap(r: app.tree.shared.media.Raster): ImageBitmap = toBitmap(r).asImageBitmap()

    /** Android's encoder writes no EXIF; the edited pixels are all that leaves. */
    override fun encodeJpeg(r: app.tree.shared.media.Raster, quality: Float): ByteArray? {
        val b = toBitmap(r)
        val out = ByteArrayOutputStream()
        b.compress(Bitmap.CompressFormat.JPEG, (quality * 100).toInt().coerceIn(10, 100), out)
        b.recycle()
        return out.toByteArray()
    }

    override val textPainter = app.tree.shared.media.TextPainter { target, op ->
        val b = toBitmap(target).copy(Bitmap.Config.ARGB_8888, true)
        val c = android.graphics.Canvas(b)
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize = op.size
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        val base = op.y - p.ascent()
        p.style = android.graphics.Paint.Style.STROKE; p.strokeWidth = op.size / 10f; p.color = 0xA0000000.toInt()
        c.drawText(op.text, op.x.toFloat(), base, p)
        p.style = android.graphics.Paint.Style.FILL; p.color = op.argb
        c.drawText(op.text, op.x.toFloat(), base, p)
        b.getPixels(target.pixels, 0, b.width, 0, 0, b.width, b.height)
        b.recycle()
    }

    /** Into the app's own documents folder (no permission needed; the person can share it from a file manager). */
    override suspend fun exportChat(model: AppModel, group: String, title: String): String? {
        val dir = activity.getExternalFilesDir(android.os.Environment.DIRECTORY_DOCUMENTS) ?: activity.filesDir
        val safe = title.replace(Regex("[^\\p{L}\\p{N} _-]"), "").ifBlank { "chat" }
        val files = model.exportChat(group, java.io.File(dir, safe).path) ?: return null
        return files.joinToString("\n")
    }

    override fun saveAs(msgId: String, name: String) {
        pendingSave = msgId
        createDoc?.invoke(name)
    }

    override fun decodeImage(bytes: ByteArray, maxPx: Int): ImageBitmap? =
        runCatching { decode(bytes, maxPx)?.asImageBitmap() }.getOrNull()

    override val canRecord = true

    override fun startRecording(onStarted: (Boolean) -> Unit) {
        if (activity.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) onStarted(AndroidAudio.start())
        else { pendingMic = onStarted; askMic?.invoke() ?: onStarted(false) }
    }

    override fun stopRecording(cancel: Boolean): ByteArray? = AndroidAudio.stop(cancel)
    override fun play(wav: ByteArray, onDone: () -> Unit) = AndroidAudio.play(wav) { activity.runOnUiThread(onDone) }
    override fun stopPlaying() = AndroidAudio.stopPlaying()

    override val hasLocation = true

    override fun currentLocation(onResult: (Triple<Double, Double, Int?>?) -> Unit) {
        val granted = listOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION)
            .any { activity.checkSelfPermission(it) == android.content.pm.PackageManager.PERMISSION_GRANTED }
        if (granted) locate(onResult) else { pendingLocation = onResult; askLocation?.invoke() ?: onResult(null) }
    }

    /** One fix: the newest known one if it is recent, else a single new one (at most 20 s). */
    @android.annotation.SuppressLint("MissingPermission")
    private fun locate(onResult: (Triple<Double, Double, Int?>?) -> Unit) {
        val lm = activity.getSystemService(android.location.LocationManager::class.java) ?: return onResult(null)
        val providers = lm.getProviders(true).filter { it != android.location.LocationManager.PASSIVE_PROVIDER }
        if (providers.isEmpty()) return onResult(null)
        val recent = providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .filter { System.currentTimeMillis() - it.time < 2 * 60_000 }.minByOrNull { it.accuracy }
        if (recent != null) return onResult(Triple(recent.latitude, recent.longitude, recent.accuracy.toInt()))
        var done = false
        val listener = object : android.location.LocationListener {
            override fun onLocationChanged(l: android.location.Location) {
                if (done) return
                done = true
                lm.removeUpdates(this)
                onResult(Triple(l.latitude, l.longitude, l.accuracy.toInt()))
            }
            @Deprecated("old API") override fun onStatusChanged(p: String?, s: Int, e: android.os.Bundle?) {}
            override fun onProviderEnabled(p: String) {}
            override fun onProviderDisabled(p: String) {}
        }
        val provider = if (android.location.LocationManager.GPS_PROVIDER in providers) android.location.LocationManager.GPS_PROVIDER else providers.first()
        runCatching { lm.requestLocationUpdates(provider, 0L, 0f, listener, android.os.Looper.getMainLooper()) }.onFailure { done = true; onResult(null); return }
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ if (!done) { done = true; lm.removeUpdates(listener); onResult(null) } }, 20_000)
    }

    override fun copy(text: String) {
        activity.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Secretgram", text))
    }
}

private fun ComponentActivity.lifecycleScopeLaunch(block: suspend kotlinx.coroutines.CoroutineScope.() -> Unit) {
    lifecycleScope.launch(block = block)
}
