package com.lbr.app.ui

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lbr.app.data.local.db.GeofenceRegistrationEntity
import com.lbr.app.data.local.db.HabitNoteEntity
import com.lbr.app.data.local.db.MemoryAndSyncDao
import com.lbr.app.data.local.db.PlaceDao
import com.lbr.app.data.local.db.PlaceEntity
import com.lbr.app.data.local.db.PlaceTagEntity
import com.lbr.app.data.local.db.ReminderDeliveryEntity
import com.lbr.app.data.local.db.RoutineEventEntity
import com.lbr.app.data.local.db.TaskDao
import com.lbr.app.data.local.db.TaskEntity
import com.lbr.app.data.local.db.TriggerMemoryLogEntity
import com.lbr.app.data.local.db.VisitAndDeliveryDao
import com.lbr.app.data.local.media.AvatarImageStorage
import com.lbr.app.data.local.prefs.SettingsStore
import com.lbr.app.data.local.security.SecretStorage
import com.lbr.app.data.remote.GeminiV1BetaFeasibilityClient
import com.lbr.app.data.remote.GeocodeResult
import com.lbr.app.data.remote.NominatimGeocoder
import com.lbr.app.data.remote.ProviderConfig
import com.lbr.app.data.repository.DraftReminder
import com.lbr.app.data.repository.LbrRepository
import com.lbr.app.data.repository.PlaceWithTags
import com.lbr.app.data.repository.TaskWithDetails
import com.lbr.app.domain.command.AppCommand
import com.lbr.app.domain.command.AppCommandExecutor
import com.lbr.app.domain.command.CommandResult
import com.lbr.app.domain.model.CompanionSettings
import com.lbr.app.domain.model.MemoryType
import com.lbr.app.domain.model.PrivacyMode
import com.lbr.app.domain.model.PromptPayload
import com.lbr.app.domain.model.VoiceOutputMode
import com.lbr.app.domain.sync.MemorySyncAdapter
import com.lbr.app.engine.audio.ReminderPlaybackService
import com.lbr.app.engine.delivery.DeliveryLogStore
import com.lbr.app.engine.delivery.ReminderDeliveryEngine
import com.lbr.app.engine.diagnostics.AppDebugLogStore
import com.lbr.app.engine.geofence.ActivityRecognitionManager
import com.lbr.app.engine.geofence.GeofenceRegistryManager
import com.lbr.app.engine.live.GeminiLiveSessionClient
import com.lbr.app.engine.orchestrator.ReminderTriggerOrchestrator
import com.lbr.app.engine.tts.EscapePlanCacheWorker
import android.os.Build
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.UUID
import javax.inject.Inject

@HiltViewModel
class LbrAppViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsStore: SettingsStore,
    private val secretStorage: SecretStorage,
    private val avatarStorage: AvatarImageStorage,
    private val commandExecutor: AppCommandExecutor,
    private val repository: LbrRepository,
    private val placeDao: PlaceDao,
    private val taskDao: TaskDao,
    private val visitAndDeliveryDao: VisitAndDeliveryDao,
    private val memoryAndSyncDao: MemoryAndSyncDao,
    private val geofenceRegistryManager: GeofenceRegistryManager,
    private val activityRecognitionManager: ActivityRecognitionManager,
    private val orchestrator: ReminderTriggerOrchestrator,
    private val geocoder: NominatimGeocoder,
    private val geminiClient: GeminiV1BetaFeasibilityClient,
    private val okHttpClient: OkHttpClient,
    val memorySyncAdapter: MemorySyncAdapter
) : ViewModel() {

    val settings: StateFlow<CompanionSettings> = settingsStore.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = CompanionSettings()
    )

    val placesWithTags: StateFlow<List<PlaceWithTags>> = repository.placesWithTags.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = emptyList()
    )

    val tags: StateFlow<List<PlaceTagEntity>> = repository.tags.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = emptyList()
    )

    val tasksWithDetails: StateFlow<List<TaskWithDetails>> = repository.tasksWithDetails.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = emptyList()
    )

    val habitNotes: StateFlow<List<HabitNoteEntity>> = memoryAndSyncDao.observeActiveHabitNotes().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = emptyList()
    )

    val spokenLogs: StateFlow<List<TriggerMemoryLogEntity>> = memoryAndSyncDao.observeRecentSpokenLogs().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = emptyList()
    )

    val routineEvents: StateFlow<List<RoutineEventEntity>> = memoryAndSyncDao.observeRoutineEvents().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = emptyList()
    )

    val deliveries: StateFlow<List<ReminderDeliveryEntity>> = visitAndDeliveryDao.observeRecentDeliveries().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = emptyList()
    )

    val geofences: StateFlow<List<GeofenceRegistrationEntity>> = visitAndDeliveryDao.observeGeofenceRegistrations().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = emptyList()
    )

    private val _hasGeminiKey = MutableStateFlow(secretStorage.hasSecret(SecretStorage.KEY_GEMINI_API))
    val hasGeminiKey: StateFlow<Boolean> = _hasGeminiKey.asStateFlow()

    private val _hasMapsKey = MutableStateFlow(secretStorage.hasSecret(SecretStorage.KEY_MAPS_API))
    val hasMapsKey: StateFlow<Boolean> = _hasMapsKey.asStateFlow()

    val hasCrashLog: StateFlow<Boolean> = AppDebugLogStore.hasCrashLog

    val liveSessionClient: GeminiLiveSessionClient = GeminiLiveSessionClient(
        okHttpClient = okHttpClient,
        commandExecutor = commandExecutor,
        onConfirmSaveDraft = { draft -> saveDraftAndSync(draft) }
    )

    init {
        viewModelScope.launch {
            geofenceRegistryManager.syncGeofences()
            activityRecognitionManager.syncTransitions()
        }
    }

    fun getGeminiApiKey(): String? = secretStorage.getSecret(SecretStorage.KEY_GEMINI_API)

    fun updateSettings(transform: (CompanionSettings) -> CompanionSettings) {
        viewModelScope.launch {
            val prevDoubleRing = settings.value.doubleRingEnabled
            settingsStore.update(transform)
            if (settings.value.doubleRingEnabled != prevDoubleRing) {
                geofenceRegistryManager.syncGeofences()
            }
        }
    }

    fun setVoiceOutputMode(mode: VoiceOutputMode) {
        executeCommand(AppCommand.SetVoiceOutputMode(mode))
    }

    fun executeCommand(command: AppCommand, onResult: ((CommandResult) -> Unit)? = null) {
        viewModelScope.launch {
            val res = commandExecutor.execute(command)
            if (command is AppCommand.SetRadius || command is AppCommand.SetFeatureToggle) {
                geofenceRegistryManager.syncGeofences()
            }
            Toast.makeText(context, res.summary, Toast.LENGTH_SHORT).show()
            onResult?.invoke(res)
        }
    }

    fun completeOnboarding() {
        viewModelScope.launch {
            settingsStore.update { it.copy(onboardingCompleted = true) }
            geofenceRegistryManager.syncGeofences()
            activityRecognitionManager.syncTransitions()
        }
    }

    fun resetOnboarding() {
        updateSettings { it.copy(onboardingCompleted = false) }
    }

    fun saveAvatarFromUri(uri: Uri) {
        viewModelScope.launch {
            avatarStorage.saveFromUri(uri)
                .onSuccess { path ->
                    settingsStore.update { s ->
                        s.copy(
                            identity = s.identity.copy(
                                companionAvatarPath = path,
                                companionAvatarUpdatedAt = System.currentTimeMillis()
                            )
                        )
                    }
                    Toast.makeText(context, "Profile picture updated!", Toast.LENGTH_SHORT).show()
                }
                .onFailure { err ->
                    AppDebugLogStore.e("Avatar", "saveAvatarFromUri failed", err)
                    Toast.makeText(context, "Could not save photo: ${err.message}", Toast.LENGTH_SHORT).show()
                }
        }
    }

    fun removeAvatar() {
        viewModelScope.launch {
            avatarStorage.delete(settings.value.identity.companionAvatarPath)
            settingsStore.update { s ->
                s.copy(
                    identity = s.identity.copy(
                        companionAvatarPath = null,
                        companionAvatarUpdatedAt = System.currentTimeMillis()
                    )
                )
            }
            Toast.makeText(context, "Profile picture removed", Toast.LENGTH_SHORT).show()
        }
    }

    fun saveGeminiKey(key: String) {
        secretStorage.putSecret(SecretStorage.KEY_GEMINI_API, key)
        _hasGeminiKey.value = secretStorage.hasSecret(SecretStorage.KEY_GEMINI_API)
        Toast.makeText(context, "Gemini API key encrypted in Keystore", Toast.LENGTH_SHORT).show()
    }

    fun clearGeminiKey() {
        secretStorage.deleteSecret(SecretStorage.KEY_GEMINI_API)
        _hasGeminiKey.value = false
        Toast.makeText(context, "Gemini API key deleted", Toast.LENGTH_SHORT).show()
    }

    fun testGeminiConnection() {
        val key = secretStorage.getSecret(SecretStorage.KEY_GEMINI_API).orEmpty()
        if (key.isBlank()) {
            Toast.makeText(context, "Save a Gemini API key first", Toast.LENGTH_SHORT).show()
            return
        }
        val s = settings.value
        viewModelScope.launch {
            val payload = PromptPayload(
                systemInstruction = "You are ${s.identity.companionName}, speaking warmly to ${s.identity.userNickname}. Respond in 1 short sentence.",
                userPrompt = "Say a quick cheerful hi confirming you're ready.",
                includedRoutine = false,
                includedHabits = false,
                includedHistory = false
            )
            val cfg = ProviderConfig(apiKey = key, brainModel = s.brainModel, timeoutMs = 15_000L)
            geminiClient.generateReminderScript(payload, cfg)
                .onSuccess { res ->
                    Toast.makeText(context, "OK (${res.latencyMs}ms): ${res.spokenText.take(60)}", Toast.LENGTH_LONG).show()
                }
                .onFailure { err ->
                    AppDebugLogStore.w("GeminiTest", "testGeminiConnection failed: ${err.message}", err)
                    Toast.makeText(context, "Failed: ${err.message?.take(80)}", Toast.LENGTH_LONG).show()
                }
        }
    }

    fun saveMapsKey(key: String) {
        secretStorage.putSecret(SecretStorage.KEY_MAPS_API, key)
        _hasMapsKey.value = secretStorage.hasSecret(SecretStorage.KEY_MAPS_API)
        Toast.makeText(context, "Maps API key encrypted in Keystore", Toast.LENGTH_SHORT).show()
    }

    fun clearMapsKey() {
        secretStorage.deleteSecret(SecretStorage.KEY_MAPS_API)
        _hasMapsKey.value = false
        Toast.makeText(context, "Maps API key deleted", Toast.LENGTH_SHORT).show()
    }

    // Places & Tags
    suspend fun searchPlaces(query: String): Result<List<GeocodeResult>> = geocoder.search(query)

    fun savePlaceWithTags(place: PlaceEntity, tagIds: List<String>) {
        viewModelScope.launch {
            runCatching {
                repository.savePlaceWithTags(place, tagIds)
                geofenceRegistryManager.syncGeofences()
                Toast.makeText(context, "Saved place: ${place.name}", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                AppDebugLogStore.e("Places", "Failed to save place '${place.name}'", err)
                Toast.makeText(context, "Failed to save place: ${err.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun pinAnchorPlace(name: String, lat: Double, lng: Double, isHome: Boolean = false, isWork: Boolean = false) {
        val s = settings.value
        val id = when {
            isHome -> "anchor_home"
            isWork -> "anchor_work"
            else -> UUID.randomUUID().toString()
        }
        savePlaceWithTags(
            PlaceEntity(
                id = id,
                name = name.trim().ifBlank { "Saved Place" },
                lat = lat,
                lng = lng,
                isHomeAnchor = isHome,
                isWorkAnchor = isWork,
                outerRadiusM = s.defaultOuterRadiusMeters,
                innerRadiusM = s.defaultInnerRadiusMeters
            ),
            emptyList()
        )
    }

    fun deletePlace(placeId: String) {
        viewModelScope.launch {
            runCatching {
                repository.deletePlace(placeId)
                geofenceRegistryManager.syncGeofences()
            }.onFailure { err ->
                AppDebugLogStore.e("Places", "Failed to delete place id=$placeId", err)
                Toast.makeText(context, "Failed to delete place: ${err.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun createTag(rawName: String) {
        viewModelScope.launch {
            repository.createOrGetTag(rawName)
        }
    }

    fun deleteTag(tagId: String) {
        viewModelScope.launch {
            repository.deleteTag(tagId)
            geofenceRegistryManager.syncGeofences()
        }
    }

    // Tasks
    fun saveTask(
        task: TaskEntity,
        checklist: List<Pair<String, Boolean>>,
        placeIds: List<String>,
        tagIds: List<String>
    ) {
        viewModelScope.launch {
            runCatching {
                val saved = repository.saveTaskWithDetails(task, checklist, placeIds, tagIds)
                EscapePlanCacheWorker.enqueue(context, saved.id)
                geofenceRegistryManager.syncGeofences()
                Toast.makeText(context, "Saved: ${saved.title}", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                AppDebugLogStore.e("Tasks", "Failed to save task '${task.title}'", err)
                Toast.makeText(context, "Failed to save task: ${err.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    suspend fun saveDraftAndSync(draft: DraftReminder): String {
        val saved = repository.saveDraftReminder(draft)
        EscapePlanCacheWorker.enqueue(context, saved.id)
        geofenceRegistryManager.syncGeofences()
        return "Saved reminder: ${saved.title}"
    }

    fun deleteTask(taskId: String) {
        viewModelScope.launch {
            repository.deleteTask(taskId)
            geofenceRegistryManager.syncGeofences()
            Toast.makeText(context, "Reminder deleted", Toast.LENGTH_SHORT).show()
        }
    }

    fun completeTask(taskId: String, createCarryover: Boolean, targetPlaceIds: List<String>, activeDate: String?) {
        viewModelScope.launch {
            val outcome = repository.completeTask(
                taskId = taskId,
                placeId = null,
                createCarryover = createCarryover,
                carryoverPlaceIds = targetPlaceIds,
                carryoverActiveDate = activeDate
            )
            outcome.carryoverTaskId?.let { EscapePlanCacheWorker.enqueue(context, it) }
            geofenceRegistryManager.syncGeofences()
            val msg = if (outcome.carryoverTaskId != null) {
                "Done! Carried over ${outcome.uncheckedRemaining.size} item(s)"
            } else {
                "Task completed!"
            }
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }

    fun reopenTask(taskId: String) {
        viewModelScope.launch {
            repository.reopenTask(taskId)
            geofenceRegistryManager.syncGeofences()
        }
    }

    fun testTriggerTask(taskId: String) {
        viewModelScope.launch {
            orchestrator.triggerTaskNowForTest(taskId)
            Toast.makeText(context, "Triggered reminder test!", Toast.LENGTH_SHORT).show()
        }
    }

    fun resyncGeofences() {
        viewModelScope.launch {
            geofenceRegistryManager.syncGeofences()
            activityRecognitionManager.syncTransitions()
            Toast.makeText(context, "Geofences re-synced", Toast.LENGTH_SHORT).show()
        }
    }

    // Memory
    fun addHabitNote(content: String, memoryType: MemoryType = MemoryType.FACT) {
        val trimmed = content.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            memoryAndSyncDao.upsertHabitNote(
                HabitNoteEntity(
                    id = UUID.randomUUID().toString(),
                    content = trimmed,
                    source = "USER",
                    memoryType = memoryType.name,
                    sourceApp = "lbr_android",
                    createdAt = now,
                    updatedAt = now,
                    deletedAt = null,
                    syncDirty = true
                )
            )
        }
    }

    fun softDeleteHabitNote(noteId: String) {
        viewModelScope.launch {
            memoryAndSyncDao.softDeleteHabitNote(noteId, System.currentTimeMillis())
        }
    }

    suspend fun exportLocalJsonSummary(): String = repository.exportFullJson(settings.value)

    fun buildDebugLogReport(healthLines: List<String>): String {
        val pkgInfo = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
        val versionName = pkgInfo?.versionName ?: "1.0.2"
        val versionCode = if (pkgInfo == null) {
            6L
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.versionCode.toLong()
        }
        val dev = "${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, SDK ${Build.VERSION.SDK_INT})"
        val s = settings.value
        val settingsSummary = buildString {
            append("privacyMode=${s.privacyMode.name}, ttsTier=${s.ttsTier.name}, voiceOutputMode=${s.voiceOutputMode.name}, ")
            append("brainModel=${s.brainModel}, ttsModel=${s.ttsModel}, liveModel=${s.liveModel}, ")
            append("outerRadiusM=${s.defaultOuterRadiusMeters}, innerRadiusM=${s.defaultInnerRadiusMeters}, ")
            append("doubleRing=${s.doubleRingEnabled}")
        }
        val deliveryReport = DeliveryLogStore.formatPlainTextReport(healthLines, dev)
        return AppDebugLogStore.buildExportReport(
            appVersion = "$versionName ($versionCode)",
            deviceSummary = dev,
            settingsSummary = settingsSummary,
            healthLines = healthLines,
            deliveryReport = deliveryReport
        )
    }

    fun exportDebugLog(healthLines: List<String>) {
        val report = buildDebugLogReport(healthLines)
        AppDebugLogStore.shareDebugLog(context, report)
            .onFailure { err ->
                AppDebugLogStore.e("DebugLog", "Failed to share debug log", err)
                Toast.makeText(context, "Could not open share sheet: ${err.message}", Toast.LENGTH_SHORT).show()
            }
    }

    fun clearDebugLogs() {
        AppDebugLogStore.clearLogs()
        Toast.makeText(context, "Debug logs cleared", Toast.LENGTH_SHORT).show()
    }

    fun deleteAllLocalData() {
        viewModelScope.launch {
            avatarStorage.delete(settings.value.identity.companionAvatarPath)
            secretStorage.deleteSecret(SecretStorage.KEY_GEMINI_API)
            secretStorage.deleteSecret(SecretStorage.KEY_MAPS_API)
            _hasGeminiKey.value = false
            _hasMapsKey.value = false
            taskDao.deleteAll()
            placeDao.deleteAll()
            placeDao.deleteAllTags()
            visitAndDeliveryDao.deleteAllDeliveries()
            visitAndDeliveryDao.deleteAllVisits()
            visitAndDeliveryDao.deleteAllGeofences()
            memoryAndSyncDao.deleteAllHabitNotes()
            memoryAndSyncDao.deleteAllSpokenLogs()
            memoryAndSyncDao.deleteAllRoutineEvents()
            memoryAndSyncDao.deleteAllOutbox()
            settingsStore.update { CompanionSettings() }
            Toast.makeText(context, "All local data wiped", Toast.LENGTH_SHORT).show()
        }
    }

    fun testReminderWithIdentity() {
        val id = settings.value.identity
        ReminderDeliveryEngine.postActionableReminder(
            context = context,
            companionName = id.companionName,
            placeName = "Superindo",
            message = "Eh ${id.userNickname}, bentar lagi lewat Superindo — don't forget sabun mandi & sikat gigi ya!",
            silentBecauseVoicePlaying = false,
            redactOnLockScreen = settings.value.lockscreenRedaction,
            avatarPath = id.companionAvatarPath,
            enableFullScreenPopup = settings.value.fullScreenPopupEnabled
        )
    }

    fun testVoiceWithIdentity() {
        val s = settings.value
        val id = s.identity
        val langTag = if (id.languageMode.contains("English only", ignoreCase = true)) "en-US" else "id-ID"
        val modeLabel = when (s.voiceOutputMode) {
            VoiceOutputMode.BLUETOOTH_ONLY -> "Bluetooth"
            VoiceOutputMode.BLUETOOTH_AND_SPEAKER -> "Bluetooth atau speaker"
            VoiceOutputMode.OFF -> "Off"
        }
        val text = "Eh ${id.userNickname}, ini ${id.companionName}! Test suara lewat $modeLabel berhasil ya."
        if (s.voiceOutputMode == VoiceOutputMode.OFF) {
            Toast.makeText(context, "Voice output is currently Off in Settings", Toast.LENGTH_SHORT).show()
            return
        }
        val key = secretStorage.getSecret(SecretStorage.KEY_GEMINI_API).orEmpty()
        if (s.ttsTier == com.lbr.app.domain.model.TtsTier.GEMINI_AI && s.privacyMode != PrivacyMode.STRICT_OFFLINE && key.isNotBlank()) {
            ReminderPlaybackService.enqueueGeminiStream(
                context = context,
                label = "${id.companionName} Voice Test",
                text = text,
                style = "warm, cheerful ${id.vibe}",
                ttsModel = s.ttsModel,
                ttsVoice = s.ttsVoiceName,
                languageTag = langTag,
                voiceMode = s.voiceOutputMode,
                duckingEnabled = s.audioDuckingEnabled,
                companionName = id.companionName
            )
        } else {
            ReminderPlaybackService.enqueueSpeech(
                context = context,
                label = "${id.companionName} Voice Test",
                text = text,
                languageTag = langTag,
                voiceMode = s.voiceOutputMode,
                duckingEnabled = s.audioDuckingEnabled,
                companionName = id.companionName
            )
        }
    }

    override fun onCleared() {
        liveSessionClient.disconnect()
        super.onCleared()
    }
}
