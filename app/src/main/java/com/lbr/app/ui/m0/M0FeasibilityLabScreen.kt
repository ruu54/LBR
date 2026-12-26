package com.lbr.app.ui.m0

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationServices
import com.lbr.app.data.remote.GeminiV1BetaFeasibilityClient
import com.lbr.app.data.remote.ProviderConfig
import com.lbr.app.domain.model.CompanionIdentity
import com.lbr.app.domain.model.DeliveryChannel
import com.lbr.app.domain.model.DeliveryOutcome
import com.lbr.app.domain.model.DeliveryRecord
import com.lbr.app.domain.model.GeoPoint
import com.lbr.app.domain.model.PrivacyMode
import com.lbr.app.domain.model.PromptInput
import com.lbr.app.domain.model.TriggerType
import com.lbr.app.domain.policy.ReminderPolicyEngine
import com.lbr.app.engine.audio.BluetoothAudioMonitor
import com.lbr.app.engine.audio.CallStateGuard
import com.lbr.app.engine.audio.PcmStreamPlayer
import com.lbr.app.engine.audio.ReminderPlaybackService
import com.lbr.app.engine.delivery.DeliveryLogStore
import com.lbr.app.engine.delivery.ReminderDeliveryEngine
import com.lbr.app.engine.geofence.AdaptiveProximityService
import com.lbr.app.engine.geofence.M0GeofenceReceiver
import com.lbr.app.engine.tts.OfflineModelProbe
import com.lbr.app.ui.theme.LbrColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class HealthCheckItem(
    val title: String,
    val detail: String,
    val ok: Boolean,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null
)

@Composable
fun M0FeasibilityLabScreen() {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val deliveryLogs by DeliveryLogStore.records.collectAsState()
    val proximityStatus by DeliveryLogStore.proximityStatus.collectAsState()

    var refreshTick by remember { mutableIntStateOf(0) }
    var probeActive by remember { mutableStateOf(AdaptiveProximityService.isRunning(context)) }
    var apiKey by remember { mutableStateOf("") }
    var brainModel by remember { mutableStateOf("gemini-3.5-flash-lite") }
    var ttsModel by remember { mutableStateOf("gemini-3.8-flash-lite-tts") }
    var liveModel by remember { mutableStateOf("gemini-live-1") }
    var sampleLang by remember { mutableStateOf("MIXED") } // EN | ID | MIXED
    var aiBusy by remember { mutableStateOf(false) }
    var allowSpeakerTest by remember { mutableStateOf(false) }

    val aiClient = remember { GeminiV1BetaFeasibilityClient() }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        refreshTick++
    }

    val checks = remember(refreshTick) {
        buildHealthChecks(context) { perms ->
            permissionLauncher.launch(perms)
        }
    }

    val sampleLine = when (sampleLang) {
        "EN" -> "Hey Ruu, you are passing Superindo. Don't forget soap and a toothbrush."
        "ID" -> "Eh Ruu, sebentar lagi lewat Superindo nih. Jangan lupa beli sabun sama sikat gigi ya!"
        else -> "Eh Ruu, bentar lagi lewat Superindo — don't forget sabun mandi sama new toothbrush ya!"
    }

    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    fun buildReport(): String {
        val healthLines = checks.map { item ->
            "${if (item.ok) "OK" else "WARN"} | ${item.title}: ${item.detail}"
        }
        val device = "${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, SDK ${Build.VERSION.SDK_INT})"
        return DeliveryLogStore.formatPlainTextReport(healthLines, device)
    }

    fun copyReportToClipboard() {
        clipboardManager.setText(AnnotatedString(buildReport()))
        Toast.makeText(context, "Report copied (no API key)", Toast.LENGTH_SHORT).show()
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(LbrColors.Canvas)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { Spacer(Modifier.height(12.dp)) }

        // Calm Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "LBR · M0 v2 Feasibility Lab",
                        color = LbrColors.TextPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Reminder Health, Bluetooth Audio & AI Probes",
                        color = LbrColors.TextMuted,
                        fontSize = 12.sp
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = { copyReportToClipboard() },
                        border = BorderStroke(1.dp, LbrColors.Violet)
                    ) {
                        Text("Copy Log", fontSize = 12.sp, color = LbrColors.Violet)
                    }
                    OutlinedButton(
                        onClick = { refreshTick++ },
                        border = BorderStroke(1.dp, LbrColors.Border)
                    ) {
                        Text("Refresh", fontSize = 12.sp, color = LbrColors.TextPrimary)
                    }
                }
            }
        }

        // Section 1: Reminder Health Diagnostics
        item {
            SectionCard(title = "REMINDER HEALTH") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    checks.forEach { item ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .background(
                                            if (item.ok) LbrColors.Emerald else LbrColors.Amber,
                                            CircleShape
                                        )
                                )
                                Column {
                                    Text(
                                        text = item.title,
                                        color = LbrColors.TextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = item.detail,
                                        color = LbrColors.TextMuted,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                            if (item.actionLabel != null && item.onAction != null) {
                                OutlinedButton(
                                    onClick = item.onAction,
                                    border = BorderStroke(1.dp, LbrColors.Violet)
                                ) {
                                    Text(item.actionLabel, fontSize = 12.sp, color = LbrColors.Violet)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Section 2: Hardware, Notification & Geofence Probes
        item {
            SectionCard(title = "DELIVERY, AUDIO & PROXIMITY TESTS") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Proximity: $proximityStatus",
                        color = LbrColors.TextMuted,
                        fontSize = 12.sp
                    )
                    Button(
                        onClick = {
                            ReminderDeliveryEngine.postActionableReminder(
                                context = context,
                                companionName = "Nadia",
                                placeName = "Superindo",
                                message = sampleLine,
                                silentBecauseVoicePlaying = false,
                                redactOnLockScreen = true
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = LbrColors.Violet),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Test Actionable Notification (Redacted)", fontSize = 13.sp)
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = allowSpeakerTest,
                            onClick = { allowSpeakerTest = !allowSpeakerTest },
                            label = { Text("Allow speaker test", fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = LbrColors.Violet.copy(alpha = 0.22f),
                                selectedLabelColor = LbrColors.TextPrimary
                            )
                        )
                    }

                    Button(
                        onClick = {
                            ReminderPlaybackService.enqueueSpeech(
                                context = context,
                                label = "TWS Voice Probe",
                                text = sampleLine,
                                languageTag = if (sampleLang == "EN") "en-US" else "id-ID",
                                allowSpeaker = allowSpeakerTest
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = LbrColors.Emerald),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Test ReminderPlaybackService (BT Guard)", fontSize = 13.sp, color = Color.Black)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { registerTestGeofenceHere(context) },
                            modifier = Modifier.weight(1f),
                            border = BorderStroke(1.dp, LbrColors.Border)
                        ) {
                            Text("500m Test Fence", fontSize = 12.sp, color = LbrColors.TextPrimary)
                        }
                        OutlinedButton(
                            onClick = {
                                if (probeActive) {
                                    AdaptiveProximityService.stop(context)
                                    probeActive = false
                                } else {
                                    AdaptiveProximityService.start(context)
                                    probeActive = true
                                }
                            },
                            modifier = Modifier.weight(1f),
                            border = BorderStroke(
                                1.dp,
                                if (probeActive) LbrColors.Amber else LbrColors.Border
                            )
                        ) {
                            Text(
                                if (probeActive) "Stop Probe" else "Start Probe",
                                fontSize = 12.sp,
                                color = if (probeActive) LbrColors.Amber else LbrColors.TextPrimary
                            )
                        }
                    }
                }
            }
        }

        // Section 3: Provider-Agnostic AI Feasibility Probes
        item {
            SectionCard(title = "AI PROVIDER FEASIBILITY (MEMORY-ONLY KEY)") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = { apiKey = it },
                        label = { Text("Gemini API Key (never stored/logged)", fontSize = 12.sp) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = brainModel,
                            onValueChange = { brainModel = it },
                            label = { Text("Brain model", fontSize = 12.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = ttsModel,
                            onValueChange = { ttsModel = it },
                            label = { Text("TTS model", fontSize = 12.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedTextField(
                        value = liveModel,
                        onValueChange = { liveModel = it },
                        label = { Text("Live WS model", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("EN", "ID", "MIXED").forEach { lang ->
                            FilterChip(
                                selected = sampleLang == lang,
                                onClick = { sampleLang = lang },
                                label = { Text(lang, fontSize = 12.sp) }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            enabled = !aiBusy && apiKey.isNotBlank(),
                            onClick = {
                                aiBusy = true
                                val cfg = ProviderConfig(
                                    apiKey = apiKey.trim(),
                                    brainModel = brainModel.trim(),
                                    ttsModel = ttsModel.trim(),
                                    liveModel = liveModel.trim()
                                )
                                scope.launch(Dispatchers.IO) {
                                    val payload = ReminderPolicyEngine.buildPromptPayload(
                                        input = PromptInput(
                                            identity = CompanionIdentity(
                                                languageMode = sampleLang
                                            ),
                                            placeName = "Superindo",
                                            triggerType = TriggerType.ENTER,
                                            taskTitle = "Beli keperluan mandi",
                                            uncheckedItems = listOf("sabun mandi", "sikat gigi baru")
                                        ),
                                        privacyMode = PrivacyMode.AI_MINIMAL
                                    )!!
                                    val brainRes = aiClient.generateReminderScript(payload, cfg)
                                    brainRes.onSuccess { script ->
                                        DeliveryLogStore.record(
                                            label = "Brain LLM",
                                            channel = DeliveryChannel.VOICE_TWS,
                                            outcome = DeliveryOutcome.DELIVERED,
                                            detail = "\"${script.spokenText}\" [${script.style}]",
                                            latencyMs = script.latencyMs
                                        )
                                        val player = if (BluetoothAudioMonitor(context).currentHeadsetStatus().connected || allowSpeakerTest) {
                                            PcmStreamPlayer(24_000).also { it.prepare() }
                                        } else {
                                            null
                                        }
                                        val streamRes = aiClient.streamPcm(script.spokenText, script.style, cfg) { pcm ->
                                            player?.writePcm(pcm)
                                        }
                                        player?.release()
                                        streamRes.onSuccess { stats ->
                                            DeliveryLogStore.record(
                                                label = "Streaming TTS",
                                                channel = DeliveryChannel.VOICE_TWS,
                                                outcome = DeliveryOutcome.DELIVERED,
                                                detail = "TTFA=${stats.timeToFirstAudioMs ?: -1}ms, chunks=${stats.chunkCount}, bytes=${stats.totalBytes}",
                                                latencyMs = stats.totalLatencyMs
                                            )
                                        }.onFailure { err ->
                                            DeliveryLogStore.record(
                                                label = "Streaming TTS",
                                                channel = DeliveryChannel.VOICE_TWS,
                                                outcome = DeliveryOutcome.FAILED,
                                                detail = err.message ?: "Unknown stream error"
                                            )
                                        }
                                    }.onFailure { err ->
                                        DeliveryLogStore.record(
                                            label = "Brain LLM",
                                            channel = DeliveryChannel.VOICE_TWS,
                                            outcome = DeliveryOutcome.FAILED,
                                            detail = err.message ?: "Unknown Brain error"
                                        )
                                    }
                                    aiBusy = false
                                }
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = LbrColors.Violet)
                        ) {
                            Text("Brain + Stream", fontSize = 12.sp)
                        }

                        OutlinedButton(
                            enabled = !aiBusy && apiKey.isNotBlank(),
                            onClick = {
                                aiBusy = true
                                val cfg = ProviderConfig(
                                    apiKey = apiKey.trim(),
                                    ttsModel = ttsModel.trim()
                                )
                                scope.launch(Dispatchers.IO) {
                                    val res = aiClient.synthesizeEscapePlanWav(sampleLine, "brief and warm", cfg)
                                    res.onSuccess { wav ->
                                        val cacheDir = File(context.filesDir, "audio_cache").apply { mkdirs() }
                                        val file = File(cacheDir, "m0_escape_probe.wav")
                                        file.writeBytes(wav.wavBytes)
                                        DeliveryLogStore.record(
                                            label = "Escape WAV",
                                            channel = DeliveryChannel.VOICE_TWS,
                                            outcome = DeliveryOutcome.DELIVERED,
                                            detail = "Saved ${wav.wavBytes.size} bytes to cache",
                                            latencyMs = wav.latencyMs
                                        )
                                        ReminderPlaybackService.enqueueWavFile(
                                            context = context,
                                            label = "Escape WAV Playback",
                                            wavFilePath = file.absolutePath,
                                            allowSpeaker = allowSpeakerTest
                                        )
                                    }.onFailure { err ->
                                        DeliveryLogStore.record(
                                            label = "Escape WAV",
                                            channel = DeliveryChannel.VOICE_TWS,
                                            outcome = DeliveryOutcome.FAILED,
                                            detail = err.message ?: "WAV synthesis failed"
                                        )
                                    }
                                    aiBusy = false
                                }
                            },
                            modifier = Modifier.weight(1f),
                            border = BorderStroke(1.dp, LbrColors.Border)
                        ) {
                            Text("Cached WAV", fontSize = 12.sp, color = LbrColors.TextPrimary)
                        }
                    }

                    OutlinedButton(
                        enabled = !aiBusy && apiKey.isNotBlank(),
                        onClick = {
                            aiBusy = true
                            val cfg = ProviderConfig(
                                apiKey = apiKey.trim(),
                                liveModel = liveModel.trim()
                            )
                            scope.launch(Dispatchers.IO) {
                                val res = aiClient.probeHandshake(cfg)
                                res.onSuccess { probe ->
                                    DeliveryLogStore.record(
                                        label = "Live WS Probe",
                                        channel = DeliveryChannel.VOICE_TWS,
                                        outcome = DeliveryOutcome.DELIVERED,
                                        detail = "Connected · event=${probe.serverEvent}",
                                        latencyMs = probe.latencyMs
                                    )
                                }.onFailure { err ->
                                    DeliveryLogStore.record(
                                        label = "Live WS Probe",
                                        channel = DeliveryChannel.VOICE_TWS,
                                        outcome = DeliveryOutcome.FAILED,
                                        detail = err.message ?: "WS handshake failed"
                                    )
                                }
                                aiBusy = false
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        border = BorderStroke(1.dp, LbrColors.Border)
                    ) {
                        Text("Test Live WebSocket Handshake", fontSize = 12.sp, color = LbrColors.TextPrimary)
                    }
                }
            }
        }

        // Section 4: Delivery & Latency Diagnostics Log
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "DELIVERY & LATENCY LOG (${deliveryLogs.size})",
                    color = LbrColors.TextMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { copyReportToClipboard() },
                        modifier = Modifier.weight(1f),
                        border = BorderStroke(1.dp, LbrColors.Violet)
                    ) {
                        Text("Copy Log", fontSize = 12.sp, color = LbrColors.Violet)
                    }
                    OutlinedButton(
                        onClick = {
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "LBR M0 Feasibility Report")
                                putExtra(Intent.EXTRA_TEXT, buildReport())
                            }
                            context.startActivity(Intent.createChooser(sendIntent, "Share M0 Report"))
                        },
                        modifier = Modifier.weight(1f),
                        border = BorderStroke(1.dp, LbrColors.Border)
                    ) {
                        Text("Share", fontSize = 12.sp, color = LbrColors.TextPrimary)
                    }
                    if (deliveryLogs.isNotEmpty()) {
                        OutlinedButton(
                            onClick = { DeliveryLogStore.clear() },
                            border = BorderStroke(1.dp, LbrColors.Border)
                        ) {
                            Text("Clear", fontSize = 12.sp, color = LbrColors.TextMuted)
                        }
                    }
                }
            }
        }

        if (deliveryLogs.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = LbrColors.Card),
                    border = BorderStroke(1.dp, LbrColors.Border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No events logged yet. Run a test above to verify notifications, BT audio, proximity, or AI latency.",
                        color = LbrColors.TextMuted,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        } else {
            items(deliveryLogs, key = { it.id }) { rec ->
                DeliveryLogRow(rec = rec, timeFmt = timeFmt)
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = LbrColors.Card),
        border = BorderStroke(1.dp, LbrColors.Border)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = title,
                color = LbrColors.TextMuted,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            content()
        }
    }
}

@Composable
private fun DeliveryLogRow(rec: DeliveryRecord, timeFmt: SimpleDateFormat) {
    val badgeColor = when (rec.outcome) {
        DeliveryOutcome.DELIVERED -> LbrColors.Emerald
        DeliveryOutcome.SUPPRESSED_CALL,
        DeliveryOutcome.SUPPRESSED_NO_BT,
        DeliveryOutcome.TIMEOUT_FALLBACK -> LbrColors.Amber
        else -> LbrColors.Rose
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = LbrColors.Surface),
        border = BorderStroke(1.dp, LbrColors.Border)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(rec.label, color = LbrColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    text = timeFmt.format(Date(rec.timestampMs)) + (rec.latencyMs?.let { " · ${it}ms" } ?: ""),
                    color = LbrColors.TextMuted,
                    fontSize = 12.sp
                )
            }
            Text(
                text = "${rec.channel.name} · ${rec.outcome.name}",
                color = badgeColor,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
            Text(rec.detail, color = LbrColors.TextMuted, fontSize = 12.sp)
        }
    }
}

private fun hasPerm(context: Context, perm: String): Boolean {
    return ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
}

private fun buildHealthChecks(
    context: Context,
    requestPerms: (Array<String>) -> Unit
): List<HealthCheckItem> {
    val fineOk = hasPerm(context, Manifest.permission.ACCESS_FINE_LOCATION)
    val bgOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        hasPerm(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
    } else true
    val notifOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        hasPerm(context, Manifest.permission.POST_NOTIFICATIONS)
    } else true
    val btPermOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        hasPerm(context, Manifest.permission.BLUETOOTH_CONNECT)
    } else true
    val fsiOk = ReminderDeliveryEngine.canUseFullScreenIntentCompat(context)
    val overlayOk = Settings.canDrawOverlays(context)
    val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    val batteryExempt = pm.isIgnoringBatteryOptimizations(context.packageName)
    val headset = BluetoothAudioMonitor(context).currentHeadsetStatus()
    val inCall = CallStateGuard(context).isInActiveCall()
    val offline = OfflineModelProbe.inspectSupertonic3(context)
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val caps = cm.getNetworkCapabilities(cm.activeNetwork)
    val networkOk = caps != null &&
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)

    return listOf(
        HealthCheckItem(
            title = "Fine Location",
            detail = if (fineOk) "Granted" else "Required for proximity & map pins",
            ok = fineOk,
            actionLabel = if (!fineOk) "Grant" else null,
            onAction = {
                val perms = mutableListOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) perms.add(Manifest.permission.ACTIVITY_RECOGNITION)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) perms.add(Manifest.permission.BLUETOOTH_CONNECT)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) perms.add(Manifest.permission.POST_NOTIFICATIONS)
                requestPerms(perms.toTypedArray())
            }
        ),
        HealthCheckItem(
            title = "Background Location",
            detail = if (bgOk) "Allow all the time" else "Needed for locked-screen triggers",
            ok = bgOk,
            actionLabel = if (!bgOk && fineOk && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) "Grant" else null,
            onAction = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    requestPerms(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION))
                }
            }
        ),
        HealthCheckItem(
            title = "Notifications (Baseline)",
            detail = if (notifOk) "Enabled" else "Required dependable baseline alert",
            ok = notifOk,
            actionLabel = if (!notifOk && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) "Grant" else null,
            onAction = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    requestPerms(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                }
            }
        ),
        HealthCheckItem(
            title = "Full-Screen Intent (Optional)",
            detail = if (fsiOk) "Allowed for locked pop-up" else "Not granted — falls back to notification",
            ok = fsiOk,
            actionLabel = if (!fsiOk && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) "Settings" else null,
            onAction = {
                val intent = Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                    data = Uri.parse("package:${context.packageName}")
                }
                runCatching { context.startActivity(intent) }
            }
        ),
        HealthCheckItem(
            title = "Floating Overlay (Optional)",
            detail = if (overlayOk) "Allowed over unlocked apps" else "Disabled — uses notification banner",
            ok = overlayOk,
            actionLabel = if (!overlayOk) "Settings" else null,
            onAction = {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                )
                runCatching { context.startActivity(intent) }
            }
        ),
        HealthCheckItem(
            title = "Battery Optimization",
            detail = if (batteryExempt) "Unrestricted (reliable background)" else "Restricted — may delay geofences",
            ok = batteryExempt,
            actionLabel = if (!batteryExempt) "Exempt" else null,
            onAction = {
                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:${context.packageName}")
                }
                runCatching { context.startActivity(intent) }
            }
        ),
        HealthCheckItem(
            title = "Bluetooth / Headset Audio",
            detail = when {
                !btPermOk -> "BLUETOOTH_CONNECT not granted"
                headset.connected -> "Connected: ${headset.deviceNames.joinToString()}"
                else -> "None connected (private reminders muted)"
            },
            ok = btPermOk && headset.connected
        ),
        HealthCheckItem(
            title = "Call Safety Guard",
            detail = if (inCall) "Active call — voice suppressed" else "Idle (ready)",
            ok = !inCall
        ),
        HealthCheckItem(
            title = "Offline Voice Status",
            detail = offline.label,
            ok = true
        ),
        HealthCheckItem(
            title = "Network Connectivity",
            detail = if (networkOk) "Online (validated)" else "Offline / restricted — check 5G, VPN, or Private DNS",
            ok = networkOk
        )
    )
}

@SuppressLint("MissingPermission")
private fun registerTestGeofenceHere(context: Context) {
    if (!hasPerm(context, Manifest.permission.ACCESS_FINE_LOCATION)) {
        DeliveryLogStore.record(
            label = "Geofence Register",
            channel = DeliveryChannel.NOTIFICATION,
            outcome = DeliveryOutcome.FAILED,
            detail = "Grant Fine Location first"
        )
        return
    }
    val fused = LocationServices.getFusedLocationProviderClient(context)
    fused.lastLocation.addOnSuccessListener { loc ->
        if (loc == null) {
            DeliveryLogStore.record(
                label = "Geofence Register",
                channel = DeliveryChannel.NOTIFICATION,
                outcome = DeliveryOutcome.FAILED,
                detail = "Last location unavailable — step outside or open Maps once"
            )
            return@addOnSuccessListener
        }
        val fence = Geofence.Builder()
            .setRequestId("m0_test_500m")
            .setCircularRegion(loc.latitude, loc.longitude, 500f)
            .setExpirationDuration(Geofence.NEVER_EXPIRE)
            .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_ENTER or Geofence.GEOFENCE_TRANSITION_EXIT)
            .build()
        val req = GeofencingRequest.Builder()
            .setInitialTrigger(GeofencingRequest.INITIAL_TRIGGER_ENTER)
            .addGeofence(fence)
            .build()
        val pi = PendingIntent.getBroadcast(
            context,
            3001,
            Intent(context, M0GeofenceReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )
        val geoClient = LocationServices.getGeofencingClient(context)
        geoClient.addGeofences(req, pi)
            .addOnSuccessListener {
                DeliveryLogStore.record(
                    label = "Geofence Register",
                    channel = DeliveryChannel.NOTIFICATION,
                    outcome = DeliveryOutcome.DELIVERED,
                    detail = "Registered 500m test fence at (${"%.4f".format(loc.latitude)}, ${"%.4f".format(loc.longitude)})"
                )
            }
            .addOnFailureListener { err ->
                DeliveryLogStore.record(
                    label = "Geofence Register",
                    channel = DeliveryChannel.NOTIFICATION,
                    outcome = DeliveryOutcome.FAILED,
                    detail = "addGeofences failed: ${err.message}"
                )
            }
    }.addOnFailureListener { err ->
        DeliveryLogStore.record(
            label = "Geofence Register",
            channel = DeliveryChannel.NOTIFICATION,
            outcome = DeliveryOutcome.FAILED,
            detail = "lastLocation failed: ${err.message}"
        )
    }
}
