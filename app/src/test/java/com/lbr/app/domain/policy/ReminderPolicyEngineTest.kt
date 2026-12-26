package com.lbr.app.domain.policy

import com.lbr.app.domain.model.AudioCacheKey
import com.lbr.app.domain.model.CompanionIdentity
import com.lbr.app.domain.model.PrivacyMode
import com.lbr.app.domain.model.PromptInput
import com.lbr.app.domain.model.ReminderIntensity
import com.lbr.app.domain.model.TriggerType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderPolicyEngineTest {

    private val baseInput = PromptInput(
        identity = CompanionIdentity(companionName = "Nadia", userNickname = "Ruu"),
        placeName = "Superindo",
        triggerType = TriggerType.ENTER,
        taskTitle = "Beli keperluan mandi",
        uncheckedItems = listOf("sabun", "sikat gigi"),
        routineSummary = "Usually leaves work at 19:00",
        habitNotes = listOf("Often forgets toothbrush"),
        passCount = 2,
        carryoverCount = 1,
        recentSpokenLines = listOf("Line one", "Line two")
    )

    @Test
    fun privacyModes_enforcePayloadBoundaries() {
        assertNull(ReminderPolicyEngine.buildPromptPayload(baseInput, PrivacyMode.STRICT_OFFLINE))

        val minimal = ReminderPolicyEngine.buildPromptPayload(baseInput, PrivacyMode.AI_MINIMAL)
        assertNotNull(minimal)
        assertFalse(minimal!!.includedRoutine)
        assertFalse(minimal.includedHabits)
        assertFalse(minimal.includedHistory)
        assertFalse(minimal.userPrompt.contains("Usually leaves work"))
        assertFalse(minimal.userPrompt.contains("Often forgets toothbrush"))
        assertFalse(minimal.userPrompt.contains("Passed without finishing"))
        assertTrue(minimal.userPrompt.contains("sabun, sikat gigi"))

        val personalized = ReminderPolicyEngine.buildPromptPayload(baseInput, PrivacyMode.PERSONALIZED_AI)
        assertNotNull(personalized)
        assertTrue(personalized!!.includedRoutine)
        assertTrue(personalized.includedHabits)
        assertTrue(personalized.includedHistory)
        assertTrue(personalized.userPrompt.contains("Passed without finishing 2x"))
    }

    @Test
    fun reminderIntensity_gatesInnerRingAndExitWarning() {
        // When outer failed, inner always acts as Escape Plan
        assertTrue(ReminderPolicyEngine.shouldSpeakInnerRing(ReminderIntensity.MINIMAL, outerDelivered = false, outerAcknowledged = false))

        // When outer succeeded
        assertFalse(ReminderPolicyEngine.shouldSpeakInnerRing(ReminderIntensity.MINIMAL, outerDelivered = true, outerAcknowledged = false))
        assertTrue(ReminderPolicyEngine.shouldSpeakInnerRing(ReminderIntensity.BALANCED, outerDelivered = true, outerAcknowledged = false))
        assertFalse(ReminderPolicyEngine.shouldSpeakInnerRing(ReminderIntensity.BALANCED, outerDelivered = true, outerAcknowledged = true))
        assertTrue(ReminderPolicyEngine.shouldSpeakInnerRing(ReminderIntensity.PERSISTENT, outerDelivered = true, outerAcknowledged = true))

        // Exit warnings
        assertFalse(ReminderPolicyEngine.shouldFireOuterExitWarning(ReminderIntensity.MINIMAL, TriggerType.ENTER, taskCompleted = false))
        assertFalse(ReminderPolicyEngine.shouldFireOuterExitWarning(ReminderIntensity.BALANCED, TriggerType.ENTER, taskCompleted = false))
        assertTrue(ReminderPolicyEngine.shouldFireOuterExitWarning(ReminderIntensity.BALANCED, TriggerType.ENTER, taskCompleted = false, exitWarningOptIn = true))
        assertTrue(ReminderPolicyEngine.shouldFireOuterExitWarning(ReminderIntensity.PERSISTENT, TriggerType.ENTER, taskCompleted = false))
        assertFalse(ReminderPolicyEngine.shouldFireOuterExitWarning(ReminderIntensity.PERSISTENT, TriggerType.EXIT, taskCompleted = false))
        assertFalse(ReminderPolicyEngine.shouldFireOuterExitWarning(ReminderIntensity.PERSISTENT, TriggerType.ENTER, taskCompleted = true))
    }

    @Test
    fun multiPlaceAudioCacheKey_preventsCrossStoreCollision() {
        val superindoKey = ReminderPolicyEngine.resolveAudioCacheKey("task1", "superindo", TriggerType.ENTER, false)
        val alfamartKey = ReminderPolicyEngine.resolveAudioCacheKey("task1", "alfamart", TriggerType.ENTER, false)
        val neutralKey = ReminderPolicyEngine.resolveAudioCacheKey("task1", "superindo", TriggerType.ENTER, true)

        assertNotEquals(superindoKey, alfamartKey)
        assertEquals(AudioCacheKey.NEUTRAL_PLACE_KEY, neutralKey.placeIdKey)
        assertNotEquals(superindoKey, neutralKey)
    }
}
