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
    val companionName: String = "Nadia",
    val userNickname: String = "Ruu",
    val vibe: String = "Casual sister-like",
    val languageMode: String = "Mixed Indonesian-English"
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
