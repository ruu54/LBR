package com.lbr.app.domain.policy

import com.lbr.app.domain.model.AudioCacheKey
import com.lbr.app.domain.model.PrivacyMode
import com.lbr.app.domain.model.PromptInput
import com.lbr.app.domain.model.PromptPayload
import com.lbr.app.domain.model.ReminderIntensity
import com.lbr.app.domain.model.TriggerType

/**
 * Pure Kotlin policy engine governing privacy-mode payload filtering,
 * reminder intensity suppression, and multi-place audio cache key scoping.
 */
object ReminderPolicyEngine {

    /**
     * Returns null when [privacyMode] is STRICT_OFFLINE so external AI adapters are never invoked.
     */
    fun buildPromptPayload(
        input: PromptInput,
        privacyMode: PrivacyMode
    ): PromptPayload? {
        if (privacyMode == PrivacyMode.STRICT_OFFLINE) return null

        val includeRoutine = privacyMode == PrivacyMode.PERSONALIZED_AI &&
            input.allowRoutineContext && !input.routineSummary.isNullOrBlank()
        val includeHabits = privacyMode == PrivacyMode.PERSONALIZED_AI &&
            input.allowHabitNotes && input.habitNotes.isNotEmpty()
        val includeHistory = privacyMode == PrivacyMode.PERSONALIZED_AI &&
            input.allowSpokenHistory && input.recentSpokenLines.isNotEmpty()

        val systemInstruction = buildString {
            append("You are ${input.identity.companionName}, speaking warmly to ${input.identity.userNickname}. ")
            append("Vibe: ${input.identity.vibe}. Language: ${input.identity.languageMode}. ")
            if (input.identity.customPersonaPrompt.isNotBlank()) {
                append("Persona notes: ${input.identity.customPersonaPrompt.trim()}. ")
            }
            append("Be expressive, natural, and concise (1-2 spoken sentences). ")
            append("Never invent or omit checklist items unless summarizing > 4 items.")
        }

        val itemsText = if (input.uncheckedItems.isEmpty()) {
            input.taskTitle
        } else {
            input.uncheckedItems.joinToString(", ")
        }

        val userPrompt = buildString {
            append("Place: ${input.placeName}. Trigger: ${input.triggerType.name}. ")
            append("Task: ${input.taskTitle}. Items: $itemsText. ")
            if (includeRoutine) {
                append("Routine context: ${input.routineSummary}. ")
            }
            if (includeHabits) {
                append("Habit notes: ${input.habitNotes.joinToString("; ")}. ")
            }
            if (privacyMode == PrivacyMode.PERSONALIZED_AI) {
                if (input.passCount > 0) append("Passed without finishing ${input.passCount}x. ")
                if (input.carryoverCount > 0) append("Carried over ${input.carryoverCount}x. ")
            }
            if (includeHistory) {
                append("Avoid repeating recent lines: ${input.recentSpokenLines.takeLast(3).joinToString(" | ")}.")
            }
        }.trim()

        return PromptPayload(
            systemInstruction = systemInstruction,
            userPrompt = userPrompt,
            includedRoutine = includeRoutine,
            includedHabits = includeHabits,
            includedHistory = includeHistory
        )
    }

    /**
     * Resolves whether an Inner Ring arrival reminder should speak aloud for the current visit.
     */
    fun shouldSpeakInnerRing(
        intensity: ReminderIntensity,
        outerDelivered: Boolean,
        outerAcknowledged: Boolean
    ): Boolean {
        if (!outerDelivered) return true // Always act as Escape Plan when outer failed
        return when (intensity) {
            ReminderIntensity.MINIMAL -> false
            ReminderIntensity.BALANCED -> !outerAcknowledged
            ReminderIntensity.PERSISTENT -> true
            ReminderIntensity.CUSTOM -> !outerAcknowledged
        }
    }

    /**
     * Resolves whether an unfinished Outer Ring exit warning should fire.
     */
    fun shouldFireOuterExitWarning(
        intensity: ReminderIntensity,
        triggerType: TriggerType,
        taskCompleted: Boolean,
        exitWarningOptIn: Boolean = false
    ): Boolean {
        if (taskCompleted || triggerType == TriggerType.EXIT) return false
        return when (intensity) {
            ReminderIntensity.MINIMAL -> false
            ReminderIntensity.BALANCED -> exitWarningOptIn
            ReminderIntensity.PERSISTENT -> true
            ReminderIntensity.CUSTOM -> exitWarningOptIn
        }
    }

    /**
     * Keys audio cache by (task, place/neutral, trigger) so a Superindo clip never plays at Alfamart.
     */
    fun resolveAudioCacheKey(
        taskId: String,
        placeId: String?,
        triggerType: TriggerType,
        useNeutralForMultiPlace: Boolean
    ): AudioCacheKey {
        val placeKey = if (useNeutralForMultiPlace || placeId.isNullOrBlank()) {
            AudioCacheKey.NEUTRAL_PLACE_KEY
        } else {
            placeId
        }
        return AudioCacheKey(
            taskId = taskId,
            placeIdKey = placeKey,
            triggerType = triggerType
        )
    }
}
