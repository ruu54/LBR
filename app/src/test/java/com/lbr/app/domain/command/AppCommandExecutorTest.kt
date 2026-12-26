package com.lbr.app.domain.command

import com.lbr.app.data.local.prefs.InMemorySettingsStore
import com.lbr.app.domain.model.CompanionSettings
import com.lbr.app.domain.model.PrivacyMode
import com.lbr.app.domain.model.ReminderIntensity
import com.lbr.app.domain.model.TtsTier
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppCommandExecutorTest {

    @Test
    fun setRadius_clampsBoundsAndEnforcesRingGap() = runTest {
        val store = InMemorySettingsStore()
        val executor = AppCommandExecutor(store)

        val clampedHigh = executor.execute(AppCommand.SetRadius(outerMeters = 5000, innerMeters = 900))
        assertTrue(clampedHigh.applied)
        assertEquals(2000, store.settings.first().defaultOuterRadiusMeters)
        assertEquals(500, store.settings.first().defaultInnerRadiusMeters)

        val tightGap = executor.execute(AppCommand.SetRadius(outerMeters = 200, innerMeters = 190))
        assertTrue(tightGap.applied)
        assertEquals(200, store.settings.first().defaultOuterRadiusMeters)
        assertEquals(150, store.settings.first().defaultInnerRadiusMeters)
    }

    @Test
    fun setCompanionIdentity_updatesNameVibeAndClearsAvatar() = runTest {
        val initial = CompanionSettings(
            identity = CompanionSettings().identity.copy(companionAvatarPath = "/tmp/fake.jpg")
        )
        val store = InMemorySettingsStore(initial)
        val executor = AppCommandExecutor(store)

        val res = executor.execute(
            AppCommand.SetCompanionIdentity(
                companionName = "Aira",
                userNickname = "Mas Ruu",
                vibe = "Playful nag",
                clearAvatar = true
            )
        )
        assertTrue(res.applied)
        val id = store.settings.first().identity
        assertEquals("Aira", id.companionName)
        assertEquals("Mas Ruu", id.userNickname)
        assertEquals("Playful nag", id.vibe)
        assertNull(id.companionAvatarPath)
    }

    @Test
    fun setFeatureToggle_rejectsUnknownAndGatesHighImpactDisables() = runTest {
        val store = InMemorySettingsStore()
        val executor = AppCommandExecutor(store)

        // Unknown / API key toggle must be rejected
        val apiKeyAttempt = executor.execute(AppCommand.SetFeatureToggle("gemini_api_key", false))
        assertFalse(apiKeyAttempt.applied)

        // Safe toggle applies immediately
        val exitOff = executor.execute(AppCommand.SetFeatureToggle("exit_warning", false))
        assertTrue(exitOff.applied)
        assertFalse(store.settings.first().exitWarningEnabled)

        // Disabling adaptive_tracking without confirmation asks for confirmation
        val gated = executor.execute(AppCommand.SetFeatureToggle("adaptive_tracking", false, confirmed = false))
        assertFalse(gated.applied)
        assertTrue(gated.requiresConfirmation)
        assertTrue(store.settings.first().adaptiveTrackingEnabled)

        // With confirmation it applies
        val confirmed = executor.execute(AppCommand.SetFeatureToggle("adaptive_tracking", false, confirmed = true))
        assertTrue(confirmed.applied)
        assertFalse(store.settings.first().adaptiveTrackingEnabled)
    }

    @Test
    fun setPrivacyMode_gatesSwitchToStrictOfflineAndSnapshotExcludesApiKeys() = runTest {
        val store = InMemorySettingsStore(CompanionSettings(privacyMode = PrivacyMode.PERSONALIZED_AI))
        val executor = AppCommandExecutor(store)

        val gated = executor.execute(AppCommand.SetPrivacyMode(PrivacyMode.STRICT_OFFLINE, confirmed = false))
        assertFalse(gated.applied)
        assertTrue(gated.requiresConfirmation)
        assertEquals(PrivacyMode.PERSONALIZED_AI, store.settings.first().privacyMode)

        val confirmed = executor.execute(AppCommand.SetPrivacyMode(PrivacyMode.STRICT_OFFLINE, confirmed = true))
        assertTrue(confirmed.applied)
        assertEquals(PrivacyMode.STRICT_OFFLINE, store.settings.first().privacyMode)

        executor.execute(AppCommand.SetReminderIntensity(ReminderIntensity.MINIMAL))
        executor.execute(AppCommand.SetTtsTier(TtsTier.OFFLINE_SUPERTONIC))
        val snap = executor.execute(AppCommand.GetSettingsSnapshot).snapshot
        assertEquals("MINIMAL", snap["reminder_intensity"])
        assertEquals("OFFLINE_SUPERTONIC", snap["tts_tier"])
        assertEquals("Yui", snap["companion_name"])
        assertFalse(snap.keys.any { it.contains("api_key") || it.contains("secret") })
    }
}
