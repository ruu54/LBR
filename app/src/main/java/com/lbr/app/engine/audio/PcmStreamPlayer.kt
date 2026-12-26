package com.lbr.app.engine.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Streams 24 kHz mono 16-bit signed LE PCM (or stripped WAV payload) using navigation
 * speech audio attributes, supporting immediate abort on Bluetooth disconnect.
 */
class PcmStreamPlayer(
    private val sampleRateHz: Int = 24_000
) {
    private val aborted = AtomicBoolean(false)
    @Volatile
    private var track: AudioTrack? = null

    fun prepare() {
        aborted.set(false)
        val minBuffer = AudioTrack.getMinBufferSize(
            sampleRateHz,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()

        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(sampleRateHz)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()

        val audioTrack = AudioTrack.Builder()
            .setAudioAttributes(attributes)
            .setAudioFormat(format)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(minBuffer * 2)
            .build()

        track = audioTrack
        audioTrack.play()
    }

    fun writePcm(pcmBytes: ByteArray): Boolean {
        if (aborted.get() || pcmBytes.isEmpty()) return false
        val current = track ?: return false
        val written = current.write(pcmBytes, 0, pcmBytes.size)
        return written >= 0 && !aborted.get()
    }

    fun playWavBytes(wavBytes: ByteArray): Boolean {
        val pcmOffset = if (wavBytes.size > 44 &&
            wavBytes[0] == 'R'.code.toByte() &&
            wavBytes[1] == 'I'.code.toByte() &&
            wavBytes[2] == 'F'.code.toByte() &&
            wavBytes[3] == 'F'.code.toByte()
        ) {
            44
        } else {
            0
        }
        if (pcmOffset >= wavBytes.size) return false
        prepare()
        val ok = writePcm(wavBytes.copyOfRange(pcmOffset, wavBytes.size))
        release()
        return ok
    }

    fun abort() {
        aborted.set(true)
        track?.let {
            runCatching { it.pause() }
            runCatching { it.flush() }
            runCatching { it.stop() }
            runCatching { it.release() }
        }
        track = null
    }

    fun release() {
        track?.let {
            runCatching { it.stop() }
            runCatching { it.release() }
        }
        track = null
    }

    fun wasAborted(): Boolean = aborted.get()
}
