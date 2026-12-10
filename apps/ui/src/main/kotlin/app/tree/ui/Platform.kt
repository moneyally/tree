package app.tree.ui

import androidx.compose.runtime.Composable
import app.tree.shared.qr.CodeKind

/**
 * What differs between the phone and the computer. The screens are the
 * same; these pieces are provided by each app.
 */
interface TreePlatform {
    /** Phone layout (bottom bar) or computer layout (side rail, two panes). */
    val isPhone: Boolean

    /** The encrypted profile file of this device. */
    val profilePath: String

    /** The server the app uses unless the person changes it under 고급. */
    val defaultServer: String

    /** The camera scanner (phone) or a paste field (computer) for a Tree code. */
    @Composable
    fun Scanner(kind: CodeKind, onClose: () -> Unit)

    /** Extra ways to open the profile (PIN, biometric) under the passphrase field. */
    @Composable
    fun UnlockOptions(onOpen: () -> Unit) {}

    /** App lock settings this platform supports (PIN, biometric). */
    @Composable
    fun AppLockSettings() {}

    /** Lets the person pick a file and sends it to `group`. */
    fun pickAndSend(group: String, kind: AttachKind)

    /** Lets the person pick a picture; gives its bytes and type. */
    fun pickImage(onPicked: (ByteArray, String) -> Unit)

    /** This device can tell where it is (asks for permission first). */
    val hasLocation: Boolean get() = false

    /** Where the device is now: latitude, longitude, accuracy in metres; null if unknown or refused. */
    fun currentLocation(onResult: (Triple<Double, Double, Int?>?) -> Unit) { onResult(null) }

    /** This device can record voice notes (asks for the microphone first). */
    val canRecord: Boolean get() = false

    /** Starts recording; `onStarted(false)` if the microphone is refused or busy. */
    fun startRecording(onStarted: (Boolean) -> Unit) { onStarted(false) }

    /** Stops; the note as WAV ([app.tree.shared.media.Wav]), or null when cancelled or empty. */
    fun stopRecording(cancel: Boolean): ByteArray? = null

    /** Plays a WAV note; `onDone` when it ends or is stopped. Only one plays at a time. */
    fun play(wav: ByteArray, onDone: () -> Unit) { onDone() }

    fun stopPlaying() {}

    /** Lets the person pick a picture to edit before sending: its pixels (at most 2560 px) and name. */
    fun pickPhotoToEdit(onPicked: (app.tree.shared.media.Raster, String) -> Unit) {}

    /**
     * Lets the person pick up to 10 pictures to send together (reference
     * gallery: several at once). Each with its pixels and, for "send as
     * file", the original file. One at a time where the platform cannot do more.
     */
    fun pickPhotos(onPicked: (List<PickedPhoto>) -> Unit) { pickPhotoToEdit { r, n -> onPicked(listOf(PickedPhoto(r, n))) } }

    /** This device has a camera the story camera can use (StoryRecorder). */
    val hasCamera: Boolean get() = false

    /** Takes one photo with the camera: its pixels, or null when cancelled or refused. */
    fun takePhoto(onTaken: (app.tree.shared.media.Raster?) -> Unit) { onTaken(null) }

    /** Pixels as something Compose can draw. */
    fun rasterBitmap(r: app.tree.shared.media.Raster): androidx.compose.ui.graphics.ImageBitmap? = null

    /** A JPEG of the pixels, without any metadata. */
    fun encodeJpeg(r: app.tree.shared.media.Raster, quality: Float): ByteArray? = null

    /** Draws an editor text operation (platform fonts). */
    val textPainter: app.tree.shared.media.TextPainter? get() = null

    /** Writes a chat's export where the person chooses (or the app's documents); a line saying where, or null. */
    suspend fun exportChat(model: app.tree.shared.AppModel, group: String, title: String): String? = null

    /** Lets the person choose where to save a received file. */
    fun saveAs(msgId: String, name: String)

    /**
     * A picture (JPEG/PNG/WebP) as something Compose can draw, scaled down to
     * at most [maxPx] on its longer side (0: as it is); null if unreadable.
     */
    fun decodeImage(bytes: ByteArray, maxPx: Int = 0): androidx.compose.ui.graphics.ImageBitmap?

    /** Copies text to the clipboard. */
    fun copy(text: String)

    /**
     * Ambient light 0..1 for adaptive night mode (reference Theme: the light
     * sensor, lastBrightnessValue); null where the device has no sensor.
     */
    val ambientLight: kotlinx.coroutines.flow.StateFlow<Float?>? get() = null

    /** The system's passkey manager; null where there is none (the Passkeys row is then hidden, as in the reference). */
    val passkeyProvider: app.tree.shared.PasskeyProvider? get() = null

    /** The app's font; null: the system's (Android, as the reference app). */
    val font: androidx.compose.ui.text.font.FontFamily? get() = null

    /**
     * The mini app's page (BOTFATHER_SPEC 3, 7.2): the platform's WebView,
     * isolated per bot, https only, the bridge only for the top document of
     * the mini app's origin. [covered]: the app draws a dialog or menu over
     * it (a platform view may then show a still picture instead).
     */
    @androidx.compose.runtime.Composable
    fun MiniAppWebView(page: app.tree.shared.webapp.MiniAppPage, covered: Boolean, modifier: androidx.compose.ui.Modifier) { MiniAppUnavailable(modifier) }

    /** Haptics, sensors, biometrics, shortcuts and downloads for mini apps. */
    val miniAppDevice: app.tree.shared.webapp.MiniAppDevice get() = app.tree.shared.webapp.MiniAppDevice()

}

/** PHOTO_ONCE: a picture the receiver can open once (chat.view_once). */
/** MUSIC: an audio file (reference attach "Music"), sent as a file and shown with a music row. */
enum class AttachKind { PHOTO, PHOTO_ONCE, FILE, MUSIC }

/** Short Korean / English text by the app's language. */
fun t(ko: String, en: String): String = if (app.tree.shared.Strings.lang == app.tree.shared.Lang.KO) ko else en

/** A picture picked to send: its pixels (at most 2560 px), name, and the original file if kept. */
class PickedPhoto(
    val raster: app.tree.shared.media.Raster,
    val name: String,
    val original: ByteArray? = null,
    val originalName: String? = null,
    val originalMime: String? = null,
)
