package com.lbr.app.data.local.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.lbr.app.domain.model.CompanionIdentity
import com.lbr.app.domain.model.CompanionSettings
import com.lbr.app.domain.model.PrivacyMode
import com.lbr.app.domain.model.ReminderIntensity
import com.lbr.app.domain.model.TtsTier
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.lbrSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "lbr_companion_settings"
)

@Singleton
class CompanionSettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context
) : SettingsStore {

    override val settings: Flow<CompanionSettings> = context.lbrSettingsDataStore.data.map { p ->
        val default = CompanionSettings()
        CompanionSettings(
            onboardingCompleted = p[K_ONBOARDING_DONE] ?: default.onboardingCompleted,
            identity = CompanionIdentity(
                companionName = p[K_COMPANION_NAME] ?: default.identity.companionName,
                companionAvatarPath = p[K_AVATAR_PATH],
                companionAvatarUpdatedAt = p[K_AVATAR_UPDATED_AT] ?: 0L,
                accentHex = p[K_ACCENT_HEX] ?: default.identity.accentHex,
                userNickname = p[K_USER_NICKNAME] ?: default.identity.userNickname,
                vibe = p[K_VIBE] ?: default.identity.vibe,
                customPersonaPrompt = p[K_CUSTOM_PERSONA] ?: default.identity.customPersonaPrompt,
                languageMode = p[K_LANGUAGE_MODE] ?: default.identity.languageMode
            ),
            useDarkTheme = p[K_DARK_THEME] ?: default.useDarkTheme,
            ttsTier = p[K_TTS_TIER]?.let { runCatching { TtsTier.valueOf(it) }.getOrNull() } ?: default.ttsTier,
            brainModel = p[K_BRAIN_MODEL] ?: default.brainModel,
            ttsModel = p[K_TTS_MODEL] ?: default.ttsModel,
            liveModel = p[K_LIVE_MODEL] ?: default.liveModel,
            ttsVoiceName = p[K_TTS_VOICE] ?: default.ttsVoiceName,
            liveVoiceName = p[K_LIVE_VOICE] ?: default.liveVoiceName,
            careNudgeFrequency = p[K_CARE_FREQ] ?: default.careNudgeFrequency,
            defaultOuterRadiusMeters = p[K_OUTER_RADIUS] ?: default.defaultOuterRadiusMeters,
            defaultInnerRadiusMeters = p[K_INNER_RADIUS] ?: default.defaultInnerRadiusMeters,
            reminderIntensity = p[K_INTENSITY]?.let { runCatching { ReminderIntensity.valueOf(it) }.getOrNull() }
                ?: default.reminderIntensity,
            doubleRingEnabled = p[K_DOUBLE_RING] ?: default.doubleRingEnabled,
            speedAwareLeadEnabled = p[K_SPEED_LEAD] ?: default.speedAwareLeadEnabled,
            exitWarningEnabled = p[K_EXIT_WARNING] ?: default.exitWarningEnabled,
            leavingSoonEnabled = p[K_LEAVING_SOON] ?: default.leavingSoonEnabled,
            adaptiveTrackingEnabled = p[K_ADAPTIVE_TRACKING] ?: default.adaptiveTrackingEnabled,
            twsOnlyVoice = p[K_TWS_ONLY] ?: default.twsOnlyVoice,
            audioDuckingEnabled = p[K_DUCKING] ?: default.audioDuckingEnabled,
            lockscreenRedaction = p[K_LOCKSCREEN_REDACT] ?: default.lockscreenRedaction,
            speakerFallbackOptIn = p[K_SPEAKER_OPT_IN] ?: default.speakerFallbackOptIn,
            overlayEnabled = p[K_OVERLAY] ?: default.overlayEnabled,
            fullScreenPopupEnabled = p[K_FULLSCREEN] ?: default.fullScreenPopupEnabled,
            privacyMode = p[K_PRIVACY_MODE]?.let { runCatching { PrivacyMode.valueOf(it) }.getOrNull() }
                ?: default.privacyMode,
            routineLearningEnabled = p[K_ROUTINE_LEARNING] ?: default.routineLearningEnabled,
            shareRoutineWithAi = p[K_SHARE_ROUTINE] ?: default.shareRoutineWithAi,
            shareHabitsWithAi = p[K_SHARE_HABITS] ?: default.shareHabitsWithAi,
            shareSpokenHistoryWithAi = p[K_SHARE_HISTORY] ?: default.shareSpokenHistoryWithAi,
            historyRetentionDays = p[K_RETENTION_DAYS] ?: default.historyRetentionDays,
            googleTasksSyncEnabled = p[K_GOOGLE_TASKS_SYNC] ?: default.googleTasksSyncEnabled,
            cloudMemorySyncEnabled = p[K_CLOUD_MEMORY_SYNC] ?: default.cloudMemorySyncEnabled
        )
    }

    override suspend fun update(transform: (CompanionSettings) -> CompanionSettings) {
        context.lbrSettingsDataStore.edit { p ->
            val current = CompanionSettings(
                onboardingCompleted = p[K_ONBOARDING_DONE] ?: false,
                identity = CompanionIdentity(
                    companionName = p[K_COMPANION_NAME] ?: CompanionIdentity.DEFAULT_COMPANION_NAME,
                    companionAvatarPath = p[K_AVATAR_PATH],
                    companionAvatarUpdatedAt = p[K_AVATAR_UPDATED_AT] ?: 0L,
                    accentHex = p[K_ACCENT_HEX] ?: CompanionIdentity.DEFAULT_ACCENT_HEX,
                    userNickname = p[K_USER_NICKNAME] ?: CompanionIdentity.DEFAULT_USER_NICKNAME,
                    vibe = p[K_VIBE] ?: "Casual sister-like",
                    customPersonaPrompt = p[K_CUSTOM_PERSONA] ?: "",
                    languageMode = p[K_LANGUAGE_MODE] ?: "Mixed Indonesian-English"
                ),
                useDarkTheme = p[K_DARK_THEME] ?: true,
                ttsTier = p[K_TTS_TIER]?.let { runCatching { TtsTier.valueOf(it) }.getOrNull() } ?: TtsTier.SYSTEM,
                brainModel = p[K_BRAIN_MODEL] ?: "gemini-3.5-flash-lite",
                ttsModel = p[K_TTS_MODEL] ?: "gemini-3.8-flash-lite-tts",
                liveModel = p[K_LIVE_MODEL] ?: "gemini-live-1",
                ttsVoiceName = p[K_TTS_VOICE] ?: "Kore",
                liveVoiceName = p[K_LIVE_VOICE] ?: "Fola",
                careNudgeFrequency = p[K_CARE_FREQ] ?: "Gentle",
                defaultOuterRadiusMeters = p[K_OUTER_RADIUS] ?: 500,
                defaultInnerRadiusMeters = p[K_INNER_RADIUS] ?: 150,
                reminderIntensity = p[K_INTENSITY]?.let { runCatching { ReminderIntensity.valueOf(it) }.getOrNull() }
                    ?: ReminderIntensity.BALANCED,
                doubleRingEnabled = p[K_DOUBLE_RING] ?: true,
                speedAwareLeadEnabled = p[K_SPEED_LEAD] ?: true,
                exitWarningEnabled = p[K_EXIT_WARNING] ?: true,
                leavingSoonEnabled = p[K_LEAVING_SOON] ?: false,
                adaptiveTrackingEnabled = p[K_ADAPTIVE_TRACKING] ?: true,
                twsOnlyVoice = p[K_TWS_ONLY] ?: true,
                audioDuckingEnabled = p[K_DUCKING] ?: true,
                lockscreenRedaction = p[K_LOCKSCREEN_REDACT] ?: true,
                speakerFallbackOptIn = p[K_SPEAKER_OPT_IN] ?: false,
                overlayEnabled = p[K_OVERLAY] ?: false,
                fullScreenPopupEnabled = p[K_FULLSCREEN] ?: false,
                privacyMode = p[K_PRIVACY_MODE]?.let { runCatching { PrivacyMode.valueOf(it) }.getOrNull() }
                    ?: PrivacyMode.STRICT_OFFLINE,
                routineLearningEnabled = p[K_ROUTINE_LEARNING] ?: true,
                shareRoutineWithAi = p[K_SHARE_ROUTINE] ?: true,
                shareHabitsWithAi = p[K_SHARE_HABITS] ?: true,
                shareSpokenHistoryWithAi = p[K_SHARE_HISTORY] ?: true,
                historyRetentionDays = p[K_RETENTION_DAYS] ?: 30,
                googleTasksSyncEnabled = p[K_GOOGLE_TASKS_SYNC] ?: false,
                cloudMemorySyncEnabled = p[K_CLOUD_MEMORY_SYNC] ?: false
            )
            val next = transform(current)
            p[K_ONBOARDING_DONE] = next.onboardingCompleted
            p[K_COMPANION_NAME] = next.identity.companionName
            if (next.identity.companionAvatarPath != null) {
                p[K_AVATAR_PATH] = next.identity.companionAvatarPath
            } else {
                p.remove(K_AVATAR_PATH)
            }
            p[K_AVATAR_UPDATED_AT] = next.identity.companionAvatarUpdatedAt
            p[K_ACCENT_HEX] = next.identity.accentHex
            p[K_USER_NICKNAME] = next.identity.userNickname
            p[K_VIBE] = next.identity.vibe
            p[K_CUSTOM_PERSONA] = next.identity.customPersonaPrompt
            p[K_LANGUAGE_MODE] = next.identity.languageMode
            p[K_DARK_THEME] = next.useDarkTheme
            p[K_TTS_TIER] = next.ttsTier.name
            p[K_BRAIN_MODEL] = next.brainModel
            p[K_TTS_MODEL] = next.ttsModel
            p[K_LIVE_MODEL] = next.liveModel
            p[K_TTS_VOICE] = next.ttsVoiceName
            p[K_LIVE_VOICE] = next.liveVoiceName
            p[K_CARE_FREQ] = next.careNudgeFrequency
            p[K_OUTER_RADIUS] = next.defaultOuterRadiusMeters
            p[K_INNER_RADIUS] = next.defaultInnerRadiusMeters
            p[K_INTENSITY] = next.reminderIntensity.name
            p[K_DOUBLE_RING] = next.doubleRingEnabled
            p[K_SPEED_LEAD] = next.speedAwareLeadEnabled
            p[K_EXIT_WARNING] = next.exitWarningEnabled
            p[K_LEAVING_SOON] = next.leavingSoonEnabled
            p[K_ADAPTIVE_TRACKING] = next.adaptiveTrackingEnabled
            p[K_TWS_ONLY] = next.twsOnlyVoice
            p[K_DUCKING] = next.audioDuckingEnabled
            p[K_LOCKSCREEN_REDACT] = next.lockscreenRedaction
            p[K_SPEAKER_OPT_IN] = next.speakerFallbackOptIn
            p[K_OVERLAY] = next.overlayEnabled
            p[K_FULLSCREEN] = next.fullScreenPopupEnabled
            p[K_PRIVACY_MODE] = next.privacyMode.name
            p[K_ROUTINE_LEARNING] = next.routineLearningEnabled
            p[K_SHARE_ROUTINE] = next.shareRoutineWithAi
            p[K_SHARE_HABITS] = next.shareHabitsWithAi
            p[K_SHARE_HISTORY] = next.shareSpokenHistoryWithAi
            p[K_RETENTION_DAYS] = next.historyRetentionDays
            p[K_GOOGLE_TASKS_SYNC] = next.googleTasksSyncEnabled
            p[K_CLOUD_MEMORY_SYNC] = next.cloudMemorySyncEnabled
        }
    }

    companion object {
        private val K_ONBOARDING_DONE = booleanPreferencesKey("onboarding_completed")
        private val K_COMPANION_NAME = stringPreferencesKey("companion_name")
        private val K_AVATAR_PATH = stringPreferencesKey("companion_avatar_path")
        private val K_AVATAR_UPDATED_AT = longPreferencesKey("companion_avatar_updated_at")
        private val K_ACCENT_HEX = longPreferencesKey("accent_hex")
        private val K_USER_NICKNAME = stringPreferencesKey("user_nickname")
        private val K_VIBE = stringPreferencesKey("vibe")
        private val K_CUSTOM_PERSONA = stringPreferencesKey("custom_persona_prompt")
        private val K_LANGUAGE_MODE = stringPreferencesKey("language_mode")
        private val K_DARK_THEME = booleanPreferencesKey("use_dark_theme")
        private val K_TTS_TIER = stringPreferencesKey("tts_tier")
        private val K_BRAIN_MODEL = stringPreferencesKey("brain_model")
        private val K_TTS_MODEL = stringPreferencesKey("tts_model")
        private val K_LIVE_MODEL = stringPreferencesKey("live_model")
        private val K_TTS_VOICE = stringPreferencesKey("tts_voice_name")
        private val K_LIVE_VOICE = stringPreferencesKey("live_voice_name")
        private val K_CARE_FREQ = stringPreferencesKey("care_nudge_frequency")
        private val K_OUTER_RADIUS = intPreferencesKey("default_outer_radius_m")
        private val K_INNER_RADIUS = intPreferencesKey("default_inner_radius_m")
        private val K_INTENSITY = stringPreferencesKey("reminder_intensity")
        private val K_DOUBLE_RING = booleanPreferencesKey("double_ring_enabled")
        private val K_SPEED_LEAD = booleanPreferencesKey("speed_aware_lead_enabled")
        private val K_EXIT_WARNING = booleanPreferencesKey("exit_warning_enabled")
        private val K_LEAVING_SOON = booleanPreferencesKey("leaving_soon_enabled")
        private val K_ADAPTIVE_TRACKING = booleanPreferencesKey("adaptive_tracking_enabled")
        private val K_TWS_ONLY = booleanPreferencesKey("tws_only_voice")
        private val K_DUCKING = booleanPreferencesKey("audio_ducking_enabled")
        private val K_LOCKSCREEN_REDACT = booleanPreferencesKey("lockscreen_redaction")
        private val K_SPEAKER_OPT_IN = booleanPreferencesKey("speaker_fallback_opt_in")
        private val K_OVERLAY = booleanPreferencesKey("overlay_enabled")
        private val K_FULLSCREEN = booleanPreferencesKey("fullscreen_popup_enabled")
        private val K_PRIVACY_MODE = stringPreferencesKey("privacy_mode")
        private val K_ROUTINE_LEARNING = booleanPreferencesKey("routine_learning_enabled")
        private val K_SHARE_ROUTINE = booleanPreferencesKey("share_routine_with_ai")
        private val K_SHARE_HABITS = booleanPreferencesKey("share_habits_with_ai")
        private val K_SHARE_HISTORY = booleanPreferencesKey("share_spoken_history_with_ai")
        private val K_RETENTION_DAYS = intPreferencesKey("history_retention_days")
        private val K_GOOGLE_TASKS_SYNC = booleanPreferencesKey("google_tasks_sync_enabled")
        private val K_CLOUD_MEMORY_SYNC = booleanPreferencesKey("cloud_memory_sync_enabled")
    }
}
