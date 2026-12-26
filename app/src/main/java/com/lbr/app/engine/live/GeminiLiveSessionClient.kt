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
import com.lbr.app.engine.diagnostics.AppDebugLogStore
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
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
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.util.Base64
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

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
 * Serializes inbound WS messages and outbound PCM playback through dedicated single-consumer
 * channels so rapid streaming chunks never race on transcript IDs or AudioTrack lifecycle.
 */
class GeminiLiveSessionClient(
    private val okHttpClient: OkHttpClient,
    private val commandExecutor: AppCommandExecutor,
    private val onConfirmSaveDraft: suspend (DraftReminder) -> String
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val lineCounter = AtomicLong(0L)
    private val micLock = Any()

    @Volatile
    private var streamingSpeaker: String? = null

    private var scope: CoroutineScope? = null
    private var webSocket: WebSocket? = null
    private var inboundChannel: Channel<String>? = null
    private var audioOutChannel: Channel<ByteArray>? = null
    private var micJob: Job? = null
    private var audioRecord: AudioRecord? = null

    @Volatile
    private var player: PcmStreamPlayer? = null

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
        streamingSpeaker = null
        _status.value = LiveSessionStatus.CONNECTING
        _statusDetail.value = "Connecting to ${settings.liveModel}..."
        AppDebugLogStore.i("GeminiLive", "Connecting to model=${settings.liveModel} voice=${settings.liveVoiceName}")

        val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
            AppDebugLogStore.e("GeminiLive", "Uncaught coroutine error", throwable)
            _status.value = LiveSessionStatus.ERROR
            _statusDetail.value = sanitize(throwable.message ?: "Live session error", apiKey)
        }
        val sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)
        scope = sessionScope

        val inbound = Channel<String>(Channel.UNLIMITED)
        val audioOut = Channel<ByteArray>(Channel.UNLIMITED)
        inboundChannel = inbound
        audioOutChannel = audioOut

        // Single-consumer audio playback coroutine
        sessionScope.launch {
            for (pcm in audioOut) {
                runCatching {
                    val current = player
                    val active = if (current == null || current.wasAborted()) {
                        PcmStreamPlayer(24_000).also { created ->
                            if (!created.prepare()) {
                                AppDebugLogStore.w("GeminiLive", "Failed to prepare 24kHz PcmStreamPlayer")
                                return@runCatching
                            }
                            player = created
                        }
                    } else {
                        current
                    }
                    active.writePcm(pcm)
                }.onFailure { err ->
                    AppDebugLogStore.e("GeminiLive", "Audio playback chunk error", err)
                }
            }
        }

        val wsClient = okHttpClient.newBuilder()
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()

        val normalizedModel = if (settings.liveModel.startsWith("models/")) settings.liveModel else "models/${settings.liveModel}"
        val wsUrl = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"
        val req = Request.Builder()
            .url(wsUrl)
            .header("x-goog-api-key", apiKey)
            .build()

        val ws = wsClient.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                AppDebugLogStore.i("GeminiLive", "WebSocket opened (HTTP ${response.code})")
                val setup = buildSetupMessage(normalizedModel, settings)
                runCatching { ws.send(setup.toString()) }
                    .onFailure { AppDebugLogStore.e("GeminiLive", "Failed to send setup message", it) }
            }

            override fun onMessage(ws: WebSocket, text: String) {
                inbound.trySend(text)
            }

            override fun onMessage(ws: WebSocket, bytes: ByteString) {
                inbound.trySend(bytes.utf8())
            }

            override fun onClosing(ws: WebSocket, code: Int, reason: String) {
                val clean = sanitize(reason, apiKey)
                AppDebugLogStore.i("GeminiLive", "WebSocket closing ($code): $clean")
                _status.value = LiveSessionStatus.CLOSED
                _statusDetail.value = "Session closed ($code): ${clean.ifBlank { "bye" }}"
                inbound.close()
                audioOut.close()
                runCatching { ws.close(code, null) }
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                val raw = "${response?.code?.let { "HTTP $it " }.orEmpty()}${t.message.orEmpty()}"
                val clean = sanitize(raw, apiKey)
                AppDebugLogStore.w("GeminiLive", "WebSocket failure: $clean", t)
                _status.value = LiveSessionStatus.ERROR
                _statusDetail.value = clean.ifBlank { "Connection failed" }
                inbound.close()
                audioOut.close()
            }
        })
        webSocket = ws

        // Single-consumer inbound WS message coroutine
        sessionScope.launch {
            for (raw in inbound) {
                runCatching {
                    processServerMessage(
                        raw = raw,
                        apiKey = apiKey,
                        onAudioChunk = { pcm -> audioOut.trySend(pcm) },
                        onInterruptAudio = {
                            while (audioOut.tryReceive().isSuccess) {
                                // drain queued stale audio chunks immediately
                            }
                            player?.abort()
                            player = null
                        },
                        onSendToolResponse = { payload ->
                            runCatching { ws.send(payload) }
                                .onFailure { AppDebugLogStore.e("GeminiLive", "Failed to send toolResponse", it) }
                        }
                    )
                }.onFailure { err ->
                    AppDebugLogStore.e("GeminiLive", "Server message handling error", err)
                }
            }
        }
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
        )
        val bufferSize = minBuf.coerceAtLeast(3200) * 2

        val recorder = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize
            )
        }.getOrElse { err ->
            AppDebugLogStore.e("GeminiLive", "AudioRecord creation failed", err)
            _statusDetail.value = "Microphone unavailable"
            return
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            AppDebugLogStore.e("GeminiLive", "AudioRecord failed to initialize (state=${recorder.state})")
            runCatching { recorder.release() }
            _statusDetail.value = "Microphone initialization failed"
            return
        }

        val started = runCatching { recorder.startRecording() }
        if (started.isFailure) {
            AppDebugLogStore.e("GeminiLive", "AudioRecord.startRecording failed", started.exceptionOrNull())
            runCatching { recorder.release() }
            _statusDetail.value = "Could not start microphone"
            return
        }

        synchronized(micLock) {
            audioRecord = recorder
        }
        _isMicActive.value = true
        _status.value = LiveSessionStatus.LISTENING
        _statusDetail.value = "Listening..."
        AppDebugLogStore.i("GeminiLive", "Mic streaming started")

        micJob = sessionScope.launch {
            val buf = ByteArray(3200) // ~100ms of 16 kHz mono PCM16
            try {
                while (isActive && _isMicActive.value) {
                    val read = recorder.read(buf, 0, buf.size)
                    if (read < 0) {
                        AppDebugLogStore.w("GeminiLive", "AudioRecord.read returned $read; stopping mic loop")
                        break
                    }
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
                        val sent = runCatching { ws.send(msg.toString()) }.getOrDefault(false)
                        if (!sent) break
                    }
                }
            } catch (err: Throwable) {
                AppDebugLogStore.e("GeminiLive", "Mic streaming loop error", err)
            }
        }
    }

    fun stopMic() {
        val wasActive: Boolean
        val recorderToStop: AudioRecord?
        synchronized(micLock) {
            wasActive = _isMicActive.value
            _isMicActive.value = false
            recorderToStop = audioRecord
            audioRecord = null
        }
        micJob?.cancel()
        micJob = null
        recorderToStop?.let {
            runCatching { it.stop() }
            runCatching { it.release() }
        }
        if (wasActive) {
            runCatching {
                webSocket?.send(
                    buildJsonObject {
                        put("realtimeInput", buildJsonObject { put("audioStreamEnd", true) })
                    }.toString()
                )
            }.onFailure { AppDebugLogStore.w("GeminiLive", "Failed to send audioStreamEnd", it) }
            AppDebugLogStore.i("GeminiLive", "Mic streaming stopped")
        }
        if (_status.value == LiveSessionStatus.LISTENING) {
            _status.value = LiveSessionStatus.CONNECTED
            _statusDetail.value = "Connected (mic paused)"
        }
    }

    fun sendText(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val ws = webSocket ?: return
        streamingSpeaker = null
        appendTranscript("You", trimmed, mergeWithLast = false)
        runCatching {
            ws.send(
                buildJsonObject {
                    put("realtimeInput", buildJsonObject { put("text", trimmed) })
                }.toString()
            )
        }.onFailure { AppDebugLogStore.e("GeminiLive", "Failed to send text message", it) }
    }

    fun clearPendingDraft() {
        _pendingDraft.value = null
    }

    fun disconnect() {
        stopMic()
        runCatching { inboundChannel?.close() }
        inboundChannel = null
        runCatching { audioOutChannel?.close() }
        audioOutChannel = null
        runCatching { player?.abort() }
        player = null
        webSocket?.let { runCatching { it.close(1000, "User closed assistant") } }
        webSocket = null
        scope?.cancel()
        scope = null
        streamingSpeaker = null
        if (_status.value != LiveSessionStatus.ERROR) {
            _status.value = LiveSessionStatus.IDLE
        }
    }

    internal suspend fun processServerMessage(
        raw: String,
        apiKey: String,
        onAudioChunk: (ByteArray) -> Unit,
        onInterruptAudio: () -> Unit,
        onSendToolResponse: (String) -> Unit
    ) {
        val root = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return
        if (root.containsKey("setupComplete")) {
            _status.value = LiveSessionStatus.CONNECTED
            _statusDetail.value = "Connected! Speak or type below."
            AppDebugLogStore.i("GeminiLive", "Received setupComplete")
            return
        }
        if (root.containsKey("error")) {
            val clean = sanitize(root["error"].toString(), apiKey).take(200)
            _status.value = LiveSessionStatus.ERROR
            _statusDetail.value = clean
            AppDebugLogStore.w("GeminiLive", "Server error: $clean")
            return
        }

        // Handle model audio + transcriptions safely
        (root["serverContent"] as? JsonObject)?.let { sc ->
            if ((sc["interrupted"] as? JsonPrimitive)?.booleanOrNull == true) {
                streamingSpeaker = null
                onInterruptAudio()
            }

            ((sc["inputTranscription"] as? JsonObject)?.get("text") as? JsonPrimitive)
                ?.contentOrNull
                ?.takeIf { it.isNotEmpty() }
                ?.let { appendTranscript("You", it, mergeWithLast = true) }

            ((sc["outputTranscription"] as? JsonObject)?.get("text") as? JsonPrimitive)
                ?.contentOrNull
                ?.takeIf { it.isNotEmpty() }
                ?.let { appendTranscript("Companion", it, mergeWithLast = true) }

            val parts = (sc["modelTurn"] as? JsonObject)?.get("parts") as? JsonArray
            parts?.forEach { partEl ->
                val partObj = partEl as? JsonObject ?: return@forEach
                val inline = partObj["inlineData"] as? JsonObject ?: return@forEach
                val b64 = (inline["data"] as? JsonPrimitive)?.contentOrNull ?: return@forEach
                val pcm = runCatching { Base64.getMimeDecoder().decode(b64) }.getOrNull() ?: return@forEach
                if (pcm.isNotEmpty() && !(pcm.size <= 4 && pcm.all { it == 0.toByte() })) {
                    onAudioChunk(pcm)
                }
            }

            val turnComplete = (sc["turnComplete"] as? JsonPrimitive)?.booleanOrNull == true
            val genComplete = (sc["generationComplete"] as? JsonPrimitive)?.booleanOrNull == true
            if (turnComplete || genComplete) {
                streamingSpeaker = null
            }
        }

        // Handle function calls safely
        val calls = (root["toolCall"] as? JsonObject)?.get("functionCalls") as? JsonArray
        if (calls != null && calls.isNotEmpty()) {
            streamingSpeaker = null
            val responses = buildJsonArray {
                for (callEl in calls) {
                    val call = callEl as? JsonObject ?: continue
                    val callId = (call["id"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                    val name = (call["name"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                    val args = (call["args"] as? JsonObject) ?: buildJsonObject {}
                    val resultObj = runCatching { executeTool(name, args) }
                        .getOrElse { err ->
                            AppDebugLogStore.e("GeminiLive", "Tool execution error for '$name'", err)
                            buildJsonObject {
                                put("applied", false)
                                put("summary", "Tool error: ${err.message ?: "unexpected failure"}")
                            }
                        }
                    add(
                        buildJsonObject {
                            put("id", callId)
                            put("name", name)
                            put("response", resultObj)
                        }
                    )
                }
            }
            onSendToolResponse(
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
                val outer = readIntArg(args, "outer_meters") ?: 500
                val inner = readIntArg(args, "inner_meters")
                val res = commandExecutor.execute(AppCommand.SetRadius(outer, inner))
                appendTranscript("App", res.summary, mergeWithLast = false)
                buildJsonObject { put("applied", res.applied); put("summary", res.summary) }
            }

            "set_companion_identity" -> {
                val res = commandExecutor.execute(
                    AppCommand.SetCompanionIdentity(
                        companionName = readStringArg(args, "companion_name"),
                        userNickname = readStringArg(args, "user_nickname"),
                        vibe = readStringArg(args, "vibe"),
                        languageMode = readStringArg(args, "language_mode")
                    )
                )
                appendTranscript("App", res.summary, mergeWithLast = false)
                buildJsonObject { put("applied", res.applied); put("summary", res.summary) }
            }

            "set_feature_toggle" -> {
                val key = readStringArg(args, "feature_key").orEmpty()
                val enabled = readBoolArg(args, "enabled") ?: true
                val confirmed = readBoolArg(args, "confirmed") ?: false
                val res = commandExecutor.execute(AppCommand.SetFeatureToggle(key, enabled, confirmed))
                appendTranscript("App", res.summary, mergeWithLast = false)
                buildJsonObject {
                    put("applied", res.applied)
                    put("requires_confirmation", res.requiresConfirmation)
                    put("summary", res.summary)
                }
            }

            "set_voice_output_mode" -> {
                val modeStr = readStringArg(args, "mode")?.uppercase().orEmpty()
                val mode = runCatching { VoiceOutputMode.valueOf(modeStr) }.getOrNull()
                    ?: return buildJsonObject { put("applied", false); put("summary", "Invalid mode: $modeStr") }
                val res = commandExecutor.execute(AppCommand.SetVoiceOutputMode(mode))
                appendTranscript("App", res.summary, mergeWithLast = false)
                buildJsonObject { put("applied", res.applied); put("summary", res.summary) }
            }

            "set_reminder_intensity" -> {
                val valStr = readStringArg(args, "intensity")?.uppercase().orEmpty()
                val intensity = runCatching { ReminderIntensity.valueOf(valStr) }.getOrNull()
                    ?: return buildJsonObject { put("applied", false); put("summary", "Invalid intensity") }
                val res = commandExecutor.execute(AppCommand.SetReminderIntensity(intensity))
                appendTranscript("App", res.summary, mergeWithLast = false)
                buildJsonObject { put("applied", res.applied); put("summary", res.summary) }
            }

            "set_privacy_mode" -> {
                val valStr = readStringArg(args, "mode")?.uppercase().orEmpty()
                val mode = runCatching { PrivacyMode.valueOf(valStr) }.getOrNull()
                    ?: return buildJsonObject { put("applied", false); put("summary", "Invalid mode") }
                val confirmed = readBoolArg(args, "confirmed") ?: false
                val res = commandExecutor.execute(AppCommand.SetPrivacyMode(mode, confirmed))
                appendTranscript("App", res.summary, mergeWithLast = false)
                buildJsonObject {
                    put("applied", res.applied)
                    put("requires_confirmation", res.requiresConfirmation)
                    put("summary", res.summary)
                }
            }

            "set_tts_tier" -> {
                val valStr = readStringArg(args, "tier")?.uppercase().orEmpty()
                val tier = runCatching { TtsTier.valueOf(valStr) }.getOrNull()
                    ?: return buildJsonObject { put("applied", false); put("summary", "Invalid tier") }
                val res = commandExecutor.execute(AppCommand.SetTtsTier(tier))
                appendTranscript("App", res.summary, mergeWithLast = false)
                buildJsonObject { put("applied", res.applied); put("summary", res.summary) }
            }

            "draft_reminder" -> {
                val title = readStringArg(args, "title").orEmpty().ifBlank { "New Reminder" }
                val items = (args["checklist_items"] as? JsonArray)
                    ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                    .orEmpty()
                val places = (args["place_names"] as? JsonArray)
                    ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                    .orEmpty()
                val tags = (args["tag_names"] as? JsonArray)
                    ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                    .orEmpty()
                val trigger = readStringArg(args, "trigger_type")?.uppercase()
                    ?.let { runCatching { TriggerType.valueOf(it) }.getOrNull() } ?: TriggerType.ENTER
                val activeDate = readStringArg(args, "active_date")
                val recurring = readBoolArg(args, "is_recurring") ?: false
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
                appendTranscript("Draft", "$title (${items.size} items)", mergeWithLast = false)
                buildJsonObject { put("draft_ready", true); put("summary", "Draft ready for confirmation: $title") }
            }

            "confirm_save_reminder" -> {
                val draft = _pendingDraft.value
                    ?: return buildJsonObject { put("saved", false); put("summary", "No pending draft reminder") }
                val msg = onConfirmSaveDraft(draft)
                _pendingDraft.value = null
                appendTranscript("App", msg, mergeWithLast = false)
                buildJsonObject { put("saved", true); put("summary", msg) }
            }

            else -> buildJsonObject { put("applied", false); put("summary", "Unknown function: $name") }
        }
    }

    private fun readStringArg(args: JsonObject, key: String): String? =
        (args[key] as? JsonPrimitive)?.contentOrNull

    private fun readBoolArg(args: JsonObject, key: String): Boolean? =
        (args[key] as? JsonPrimitive)?.booleanOrNull

    private fun readIntArg(args: JsonObject, key: String): Int? {
        val prim = args[key] as? JsonPrimitive ?: return null
        return prim.intOrNull
            ?: prim.doubleOrNull?.roundToInt()
            ?: prim.contentOrNull?.trim()?.toDoubleOrNull()?.roundToInt()
    }

    private fun appendTranscript(speaker: String, text: String, mergeWithLast: Boolean) {
        if (text.isBlank()) return
        val shouldMerge = mergeWithLast && streamingSpeaker == speaker
        _transcript.update { current ->
            val last = current.lastOrNull()
            if (shouldMerge && last != null && last.speaker == speaker) {
                val updated = last.copy(text = joinTranscriptChunk(last.text, text))
                current.dropLast(1) + updated
            } else {
                val cleaned = text.trimStart()
                if (cleaned.isEmpty()) current
                else (current + LiveTranscriptLine(lineCounter.incrementAndGet(), speaker, cleaned)).takeLast(40)
            }
        }
        streamingSpeaker = if (mergeWithLast) speaker else null
    }

    private fun joinTranscriptChunk(existing: String, chunk: String): String {
        if (existing.isEmpty()) return chunk.trimStart()
        val lastChar = existing.last()
        val firstChar = chunk.first()
        val needsSpace = !lastChar.isWhitespace() &&
            !firstChar.isWhitespace() &&
            lastChar in ".!?" &&
            firstChar.isLetterOrDigit()
        return if (needsSpace) "$existing $chunk" else "$existing$chunk"
    }

    private fun sanitize(raw: String, apiKey: String): String {
        val step1 = if (apiKey.isNotBlank()) raw.replace(apiKey, "[REDACTED]") else raw
        return AppDebugLogStore.sanitize(step1)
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
