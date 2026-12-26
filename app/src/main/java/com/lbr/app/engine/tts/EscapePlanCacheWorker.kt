package com.lbr.app.engine.tts

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.lbr.app.data.local.db.TaskDao
import com.lbr.app.data.local.db.TtsAudioCacheEntity
import com.lbr.app.data.local.prefs.SettingsStore
import com.lbr.app.data.local.security.SecretStorage
import com.lbr.app.data.remote.GeminiV1BetaFeasibilityClient
import com.lbr.app.data.remote.ProviderConfig
import com.lbr.app.data.repository.LbrRepository
import com.lbr.app.domain.model.PrivacyMode
import com.lbr.app.domain.model.TriggerType
import com.lbr.app.domain.model.TtsTier
import com.lbr.app.domain.policy.ReminderPolicyEngine
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first
import java.io.File
import java.security.MessageDigest

/**
 * Generates and caches a brief Inner Ring "Escape Plan" WAV via Gemini 3.8 Flash TTS
 * whenever a task is created or updated (runs automatically when online).
 */
@HiltWorker
class EscapePlanCacheWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val repository: LbrRepository,
    private val taskDao: TaskDao,
    private val settingsStore: SettingsStore,
    private val secretStorage: SecretStorage,
    private val geminiClient: GeminiV1BetaFeasibilityClient
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val taskId = inputData.getString(KEY_TASK_ID) ?: return Result.failure()
        val settings = settingsStore.settings.first()
        if (settings.privacyMode == PrivacyMode.STRICT_OFFLINE || settings.ttsTier != TtsTier.GEMINI_AI) {
            return Result.success()
        }
        val apiKey = secretStorage.getSecret(SecretStorage.KEY_GEMINI_API).orEmpty()
        if (apiKey.isBlank()) return Result.success()

        val details = repository.getTaskWithDetailsOnce(taskId) ?: return Result.success()
        if (details.task.status == "COMPLETED" || details.task.status == "ARCHIVED") {
            return Result.success()
        }

        val triggerType = runCatching { TriggerType.valueOf(details.task.triggerType) }
            .getOrDefault(TriggerType.ENTER)
        val unchecked = details.uncheckedItems.map { it.text }
        val itemsSummary = when {
            unchecked.isEmpty() -> details.task.title
            unchecked.size <= 4 -> "${details.task.title}: ${unchecked.joinToString(", ")}"
            else -> "${details.task.title}: ${unchecked.take(4).joinToString(", ")} dan ${unchecked.size - 4} item lainnya"
        }

        val cacheDir = File(applicationContext.filesDir, "tts_cache").apply { mkdirs() }
        val linkedPlaces = details.resolvedPlaces
        val useNeutral = linkedPlaces.size != 1

        val cacheTargets = if (useNeutral) {
            listOf(null)
        } else {
            listOf(linkedPlaces.first())
        }

        val config = ProviderConfig(
            apiKey = apiKey,
            brainModel = settings.brainModel,
            ttsModel = settings.ttsModel,
            liveModel = settings.liveModel,
            voiceName = settings.ttsVoiceName,
            liveVoiceName = settings.liveVoiceName,
            timeoutMs = 25_000L
        )

        var anyFailed = false
        for (place in cacheTargets) {
            val cacheKey = ReminderPolicyEngine.resolveAudioCacheKey(
                taskId = taskId,
                placeId = place?.id,
                triggerType = triggerType,
                useNeutralForMultiPlace = useNeutral
            )
            val spokenText = buildString {
                if (place != null) {
                    append(if (triggerType == TriggerType.EXIT) "Sebelum ninggalin ${place.name}, " else "Udah dekat ${place.name}, ")
                } else {
                    append("Jangan lupa, ")
                }
                append(itemsSummary)
                append(". Semangat ya ${settings.identity.userNickname}!")
            }
            val hash = sha256("$spokenText|${config.ttsModel}|${config.voiceName}")
            val existing = taskDao.getAudioCache(cacheKey.taskId, cacheKey.placeIdKey, cacheKey.triggerType.name)
            if (existing != null && existing.contentHash == hash && File(existing.filePath).exists()) {
                continue
            }

            val style = "warm, brief, friendly ${settings.identity.vibe}, speaking ${settings.identity.languageMode}"
            val res = geminiClient.synthesizeEscapePlanWav(spokenText, style, config)
            if (res.isSuccess) {
                val wavFile = File(cacheDir, "${hash.take(24)}.wav")
                wavFile.writeBytes(res.getOrThrow().wavBytes)
                taskDao.upsertAudioCache(
                    TtsAudioCacheEntity(
                        taskId = cacheKey.taskId,
                        placeIdKey = cacheKey.placeIdKey,
                        triggerType = cacheKey.triggerType.name,
                        contentHash = hash,
                        filePath = wavFile.absolutePath,
                        spokenSummaryText = spokenText,
                        providerTier = "GEMINI_AI",
                        generatedAt = System.currentTimeMillis()
                    )
                )
            } else {
                anyFailed = true
            }
        }

        return if (anyFailed && runAttemptCount < 2) Result.retry() else Result.success()
    }

    private fun sha256(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val KEY_TASK_ID = "task_id"

        fun enqueue(context: Context, taskId: String) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = OneTimeWorkRequestBuilder<EscapePlanCacheWorker>()
                .setConstraints(constraints)
                .setInputData(workDataOf(KEY_TASK_ID to taskId))
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(
                    "escape_plan_$taskId",
                    ExistingWorkPolicy.REPLACE,
                    req
                )
        }
    }
}
