package com.lbr.app.engine.orchestrator

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.lbr.app.data.local.db.MemoryAndSyncDao
import com.lbr.app.data.local.db.PlaceDao
import com.lbr.app.data.local.db.ReminderDeliveryEntity
import com.lbr.app.data.local.db.ReminderVisitEntity
import com.lbr.app.data.local.db.TaskDao
import com.lbr.app.data.local.db.TaskPlaceStateEntity
import com.lbr.app.data.local.db.TriggerMemoryLogEntity
import com.lbr.app.data.local.db.VisitAndDeliveryDao
import com.lbr.app.data.local.prefs.SettingsStore
import com.lbr.app.data.local.security.SecretStorage
import com.lbr.app.data.remote.GeminiV1BetaFeasibilityClient
import com.lbr.app.data.remote.ProviderConfig
import com.lbr.app.data.repository.LbrRepository
import com.lbr.app.data.repository.TaskWithDetails
import com.lbr.app.domain.model.CompanionSettings
import com.lbr.app.domain.model.DeliveryChannel
import com.lbr.app.domain.model.DeliveryOutcome
import com.lbr.app.domain.model.PrivacyMode
import com.lbr.app.domain.model.PromptInput
import com.lbr.app.domain.model.ReminderIntensity
import com.lbr.app.domain.model.TriggerType
import com.lbr.app.domain.model.TtsTier
import com.lbr.app.domain.model.VoiceOutputMode
import com.lbr.app.domain.policy.ReminderPolicyEngine
import com.lbr.app.engine.audio.BluetoothAudioMonitor
import com.lbr.app.engine.audio.ReminderPlaybackService
import com.lbr.app.engine.delivery.ReminderDeliveryEngine
import com.lbr.app.engine.delivery.TaskOverlayService
import com.lbr.app.engine.geofence.AnchorStateStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

enum class RingTriggerEvent {
    OUTER_ENTER,
    INNER_ENTER,
    OUTER_EXIT,
    DWELL,
    MANUAL_TEST
}

/**
 * Central production trigger orchestrator implementing:
 * - Double-Ring visit state machine persisted in Room (survives process death)
 * - Per-place disarm-until-exit & cooldown guards
 * - Tier 3 Gemini 3.8 Flash script + streaming TTS on Outer Ring
 * - Cached Escape Plan WAV playback on Inner Ring (with System TTS fallback)
 * - Outer-ring exit warnings when task remains unfinished
 * - 3-way VoiceOutputMode routing (BLUETOOTH_ONLY / BLUETOOTH_AND_SPEAKER / OFF)
 * - Notification + optional Full-Screen Pop-Up + optional Floating Overlay
 */
@Singleton
class ReminderTriggerOrchestrator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: LbrRepository,
    private val placeDao: PlaceDao,
    private val taskDao: TaskDao,
    private val visitAndDeliveryDao: VisitAndDeliveryDao,
    private val memoryDao: MemoryAndSyncDao,
    private val settingsStore: SettingsStore,
    private val secretStorage: SecretStorage,
    private val geminiClient: GeminiV1BetaFeasibilityClient,
    private val anchorStateStore: AnchorStateStore
) {

    suspend fun onGeofenceEvent(placeId: String, event: RingTriggerEvent) {
        val place = placeDao.getPlaceById(placeId) ?: return
        if (place.isMuted) return

        val now = System.currentTimeMillis()
        val settings = settingsStore.settings.first()

        // On outer exit, always check exit warnings first before re-arming
        if (event == RingTriggerEvent.OUTER_EXIT) {
            val eligible = repository.resolveEligibleTasksForPlace(placeId, now)
            for (details in eligible) {
                val triggerType = runCatching { TriggerType.valueOf(details.task.triggerType) }
                    .getOrDefault(TriggerType.ENTER)
                val activeVisit = visitAndDeliveryDao.getActiveVisit(details.task.id, placeId)

                // EXIT-triggered tasks fire on exit
                if (triggerType == TriggerType.EXIT) {
                    if (isArmedAndPastCooldown(details, placeId, now)) {
                        fireReminder(details, place.id, place.name, event, settings, activeVisit, now)
                    }
                    continue
                }

                // Exit warning for unfinished ENTER/DWELL tasks that were visited
                if (activeVisit != null && activeVisit.state != "EXITED") {
                    val intensity = details.task.intensityOverride
                        ?.let { runCatching { ReminderIntensity.valueOf(it) }.getOrNull() }
                        ?: settings.reminderIntensity
                    val shouldWarn = ReminderPolicyEngine.shouldFireOuterExitWarning(
                        intensity = intensity,
                        triggerType = triggerType,
                        taskCompleted = details.task.status == "COMPLETED",
                        exitWarningOptIn = settings.exitWarningEnabled
                    )
                    if (shouldWarn && details.uncheckedItems.isNotEmpty() || (shouldWarn && details.checklist.isEmpty())) {
                        fireReminder(details, place.id, place.name, event, settings, activeVisit, now, isExitWarning = true)
                    }
                }
            }
            // Re-arm all tasks for this place after exiting outer ring
            visitAndDeliveryDao.markVisitsExitedForPlace(placeId, now)
            taskDao.rearmPlaceStatesForPlace(placeId, now)
            return
        }

        val eligible = repository.resolveEligibleTasksForPlace(placeId, now)
        for (details in eligible) {
            val triggerType = runCatching { TriggerType.valueOf(details.task.triggerType) }
                .getOrDefault(TriggerType.ENTER)
            if (triggerType == TriggerType.EXIT) continue
            if (triggerType == TriggerType.DWELL && event != RingTriggerEvent.DWELL) continue

            val intensity = details.task.intensityOverride
                ?.let { runCatching { ReminderIntensity.valueOf(it) }.getOrNull() }
                ?: settings.reminderIntensity
            val activeVisit = visitAndDeliveryDao.getActiveVisit(details.task.id, placeId)

            when (event) {
                RingTriggerEvent.OUTER_ENTER, RingTriggerEvent.DWELL -> {
                    if (!isArmedAndPastCooldown(details, placeId, now)) continue
                    fireReminder(details, place.id, place.name, event, settings, activeVisit, now)
                }

                RingTriggerEvent.INNER_ENTER -> {
                    if (!settings.doubleRingEnabled && activeVisit != null) continue
                    val outerDelivered = activeVisit?.outerEnteredAt != null
                    val outerAcked = activeVisit?.acknowledged == true
                    val shouldSpeak = ReminderPolicyEngine.shouldSpeakInnerRing(
                        intensity = intensity,
                        outerDelivered = outerDelivered,
                        outerAcknowledged = outerAcked
                    )
                    if (!shouldSpeak && outerDelivered) continue
                    fireReminder(details, place.id, place.name, event, settings, activeVisit, now)
                }

                else -> Unit
            }
        }
    }

    suspend fun triggerTaskNowForTest(taskId: String) {
        val details = repository.getTaskWithDetailsOnce(taskId) ?: return
        val settings = settingsStore.settings.first()
        val place = details.resolvedPlaces.firstOrNull()
        val placeId = place?.id ?: "manual_test"
        val placeName = place?.name ?: "Test Location"
        fireReminder(
            details = details,
            placeId = placeId,
            placeName = placeName,
            event = RingTriggerEvent.MANUAL_TEST,
            settings = settings,
            existingVisit = null,
            nowMs = System.currentTimeMillis(),
            bypassAnchorSilence = true
        )
    }

    suspend fun replayTaskVoice(taskId: String, placeId: String?) {
        val details = repository.getTaskWithDetailsOnce(taskId) ?: return
        val settings = settingsStore.settings.first()
        val place = placeId?.let { placeDao.getPlaceById(it) } ?: details.resolvedPlaces.firstOrNull()
        val placeName = place?.name ?: "this place"
        val text = buildFallbackSpeech(details, placeName, settings, isExitWarning = false)
        val effectiveMode = resolveVoiceMode(details, settings)
        val langTag = if (settings.identity.languageMode.contains("English only", ignoreCase = true)) "en-US" else "id-ID"
        val cache = findCachedWav(details, place?.id)
        if (cache != null) {
            ReminderPlaybackService.enqueueWavFile(
                context = context,
                label = "Replay · ${details.task.title}",
                wavFilePath = cache.filePath,
                fallbackText = text,
                languageTag = langTag,
                voiceMode = effectiveMode,
                duckingEnabled = settings.audioDuckingEnabled,
                companionName = settings.identity.companionName,
                taskId = taskId,
                placeId = place?.id
            )
        } else {
            ReminderPlaybackService.enqueueSpeech(
                context = context,
                label = "Replay · ${details.task.title}",
                text = text,
                languageTag = langTag,
                voiceMode = effectiveMode,
                duckingEnabled = settings.audioDuckingEnabled,
                companionName = settings.identity.companionName,
                taskId = taskId,
                placeId = place?.id
            )
        }
    }

    private suspend fun isArmedAndPastCooldown(
        details: TaskWithDetails,
        placeId: String,
        nowMs: Long
    ): Boolean {
        val state = taskDao.getTaskPlaceState(details.task.id, placeId) ?: return true
        if (state.armState == "DISARMED_UNTIL_EXIT") return false
        val lastAt = state.lastTriggeredAt ?: return true
        val cooldownMs = details.task.cooldownMinutes.coerceAtLeast(1) * 60_000L
        return (nowMs - lastAt) >= cooldownMs
    }

    private suspend fun fireReminder(
        details: TaskWithDetails,
        placeId: String,
        placeName: String,
        event: RingTriggerEvent,
        settings: CompanionSettings,
        existingVisit: ReminderVisitEntity?,
        nowMs: Long,
        isExitWarning: Boolean = false,
        bypassAnchorSilence: Boolean = false
    ) {
        val isRealPlace = placeId != "manual_test"
        val visitId = existingVisit?.id ?: UUID.randomUUID().toString()
        if (isRealPlace) {
            val nextState = when (event) {
                RingTriggerEvent.INNER_ENTER -> "INNER_ENTERED"
                RingTriggerEvent.OUTER_EXIT -> "EXITED"
                else -> "OUTER_ENTERED"
            }
            visitAndDeliveryDao.upsertVisit(
                ReminderVisitEntity(
                    id = visitId,
                    taskId = details.task.id,
                    placeId = placeId,
                    state = nextState,
                    outerEnteredAt = existingVisit?.outerEnteredAt ?: if (event == RingTriggerEvent.OUTER_ENTER || event == RingTriggerEvent.DWELL) nowMs else null,
                    innerEnteredAt = if (event == RingTriggerEvent.INNER_ENTER) nowMs else existingVisit?.innerEnteredAt,
                    exitedAt = if (event == RingTriggerEvent.OUTER_EXIT) nowMs else null,
                    acknowledged = existingVisit?.acknowledged ?: false,
                    effectiveOuterM = settings.defaultOuterRadiusMeters
                )
            )
            if (event == RingTriggerEvent.OUTER_ENTER || event == RingTriggerEvent.DWELL) {
                taskDao.upsertTaskPlaceState(
                    TaskPlaceStateEntity(
                        taskId = details.task.id,
                        placeId = placeId,
                        armState = "DISARMED_UNTIL_EXIT",
                        lastTriggeredAt = nowMs
                    )
                )
            }
        }

        val fallbackText = buildFallbackSpeech(details, placeName, settings, isExitWarning)
        val effectiveVoiceMode = resolveVoiceMode(details, settings)
        val btStatus = BluetoothAudioMonitor(context).currentHeadsetStatus()
        val canSpeakNow = when (effectiveVoiceMode) {
            VoiceOutputMode.OFF -> false
            VoiceOutputMode.BLUETOOTH_ONLY -> btStatus.connected && (bypassAnchorSilence || !anchorStateStore.insideAnyAnchor)
            VoiceOutputMode.BLUETOOTH_AND_SPEAKER -> bypassAnchorSilence || !anchorStateStore.insideAnyAnchor || btStatus.connected
        }

        val langTag = if (settings.identity.languageMode.contains("English only", ignoreCase = true)) "en-US" else "id-ID"
        val apiKey = secretStorage.getSecret(SecretStorage.KEY_GEMINI_API).orEmpty()
        val online = isOnline()
        val useGeminiLiveScript = settings.ttsTier == TtsTier.GEMINI_AI &&
            settings.privacyMode != PrivacyMode.STRICT_OFFLINE &&
            apiKey.isNotBlank() &&
            online &&
            (event == RingTriggerEvent.OUTER_ENTER || event == RingTriggerEvent.DWELL || event == RingTriggerEvent.MANUAL_TEST || isExitWarning)

        var spokenText = fallbackText
        var spokenStyle = "warm, casual ${settings.identity.vibe}"
        var usedTier = "SYSTEM"
        val cachedEntry = if (isRealPlace) findCachedWav(details, placeId) else findCachedWav(details, null)

        if (useGeminiLiveScript) {
            val triggerType = if (isExitWarning) TriggerType.EXIT else TriggerType.ENTER
            val habitNotes = if (settings.shareHabitsWithAi) memoryDao.getActiveHabitNotesOnce().take(5).map { it.content } else emptyList()
            val recentLines = if (settings.shareSpokenHistoryWithAi) memoryDao.getRecentSpokenLogsOnce(5).map { it.spokenText } else emptyList()
            val routineSummary = if (settings.shareRoutineWithAi) buildRoutineSummary() else null

            val payload = ReminderPolicyEngine.buildPromptPayload(
                PromptInput(
                    identity = settings.identity,
                    placeName = placeName,
                    triggerType = triggerType,
                    taskTitle = details.task.title,
                    uncheckedItems = details.uncheckedItems.map { it.text },
                    routineSummary = routineSummary,
                    habitNotes = habitNotes,
                    passCount = details.task.passCount,
                    carryoverCount = details.task.carryoverCount,
                    recentSpokenLines = recentLines,
                    allowRoutineContext = settings.shareRoutineWithAi,
                    allowHabitNotes = settings.shareHabitsWithAi,
                    allowSpokenHistory = settings.shareSpokenHistoryWithAi
                ),
                settings.privacyMode
            )
            if (payload != null) {
                val cfg = ProviderConfig(
                    apiKey = apiKey,
                    brainModel = settings.brainModel,
                    ttsModel = settings.ttsModel,
                    voiceName = settings.ttsVoiceName,
                    timeoutMs = 12_000L
                )
                geminiClient.generateReminderScript(payload, cfg).onSuccess { script ->
                    if (script.spokenText.isNotBlank()) {
                        spokenText = script.spokenText
                        spokenStyle = script.style.ifBlank { spokenStyle }
                        usedTier = "GEMINI_AI"
                    }
                }
            }
        }

        // Persist spoken line into memory log
        memoryDao.insertSpokenLog(
            TriggerMemoryLogEntity(
                id = UUID.randomUUID().toString(),
                taskId = details.task.id,
                placeId = if (isRealPlace) placeId else null,
                eventType = event.name,
                spokenText = spokenText,
                styleUsed = spokenStyle,
                triggeredAt = nowMs
            )
        )

        val notifId = (details.task.id.hashCode() and 0x0FFF) + 3000
        ReminderDeliveryEngine.postActionableReminder(
            context = context,
            notificationId = notifId,
            companionName = settings.identity.companionName,
            placeName = placeName,
            message = spokenText,
            silentBecauseVoicePlaying = canSpeakNow,
            redactOnLockScreen = settings.lockscreenRedaction,
            avatarPath = settings.identity.companionAvatarPath,
            taskId = details.task.id,
            placeId = if (isRealPlace) placeId else null,
            visitId = if (isRealPlace) visitId else null,
            enableFullScreenPopup = settings.fullScreenPopupEnabled
        )

        visitAndDeliveryDao.insertDelivery(
            ReminderDeliveryEntity(
                id = UUID.randomUUID().toString(),
                visitId = if (isRealPlace) visitId else null,
                taskId = details.task.id,
                placeId = if (isRealPlace) placeId else null,
                channel = DeliveryChannel.NOTIFICATION.name,
                outcome = DeliveryOutcome.DELIVERED.name,
                providerTier = usedTier,
                deliveredAt = nowMs
            )
        )

        // Optional floating overlay over unlocked apps
        if (settings.overlayEnabled) {
            val subtitle = if (details.uncheckedItems.isNotEmpty()) {
                "${details.uncheckedItems.size} item(s): ${details.uncheckedItems.take(3).joinToString(", ") { it.text }}"
            } else {
                details.task.notes.ifBlank { "Tap to open checklist" }
            }
            TaskOverlayService.show(
                context = context,
                companionName = settings.identity.companionName,
                placeName = placeName,
                taskTitle = details.task.title,
                subtitle = subtitle,
                avatarPath = settings.identity.companionAvatarPath,
                taskId = details.task.id,
                placeId = if (isRealPlace) placeId else null,
                visitId = if (isRealPlace) visitId else null,
                notificationId = notifId
            )
        }

        // Dispatch Voice Playback
        if (canSpeakNow) {
            when {
                event == RingTriggerEvent.INNER_ENTER && cachedEntry != null && File(cachedEntry.filePath).exists() -> {
                    ReminderPlaybackService.enqueueWavFile(
                        context = context,
                        label = "${settings.identity.companionName} · $placeName (Inner)",
                        wavFilePath = cachedEntry.filePath,
                        fallbackText = spokenText,
                        languageTag = langTag,
                        voiceMode = effectiveVoiceMode,
                        duckingEnabled = settings.audioDuckingEnabled,
                        companionName = settings.identity.companionName,
                        taskId = details.task.id,
                        placeId = if (isRealPlace) placeId else null,
                        visitId = if (isRealPlace) visitId else null
                    )
                }
                usedTier == "GEMINI_AI" -> {
                    ReminderPlaybackService.enqueueGeminiStream(
                        context = context,
                        label = "${settings.identity.companionName} · $placeName",
                        text = spokenText,
                        style = spokenStyle,
                        ttsModel = settings.ttsModel,
                        ttsVoice = settings.ttsVoiceName,
                        languageTag = langTag,
                        fallbackWavPath = cachedEntry?.filePath,
                        voiceMode = effectiveVoiceMode,
                        duckingEnabled = settings.audioDuckingEnabled,
                        companionName = settings.identity.companionName,
                        taskId = details.task.id,
                        placeId = if (isRealPlace) placeId else null,
                        visitId = if (isRealPlace) visitId else null
                    )
                }
                cachedEntry != null && File(cachedEntry.filePath).exists() -> {
                    ReminderPlaybackService.enqueueWavFile(
                        context = context,
                        label = "${settings.identity.companionName} · $placeName",
                        wavFilePath = cachedEntry.filePath,
                        fallbackText = spokenText,
                        languageTag = langTag,
                        voiceMode = effectiveVoiceMode,
                        duckingEnabled = settings.audioDuckingEnabled,
                        companionName = settings.identity.companionName,
                        taskId = details.task.id,
                        placeId = if (isRealPlace) placeId else null,
                        visitId = if (isRealPlace) visitId else null
                    )
                }
                else -> {
                    ReminderPlaybackService.enqueueSpeech(
                        context = context,
                        label = "${settings.identity.companionName} · $placeName",
                        text = spokenText,
                        languageTag = langTag,
                        voiceMode = effectiveVoiceMode,
                        duckingEnabled = settings.audioDuckingEnabled,
                        companionName = settings.identity.companionName,
                        taskId = details.task.id,
                        placeId = if (isRealPlace) placeId else null,
                        visitId = if (isRealPlace) visitId else null
                    )
                }
            }
        }
    }

    private fun resolveVoiceMode(details: TaskWithDetails, settings: CompanionSettings): VoiceOutputMode {
        return when (details.task.speakerOverride) {
            true -> VoiceOutputMode.BLUETOOTH_AND_SPEAKER
            false -> VoiceOutputMode.BLUETOOTH_ONLY
            null -> settings.voiceOutputMode
        }
    }

    private suspend fun findCachedWav(details: TaskWithDetails, placeId: String?): com.lbr.app.data.local.db.TtsAudioCacheEntity? {
        val trigger = details.task.triggerType
        if (placeId != null) {
            val specific = taskDao.getAudioCache(details.task.id, placeId, trigger)
            if (specific != null && File(specific.filePath).exists()) return specific
        }
        val neutralKey = ReminderPolicyEngine.resolveAudioCacheKey(details.task.id, null, TriggerType.valueOf(trigger.let { if (it in listOf("ENTER", "EXIT", "DWELL")) it else "ENTER" }), true)
        val neutral = taskDao.getAudioCache(neutralKey.taskId, neutralKey.placeIdKey, neutralKey.triggerType.name)
        return neutral?.takeIf { File(it.filePath).exists() }
    }

    private fun buildFallbackSpeech(
        details: TaskWithDetails,
        placeName: String,
        settings: CompanionSettings,
        isExitWarning: Boolean
    ): String {
        val items = details.uncheckedItems.map { it.text }
        val itemPart = if (items.isEmpty()) details.task.title else "${details.task.title}: ${items.take(4).joinToString(", ")}"
        val englishOnly = settings.identity.languageMode.contains("English only", ignoreCase = true)
        return when {
            isExitWarning && englishOnly -> "Hey ${settings.identity.userNickname}, you're leaving $placeName — still unfinished: $itemPart."
            isExitWarning -> "Eh ${settings.identity.userNickname}, udah keluar dari $placeName nih — belum selesai: $itemPart!"
            englishOnly -> "Hey ${settings.identity.userNickname}, you're near $placeName — don't forget $itemPart."
            else -> "Eh ${settings.identity.userNickname}, bentar lagi lewat $placeName — jangan lupa $itemPart ya!"
        }
    }

    private suspend fun buildRoutineSummary(): String? {
        val events = memoryDao.getRecentRoutineEventsOnce(10)
        if (events.isEmpty()) return null
        val homeExit = events.firstOrNull { it.anchorType == "HOME" && it.transition == "EXIT" }
        val workEnter = events.firstOrNull { it.anchorType == "WORK" && it.transition == "ENTER" }
        val parts = mutableListOf<String>()
        homeExit?.let { parts.add("usually leaves Home around %02d:%02d".format(it.minuteOfDay / 60, it.minuteOfDay % 60)) }
        workEnter?.let { parts.add("arrives at Work around %02d:%02d".format(it.minuteOfDay / 60, it.minuteOfDay % 60)) }
        return parts.joinToString(", ").ifBlank { null }
    }

    private fun isOnline(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
}
