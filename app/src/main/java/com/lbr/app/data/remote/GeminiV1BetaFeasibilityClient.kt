package com.lbr.app.data.remote

import com.lbr.app.domain.model.PromptPayload
import com.lbr.app.engine.diagnostics.AppDebugLogStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.io.IOException
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * M0 feasibility adapter for candidate Gemini v1beta Interactions REST/SSE/WS endpoints.
 * Keeps API keys out of logs and supports injecting MockWebServer base URLs for unit testing.
 */
class GeminiV1BetaFeasibilityClient(
    private val baseClient: OkHttpClient = OkHttpClient()
) : AiBrainProvider, TtsAudioProvider, LiveVoiceProbe {

    private val json = Json { ignoreUnknownKeys = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private fun clientFor(timeoutMs: Long): OkHttpClient {
        return baseClient.newBuilder()
            .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMs * 3, TimeUnit.MILLISECONDS)
            .callTimeout(timeoutMs * 4, TimeUnit.MILLISECONDS)
            .build()
    }

    private fun sanitizeError(message: String?, apiKey: String): String {
        val raw = message.orEmpty()
        return if (apiKey.isNotBlank()) raw.replace(apiKey, "[REDACTED]") else raw
    }

    override suspend fun generateReminderScript(
        payload: PromptPayload,
        config: ProviderConfig
    ): Result<BrainScript> = withContext(Dispatchers.IO) {
        runCatching {
            val start = System.currentTimeMillis()
            val bodyJson = buildJsonObject {
                put("model", config.brainModel)
                put("system_instruction", payload.systemInstruction)
                put("store", false)
                put("input", "${payload.userPrompt}\nRespond ONLY as JSON with keys \"spoken_text\" and \"style\".")
                put(
                    "generation_config",
                    buildJsonObject {
                        put("max_output_tokens", 512)
                        if (!config.brainModel.contains("lite", ignoreCase = true)) {
                            put("thinking_level", "low")
                        }
                    }
                )
            }
            val request = Request.Builder()
                .url("${config.baseHttpUrl.trimEnd('/')}/v1beta/interactions")
                .header("x-goog-api-key", config.apiKey)
                .post(bodyJson.toString().toRequestBody(jsonMediaType))
                .build()

            clientFor(config.timeoutMs).newCall(request).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IOException("Brain HTTP ${resp.code}: ${sanitizeError(raw.take(200), config.apiKey)}")
                }
                val text = extractOutputText(raw)
                val cleaned = text.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
                val parsed = runCatching { json.parseToJsonElement(cleaned).jsonObject }.getOrNull()
                val spoken = parsed?.get("spoken_text")?.jsonPrimitive?.contentOrNull ?: text.trim()
                val style = parsed?.get("style")?.jsonPrimitive?.contentOrNull ?: "warm and casual"
                BrainScript(
                    spokenText = spoken,
                    style = style,
                    latencyMs = System.currentTimeMillis() - start
                )
            }
        }.onFailure { err ->
            AppDebugLogStore.w("GeminiApi", "Brain failed: ${sanitizeError(err.message, config.apiKey)}", err)
        }
    }

    override suspend fun synthesizeEscapePlanWav(
        text: String,
        style: String,
        config: ProviderConfig
    ): Result<WavSynthesisResult> = withContext(Dispatchers.IO) {
        runCatching {
            val start = System.currentTimeMillis()
            val bodyJson = buildTtsRequest(text, style, config, stream = false, mimeType = "audio/wav")
            val request = Request.Builder()
                .url("${config.baseHttpUrl.trimEnd('/')}/v1beta/interactions")
                .header("x-goog-api-key", config.apiKey)
                .post(bodyJson.toString().toRequestBody(jsonMediaType))
                .build()

            clientFor(config.timeoutMs).newCall(request).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IOException("TTS WAV HTTP ${resp.code}: ${sanitizeError(raw.take(200), config.apiKey)}")
                }
                val base64Audio = extractLastAudioBase64(raw)
                    ?: throw IOException("No audio block returned in TTS WAV response")
                val bytes = Base64.getDecoder().decode(base64Audio)
                WavSynthesisResult(
                    wavBytes = bytes,
                    latencyMs = System.currentTimeMillis() - start
                )
            }
        }.onFailure { err ->
            AppDebugLogStore.w("GeminiApi", "TTS WAV failed: ${sanitizeError(err.message, config.apiKey)}", err)
        }
    }

    override suspend fun streamPcm(
        text: String,
        style: String,
        config: ProviderConfig,
        onPcmChunk: (ByteArray) -> Unit
    ): Result<StreamSynthesisStats> = withContext(Dispatchers.IO) {
        runCatching {
            val start = System.currentTimeMillis()
            val bodyJson = buildTtsRequest(text, style, config, stream = true, mimeType = "audio/l16")
            val request = Request.Builder()
                .url("${config.baseHttpUrl.trimEnd('/')}/v1beta/interactions")
                .header("x-goog-api-key", config.apiKey)
                .header("Accept", "text/event-stream")
                .post(bodyJson.toString().toRequestBody(jsonMediaType))
                .build()

            clientFor(config.timeoutMs).newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val err = resp.body?.string().orEmpty().take(200)
                    throw IOException("TTS Stream HTTP ${resp.code}: ${sanitizeError(err, config.apiKey)}")
                }
                val source = resp.body?.source() ?: throw IOException("Empty streaming response body")
                var totalBytes = 0
                var chunkCount = 0
                var ttfa: Long? = null

                while (!source.exhausted()) {
                    val line = source.readUtf8Line() ?: break
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    if (data.isEmpty() || data == "[DONE]") continue
                    val chunkB64 = extractStreamAudioDelta(data) ?: continue
                    val pcm = Base64.getDecoder().decode(chunkB64)
                    if (pcm.isNotEmpty()) {
                        if (ttfa == null) ttfa = System.currentTimeMillis() - start
                        totalBytes += pcm.size
                        chunkCount += 1
                        onPcmChunk(pcm)
                    }
                }
                StreamSynthesisStats(
                    totalBytes = totalBytes,
                    chunkCount = chunkCount,
                    timeToFirstAudioMs = ttfa,
                    totalLatencyMs = System.currentTimeMillis() - start
                )
            }
        }.onFailure { err ->
            AppDebugLogStore.w("GeminiApi", "TTS stream failed: ${sanitizeError(err.message, config.apiKey)}", err)
        }
    }

    override suspend fun probeHandshake(config: ProviderConfig): Result<LiveProbeResult> = withContext(Dispatchers.IO) {
        runCatching {
            val start = System.currentTimeMillis()
            val deferred = CompletableDeferred<LiveProbeResult>()
            val wsUrl = "${config.baseWsUrl.trimEnd('/')}/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"
            val normalizedModel = if (config.liveModel.startsWith("models/")) {
                config.liveModel
            } else {
                "models/${config.liveModel}"
            }
            val request = Request.Builder()
                .url(wsUrl)
                .header("x-goog-api-key", config.apiKey)
                .build()

            fun handlePayload(webSocket: WebSocket, rawText: String) {
                if (deferred.isCompleted) return
                val obj = runCatching { json.parseToJsonElement(rawText).jsonObject }.getOrNull()
                when {
                    obj == null -> {
                        deferred.complete(
                            LiveProbeResult(
                                connected = true,
                                serverEvent = "message",
                                latencyMs = System.currentTimeMillis() - start
                            )
                        )
                    }
                    obj.containsKey("setupComplete") -> {
                        deferred.complete(
                            LiveProbeResult(
                                connected = true,
                                serverEvent = "setupComplete",
                                latencyMs = System.currentTimeMillis() - start
                            )
                        )
                    }
                    obj.containsKey("error") -> {
                        val errText = sanitizeError(obj["error"].toString().take(200), config.apiKey)
                        deferred.completeExceptionally(IOException("Live WS error: $errText"))
                    }
                    else -> {
                        val firstKey = obj.keys.firstOrNull() ?: "message"
                        deferred.complete(
                            LiveProbeResult(
                                connected = true,
                                serverEvent = firstKey,
                                latencyMs = System.currentTimeMillis() - start
                            )
                        )
                    }
                }
                webSocket.close(1000, "M0 probe done")
            }

            val ws = clientFor(config.timeoutMs).newWebSocket(request, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    val setupMessage = buildJsonObject {
                        put(
                            "setup",
                            buildJsonObject {
                                put("model", normalizedModel)
                                put(
                                    "generationConfig",
                                    buildJsonObject {
                                        put(
                                            "responseModalities",
                                            buildJsonArray { add(JsonPrimitive("AUDIO")) }
                                        )
                                        put(
                                            "thinkingConfig",
                                            buildJsonObject {
                                                put("thinkingLevel", "MINIMAL")
                                            }
                                        )
                                        put(
                                            "speechConfig",
                                            buildJsonObject {
                                                put(
                                                    "voiceConfig",
                                                    buildJsonObject {
                                                        put(
                                                            "prebuiltVoiceConfig",
                                                            buildJsonObject {
                                                                put("voiceName", config.liveVoiceName)
                                                            }
                                                        )
                                                    }
                                                )
                                            }
                                        )
                                    }
                                )
                            }
                        )
                    }
                    webSocket.send(setupMessage.toString())
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    handlePayload(webSocket, text)
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    handlePayload(webSocket, bytes.utf8())
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    if (!deferred.isCompleted) {
                        deferred.completeExceptionally(
                            IOException("Live WS closed ($code): ${sanitizeError(reason, config.apiKey)}")
                        )
                    }
                    webSocket.close(code, null)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (!deferred.isCompleted) {
                        deferred.completeExceptionally(
                            IOException("Live WS closed ($code): ${sanitizeError(reason, config.apiKey)}")
                        )
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (!deferred.isCompleted) {
                        val codePart = response?.code?.let { "HTTP $it " }.orEmpty()
                        val msg = sanitizeError(t.message, config.apiKey)
                        deferred.completeExceptionally(IOException("Live WS failed: $codePart$msg"))
                    }
                }
            })

            val result = withTimeoutOrNull(config.timeoutMs + 2_000L) { deferred.await() }
            if (result == null) {
                ws.cancel()
                throw IOException("Live WS handshake timed out after ${config.timeoutMs + 2_000L} ms")
            }
            result
        }.onFailure { err ->
            AppDebugLogStore.w("GeminiApi", "Live WS probe failed: ${sanitizeError(err.message, config.apiKey)}", err)
        }
    }

    private fun buildTtsRequest(
        text: String,
        style: String,
        config: ProviderConfig,
        stream: Boolean,
        mimeType: String
    ): JsonObject = buildJsonObject {
        put("model", config.ttsModel)
        put("store", false)
        put("stream", stream)
        put(
            "input",
            buildJsonArray {
                add(
                    buildJsonObject {
                        put("type", "user_input")
                        put(
                            "content",
                            buildJsonArray {
                                add(
                                    buildJsonObject {
                                        put("type", "text")
                                        put("text", text)
                                        put(
                                            "annotations",
                                            buildJsonArray {
                                                add(
                                                    buildJsonObject {
                                                        put("type", "speech_metadata")
                                                        put("style", style)
                                                    }
                                                )
                                            }
                                        )
                                    }
                                )
                            }
                        )
                    }
                )
            }
        )
        put(
            "response_format",
            buildJsonObject {
                put("type", "audio")
                put("mime_type", mimeType)
                put("sample_rate", 24000)
            }
        )
        put(
            "generation_config",
            buildJsonObject {
                put(
                    "speech_config",
                    buildJsonArray {
                        add(buildJsonObject { put("voice", config.voiceName) })
                    }
                )
            }
        )
    }

    internal fun extractOutputText(rawJson: String): String {
        val root = json.parseToJsonElement(rawJson).jsonObject
        val steps = root["steps"] as? JsonArray ?: return ""
        val sb = StringBuilder()
        for (step in steps) {
            val obj = step.jsonObject
            if (obj["type"]?.jsonPrimitive?.contentOrNull != "model_output") continue
            val content = obj["content"] as? JsonArray ?: continue
            for (item in content) {
                val cObj = item.jsonObject
                if (cObj["type"]?.jsonPrimitive?.contentOrNull == "text") {
                    sb.append(cObj["text"]?.jsonPrimitive?.contentOrNull.orEmpty())
                }
            }
        }
        return sb.toString()
    }

    internal fun extractLastAudioBase64(rawJson: String): String? {
        val root = json.parseToJsonElement(rawJson).jsonObject
        val steps = root["steps"] as? JsonArray ?: return null
        var lastAudio: String? = null
        for (step in steps) {
            val obj = step.jsonObject
            if (obj["type"]?.jsonPrimitive?.contentOrNull != "model_output") continue
            val content = obj["content"] as? JsonArray ?: continue
            for (item in content) {
                val cObj = item.jsonObject
                if (cObj["type"]?.jsonPrimitive?.contentOrNull == "audio") {
                    lastAudio = cObj["data"]?.jsonPrimitive?.contentOrNull
                }
            }
        }
        return lastAudio
    }

    internal fun extractStreamAudioDelta(eventJson: String): String? {
        val root = runCatching { json.parseToJsonElement(eventJson).jsonObject }.getOrNull() ?: return null
        if (root["event_type"]?.jsonPrimitive?.contentOrNull != "step.delta") return null
        val delta = root["delta"] as? JsonObject ?: return null
        if (delta["type"]?.jsonPrimitive?.contentOrNull != "audio") return null
        return (delta["data"] as? JsonPrimitive)?.contentOrNull
    }
}
