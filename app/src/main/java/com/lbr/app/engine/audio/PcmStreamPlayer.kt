package com.lbr.app.engine.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.lbr.app.engine.diagnostics.AppDebugLogStore
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Streams 24 kHz mono 16-bit signed LE PCM (or stripped WAV payload) using navigation
 * speech audio attributes, supporting immediate thread-safe abort on disconnect/interrupt.
 */
class PcmStreamPlayer(
    private val sampleRateHz: Int = 24_000
) {
    private val aborted = AtomicBoolean(false)
    private val writeLock = Any()

    @Volatile
    private var track: AudioTrack? = null

    fun prepare(): Boolean = synchronized(writeLock) {
        track?.let {
            runCatching { it.stop() }
            runCatching { it.release() }
            track = null
        }
        aborted.set(false)

        val minBuffer = AudioTrack.getMinBufferSize(
            sampleRateHz,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuffer <= 0) {
            AppDebugLogStore.e("PcmPlayer", "AudioTrack.getMinBufferSize failed ($minBuffer) for ${sampleRateHz}Hz")
            return false
        }

        val audioTrack = runCatching {
            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()

            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRateHz)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()

            AudioTrack.Builder()
                .setAudioAttributes(attributes)
                .setAudioFormat(format)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(minBuffer.coerceAtLeast(4096) * 2)
                .build()
        }.getOrElse { err ->
            AppDebugLogStore.e("PcmPlayer", "Failed to create AudioTrack", err)
            return false
        }

        if (audioTrack.state != AudioTrack.STATE_INITIALIZED) {
            AppDebugLogStore.e("PcmPlayer", "AudioTrack not initialized (state=${audioTrack.state})")
            runCatching { audioTrack.release() }
            return false
        }

        val played = runCatching { audioTrack.play() }
        if (played.isFailure) {
            AppDebugLogStore.e("PcmPlayer", "AudioTrack.play() failed", played.exceptionOrNull())
            runCatching { audioTrack.release() }
            return false
        }

        track = audioTrack
        return true
    }

    fun writePcm(pcmBytes: ByteArray): Boolean {
        if (aborted.get() || pcmBytes.isEmpty()) return false
        return synchronized(writeLock) {
            if (aborted.get()) return@synchronized false
            val current = track ?: return@synchronized false
            if (current.state != AudioTrack.STATE_INITIALIZED) return@synchronized false
            val written = runCatching {
                current.write(pcmBytes, 0, pcmBytes.size)
            }.getOrElse { err ->
                AppDebugLogStore.e("PcmPlayer", "AudioTrack.write failed", err)
                return@synchronized false
            }
            if (written < 0) {
                AppDebugLogStore.w("PcmPlayer", "AudioTrack.write returned error code $written")
                false
            } else {
                !aborted.get()
            }
        }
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
        if (!prepare()) return false
        val ok = writePcm(wavBytes.copyOfRange(pcmOffset, wavBytes.size))
        release()
        return ok
    }

    fun abort() {
        aborted.set(true)
        // Unblock any concurrent blocking write() outside writeLock to prevent deadlocks.
        val active = track
        runCatching { active?.pause() }
        runCatching { active?.flush() }
        synchronized(writeLock) {
            track?.let {
                runCatching { it.stop() }
                runCatching { it.release() }
            }
            track = null
        }
    }

    fun release() {
        synchronized(writeLock) {
            track?.let {
                runCatching { it.stop() }
                runCatching { it.release() }
            }
            track = null
        }
    }

    fun wasAborted(): Boolean = aborted.get()
}
