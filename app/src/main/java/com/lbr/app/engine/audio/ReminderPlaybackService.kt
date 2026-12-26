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
import com.lbr.app.domain.model.DeliveryChannel
import com.lbr.app.domain.model.DeliveryOutcome
import com.lbr.app.engine.delivery.DeliveryLogStore
import com.lbr.app.engine.delivery.ReminderDeliveryEngine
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

/**
 * Android 15-compliant mediaPlayback foreground service owning:
 * - Global serial voice queue (zero overlapping speech)
 * - AudioFocusRequest acquisition & failure handling
 * - Active call cancellation (CallStateGuard)
 * - Immediate playback abort if Bluetooth TWS disconnects mid-speech (zero speaker leak)
 */
class ReminderPlaybackService : Service() {

    private data class SpeechJob(
        val id: String,
        val label: String,
        val text: String?,
        val wavFilePath: String?,
        val languageTag: String,
        val allowSpeaker: Boolean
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
    private var activeJobStartedWithHeadset = false
    @Volatile
    private var receiversRegistered = false

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && activeJobStartedWithHeadset) {
                abortActivePlayback("ACTION_AUDIO_BECOMING_NOISY — Bluetooth/headset disconnected")
            }
        }
    }

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            if (activeJobStartedWithHeadset && !btMonitor.currentHeadsetStatus().connected) {
                abortActivePlayback("AudioDeviceCallback — headset removed mid-speech")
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
        startForegroundCompat(buildOngoingNotification("Preparing reminder voice..."))
        val text = intent?.getStringExtra(EXTRA_TEXT)
        val wavPath = intent?.getStringExtra(EXTRA_WAV_PATH)
        val label = intent?.getStringExtra(EXTRA_LABEL).orEmpty().ifBlank { "Voice Test" }
        val lang = intent?.getStringExtra(EXTRA_LANG_TAG).orEmpty().ifBlank { "id-ID" }
        val allowSpeaker = intent?.getBooleanExtra(EXTRA_ALLOW_SPEAKER, false) ?: false

        if (!text.isNullOrBlank() || !wavPath.isNullOrBlank()) {
            pendingJobs.incrementAndGet()
            val sent = queue.trySend(
                SpeechJob(
                    id = UUID.randomUUID().toString(),
                    label = label,
                    text = text,
                    wavFilePath = wavPath,
                    languageTag = lang,
                    allowSpeaker = allowSpeaker
                )
            )
            if (sent.isFailure) {
                pendingJobs.decrementAndGet()
            }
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

        // 1. Active call guard
        if (callGuard.isInActiveCall()) {
            DeliveryLogStore.record(
                label = job.label,
                channel = DeliveryChannel.VOICE_TWS,
                outcome = DeliveryOutcome.SUPPRESSED_CALL,
                detail = "Active cellular/VoIP call detected — voice muted"
            )
            return
        }

        // 2. Private Bluetooth routing guard
        val headset = btMonitor.currentHeadsetStatus()
        if (!headset.connected && !job.allowSpeaker) {
            DeliveryLogStore.record(
                label = job.label,
                channel = DeliveryChannel.VOICE_TWS,
                outcome = DeliveryOutcome.SUPPRESSED_NO_BT,
                detail = "No TWS/headset connected — speaker fallback disabled"
            )
            return
        }
        activeJobStartedWithHeadset = headset.connected

        // 3. Acquire navigation-priority audio focus
        val focusGranted = requestNavigationAudioFocus()
        if (!focusGranted) {
            DeliveryLogStore.record(
                label = job.label,
                channel = DeliveryChannel.VOICE_TWS,
                outcome = DeliveryOutcome.FOCUS_DENIED,
                detail = "Audio focus denied by system"
            )
            return
        }

        try {
            val playedOk = if (!job.wavFilePath.isNullOrBlank()) {
                val file = File(job.wavFilePath)
                if (file.exists()) {
                    val player = PcmStreamPlayer(24_000)
                    currentPcmPlayer = player
                    val ok = player.playWavBytes(file.readBytes())
                    currentPcmPlayer = null
                    ok
                } else {
                    false
                }
            } else {
                speakWithSystemTts(job.id, job.text.orEmpty(), job.languageTag)
            }

            val elapsed = System.currentTimeMillis() - startMs
            when {
                isAbortedForDisconnect.get() -> {
                    DeliveryLogStore.record(
                        label = job.label,
                        channel = DeliveryChannel.VOICE_TWS,
                        outcome = DeliveryOutcome.BT_DISCONNECTED_MID_PLAY,
                        detail = "Aborted mid-speech to prevent phone speaker leak",
                        latencyMs = elapsed
                    )
                }
                playedOk -> {
                    val route = if (headset.connected) headset.deviceNames.joinToString() else "Phone Speaker (opt-in)"
                    DeliveryLogStore.record(
                        label = job.label,
                        channel = DeliveryChannel.VOICE_TWS,
                        outcome = DeliveryOutcome.DELIVERED,
                        detail = "Spoken via $route",
                        latencyMs = elapsed
                    )
                }
                else -> {
                    DeliveryLogStore.record(
                        label = job.label,
                        channel = DeliveryChannel.VOICE_TWS,
                        outcome = DeliveryOutcome.FAILED,
                        detail = "Playback failed or TTS engine unavailable",
                        latencyMs = elapsed
                    )
                }
            }
        } finally {
            activeJobStartedWithHeadset = false
            abandonFocus()
        }
    }

    private suspend fun speakWithSystemTts(utteranceId: String, text: String, langTag: String): Boolean {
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

    private fun requestNavigationAudioFocus(): Boolean {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attrs)
            .setWillPauseWhenDucked(false)
            .setAcceptsDelayedFocusGain(false)
            .setOnAudioFocusChangeListener { change ->
                // Ignore transient duck from incoming notification pings; abort on full loss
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

    private fun buildOngoingNotification(text: String): Notification {
        return NotificationCompat.Builder(this, ReminderDeliveryEngine.CHANNEL_SERVICES)
            .setSmallIcon(android.R.drawable.ic_lock_silent_mode_off)
            .setContentTitle("Nadia · Voice Reminder")
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    companion object {
        private const val FOREGROUND_ID = 2001
        private const val EXTRA_LABEL = "extra_label"
        private const val EXTRA_TEXT = "extra_text"
        private const val EXTRA_WAV_PATH = "extra_wav_path"
        private const val EXTRA_LANG_TAG = "extra_lang_tag"
        private const val EXTRA_ALLOW_SPEAKER = "extra_allow_speaker"

        fun enqueueSpeech(
            context: Context,
            label: String,
            text: String,
            languageTag: String = "id-ID",
            allowSpeaker: Boolean = false
        ) {
            val intent = Intent(context, ReminderPlaybackService::class.java).apply {
                putExtra(EXTRA_LABEL, label)
                putExtra(EXTRA_TEXT, text)
                putExtra(EXTRA_LANG_TAG, languageTag)
                putExtra(EXTRA_ALLOW_SPEAKER, allowSpeaker)
            }
            context.startForegroundService(intent)
        }

        fun enqueueWavFile(
            context: Context,
            label: String,
            wavFilePath: String,
            allowSpeaker: Boolean = false
        ) {
            val intent = Intent(context, ReminderPlaybackService::class.java).apply {
                putExtra(EXTRA_LABEL, label)
                putExtra(EXTRA_WAV_PATH, wavFilePath)
                putExtra(EXTRA_ALLOW_SPEAKER, allowSpeaker)
            }
            context.startForegroundService(intent)
        }
    }
}
