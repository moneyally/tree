package app.tree.desktop

import app.tree.shared.CallDevices
import uniffi.tree_ffi.CallPicture
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.SourceDataLine
import javax.sound.sampled.TargetDataLine

/**
 * Call devices on a computer: the default microphone and speakers through
 * Java Sound (48 kHz mono, 20 ms frames), the screen through `java.awt.Robot`
 * for screen sharing. There is no camera API in the JDK: video uses the
 * test-pattern camera (a webcam needs a native capture library, not built
 * here). Without a microphone (servers, CI) a fake one sends silence so the
 * call still runs.
 */
class DesktopCallDevices : CallDevices {
    private val format = AudioFormat(48_000f, 16, 1, true, false)
    @Volatile private var mic: TargetDataLine? = null
    @Volatile private var running = false
    private var reader: Thread? = null
    private var out: SourceDataLine? = null

    override fun startAudio(onFrame: (ShortArray) -> Unit): Boolean {
        stopAudio()
        running = true
        val line = runCatching { AudioSystem.getTargetDataLine(format).also { it.open(format, 960 * 2 * 4); it.start() } }.getOrNull()
        mic = line
        reader = Thread {
            val bytes = ByteArray(960 * 2)
            while (running) {
                if (line != null) {
                    var off = 0
                    while (off < bytes.size && running) off += line.read(bytes, off, bytes.size - off).coerceAtLeast(0)
                } else {
                    Thread.sleep(20) // fake microphone: silence
                    bytes.fill(0)
                }
                val pcm = ShortArray(960) { i -> ((bytes[2 * i].toInt() and 0xFF) or (bytes[2 * i + 1].toInt() shl 8)).toShort() }
                onFrame(pcm)
            }
        }.apply { isDaemon = true; name = "call-mic"; start() }
        out = runCatching { AudioSystem.getSourceDataLine(format).also { it.open(format, 960 * 2 * 6); it.start() } }.getOrNull()
        return true
    }

    override fun stopAudio() {
        running = false
        mic?.run { stop(); close() }
        mic = null
        out?.run { stop(); close() }
        out = null
    }

    override fun play(pcm: ShortArray, speaker: Boolean) {
        val o = out ?: return
        val b = ByteArray(pcm.size * 2)
        for (i in pcm.indices) { b[2 * i] = pcm[i].toByte(); b[2 * i + 1] = (pcm[i].toInt() shr 8).toByte() }
        if (o.available() >= b.size) o.write(b, 0, b.size)
    }

    override fun screenFrame(): CallPicture? = runCatching {
        val screen = java.awt.Toolkit.getDefaultToolkit().screenSize
        val img = java.awt.Robot().createScreenCapture(java.awt.Rectangle(screen))
        // Scaled to 640 wide, even sizes for the encoder.
        val w = 640
        val h = (screen.height * w / screen.width.coerceAtLeast(1)) and 1.inv()
        val scaled = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB)
        scaled.createGraphics().apply { drawImage(img, 0, 0, w, h, null); dispose() }
        val rgba = ByteArray(w * h * 4)
        for (y in 0 until h) for (x in 0 until w) {
            val p = scaled.getRGB(x, y)
            val o = (y * w + x) * 4
            rgba[o] = (p shr 16).toByte(); rgba[o + 1] = (p shr 8).toByte(); rgba[o + 2] = p.toByte(); rgba[o + 3] = -1
        }
        CallPicture(w.toUInt(), h.toUInt(), rgba)
    }.getOrNull()
}
