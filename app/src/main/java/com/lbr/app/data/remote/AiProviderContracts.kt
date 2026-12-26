package com.lbr.app.data.remote

import com.lbr.app.domain.model.PromptPayload

/**
 * Provider-agnostic configuration so no model names are hardcoded in domain/UI layers.
 * Values below are proposed defaults subject to M0 live verification.
 */
data class ProviderConfig(
    val apiKey: String,
    val baseHttpUrl: String = "https://generativelanguage.googleapis.com",
    val baseWsUrl: String = "wss://generativelanguage.googleapis.com",
    val brainModel: String = "gemini-3.5-flash-lite",
    val ttsModel: String = "gemini-3.8-flash-lite-tts",
    val liveModel: String = "gemini-live-1",
    val voiceName: String = "Kore",
    val liveVoiceName: String = "Fola",
    val timeoutMs: Long = 12_000L
)

data class BrainScript(
    val spokenText: String,
    val style: String,
    val latencyMs: Long
)

data class WavSynthesisResult(
    val wavBytes: ByteArray,
    val latencyMs: Long
)

data class StreamSynthesisStats(
    val totalBytes: Int,
    val chunkCount: Int,
    val timeToFirstAudioMs: Long?,
    val totalLatencyMs: Long
)

data class LiveProbeResult(
    val connected: Boolean,
    val serverEvent: String,
    val latencyMs: Long
)

interface AiBrainProvider {
    suspend fun generateReminderScript(
        payload: PromptPayload,
        config: ProviderConfig
    ): Result<BrainScript>
}

interface TtsAudioProvider {
    suspend fun synthesizeEscapePlanWav(
        text: String,
        style: String,
        config: ProviderConfig
    ): Result<WavSynthesisResult>

    suspend fun streamPcm(
        text: String,
        style: String,
        config: ProviderConfig,
        onPcmChunk: (ByteArray) -> Unit
    ): Result<StreamSynthesisStats>
}

interface LiveVoiceProbe {
    suspend fun probeHandshake(config: ProviderConfig): Result<LiveProbeResult>
}
