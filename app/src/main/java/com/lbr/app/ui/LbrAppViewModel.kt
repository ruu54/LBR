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
import com.lbr.app.data.local.db.ReminderDeliveryEntity
import com.lbr.app.data.local.db.TaskDao
import com.lbr.app.data.local.db.TaskEntity
import com.lbr.app.data.local.db.TriggerMemoryLogEntity
import com.lbr.app.data.local.db.VisitAndDeliveryDao
import com.lbr.app.data.local.media.AvatarImageStorage
import com.lbr.app.data.local.prefs.SettingsStore
import com.lbr.app.data.local.security.SecretStorage
import com.lbr.app.domain.command.AppCommand
import com.lbr.app.domain.command.AppCommandExecutor
import com.lbr.app.domain.command.CommandResult
import com.lbr.app.domain.model.CompanionSettings
import com.lbr.app.domain.model.MemoryType
import com.lbr.app.domain.sync.MemorySyncAdapter
import com.lbr.app.engine.audio.ReminderPlaybackService
import com.lbr.app.engine.delivery.ReminderDeliveryEngine
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID
import javax.inject.Inject

@HiltViewModel
class LbrAppViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsStore: SettingsStore,
    private val secretStorage: SecretStorage,
    private val avatarStorage: AvatarImageStorage,
    private val commandExecutor: AppCommandExecutor,
    private val placeDao: PlaceDao,
    private val taskDao: TaskDao,
    private val visitAndDeliveryDao: VisitAndDeliveryDao,
    private val memoryAndSyncDao: MemoryAndSyncDao,
    val memorySyncAdapter: MemorySyncAdapter
) : ViewModel() {

    val settings: StateFlow<CompanionSettings> = settingsStore.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = CompanionSettings()
    )

    val places: StateFlow<List<PlaceEntity>> = placeDao.observeAllPlaces().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = emptyList()
    )

    val tasks: StateFlow<List<TaskEntity>> = taskDao.observeAllTasks().stateIn(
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

    private val _lastCommandMessage = MutableStateFlow<String?>(null)
    val lastCommandMessage: StateFlow<String?> = _lastCommandMessage.asStateFlow()

    fun updateSettings(transform: (CompanionSettings) -> CompanionSettings) {
        viewModelScope.launch {
            settingsStore.update(transform)
        }
    }

    fun executeCommand(command: AppCommand, onResult: ((CommandResult) -> Unit)? = null) {
        viewModelScope.launch {
            val res = commandExecutor.execute(command)
            _lastCommandMessage.value = res.summary
            onResult?.invoke(res)
        }
    }

    fun completeOnboarding() {
        updateSettings { it.copy(onboardingCompleted = true) }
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
                    Toast.makeText(context, "Could not save photo: ${err.message}", Toast.LENGTH_SHORT).show()
                }
        }
    }

    fun removeAvatar() {
        viewModelScope.launch {
            val currentPath = settings.value.identity.companionAvatarPath
            avatarStorage.delete(currentPath)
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

    fun pinAnchorPlace(
        name: String,
        lat: Double,
        lng: Double,
        isHome: Boolean = false,
        isWork: Boolean = false
    ) {
        viewModelScope.launch {
            val s = settings.value
            val id = when {
                isHome -> "anchor_home"
                isWork -> "anchor_work"
                else -> UUID.randomUUID().toString()
            }
            placeDao.upsertPlace(
                PlaceEntity(
                    id = id,
                    name = name.trim().ifBlank { "Saved Place" },
                    lat = lat,
                    lng = lng,
                    isHomeAnchor = isHome,
                    isWorkAnchor = isWork,
                    outerRadiusM = s.defaultOuterRadiusMeters,
                    innerRadiusM = s.defaultInnerRadiusMeters
                )
            )
            Toast.makeText(context, "Saved place: $name", Toast.LENGTH_SHORT).show()
        }
    }

    fun deletePlace(placeId: String) {
        viewModelScope.launch {
            placeDao.deletePlace(placeId)
        }
    }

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

    fun exportLocalJsonSummary(): String {
        val s = settings.value
        return buildJsonObject {
            put("app", "LBR")
            put("schema_version", 1)
            put("companion_name", s.identity.companionName)
            put("user_nickname", s.identity.userNickname)
            put("vibe", s.identity.vibe)
            put("privacy_mode", s.privacyMode.name)
            put("reminder_intensity", s.reminderIntensity.name)
            put("default_outer_m", s.defaultOuterRadiusMeters)
            put("default_inner_m", s.defaultInnerRadiusMeters)
            put("place_count", places.value.size)
            put("task_count", tasks.value.size)
            put(
                "habit_notes",
                buildJsonArray {
                    habitNotes.value.forEach { n ->
                        add(
                            buildJsonObject {
                                put("id", n.id)
                                put("memory_type", n.memoryType)
                                put("source_app", n.sourceApp)
                                put("content", n.content)
                            }
                        )
                    }
                }
            )
        }.toString()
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
            avatarPath = id.companionAvatarPath
        )
    }

    fun testVoiceWithIdentity() {
        val id = settings.value.identity
        ReminderPlaybackService.enqueueSpeech(
            context = context,
            label = "${id.companionName} Voice Test",
            text = "Eh ${id.userNickname}, ini ${id.companionName}! Test suara lewat earbud berhasil ya.",
            languageTag = "id-ID",
            allowSpeaker = settings.value.speakerFallbackOptIn
        )
    }
}
