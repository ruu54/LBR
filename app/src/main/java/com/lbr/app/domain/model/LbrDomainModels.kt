package com.lbr.app.domain.model

enum class ReminderIntensity {
    MINIMAL,
    BALANCED,
    PERSISTENT,
    CUSTOM
}

enum class PrivacyMode {
    STRICT_OFFLINE,
    AI_MINIMAL,
    PERSONALIZED_AI
}

enum class TtsTier {
    SYSTEM,
    OFFLINE_SUPERTONIC,
    GEMINI_AI
}

enum class VoiceOutputMode {
    BLUETOOTH_ONLY,
    BLUETOOTH_AND_SPEAKER,
    OFF
}

enum class MemoryType {
    FACT,
    PREFERENCE,
    ROUTINE,
    EPISODE,
    PERSONA
}

enum class DeliveryChannel {
    NOTIFICATION,
    VOICE_TWS,
    OVERLAY,
    FULLSCREEN
}

enum class DeliveryOutcome {
    DELIVERED,
    SUPPRESSED_CALL,
    SUPPRESSED_NO_BT,
    FOCUS_DENIED,
    BT_DISCONNECTED_MID_PLAY,
    TIMEOUT_FALLBACK,
    FAILED
}

enum class ProximityBand {
    PASSIVE_FAR,
    BALANCED_APPROACH,
    HIGH_ACCURACY_NEAR,
    OUTER_RING,
    INNER_RING
}

enum class TriggerType {
    ENTER,
    EXIT,
    DWELL
}

data class GeoPoint(
    val latitude: Double,
    val longitude: Double
)

data class ProximityEvaluation(
    val distanceMeters: Double,
    val effectiveOuterRadiusMeters: Double,
    val innerRadiusMeters: Double,
    val band: ProximityBand,
    val suggestedUpdateIntervalMs: Long?
)

data class DeliveryRecord(
    val id: String,
    val timestampMs: Long,
    val label: String,
    val channel: DeliveryChannel,
    val outcome: DeliveryOutcome,
    val detail: String,
    val latencyMs: Long? = null
)

data class CompanionIdentity(
    val companionName: String = DEFAULT_COMPANION_NAME,
    val companionAvatarPath: String? = null,
    val companionAvatarUpdatedAt: Long = 0L,
    val accentHex: Long = DEFAULT_ACCENT_HEX,
    val userNickname: String = DEFAULT_USER_NICKNAME,
    val vibe: String = "Casual sister-like",
    val customPersonaPrompt: String = "",
    val languageMode: String = "Mixed Indonesian-English"
) {
    companion object {
        const val DEFAULT_COMPANION_NAME = "Yui"
        const val DEFAULT_USER_NICKNAME = "Ruu"
        const val DEFAULT_ACCENT_HEX = 0xFF8B5CF6L
    }
}

data class CompanionSettings(
    val onboardingCompleted: Boolean = false,
    val identity: CompanionIdentity = CompanionIdentity(),
    val useDarkTheme: Boolean = true,
    // AI & Voice
    val ttsTier: TtsTier = TtsTier.SYSTEM,
    val brainModel: String = "gemini-3.8-flash",
    val ttsModel: String = "gemini-3.8-flash-tts",
    val liveModel: String = "gemini-live-1",
    val ttsVoiceName: String = "Kore",
    val liveVoiceName: String = "Fola",
    val careNudgeFrequency: String = "Gentle",
    // Trigger behavior
    val defaultOuterRadiusMeters: Int = 500,
    val defaultInnerRadiusMeters: Int = 150,
    val reminderIntensity: ReminderIntensity = ReminderIntensity.BALANCED,
    val doubleRingEnabled: Boolean = true,
    val speedAwareLeadEnabled: Boolean = true,
    val exitWarningEnabled: Boolean = true,
    val leavingSoonEnabled: Boolean = false,
    val adaptiveTrackingEnabled: Boolean = true,
    // Delivery & Audio
    val voiceOutputMode: VoiceOutputMode = VoiceOutputMode.BLUETOOTH_ONLY,
    val twsOnlyVoice: Boolean = true,
    val audioDuckingEnabled: Boolean = true,
    val lockscreenRedaction: Boolean = true,
    val speakerFallbackOptIn: Boolean = false,
    val overlayEnabled: Boolean = false,
    val fullScreenPopupEnabled: Boolean = false,
    // Privacy & Sync
    val privacyMode: PrivacyMode = PrivacyMode.STRICT_OFFLINE,
    val routineLearningEnabled: Boolean = true,
    val shareRoutineWithAi: Boolean = true,
    val shareHabitsWithAi: Boolean = true,
    val shareSpokenHistoryWithAi: Boolean = true,
    val historyRetentionDays: Int = 30,
    val googleTasksSyncEnabled: Boolean = false,
    val cloudMemorySyncEnabled: Boolean = false
)

data class PromptInput(
    val identity: CompanionIdentity,
    val placeName: String,
    val triggerType: TriggerType,
    val taskTitle: String,
    val uncheckedItems: List<String>,
    val routineSummary: String? = null,
    val habitNotes: List<String> = emptyList(),
    val passCount: Int = 0,
    val carryoverCount: Int = 0,
    val recentSpokenLines: List<String> = emptyList(),
    val allowRoutineContext: Boolean = true,
    val allowHabitNotes: Boolean = true,
    val allowSpokenHistory: Boolean = true
)

data class PromptPayload(
    val systemInstruction: String,
    val userPrompt: String,
    val includedRoutine: Boolean,
    val includedHabits: Boolean,
    val includedHistory: Boolean
)

data class AudioCacheKey(
    val taskId: String,
    val placeIdKey: String,
    val triggerType: TriggerType
) {
    companion object {
        const val NEUTRAL_PLACE_KEY = "__NEUTRAL__"
    }
}
