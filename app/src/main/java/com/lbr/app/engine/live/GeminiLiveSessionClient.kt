package com.lbr.app.engine.live

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.lbr.app.data.repository.DraftReminder
import com.lbr.app.domain.command.AppCommand
import com.lbr.app.domain.command.AppCommandExecutor
import com.lbr.app.domain.model.CompanionSettings
import com.lbr.app.domain.model.PrivacyMode
import com.lbr.app.domain.model.ReminderIntensity
import com.lbr.app.domain.model.TriggerType
import com.lbr.app.domain.model.TtsTier
import com.lbr.app.domain.model.VoiceOutputMode
import com.lbr.app.engine.audio.PcmStreamPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.util.Base64

data class LiveTranscriptLine(
    val id: Long,
    val speaker: String,
    val text: String
)

enum class LiveSessionStatus {
    IDLE,
    CONNECTING,
    CONNECTED,
    LISTENING,
    ERROR,
    CLOSED
}

/**
 * Full-featured BidiGenerateContent WebSocket client for Gemini Live 1 (`gemini-live-1`).
 * Supports:
 * - 16 kHz PCM mic capture & 24 kHz PCM playback with interruption flush
 * - Input/output audio transcriptions
 * - Text fallback turns (`realtimeInput.text`)
 * - Function calling wired directly to AppCommandExecutor (settings control) and DraftReminder creation
 */
class GeminiLiveSessionClient(
    private val okHttpClient: OkHttpClient,
    private val commandExecutor: AppCommandExecutor,
    private val onConfirmSaveDraft: suspend (DraftReminder) -> String
) {
    private val json = Json { ignoreUnknownKeys = true }
    private var scope: CoroutineScope? = null
    private var webSocket: WebSocket? = null
    private var micJob: Job? = null
    private var audioRecord: AudioRecord? = null
    private var player: PcmStreamPlayer? = null
    private var lineCounter = 0L

    private val _status = MutableStateFlow(LiveSessionStatus.IDLE)
    val status: StateFlow<LiveSessionStatus> = _status.asStateFlow()

    private val _statusDetail = MutableStateFlow("Ready to talk")
    val statusDetail: StateFlow<String> = _statusDetail.asStateFlow()

    private val _transcript = MutableStateFlow<List<LiveTranscriptLine>>(emptyList())
    val transcript: StateFlow<List<LiveTranscriptLine>> = _transcript.asStateFlow()

    private val _pendingDraft = MutableStateFlow<DraftReminder?>(null)
    val pendingDraft: StateFlow<DraftReminder?> = _pendingDraft.asStateFlow()

    private val _isMicActive = MutableStateFlow(false)
    val isMicActive: StateFlow<Boolean> = _isMicActive.asStateFlow()

    fun connect(apiKey: String, settings: CompanionSettings) {
        disconnect()
        _transcript.value = emptyList()
        _pendingDraft.value = null
        _status.value = LiveSessionStatus.CONNECTING
        _statusDetail.value = "Connecting to ${settings.liveModel}..."

        val sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = sessionScope
        val normalizedModel = if (settings.liveModel.startsWith("models/")) settings.liveModel else "models/${settings.liveModel}"
        val wsUrl = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"
        val req = Request.Builder()
            .url(wsUrl)
            .header("x-goog-api-key", apiKey)
            .build()

        webSocket = okHttpClient.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                val setup = buildSetupMessage(normalizedModel, settings)
                ws.send(setup.toString())
            }

            override fun onMessage(ws: WebSocket, text: String) {
                sessionScope.launch { handleServerMessage(ws, text, apiKey) }
            }

            override fun onMessage(ws: WebSocket, bytes: ByteString) {
                sessionScope.launch { handleServerMessage(ws, bytes.utf8(), apiKey) }
            }

            override fun onClosing(ws: WebSocket, code: Int, reason: String) {
                val clean = if (apiKey.isNotBlank()) reason.replace(apiKey, "[REDACTED]") else reason
                _status.value = LiveSessionStatus.CLOSED
                _statusDetail.value = "Session closed ($code): ${clean.ifBlank { "bye" }}"
                ws.close(code, null)
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                val raw = "${response?.code?.let { "HTTP $it " }.orEmpty()}${t.message.orEmpty()}"
                val clean = if (apiKey.isNotBlank()) raw.replace(apiKey, "[REDACTED]") else raw
                _status.value = LiveSessionStatus.ERROR
                _statusDetail.value = clean.ifBlank { "Connection failed" }
            }
        })
    }

    @SuppressLint("MissingPermission")
    fun startMic() {
        val ws = webSocket ?: return
        val sessionScope = scope ?: return
        if (_isMicActive.value) return

        val sampleRate = 16_000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(3200)

        val recorder = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
        }.getOrNull() ?: return

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            _statusDetail.value = "Microphone initialization failed"
            return
        }

        audioRecord = recorder
        recorder.startRecording()
        _isMicActive.value = true
        _status.value = LiveSessionStatus.LISTENING
        _statusDetail.value = "Listening..."

        micJob = sessionScope.launch {
            val buf = ByteArray(3200) // ~100ms of 16 kHz mono PCM16
            while (isActive && _isMicActive.value) {
                val read = recorder.read(buf, 0, buf.size)
                if (read > 0) {
                    val b64 = Base64.getEncoder().encodeToString(buf.copyOf(read))
                    val msg = buildJsonObject {
                        put(
                            "realtimeInput",
                            buildJsonObject {
                                put(
                                    "audio",
                                    buildJsonObject {
                                        put("data", b64)
                                        put("mimeType", "audio/pcm;rate=16000")
                                    }
                                )
                            }
                        )
                    }
                    ws.send(msg.toString())
                }
            }
        }
    }

    fun stopMic() {
        _isMicActive.value = false
        micJob?.cancel()
        micJob = null
        audioRecord?.let {
            runCatching { it.stop() }
            runCatching { it.release() }
        }
        audioRecord = null
        webSocket?.send(
            buildJsonObject {
                put("realtimeInput", buildJsonObject { put("audioStreamEnd", true) })
            }.toString()
        )
        if (_status.value == LiveSessionStatus.LISTENING) {
            _status.value = LiveSessionStatus.CONNECTED
            _statusDetail.value = "Connected (mic paused)"
        }
    }

    fun sendText(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val ws = webSocket ?: return
        appendLine("You", trimmed)
        ws.send(
            buildJsonObject {
                put("realtimeInput", buildJsonObject { put("text", trimmed) })
            }.toString()
        )
    }

    fun clearPendingDraft() {
        _pendingDraft.value = null
    }

    fun disconnect() {
        stopMic()
        player?.abort()
        player = null
        webSocket?.let { runCatching { it.close(1000, "User closed assistant") } }
        webSocket = null
        scope?.cancel()
        scope = null
        if (_status.value != LiveSessionStatus.ERROR) {
            _status.value = LiveSessionStatus.IDLE
        }
    }

    private suspend fun handleServerMessage(ws: WebSocket, raw: String, apiKey: String) {
        val root = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return
        if (root.containsKey("setupComplete")) {
            _status.value = LiveSessionStatus.CONNECTED
            _statusDetail.value = "Connected! Speak or type below."
            return
        }
        if (root.containsKey("error")) {
            val clean = root["error"].toString().replace(apiKey, "[REDACTED]").take(200)
            _status.value = LiveSessionStatus.ERROR
            _statusDetail.value = clean
            return
        }

        // Handle model audio + transcriptions
        (root["serverContent"] as? JsonObject)?.let { sc ->
            if (sc["interrupted"]?.jsonPrimitive?.booleanOrNull == true) {
                player?.abort()
                player = null
            }
            (sc["inputTranscription"] as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.isNotBlank() }?.let { appendLine("You", it) }
            (sc["outputTranscription"] as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.isNotBlank() }?.let { appendLine("Companion", it) }

            val parts = (sc["modelTurn"] as? JsonObject)?.get("parts") as? JsonArray
            parts?.forEach { partEl ->
                val inline = (partEl.jsonObject["inlineData"] as? JsonObject) ?: return@forEach
                val b64 = inline["data"]?.jsonPrimitive?.contentOrNull ?: return@forEach
                val pcm = runCatching { Base64.getDecoder().decode(b64) }.getOrNull() ?: return@forEach
                if (pcm.isNotEmpty() && !(pcm.size <= 4 && pcm.all { it == 0.toByte() })) {
                    val p = player ?: PcmStreamPlayer(24_000).also { it.prepare(); player = it }
                    p.writePcm(pcm)
                }
            }
        }

        // Handle function calls
        (root["toolCall"] as? JsonObject)?.get("functionCalls")?.jsonArray?.let { calls ->
            val responses = buildJsonArray {
                for (callEl in calls) {
                    val call = callEl.jsonObject
                    val callId = call["id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val name = call["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val args = (call["args"] as? JsonObject) ?: buildJsonObject {}
                    val resultObj = executeTool(name, args)
                    add(
                        buildJsonObject {
                            put("id", callId)
                            put("name", name)
                            put("response", resultObj)
                        }
                    )
                }
            }
            ws.send(
                buildJsonObject {
                    put("toolResponse", buildJsonObject { put("functionResponses", responses) })
                }.toString()
            )
        }
    }

    private suspend fun executeTool(name: String, args: JsonObject): JsonObject {
        return when (name) {
            "get_settings_snapshot" -> {
                val res = commandExecutor.execute(AppCommand.GetSettingsSnapshot)
                buildJsonObject {
                    put("ok", true)
                    put("summary", res.summary)
                    put("settings", buildJsonObject { res.snapshot.forEach { (k, v) -> put(k, v) } })
                }
            }

            "set_radius" -> {
                val outer = args["outer_meters"]?.jsonPrimitive?.intOrNull ?: 500
                val inner = args["inner_meters"]?.jsonPrimitive?.intOrNull
                val res = commandExecutor.execute(AppCommand.SetRadius(outer, inner))
                appendLine("App", res.summary)
                buildJsonObject { put("applied", res.applied); put("summary", res.summary) }
            }

            "set_companion_identity" -> {
                val res = commandExecutor.execute(
                    AppCommand.SetCompanionIdentity(
                        companionName = args["companion_name"]?.jsonPrimitive?.contentOrNull,
                        userNickname = args["user_nickname"]?.jsonPrimitive?.contentOrNull,
                        vibe = args["vibe"]?.jsonPrimitive?.contentOrNull,
                        languageMode = args["language_mode"]?.jsonPrimitive?.contentOrNull
                    )
                )
                appendLine("App", res.summary)
                buildJsonObject { put("applied", res.applied); put("summary", res.summary) }
            }

            "set_feature_toggle" -> {
                val key = args["feature_key"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val enabled = args["enabled"]?.jsonPrimitive?.booleanOrNull ?: true
                val confirmed = args["confirmed"]?.jsonPrimitive?.booleanOrNull ?: false
                val res = commandExecutor.execute(AppCommand.SetFeatureToggle(key, enabled, confirmed))
                appendLine("App", res.summary)
                buildJsonObject {
                    put("applied", res.applied)
                    put("requires_confirmation", res.requiresConfirmation)
                    put("summary", res.summary)
                }
            }

            "set_voice_output_mode" -> {
                val modeStr = args["mode"]?.jsonPrimitive?.contentOrNull?.uppercase().orEmpty()
                val mode = runCatching { VoiceOutputMode.valueOf(modeStr) }.getOrNull()
                    ?: return buildJsonObject { put("applied", false); put("summary", "Invalid mode: $modeStr") }
                val res = commandExecutor.execute(AppCommand.SetVoiceOutputMode(mode))
                appendLine("App", res.summary)
                buildJsonObject { put("applied", res.applied); put("summary", res.summary) }
            }

            "set_reminder_intensity" -> {
                val valStr = args["intensity"]?.jsonPrimitive?.contentOrNull?.uppercase().orEmpty()
                val intensity = runCatching { ReminderIntensity.valueOf(valStr) }.getOrNull()
                    ?: return buildJsonObject { put("applied", false); put("summary", "Invalid intensity") }
                val res = commandExecutor.execute(AppCommand.SetReminderIntensity(intensity))
                appendLine("App", res.summary)
                buildJsonObject { put("applied", res.applied); put("summary", res.summary) }
            }

            "set_privacy_mode" -> {
                val valStr = args["mode"]?.jsonPrimitive?.contentOrNull?.uppercase().orEmpty()
                val mode = runCatching { PrivacyMode.valueOf(valStr) }.getOrNull()
                    ?: return buildJsonObject { put("applied", false); put("summary", "Invalid mode") }
                val confirmed = args["confirmed"]?.jsonPrimitive?.booleanOrNull ?: false
                val res = commandExecutor.execute(AppCommand.SetPrivacyMode(mode, confirmed))
                appendLine("App", res.summary)
                buildJsonObject {
                    put("applied", res.applied)
                    put("requires_confirmation", res.requiresConfirmation)
                    put("summary", res.summary)
                }
            }

            "set_tts_tier" -> {
                val valStr = args["tier"]?.jsonPrimitive?.contentOrNull?.uppercase().orEmpty()
                val tier = runCatching { TtsTier.valueOf(valStr) }.getOrNull()
                    ?: return buildJsonObject { put("applied", false); put("summary", "Invalid tier") }
                val res = commandExecutor.execute(AppCommand.SetTtsTier(tier))
                appendLine("App", res.summary)
                buildJsonObject { put("applied", res.applied); put("summary", res.summary) }
            }

            "draft_reminder" -> {
                val title = args["title"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { "New Reminder" }
                val items = (args["checklist_items"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
                val places = (args["place_names"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
                val tags = (args["tag_names"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
                val trigger = args["trigger_type"]?.jsonPrimitive?.contentOrNull?.uppercase()
                    ?.let { runCatching { TriggerType.valueOf(it) }.getOrNull() } ?: TriggerType.ENTER
                val activeDate = args["active_date"]?.jsonPrimitive?.contentOrNull
                val recurring = args["is_recurring"]?.jsonPrimitive?.booleanOrNull ?: false
                val draft = DraftReminder(
                    title = title,
                    checklistItems = items,
                    placeNames = places,
                    tagNames = tags,
                    triggerType = trigger,
                    activeDate = activeDate,
                    isRecurring = recurring
                )
                _pendingDraft.value = draft
                appendLine("Draft", "$title (${items.size} items)")
                buildJsonObject { put("draft_ready", true); put("summary", "Draft ready for confirmation: $title") }
            }

            "confirm_save_reminder" -> {
                val draft = _pendingDraft.value
                    ?: return buildJsonObject { put("saved", false); put("summary", "No pending draft reminder") }
                val msg = onConfirmSaveDraft(draft)
                _pendingDraft.value = null
                appendLine("App", msg)
                buildJsonObject { put("saved", true); put("summary", msg) }
            }

            else -> buildJsonObject { put("applied", false); put("summary", "Unknown function: $name") }
        }
    }

    private fun appendLine(speaker: String, text: String) {
        val current = _transcript.value
        val next = (current + LiveTranscriptLine(++lineCounter, speaker, text)).takeLast(40)
        _transcript.value = next
    }

    private fun buildSetupMessage(normalizedModel: String, settings: CompanionSettings): JsonObject {
        val sys = buildString {
            append("You are ${settings.identity.companionName}, a warm, helpful ${settings.identity.vibe} AI companion for ${settings.identity.userNickname}. ")
            append("Language mode: ${settings.identity.languageMode}. ")
            if (settings.identity.customPersonaPrompt.isNotBlank()) {
                append("Persona notes: ${settings.identity.customPersonaPrompt}. ")
            }
            append("You can create location-based reminders (call draft_reminder then confirm_save_reminder once the user agrees) ")
            append("and control in-app settings directly (radius, voice output mode, companion name/vibe/language, feature toggles, intensity, privacy mode, TTS tier). ")
            append("Keep responses brief, friendly, and natural.")
        }

        val functionDeclarations = buildJsonArray {
            add(fnDecl("get_settings_snapshot", "Read current LBR settings (never contains API keys).", buildJsonObject {}))
            add(
                fnDecl(
                    "set_radius",
                    "Change default outer and/or inner trigger radius in meters.",
                    buildJsonObject {
                        put("outer_meters", buildJsonObject { put("type", "INTEGER"); put("description", "150 to 2000 meters") })
                        put("inner_meters", buildJsonObject { put("type", "INTEGER"); put("description", "100 to 500 meters") })
                    },
                    required = listOf("outer_meters")
                )
            )
            add(
                fnDecl(
                    "set_companion_identity",
                    "Change companion name, user nickname, vibe/persona, or language mode.",
                    buildJsonObject {
                        put("companion_name", buildJsonObject { put("type", "STRING") })
                        put("user_nickname", buildJsonObject { put("type", "STRING") })
                        put("vibe", buildJsonObject { put("type", "STRING") })
                        put("language_mode", buildJsonObject { put("type", "STRING") })
                    }
                )
            )
            add(
                fnDecl(
                    "set_feature_toggle",
                    "Turn an app feature on or off (double_ring, speed_aware_lead, exit_warning, leaving_soon, adaptive_tracking, audio_ducking, lockscreen_redaction, overlay, fullscreen_popup, routine_learning, dark_theme).",
                    buildJsonObject {
                        put("feature_key", buildJsonObject { put("type", "STRING") })
                        put("enabled", buildJsonObject { put("type", "BOOLEAN") })
                        put("confirmed", buildJsonObject { put("type", "BOOLEAN") })
                    },
                    required = listOf("feature_key", "enabled")
                )
            )
            add(
                fnDecl(
                    "set_voice_output_mode",
                    "Set voice output mode: BLUETOOTH_ONLY (any BT/wired headset), BLUETOOTH_AND_SPEAKER (allows phone speaker), or OFF.",
                    buildJsonObject {
                        put("mode", buildJsonObject { put("type", "STRING") })
                    },
                    required = listOf("mode")
                )
            )
            add(
                fnDecl(
                    "set_reminder_intensity",
                    "Set reminder intensity: MINIMAL, BALANCED, or PERSISTENT.",
                    buildJsonObject { put("intensity", buildJsonObject { put("type", "STRING") }) },
                    required = listOf("intensity")
                )
            )
            add(
                fnDecl(
                    "set_privacy_mode",
                    "Set privacy mode: STRICT_OFFLINE, AI_MINIMAL, or PERSONALIZED_AI.",
                    buildJsonObject {
                        put("mode", buildJsonObject { put("type", "STRING") })
                        put("confirmed", buildJsonObject { put("type", "BOOLEAN") })
                    },
                    required = listOf("mode")
                )
            )
            add(
                fnDecl(
                    "set_tts_tier",
                    "Set TTS tier: SYSTEM, OFFLINE_SUPERTONIC, or GEMINI_AI.",
                    buildJsonObject { put("tier", buildJsonObject { put("type", "STRING") }) },
                    required = listOf("tier")
                )
            )
            add(
                fnDecl(
                    "draft_reminder",
                    "Prepare a draft location-based reminder for the user to review.",
                    buildJsonObject {
                        put("title", buildJsonObject { put("type", "STRING") })
                        put("checklist_items", buildJsonObject { put("type", "ARRAY"); put("items", buildJsonObject { put("type", "STRING") }) })
                        put("place_names", buildJsonObject { put("type", "ARRAY"); put("items", buildJsonObject { put("type", "STRING") }) })
                        put("tag_names", buildJsonObject { put("type", "ARRAY"); put("items", buildJsonObject { put("type", "STRING") }) })
                        put("trigger_type", buildJsonObject { put("type", "STRING"); put("description", "ENTER, EXIT, or DWELL") })
                        put("active_date", buildJsonObject { put("type", "STRING"); put("description", "Optional YYYY-MM-DD") })
                        put("is_recurring", buildJsonObject { put("type", "BOOLEAN") })
                    },
                    required = listOf("title")
                )
            )
            add(fnDecl("confirm_save_reminder", "Save the currently pending draft reminder to the database.", buildJsonObject {}))
        }

        return buildJsonObject {
            put(
                "setup",
                buildJsonObject {
                    put("model", normalizedModel)
                    put(
                        "systemInstruction",
                        buildJsonObject {
                            put("parts", buildJsonArray { add(buildJsonObject { put("text", sys) }) })
                        }
                    )
                    put(
                        "generationConfig",
                        buildJsonObject {
                            put("responseModalities", buildJsonArray { add(JsonPrimitive("AUDIO")) })
                            put("thinkingConfig", buildJsonObject { put("thinkingLevel", "MINIMAL") })
                            put(
                                "speechConfig",
                                buildJsonObject {
                                    put(
                                        "voiceConfig",
                                        buildJsonObject {
                                            put("prebuiltVoiceConfig", buildJsonObject { put("voiceName", settings.liveVoiceName) })
                                        }
                                    )
                                }
                            )
                        }
                    )
                    put("inputAudioTranscription", buildJsonObject {})
                    put("outputAudioTranscription", buildJsonObject {})
                    put("tools", buildJsonArray { add(buildJsonObject { put("functionDeclarations", functionDeclarations) }) })
                }
            )
        }
    }

    private fun fnDecl(
        name: String,
        description: String,
        properties: JsonObject,
        required: List<String> = emptyList()
    ): JsonObject = buildJsonObject {
        put("name", name)
        put("description", description)
        if (properties.isNotEmpty()) {
            put(
                "parameters",
                buildJsonObject {
                    put("type", "OBJECT")
                    put("properties", properties)
                    if (required.isNotEmpty()) {
                        put("required", buildJsonArray { required.forEach { add(JsonPrimitive(it)) } })
                    }
                }
            )
        }
    }
}
