package app.tree.android

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import app.tree.shared.CallDevices
import uniffi.tree_ffi.CallPicture

/**
 * Call devices on Android (docs/PROTOCOL.md 8.18): the microphone through
 * `AudioRecord` with the VOICE_COMMUNICATION source and the platform's echo
 * canceller and noise suppressor, playback through `AudioTrack` with the
 * voice-call usage, earpiece / loudspeaker through `AudioManager`
 * (VoipAudioManager in the reference). Media itself (WebRTC, SFrame, Opus,
 * H.264) is the shared Rust engine, as on the desktop.
 *
 * The camera: Camera2, front camera by default ("Flip" switches), 320×240
 * YUV_420_888 frames from an ImageReader turned into RGBA for the engine.
 *
 * NOT COMPILED HERE: this container has no Android SDK.
 */
class AndroidCallDevices(private val context: Context) : CallDevices {
    private val rate = 48_000
    @Volatile private var running = false
    private var record: AudioRecord? = null
    private var track: AudioTrack? = null
    private var reader: Thread? = null
    private val audio get() = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    override val hasEarpiece: Boolean get() = true

    // --- camera (Camera2) ---
    private val camW = 320
    private val camH = 240
    private var camThread: android.os.HandlerThread? = null
    private var camera: android.hardware.camera2.CameraDevice? = null
    private var session: android.hardware.camera2.CameraCaptureSession? = null
    private var reader: android.media.ImageReader? = null
    @Volatile private var latest: CallPicture? = null
    @Volatile var front = true

    override val hasCamera: Boolean
        get() = context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_CAMERA_ANY)

    override fun cameraFrame(): CallPicture? {
        if (camera == null) openCamera()
        return latest
    }

    /** "Flip": the other camera. */
    override fun flipCamera() {
        front = !front
        closeCamera()
        openCamera()
    }

    @android.annotation.SuppressLint("MissingPermission") // CAMERA is asked before video starts
    private fun openCamera() {
        if (camThread != null) return
        val mgr = context.getSystemService(Context.CAMERA_SERVICE) as android.hardware.camera2.CameraManager
        val want = if (front) android.hardware.camera2.CameraCharacteristics.LENS_FACING_FRONT else android.hardware.camera2.CameraCharacteristics.LENS_FACING_BACK
        val id = mgr.cameraIdList.firstOrNull { mgr.getCameraCharacteristics(it).get(android.hardware.camera2.CameraCharacteristics.LENS_FACING) == want }
            ?: mgr.cameraIdList.firstOrNull() ?: return
        val t = android.os.HandlerThread("call-camera").apply { start() }
        camThread = t
        val handler = android.os.Handler(t.looper)
        val r = android.media.ImageReader.newInstance(camW, camH, android.graphics.ImageFormat.YUV_420_888, 2)
        reader = r
        r.setOnImageAvailableListener({ ir ->
            val img = ir.acquireLatestImage() ?: return@setOnImageAvailableListener
            try { latest = yuvToRgba(img) } finally { img.close() }
        }, handler)
        mgr.openCamera(id, object : android.hardware.camera2.CameraDevice.StateCallback() {
            override fun onOpened(device: android.hardware.camera2.CameraDevice) {
                camera = device
                val req = device.createCaptureRequest(android.hardware.camera2.CameraDevice.TEMPLATE_RECORD).apply { addTarget(r.surface) }
                @Suppress("DEPRECATION")
                device.createCaptureSession(listOf(r.surface), object : android.hardware.camera2.CameraCaptureSession.StateCallback() {
                    override fun onConfigured(s: android.hardware.camera2.CameraCaptureSession) {
                        session = s
                        s.setRepeatingRequest(req.build(), null, handler)
                    }
                    override fun onConfigureFailed(s: android.hardware.camera2.CameraCaptureSession) = closeCamera()
                }, handler)
            }
            override fun onDisconnected(device: android.hardware.camera2.CameraDevice) = closeCamera()
            override fun onError(device: android.hardware.camera2.CameraDevice, error: Int) = closeCamera()
        }, handler)
    }

    fun closeCamera() {
        runCatching { session?.close() }
        runCatching { camera?.close() }
        runCatching { reader?.close() }
        session = null; camera = null; reader = null; latest = null
        camThread?.quitSafely()
        camThread = null
    }

    /** YUV_420_888 (any row / pixel strides) to RGBA, BT.601. */
    private fun yuvToRgba(img: android.media.Image): CallPicture {
        val w = img.width and 1.inv()
        val h = img.height and 1.inv()
        val (y, u, v) = img.planes
        val out = ByteArray(w * h * 4)
        val yb = y.buffer; val ub = u.buffer; val vb = v.buffer
        for (row in 0 until h) for (col in 0 until w) {
            val yy = (yb.get(row * y.rowStride + col * y.pixelStride).toInt() and 0xFF) - 16
            val ci = (row / 2) * u.rowStride + (col / 2) * u.pixelStride
            val cu = (ub.get(ci).toInt() and 0xFF) - 128
            val cv = (vb.get((row / 2) * v.rowStride + (col / 2) * v.pixelStride).toInt() and 0xFF) - 128
            val c = 1.164f * yy
            val o = (row * w + col) * 4
            out[o] = (c + 1.596f * cv).toInt().coerceIn(0, 255).toByte()
            out[o + 1] = (c - 0.392f * cu - 0.813f * cv).toInt().coerceIn(0, 255).toByte()
            out[o + 2] = (c + 2.017f * cu).toInt().coerceIn(0, 255).toByte()
            out[o + 3] = -1
        }
        return CallPicture(w.toUInt(), h.toUInt(), out)
    }

    @android.annotation.SuppressLint("MissingPermission") // asked before the call screen opens
    override fun startAudio(onFrame: (ShortArray) -> Unit): Boolean {
        stopAudio()
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = runCatching {
            AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 960 * 2 * 4))
        }.getOrNull()?.takeIf { it.state == AudioRecord.STATE_INITIALIZED } ?: return false
        if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(rec.audioSessionId)?.enabled = true
        if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(rec.audioSessionId)?.enabled = true
        record = rec
        track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(960 * 2 * 6)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build().also { it.play() }
        running = true
        rec.startRecording()
        reader = Thread {
            val buf = ShortArray(960)
            while (running) {
                var off = 0
                while (off < buf.size && running) off += rec.read(buf, off, buf.size - off).coerceAtLeast(0)
                onFrame(buf.copyOf())
            }
        }.apply { name = "call-mic"; start() }
        return true
    }

    override fun stopAudio() {
        closeCamera()
        running = false
        record?.run { runCatching { stop() }; release() }
        record = null
        track?.run { runCatching { stop() }; release() }
        track = null
        audio.mode = AudioManager.MODE_NORMAL
        @Suppress("DEPRECATION")
        audio.isSpeakerphoneOn = false
    }

    override fun play(pcm: ShortArray, speaker: Boolean) {
        @Suppress("DEPRECATION")
        if (audio.isSpeakerphoneOn != speaker) audio.isSpeakerphoneOn = speaker
        track?.write(pcm, 0, pcm.size, AudioTrack.WRITE_NON_BLOCKING)
    }
}
