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

/**
 * Call devices on Android (docs/PROTOCOL.md 8.17): the microphone through
 * `AudioRecord` with the VOICE_COMMUNICATION source and the platform's echo
 * canceller and noise suppressor, playback through `AudioTrack` with the
 * voice-call usage, earpiece / loudspeaker through `AudioManager`
 * (VoipAudioManager in the reference). Media itself (WebRTC, SFrame, Opus,
 * H.264) is the shared Rust engine, as on the desktop.
 *
 * NOT COMPILED HERE: this container has no Android SDK. The camera (Camera2
 * into RGBA frames) is not written yet; video falls back to the test
 * pattern, as on a desktop without a camera.
 */
class AndroidCallDevices(private val context: Context) : CallDevices {
    private val rate = 48_000
    @Volatile private var running = false
    private var record: AudioRecord? = null
    private var track: AudioTrack? = null
    private var reader: Thread? = null
    private val audio get() = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    override val hasEarpiece: Boolean get() = true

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
