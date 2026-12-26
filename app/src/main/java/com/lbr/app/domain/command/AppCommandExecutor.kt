package com.lbr.app.domain.command

import com.lbr.app.data.local.prefs.SettingsStore
import com.lbr.app.domain.model.CompanionSettings
import com.lbr.app.domain.model.PrivacyMode
import com.lbr.app.domain.model.ReminderIntensity
import com.lbr.app.domain.model.TtsTier
import com.lbr.app.domain.model.VoiceOutputMode
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Shared typed command layer used by both the Settings UI and Gemini Live
 * function calling. Never grants access to API keys or raw location history.
 */
sealed interface AppCommand {
    data class SetRadius(
        val outerMeters: Int,
        val innerMeters: Int? = null
    ) : AppCommand

    data class SetCompanionIdentity(
        val companionName: String? = null,
        val userNickname: String? = null,
        val vibe: String? = null,
        val customPersonaPrompt: String? = null,
        val languageMode: String? = null,
        val accentHex: Long? = null,
        val clearAvatar: Boolean = false
    ) : AppCommand

    data class SetFeatureToggle(
        val featureKey: String,
        val enabled: Boolean,
        val confirmed: Boolean = false
    ) : AppCommand

    data class SetReminderIntensity(val intensity: ReminderIntensity) : AppCommand

    data class SetPrivacyMode(
        val mode: PrivacyMode,
        val confirmed: Boolean = false
    ) : AppCommand

    data class SetTtsTier(val tier: TtsTier) : AppCommand

    data class SetVoiceOutputMode(val mode: VoiceOutputMode) : AppCommand

    data object GetSettingsSnapshot : AppCommand
}

data class CommandResult(
    val applied: Boolean,
    val requiresConfirmation: Boolean = false,
    val summary: String,
    val snapshot: Map<String, String> = emptyMap()
)

@Singleton
class AppCommandExecutor @Inject constructor(
    private val settingsStore: SettingsStore
) {

    suspend fun execute(command: AppCommand): CommandResult {
        val current = settingsStore.settings.first()
        return when (command) {
            is AppCommand.GetSettingsSnapshot -> CommandResult(
                applied = true,
                summary = "Current settings snapshot",
                snapshot = buildSnapshot(current)
            )

            is AppCommand.SetRadius -> {
                val safeOuter = command.outerMeters.coerceIn(MIN_OUTER_M, MAX_OUTER_M)
                val requestedInner = command.innerMeters ?: current.defaultInnerRadiusMeters
                val maxInner = (safeOuter - MIN_RING_GAP_M).coerceAtLeast(MIN_INNER_M)
                val safeInner = requestedInner.coerceIn(MIN_INNER_M, maxInner.coerceAtMost(MAX_INNER_M))
                settingsStore.update {
                    it.copy(
                        defaultOuterRadiusMeters = safeOuter,
                        defaultInnerRadiusMeters = safeInner
                    )
                }
                val updated = settingsStore.settings.first()
                CommandResult(
                    applied = true,
                    summary = "Radius updated: outer ${safeOuter} m, inner ${safeInner} m",
                    snapshot = buildSnapshot(updated)
                )
            }

            is AppCommand.SetCompanionIdentity -> {
                settingsStore.update { s ->
                    val id = s.identity
                    s.copy(
                        identity = id.copy(
                            companionName = command.companionName?.trim()?.takeIf { it.isNotEmpty() }?.take(32)
                                ?: id.companionName,
                            userNickname = command.userNickname?.trim()?.takeIf { it.isNotEmpty() }?.take(32)
                                ?: id.userNickname,
                            vibe = command.vibe?.trim()?.takeIf { it.isNotEmpty() }?.take(64)
                                ?: id.vibe,
                            customPersonaPrompt = command.customPersonaPrompt?.trim()?.take(500)
                                ?: id.customPersonaPrompt,
                            languageMode = command.languageMode?.trim()?.takeIf { it.isNotEmpty() }
                                ?: id.languageMode,
                            accentHex = command.accentHex ?: id.accentHex,
                            companionAvatarPath = if (command.clearAvatar) null else id.companionAvatarPath,
                            companionAvatarUpdatedAt = if (command.clearAvatar) System.currentTimeMillis() else id.companionAvatarUpdatedAt
                        )
                    )
                }
                val updated = settingsStore.settings.first()
                CommandResult(
                    applied = true,
                    summary = "Companion updated: ${updated.identity.companionName} (${updated.identity.vibe})",
                    snapshot = buildSnapshot(updated)
                )
            }

            is AppCommand.SetFeatureToggle -> {
                if (command.featureKey !in ALLOWED_TOGGLES) {
                    return CommandResult(
                        applied = false,
                        summary = "Unknown or restricted setting: ${command.featureKey}",
                        snapshot = buildSnapshot(current)
                    )
                }
                val needsConfirm = !command.confirmed && !command.enabled &&
                    command.featureKey in HIGH_IMPACT_DISABLE_KEYS
                if (needsConfirm) {
                    return CommandResult(
                        applied = false,
                        requiresConfirmation = true,
                        summary = "Please confirm disabling ${command.featureKey}",
                        snapshot = buildSnapshot(current)
                    )
                }
                settingsStore.update { s ->
                    when (command.featureKey) {
                        "double_ring" -> s.copy(doubleRingEnabled = command.enabled)
                        "speed_aware_lead" -> s.copy(speedAwareLeadEnabled = command.enabled)
                        "exit_warning" -> s.copy(exitWarningEnabled = command.enabled)
                        "leaving_soon" -> s.copy(leavingSoonEnabled = command.enabled)
                        "adaptive_tracking" -> s.copy(adaptiveTrackingEnabled = command.enabled)
                        "tws_only_voice" -> {
                            val nextMode = if (command.enabled) VoiceOutputMode.BLUETOOTH_ONLY else VoiceOutputMode.BLUETOOTH_AND_SPEAKER
                            s.copy(
                                voiceOutputMode = nextMode,
                                twsOnlyVoice = nextMode == VoiceOutputMode.BLUETOOTH_ONLY,
                                speakerFallbackOptIn = nextMode == VoiceOutputMode.BLUETOOTH_AND_SPEAKER
                            )
                        }
                        "audio_ducking" -> s.copy(audioDuckingEnabled = command.enabled)
                        "lockscreen_redaction" -> s.copy(lockscreenRedaction = command.enabled)
                        "speaker_fallback" -> {
                            val nextMode = if (command.enabled) VoiceOutputMode.BLUETOOTH_AND_SPEAKER else VoiceOutputMode.BLUETOOTH_ONLY
                            s.copy(
                                voiceOutputMode = nextMode,
                                twsOnlyVoice = nextMode == VoiceOutputMode.BLUETOOTH_ONLY,
                                speakerFallbackOptIn = nextMode == VoiceOutputMode.BLUETOOTH_AND_SPEAKER
                            )
                        }
                        "overlay" -> s.copy(overlayEnabled = command.enabled)
                        "fullscreen_popup" -> s.copy(fullScreenPopupEnabled = command.enabled)
                        "routine_learning" -> s.copy(routineLearningEnabled = command.enabled)
                        "dark_theme" -> s.copy(useDarkTheme = command.enabled)
                        "google_tasks_sync" -> s.copy(googleTasksSyncEnabled = command.enabled)
                        "cloud_memory_sync" -> s.copy(cloudMemorySyncEnabled = command.enabled)
                        else -> s
                    }
                }
                val updated = settingsStore.settings.first()
                CommandResult(
                    applied = true,
                    summary = "${command.featureKey} set to ${if (command.enabled) "ON" else "OFF"}",
                    snapshot = buildSnapshot(updated)
                )
            }

            is AppCommand.SetReminderIntensity -> {
                settingsStore.update { it.copy(reminderIntensity = command.intensity) }
                val updated = settingsStore.settings.first()
                CommandResult(
                    applied = true,
                    summary = "Reminder intensity set to ${command.intensity.name}",
                    snapshot = buildSnapshot(updated)
                )
            }

            is AppCommand.SetPrivacyMode -> {
                val switchingOffline = command.mode == PrivacyMode.STRICT_OFFLINE &&
                    current.privacyMode != PrivacyMode.STRICT_OFFLINE
                if (switchingOffline && !command.confirmed) {
                    return CommandResult(
                        applied = false,
                        requiresConfirmation = true,
                        summary = "Please confirm switching to Strict Offline (turns off Gemini AI & Live Voice)",
                        snapshot = buildSnapshot(current)
                    )
                }
                settingsStore.update { it.copy(privacyMode = command.mode) }
                val updated = settingsStore.settings.first()
                CommandResult(
                    applied = true,
                    summary = "Privacy mode set to ${command.mode.name}",
                    snapshot = buildSnapshot(updated)
                )
            }

            is AppCommand.SetTtsTier -> {
                settingsStore.update { it.copy(ttsTier = command.tier) }
                val updated = settingsStore.settings.first()
                CommandResult(
                    applied = true,
                    summary = "Voice tier set to ${command.tier.name}",
                    snapshot = buildSnapshot(updated)
                )
            }

            is AppCommand.SetVoiceOutputMode -> {
                settingsStore.update {
                    it.copy(
                        voiceOutputMode = command.mode,
                        twsOnlyVoice = command.mode == VoiceOutputMode.BLUETOOTH_ONLY,
                        speakerFallbackOptIn = command.mode == VoiceOutputMode.BLUETOOTH_AND_SPEAKER
                    )
                }
                val updated = settingsStore.settings.first()
                val label = when (command.mode) {
                    VoiceOutputMode.BLUETOOTH_ONLY -> "Bluetooth only"
                    VoiceOutputMode.BLUETOOTH_AND_SPEAKER -> "Bluetooth + phone speaker"
                    VoiceOutputMode.OFF -> "Off"
                }
                CommandResult(
                    applied = true,
                    summary = "Voice output set to $label",
                    snapshot = buildSnapshot(updated)
                )
            }
        }
    }

    private fun buildSnapshot(s: CompanionSettings): Map<String, String> = mapOf(
        "companion_name" to s.identity.companionName,
        "user_nickname" to s.identity.userNickname,
        "vibe" to s.identity.vibe,
        "language_mode" to s.identity.languageMode,
        "outer_radius_m" to s.defaultOuterRadiusMeters.toString(),
        "inner_radius_m" to s.defaultInnerRadiusMeters.toString(),
        "reminder_intensity" to s.reminderIntensity.name,
        "tts_tier" to s.ttsTier.name,
        "voice_output_mode" to s.voiceOutputMode.name,
        "privacy_mode" to s.privacyMode.name,
        "double_ring" to s.doubleRingEnabled.toString(),
        "speed_aware_lead" to s.speedAwareLeadEnabled.toString(),
        "exit_warning" to s.exitWarningEnabled.toString(),
        "leaving_soon" to s.leavingSoonEnabled.toString(),
        "adaptive_tracking" to s.adaptiveTrackingEnabled.toString(),
        "routine_learning" to s.routineLearningEnabled.toString(),
        "lockscreen_redaction" to s.lockscreenRedaction.toString(),
        "dark_theme" to s.useDarkTheme.toString()
    )

    companion object {
        const val MIN_OUTER_M = 150
        const val MAX_OUTER_M = 2_000
        const val MIN_INNER_M = 100
        const val MAX_INNER_M = 500
        const val MIN_RING_GAP_M = 50

        val ALLOWED_TOGGLES = setOf(
            "double_ring",
            "speed_aware_lead",
            "exit_warning",
            "leaving_soon",
            "adaptive_tracking",
            "tws_only_voice",
            "audio_ducking",
            "lockscreen_redaction",
            "speaker_fallback",
            "overlay",
            "fullscreen_popup",
            "routine_learning",
            "dark_theme",
            "google_tasks_sync",
            "cloud_memory_sync"
        )

        private val HIGH_IMPACT_DISABLE_KEYS = setOf(
            "adaptive_tracking",
            "routine_learning"
        )
    }
}
