package com.lbr.app.engine.audio

import android.app.Notification
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.app.NotificationCompat
import com.lbr.app.data.local.db.ReminderDeliveryEntity
import com.lbr.app.data.local.db.VisitAndDeliveryDao
import com.lbr.app.data.local.security.SecretStorage
import com.lbr.app.data.remote.GeminiV1BetaFeasibilityClient
import com.lbr.app.data.remote.ProviderConfig
import com.lbr.app.domain.model.CompanionIdentity
import com.lbr.app.domain.model.DeliveryChannel
import com.lbr.app.domain.model.DeliveryOutcome
import com.lbr.app.domain.model.VoiceOutputMode
import com.lbr.app.engine.delivery.DeliveryLogStore
import com.lbr.app.engine.delivery.ReminderDeliveryEngine
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject

/**
 * Android 15-compliant mediaPlayback foreground service owning:
 * - Global serial voice queue (zero overlapping speech)
 * - 3-way VoiceOutputMode routing: BLUETOOTH_ONLY (any BT/wired audio), BLUETOOTH_AND_SPEAKER, OFF
 * - AudioFocusRequest ducking (configurable) & call suppression
 * - Immediate playback abort if BT disconnects mid-speech when in BLUETOOTH_ONLY mode
 * - Streaming Gemini TTS with fallback to cached WAV or System TTS
 */
@AndroidEntryPoint
class ReminderPlaybackService : Service() {

    @Inject lateinit var visitAndDeliveryDao: VisitAndDeliveryDao
    @Inject lateinit var secretStorage: SecretStorage
    @Inject lateinit var geminiClient: GeminiV1BetaFeasibilityClient

    private data class SpeechJob(
        val id: String,
        val label: String,
        val companionName: String,
        val text: String?,
        val wavFilePath: String?,
        val fallbackWavPath: String?,
        val streamGemini: Boolean,
        val style: String,
        val ttsModel: String,
        val ttsVoice: String,
        val languageTag: String,
        val voiceMode: VoiceOutputMode,
        val duckingEnabled: Boolean,
        val taskId: String?,
        val placeId: String?,
        val visitId: String?,
        val providerTier: String
    )

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queue = Channel<SpeechJob>(Channel.UNLIMITED)
    private val pendingJobs = AtomicInteger(0)
    private val isAbortedForDisconnect = AtomicBoolean(false)

    private lateinit var audioManager: AudioManager
    private lateinit var btMonitor: BluetoothAudioMonitor
    private lateinit var callGuard: CallStateGuard
    private var tts: TextToSpeech? = null
    private var ttsReady = CompletableDeferred<Boolean>()
    private var currentPcmPlayer: PcmStreamPlayer? = null
    private var activeFocusRequest: AudioFocusRequest? = null
    @Volatile
    private var activeJobRequiresBtAbort = false
    @Volatile
    private var receiversRegistered = false

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && activeJobRequiresBtAbort) {
                abortActivePlayback("ACTION_AUDIO_BECOMING_NOISY — Bluetooth/headset disconnected")
            }
        }
    }

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            if (activeJobRequiresBtAbort && !btMonitor.currentHeadsetStatus().connected) {
                abortActivePlayback("AudioDeviceCallback — Bluetooth/headset removed mid-speech")
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        ReminderDeliveryEngine.ensureChannels(this)
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        btMonitor = BluetoothAudioMonitor(this)
        callGuard = CallStateGuard(this)

        registerDisconnectProtection()
        initSystemTts()
        startQueueLoop()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val companionName = intent?.getStringExtra(EXTRA_COMPANION_NAME)
            .orEmpty().ifBlank { CompanionIdentity.DEFAULT_COMPANION_NAME }
        startForegroundCompat(buildOngoingNotification(companionName, "Preparing reminder voice..."))

        val text = intent?.getStringExtra(EXTRA_TEXT)
        val wavPath = intent?.getStringExtra(EXTRA_WAV_PATH)
        val fallbackWav = intent?.getStringExtra(EXTRA_FALLBACK_WAV_PATH)
        val streamGemini = intent?.getBooleanExtra(EXTRA_STREAM_GEMINI, false) ?: false
        val style = intent?.getStringExtra(EXTRA_STYLE).orEmpty().ifBlank { "warm and casual" }
        val ttsModel = intent?.getStringExtra(EXTRA_TTS_MODEL).orEmpty().ifBlank { "gemini-3.8-flash-tts" }
        val ttsVoice = intent?.getStringExtra(EXTRA_TTS_VOICE).orEmpty().ifBlank { "Kore" }
        val label = intent?.getStringExtra(EXTRA_LABEL).orEmpty().ifBlank { "Voice Reminder" }
        val lang = intent?.getStringExtra(EXTRA_LANG_TAG).orEmpty().ifBlank { "id-ID" }
        val allowSpeakerLegacy = intent?.getBooleanExtra(EXTRA_ALLOW_SPEAKER, false) ?: false
        val voiceMode = intent?.getStringExtra(EXTRA_VOICE_MODE)
            ?.let { runCatching { VoiceOutputMode.valueOf(it) }.getOrNull() }
            ?: if (allowSpeakerLegacy) VoiceOutputMode.BLUETOOTH_AND_SPEAKER else VoiceOutputMode.BLUETOOTH_ONLY
        val ducking = intent?.getBooleanExtra(EXTRA_DUCKING, true) ?: true
        val taskId = intent?.getStringExtra(EXTRA_TASK_ID)
        val placeId = intent?.getStringExtra(EXTRA_PLACE_ID)
        val visitId = intent?.getStringExtra(EXTRA_VISIT_ID)
        val tier = intent?.getStringExtra(EXTRA_PROVIDER_TIER).orEmpty().ifBlank {
            when {
                streamGemini -> "GEMINI_AI"
                !wavPath.isNullOrBlank() -> "GEMINI_CACHE"
                else -> "SYSTEM"
            }
        }

        if (!text.isNullOrBlank() || !wavPath.isNullOrBlank()) {
            pendingJobs.incrementAndGet()
            val sent = queue.trySend(
                SpeechJob(
                    id = UUID.randomUUID().toString(),
                    label = label,
                    companionName = companionName,
                    text = text,
                    wavFilePath = wavPath,
                    fallbackWavPath = fallbackWav,
                    streamGemini = streamGemini,
                    style = style,
                    ttsModel = ttsModel,
                    ttsVoice = ttsVoice,
                    languageTag = lang,
                    voiceMode = voiceMode,
                    duckingEnabled = ducking,
                    taskId = taskId,
                    placeId = placeId,
                    visitId = visitId,
                    providerTier = tier
                )
            )
            if (sent.isFailure) {
                pendingJobs.decrementAndGet()
            }
        } else if (pendingJobs.get() <= 0) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        abortActivePlayback("Service destroyed")
        unregisterDisconnectProtection()
        tts?.shutdown()
        tts = null
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun registerDisconnectProtection() {
        if (receiversRegistered) return
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(noisyReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(noisyReceiver, filter)
        }
        audioManager.registerAudioDeviceCallback(deviceCallback, Handler(Looper.getMainLooper()))
        receiversRegistered = true
    }

    private fun unregisterDisconnectProtection() {
        if (!receiversRegistered) return
        runCatching { unregisterReceiver(noisyReceiver) }
        runCatching { audioManager.unregisterAudioDeviceCallback(deviceCallback) }
        receiversRegistered = false
    }

    private fun initSystemTts() {
        tts = TextToSpeech(this) { status ->
            ttsReady.complete(status == TextToSpeech.SUCCESS)
        }
    }

    private fun startQueueLoop() {
        serviceScope.launch {
            for (job in queue) {
                try {
                    processJob(job)
                } finally {
                    if (pendingJobs.decrementAndGet() <= 0) {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                }
            }
        }
    }

    private suspend fun processJob(job: SpeechJob) {
        isAbortedForDisconnect.set(false)
        val startMs = System.currentTimeMillis()

        // 0. Voice output OFF guard
        if (job.voiceMode == VoiceOutputMode.OFF) {
            recordOutcome(job, DeliveryOutcome.SUPPRESSED_NO_BT, "Voice output is set to Off", null)
            return
        }

        // 1. Active call guard
        if (callGuard.isInActiveCall()) {
            recordOutcome(job, DeliveryOutcome.SUPPRESSED_CALL, "Active cellular/VoIP call detected — voice muted", null)
            return
        }

        // 2. Voice routing guard (any Bluetooth audio / wired headset vs built-in speaker)
        val headset = btMonitor.currentHeadsetStatus()
        if (!headset.connected && job.voiceMode == VoiceOutputMode.BLUETOOTH_ONLY) {
            recordOutcome(
                job,
                DeliveryOutcome.SUPPRESSED_NO_BT,
                "No Bluetooth/headset connected — speaker fallback disabled",
                null
            )
            return
        }
        activeJobRequiresBtAbort = headset.connected && job.voiceMode == VoiceOutputMode.BLUETOOTH_ONLY

        // 3. Acquire navigation-priority audio focus
        val focusGranted = requestNavigationAudioFocus(job.duckingEnabled)
        if (!focusGranted) {
            recordOutcome(job, DeliveryOutcome.FOCUS_DENIED, "Audio focus denied by system", null)
            return
        }

        try {
            var usedFallback = false
            val playedOk = when {
                job.streamGemini && !job.text.isNullOrBlank() -> {
                    val streamed = tryStreamGeminiTts(job)
                    if (streamed || isAbortedForDisconnect.get()) {
                        streamed
                    } else {
                        usedFallback = true
                        playFallbackAudio(job)
                    }
                }
                !job.wavFilePath.isNullOrBlank() -> {
                    val played = playWavPath(job.wavFilePath)
                    if (played || isAbortedForDisconnect.get()) {
                        played
                    } else if (!job.text.isNullOrBlank()) {
                        usedFallback = true
                        speakWithSystemTts(job.id, job.text, job.languageTag)
                    } else {
                        false
                    }
                }
                else -> {
                    speakWithSystemTts(job.id, job.text.orEmpty(), job.languageTag)
                }
            }

            val elapsed = System.currentTimeMillis() - startMs
            val route = if (headset.connected) headset.deviceNames.joinToString() else "Phone Speaker"
            when {
                isAbortedForDisconnect.get() -> {
                    recordOutcome(
                        job,
                        DeliveryOutcome.BT_DISCONNECTED_MID_PLAY,
                        "Aborted mid-speech to prevent phone speaker leak",
                        elapsed
                    )
                }
                playedOk && usedFallback -> {
                    recordOutcome(
                        job,
                        DeliveryOutcome.TIMEOUT_FALLBACK,
                        "Fallback spoken via $route",
                        elapsed
                    )
                }
                playedOk -> {
                    recordOutcome(
                        job,
                        DeliveryOutcome.DELIVERED,
                        "Spoken via $route (${job.providerTier})",
                        elapsed
                    )
                }
                else -> {
                    recordOutcome(
                        job,
                        DeliveryOutcome.FAILED,
                        "Playback failed or TTS engine unavailable",
                        elapsed
                    )
                }
            }
        } finally {
            activeJobRequiresBtAbort = false
            abandonFocus()
        }
    }

    private suspend fun tryStreamGeminiTts(job: SpeechJob): Boolean {
        val apiKey = secretStorage.getSecret(SecretStorage.KEY_GEMINI_API).orEmpty()
        if (apiKey.isBlank()) return false
        val player = PcmStreamPlayer(24_000)
        currentPcmPlayer = player
        var started = false
        val config = ProviderConfig(
            apiKey = apiKey,
            ttsModel = job.ttsModel,
            voiceName = job.ttsVoice,
            timeoutMs = 15_000L
        )
        return try {
            val result = geminiClient.streamPcm(
                text = job.text.orEmpty(),
                style = job.style,
                config = config
            ) { chunk ->
                if (isAbortedForDisconnect.get()) return@streamPcm
                if (!started) {
                    // Discard empty or tiny leading zero-byte chunks
                    if (chunk.size <= 4 && chunk.all { it == 0.toByte() }) return@streamPcm
                    player.prepare()
                    started = true
                }
                player.writePcm(chunk)
            }
            result.isSuccess && started && !isAbortedForDisconnect.get()
        } finally {
            player.release()
            currentPcmPlayer = null
        }
    }

    private suspend fun playFallbackAudio(job: SpeechJob): Boolean {
        val fb = job.fallbackWavPath
        if (!fb.isNullOrBlank() && playWavPath(fb)) return true
        return if (!job.text.isNullOrBlank()) {
            speakWithSystemTts(job.id, job.text, job.languageTag)
        } else {
            false
        }
    }

    private fun playWavPath(wavPath: String): Boolean {
        val file = File(wavPath)
        if (!file.exists() || file.length() <= 44L) return false
        val player = PcmStreamPlayer(24_000)
        currentPcmPlayer = player
        return try {
            player.playWavBytes(file.readBytes())
        } finally {
            currentPcmPlayer = null
        }
    }

    private suspend fun speakWithSystemTts(utteranceId: String, text: String, langTag: String): Boolean {
        if (text.isBlank()) return false
        val ready = withTimeoutOrNull(5_000L) { ttsReady.await() } ?: false
        val engine = tts ?: return false
        if (!ready) return false

        val locale = Locale.forLanguageTag(langTag)
        engine.language = locale
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        engine.setAudioAttributes(attrs)

        val done = CompletableDeferred<Boolean>()
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) {
                if (id == utteranceId) done.complete(!isAbortedForDisconnect.get())
            }
            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) {
                if (id == utteranceId) done.complete(false)
            }
            override fun onStop(id: String?, interrupted: Boolean) {
                if (id == utteranceId) done.complete(false)
            }
        })

        val res = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        if (res != TextToSpeech.SUCCESS) return false
        return withTimeoutOrNull(30_000L) { done.await() } ?: false
    }

    private fun recordOutcome(
        job: SpeechJob,
        outcome: DeliveryOutcome,
        detail: String,
        latencyMs: Long?
    ) {
        DeliveryLogStore.record(
            label = job.label,
            channel = DeliveryChannel.VOICE_TWS,
            outcome = outcome,
            detail = detail,
            latencyMs = latencyMs
        )
        runCatching {
            serviceScope.launch {
                visitAndDeliveryDao.insertDelivery(
                    ReminderDeliveryEntity(
                        id = UUID.randomUUID().toString(),
                        visitId = job.visitId,
                        taskId = job.taskId,
                        placeId = job.placeId,
                        channel = DeliveryChannel.VOICE_TWS.name,
                        outcome = outcome.name,
                        failureReason = if (outcome == DeliveryOutcome.DELIVERED) null else detail,
                        latencyMs = latencyMs,
                        providerTier = job.providerTier,
                        deliveredAt = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    private fun requestNavigationAudioFocus(duckingEnabled: Boolean): Boolean {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val gain = if (duckingEnabled) {
            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
        } else {
            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
        }
        val req = AudioFocusRequest.Builder(gain)
            .setAudioAttributes(attrs)
            .setWillPauseWhenDucked(false)
            .setAcceptsDelayedFocusGain(false)
            .setOnAudioFocusChangeListener { change ->
                if (change == AudioManager.AUDIOFOCUS_LOSS && callGuard.isInActiveCall()) {
                    abortActivePlayback("Audio focus lost to call")
                }
            }
            .build()
        activeFocusRequest = req
        return audioManager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abandonFocus() {
        activeFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        activeFocusRequest = null
    }

    private fun abortActivePlayback(reason: String) {
        if (isAbortedForDisconnect.compareAndSet(false, true)) {
            currentPcmPlayer?.abort()
            runCatching { tts?.stop() }
            DeliveryLogStore.updateProximityStatus("Voice aborted: $reason")
        }
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                FOREGROUND_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(FOREGROUND_ID, notification)
        }
    }

    private fun buildOngoingNotification(companionName: String, text: String): Notification {
        return NotificationCompat.Builder(this, ReminderDeliveryEngine.CHANNEL_SERVICES)
            .setSmallIcon(android.R.drawable.ic_lock_silent_mode_off)
            .setContentTitle("$companionName · Voice Reminder")
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    companion object {
        private const val FOREGROUND_ID = 2001
        private const val EXTRA_LABEL = "extra_label"
        private const val EXTRA_COMPANION_NAME = "extra_companion_name"
        private const val EXTRA_TEXT = "extra_text"
        private const val EXTRA_WAV_PATH = "extra_wav_path"
        private const val EXTRA_FALLBACK_WAV_PATH = "extra_fallback_wav_path"
        private const val EXTRA_STREAM_GEMINI = "extra_stream_gemini"
        private const val EXTRA_STYLE = "extra_style"
        private const val EXTRA_TTS_MODEL = "extra_tts_model"
        private const val EXTRA_TTS_VOICE = "extra_tts_voice"
        private const val EXTRA_LANG_TAG = "extra_lang_tag"
        private const val EXTRA_ALLOW_SPEAKER = "extra_allow_speaker"
        private const val EXTRA_VOICE_MODE = "extra_voice_mode"
        private const val EXTRA_DUCKING = "extra_ducking"
        private const val EXTRA_TASK_ID = "extra_task_id"
        private const val EXTRA_PLACE_ID = "extra_place_id"
        private const val EXTRA_VISIT_ID = "extra_visit_id"
        private const val EXTRA_PROVIDER_TIER = "extra_provider_tier"

        fun enqueueSpeech(
            context: Context,
            label: String,
            text: String,
            languageTag: String = "id-ID",
            allowSpeaker: Boolean = false,
            voiceMode: VoiceOutputMode = if (allowSpeaker) VoiceOutputMode.BLUETOOTH_AND_SPEAKER else VoiceOutputMode.BLUETOOTH_ONLY,
            duckingEnabled: Boolean = true,
            companionName: String = CompanionIdentity.DEFAULT_COMPANION_NAME,
            taskId: String? = null,
            placeId: String? = null,
            visitId: String? = null
        ) {
            if (voiceMode == VoiceOutputMode.OFF) {
                DeliveryLogStore.record(
                    label = label,
                    channel = DeliveryChannel.VOICE_TWS,
                    outcome = DeliveryOutcome.SUPPRESSED_NO_BT,
                    detail = "Voice output is set to Off"
                )
                return
            }
            val intent = Intent(context, ReminderPlaybackService::class.java).apply {
                putExtra(EXTRA_LABEL, label)
                putExtra(EXTRA_COMPANION_NAME, companionName)
                putExtra(EXTRA_TEXT, text)
                putExtra(EXTRA_LANG_TAG, languageTag)
                putExtra(EXTRA_ALLOW_SPEAKER, voiceMode == VoiceOutputMode.BLUETOOTH_AND_SPEAKER)
                putExtra(EXTRA_VOICE_MODE, voiceMode.name)
                putExtra(EXTRA_DUCKING, duckingEnabled)
                taskId?.let { putExtra(EXTRA_TASK_ID, it) }
                placeId?.let { putExtra(EXTRA_PLACE_ID, it) }
                visitId?.let { putExtra(EXTRA_VISIT_ID, it) }
                putExtra(EXTRA_PROVIDER_TIER, "SYSTEM")
            }
            runCatching { context.startForegroundService(intent) }.onFailure { err ->
                DeliveryLogStore.record(
                    label = label,
                    channel = DeliveryChannel.VOICE_TWS,
                    outcome = DeliveryOutcome.FAILED,
                    detail = "Cannot start voice service: ${err.message}"
                )
            }
        }

        fun enqueueGeminiStream(
            context: Context,
            label: String,
            text: String,
            style: String,
            ttsModel: String,
            ttsVoice: String,
            languageTag: String = "id-ID",
            fallbackWavPath: String? = null,
            voiceMode: VoiceOutputMode = VoiceOutputMode.BLUETOOTH_ONLY,
            duckingEnabled: Boolean = true,
            companionName: String = CompanionIdentity.DEFAULT_COMPANION_NAME,
            taskId: String? = null,
            placeId: String? = null,
            visitId: String? = null
        ) {
            if (voiceMode == VoiceOutputMode.OFF) return
            val intent = Intent(context, ReminderPlaybackService::class.java).apply {
                putExtra(EXTRA_LABEL, label)
                putExtra(EXTRA_COMPANION_NAME, companionName)
                putExtra(EXTRA_TEXT, text)
                putExtra(EXTRA_STREAM_GEMINI, true)
                putExtra(EXTRA_STYLE, style)
                putExtra(EXTRA_TTS_MODEL, ttsModel)
                putExtra(EXTRA_TTS_VOICE, ttsVoice)
                fallbackWavPath?.let { putExtra(EXTRA_FALLBACK_WAV_PATH, it) }
                putExtra(EXTRA_LANG_TAG, languageTag)
                putExtra(EXTRA_VOICE_MODE, voiceMode.name)
                putExtra(EXTRA_ALLOW_SPEAKER, voiceMode == VoiceOutputMode.BLUETOOTH_AND_SPEAKER)
                putExtra(EXTRA_DUCKING, duckingEnabled)
                taskId?.let { putExtra(EXTRA_TASK_ID, it) }
                placeId?.let { putExtra(EXTRA_PLACE_ID, it) }
                visitId?.let { putExtra(EXTRA_VISIT_ID, it) }
                putExtra(EXTRA_PROVIDER_TIER, "GEMINI_AI")
            }
            runCatching { context.startForegroundService(intent) }.onFailure { err ->
                DeliveryLogStore.record(
                    label = label,
                    channel = DeliveryChannel.VOICE_TWS,
                    outcome = DeliveryOutcome.FAILED,
                    detail = "Cannot start voice service: ${err.message}"
                )
            }
        }

        fun enqueueWavFile(
            context: Context,
            label: String,
            wavFilePath: String,
            fallbackText: String? = null,
            languageTag: String = "id-ID",
            allowSpeaker: Boolean = false,
            voiceMode: VoiceOutputMode = if (allowSpeaker) VoiceOutputMode.BLUETOOTH_AND_SPEAKER else VoiceOutputMode.BLUETOOTH_ONLY,
            duckingEnabled: Boolean = true,
            companionName: String = CompanionIdentity.DEFAULT_COMPANION_NAME,
            taskId: String? = null,
            placeId: String? = null,
            visitId: String? = null
        ) {
            if (voiceMode == VoiceOutputMode.OFF) return
            val intent = Intent(context, ReminderPlaybackService::class.java).apply {
                putExtra(EXTRA_LABEL, label)
                putExtra(EXTRA_COMPANION_NAME, companionName)
                putExtra(EXTRA_WAV_PATH, wavFilePath)
                fallbackText?.let { putExtra(EXTRA_TEXT, it) }
                putExtra(EXTRA_LANG_TAG, languageTag)
                putExtra(EXTRA_ALLOW_SPEAKER, voiceMode == VoiceOutputMode.BLUETOOTH_AND_SPEAKER)
                putExtra(EXTRA_VOICE_MODE, voiceMode.name)
                putExtra(EXTRA_DUCKING, duckingEnabled)
                taskId?.let { putExtra(EXTRA_TASK_ID, it) }
                placeId?.let { putExtra(EXTRA_PLACE_ID, it) }
                visitId?.let { putExtra(EXTRA_VISIT_ID, it) }
                putExtra(EXTRA_PROVIDER_TIER, "GEMINI_CACHE")
            }
            runCatching { context.startForegroundService(intent) }.onFailure { err ->
                DeliveryLogStore.record(
                    label = label,
                    channel = DeliveryChannel.VOICE_TWS,
                    outcome = DeliveryOutcome.FAILED,
                    detail = "Cannot start voice service: ${err.message}"
                )
            }
        }
    }
}
