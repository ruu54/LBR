package com.lbr.app.engine.care

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.lbr.app.data.local.db.MemoryAndSyncDao
import com.lbr.app.data.local.prefs.SettingsStore
import com.lbr.app.data.local.security.SecretStorage
import com.lbr.app.data.remote.GeminiV1BetaFeasibilityClient
import com.lbr.app.data.remote.ProviderConfig
import com.lbr.app.domain.model.PrivacyMode
import com.lbr.app.domain.model.PromptPayload
import com.lbr.app.engine.delivery.ReminderDeliveryEngine
import com.lbr.app.engine.geofence.AnchorStateStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.LocalTime
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Generates casual, sister-like personal care nudges (drink water, eat, commute encouragement)
 * on Home exit / Work arrival, rate-limited by user's Care Nudge Frequency preference.
 */
@Singleton
class CareNudgeEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsStore: SettingsStore,
    private val secretStorage: SecretStorage,
    private val memoryDao: MemoryAndSyncDao,
    private val geminiClient: GeminiV1BetaFeasibilityClient,
    private val anchorStateStore: AnchorStateStore
) {
    suspend fun onAnchorTransition(anchorType: String, isEnter: Boolean) {
        val settings = settingsStore.settings.first()
        if (settings.careNudgeFrequency.equals("Off", ignoreCase = true)) return

        val shouldTrigger = (anchorType == "HOME" && !isEnter) || (anchorType == "WORK" && isEnter)
        if (!shouldTrigger) return

        val hour = LocalTime.now().hour
        val window = when {
            hour < 11 -> "morning"
            hour < 16 -> "afternoon"
            hour < 21 -> "evening"
            else -> "night"
        }
        val key = if (settings.careNudgeFrequency.equals("Active", ignoreCase = true)) {
            "${LocalDate.now()}_${anchorType}_${isEnter}_$window"
        } else {
            "${LocalDate.now()}_${anchorType}_$isEnter"
        }
        if (anchorStateStore.lastCareNudgeKey == key) return
        anchorStateStore.lastCareNudgeKey = key

        val eventLabel = if (anchorType == "HOME") "leaving Home" else "arriving at Work"
        val fallback = when {
            anchorType == "HOME" && !isEnter && window == "morning" ->
                "Hati-hati di jalan ya ${settings.identity.userNickname}! Jangan lupa bawa minum & sarapan kalau sempat ✨"
            anchorType == "HOME" && !isEnter ->
                "Take care di jalan ya ${settings.identity.userNickname}! Tetap semangat hari ini!"
            anchorType == "WORK" && window == "morning" ->
                "Selamat sampai kerja ${settings.identity.userNickname}! Minum air dulu sebelum mulai fokus ya."
            else ->
                "Sudah sampai di tempat kerja nih — tarik napas sebentar, minum air, jangan lupa makan ya ${settings.identity.userNickname}!"
        }

        val message = if (settings.privacyMode == PrivacyMode.PERSONALIZED_AI && isOnline()) {
            val apiKey = secretStorage.getSecret(SecretStorage.KEY_GEMINI_API).orEmpty()
            if (apiKey.isNotBlank()) {
                val notes = if (settings.shareHabitsWithAi) {
                    memoryDao.getActiveHabitNotesOnce().take(4).map { it.content }
                } else {
                    emptyList()
                }
                val payload = PromptPayload(
                    systemInstruction = "You are ${settings.identity.companionName}, a warm ${settings.identity.vibe} companion to ${settings.identity.userNickname}. Language: ${settings.identity.languageMode}. ${settings.identity.customPersonaPrompt} Write ONE short, affectionate, casual sentence (max 25 words).",
                    userPrompt = "Event: ${settings.identity.userNickname} is $eventLabel ($window). Give a gentle personal care nudge (water, meal, or encouragement). ${if (notes.isNotEmpty()) "Context: ${notes.joinToString("; ")}" else ""}",
                    includedRoutine = false,
                    includedHabits = notes.isNotEmpty(),
                    includedHistory = false
                )
                val cfg = ProviderConfig(apiKey = apiKey, brainModel = settings.brainModel, timeoutMs = 10_000L)
                geminiClient.generateReminderScript(payload, cfg).getOrNull()?.spokenText?.takeIf { it.isNotBlank() } ?: fallback
            } else {
                fallback
            }
        } else {
            fallback
        }

        ReminderDeliveryEngine.postCareNudge(
            context = context,
            companionName = settings.identity.companionName,
            message = message,
            avatarPath = settings.identity.companionAvatarPath
        )
    }

    private fun isOnline(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
}
