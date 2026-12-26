package com.lbr.app.ui.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lbr.app.domain.model.CompanionSettings
import com.lbr.app.domain.model.PrivacyMode
import com.lbr.app.domain.model.ReminderIntensity
import com.lbr.app.domain.model.TtsTier
import com.lbr.app.domain.model.VoiceOutputMode
import com.lbr.app.ui.components.CompanionAvatar
import com.lbr.app.ui.theme.LbrColors
import com.lbr.app.ui.theme.LocalLbrPalette
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: CompanionSettings,
    hasGeminiKey: Boolean,
    hasMapsKey: Boolean,
    healthAllGood: Boolean,
    onUpdateSettings: ((CompanionSettings) -> CompanionSettings) -> Unit,
    onSetVoiceOutputMode: (VoiceOutputMode) -> Unit,
    onPickAvatarUri: (Uri) -> Unit,
    onRemoveAvatar: () -> Unit,
    onSaveGeminiKey: (String) -> Unit,
    onClearGeminiKey: () -> Unit,
    onTestGeminiKey: () -> Unit,
    onSaveMapsKey: (String) -> Unit,
    onClearMapsKey: () -> Unit,
    onOpenReminderHealth: () -> Unit,
    onOpenM0Lab: () -> Unit,
    hasCrashLog: Boolean,
    onExportDebugLog: () -> Unit,
    onCopyDebugLog: () -> String,
    onClearDebugLogs: () -> Unit,
    onExportJson: suspend () -> String,
    onResetOnboarding: () -> Unit,
    onDeleteAllData: () -> Unit
) {
    val palette = LocalLbrPalette.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var geminiDraft by remember { mutableStateOf("") }
    var mapsDraft by remember { mutableStateOf("") }
    var confirmWipe by remember { mutableStateOf(false) }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onPickAvatarUri(uri)
    }

    if (confirmWipe) {
        AlertDialog(
            onDismissRequest = { confirmWipe = false },
            title = { Text("Delete all local data?") },
            text = { Text("This clears all saved places, tasks, memory notes, encrypted API keys, and ${settings.identity.companionName}'s profile picture.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmWipe = false
                    onDeleteAllData()
                }) {
                    Text("Delete Everything", color = palette.care)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmWipe = false }) { Text("Cancel") }
            }
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvas)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { Spacer(Modifier.height(10.dp)) }

        item {
            Text("Settings", color = palette.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text("LBR v1.0.2 · Full App", color = palette.textMuted, fontSize = 12.sp)
        }

        // Group 1: Reminder Health & Diagnostics
        item {
            SettingsCard("1 · REMINDER HEALTH & DIAGNOSTICS") {
                if (hasCrashLog) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = palette.care.copy(alpha = 0.14f)),
                        border = BorderStroke(1.dp, palette.care.copy(alpha = 0.65f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                "Crash log captured — export or copy to debug",
                                color = palette.care,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "API keys and GPS coordinates are automatically redacted.",
                                color = palette.textMuted,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .background(if (healthAllGood) palette.healthy else palette.warning, CircleShape)
                        )
                        Text(
                            if (healthAllGood) "All core checks ready" else "Action recommended",
                            color = palette.textPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    OutlinedButton(onClick = onOpenReminderHealth, border = BorderStroke(1.dp, palette.accent)) {
                        Text("Open", fontSize = 12.sp, color = palette.accent)
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onExportDebugLog,
                        modifier = Modifier.weight(1f),
                        border = BorderStroke(1.dp, if (hasCrashLog) palette.care else palette.accent)
                    ) {
                        Text(
                            "Export Debug Log",
                            fontSize = 12.sp,
                            color = if (hasCrashLog) palette.care else palette.accent
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            val report = onCopyDebugLog()
                            clipboard.setText(AnnotatedString(report))
                            Toast.makeText(context, "Debug log copied (API keys & GPS redacted)", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.weight(1f),
                        border = BorderStroke(1.dp, palette.border)
                    ) {
                        Text("Copy Debug Log", fontSize = 12.sp, color = palette.textPrimary)
                    }
                }
                if (hasCrashLog) {
                    TextButton(onClick = onClearDebugLogs) {
                        Text("Clear Logs", fontSize = 12.sp, color = palette.textMuted)
                    }
                }
                OutlinedButton(
                    onClick = onOpenM0Lab,
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, palette.border)
                ) {
                    Text("Open M0 Feasibility Lab (Live Probes)", fontSize = 12.sp, color = palette.textPrimary)
                }
            }
        }

        // Group 2: AI, Voice & Companion
        item {
            SettingsCard("2 · AI, VOICE & COMPANION") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CompanionAvatar(
                        companionName = settings.identity.companionName,
                        avatarPath = settings.identity.companionAvatarPath,
                        avatarUpdatedAt = settings.identity.companionAvatarUpdatedAt,
                        size = 64.dp,
                        borderColor = palette.accent,
                        onClick = {
                            photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Profile Picture", color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                },
                                border = BorderStroke(1.dp, palette.accent)
                            ) { Text("Change Photo", fontSize = 12.sp, color = palette.accent) }
                            if (!settings.identity.companionAvatarPath.isNullOrBlank()) {
                                OutlinedButton(onClick = onRemoveAvatar, border = BorderStroke(1.dp, palette.border)) {
                                    Text("Remove", fontSize = 12.sp, color = palette.textMuted)
                                }
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = settings.identity.companionName,
                    onValueChange = { v -> onUpdateSettings { it.copy(identity = it.identity.copy(companionName = v.take(32))) } },
                    label = { Text("Companion Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = settings.identity.userNickname,
                    onValueChange = { v -> onUpdateSettings { it.copy(identity = it.identity.copy(userNickname = v.take(32))) } },
                    label = { Text("Your Nickname") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = settings.identity.vibe,
                    onValueChange = { v -> onUpdateSettings { it.copy(identity = it.identity.copy(vibe = v.take(64))) } },
                    label = { Text("Vibe / Persona") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = settings.identity.customPersonaPrompt,
                    onValueChange = { v -> onUpdateSettings { it.copy(identity = it.identity.copy(customPersonaPrompt = v.take(500))) } },
                    label = { Text("Custom Persona Prompt (optional)") },
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Language Mode", color = palette.textMuted, fontSize = 12.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Mixed Indonesian-English", "Bahasa Indonesia", "English only").forEach { lang ->
                        FilterChip(
                            selected = settings.identity.languageMode == lang,
                            onClick = { onUpdateSettings { it.copy(identity = it.identity.copy(languageMode = lang)) } },
                            label = { Text(lang, fontSize = 11.sp) }
                        )
                    }
                }
                Text("Care Nudge Frequency", color = palette.textMuted, fontSize = 12.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Off", "Gentle", "Active").forEach { freq ->
                        FilterChip(
                            selected = settings.careNudgeFrequency.equals(freq, ignoreCase = true),
                            onClick = { onUpdateSettings { it.copy(careNudgeFrequency = freq) } },
                            label = { Text(freq, fontSize = 12.sp) }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Accent", color = palette.textMuted, fontSize = 12.sp)
                    LbrColors.AccentSwatches.forEach { (_, hex) ->
                        val selected = settings.identity.accentHex == hex
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(Color(hex))
                                .border(if (selected) 2.5.dp else 0.dp, palette.textPrimary, CircleShape)
                                .clickable { onUpdateSettings { it.copy(identity = it.identity.copy(accentHex = hex)) } }
                        )
                    }
                }
                ToggleRow("OLED Dark Theme", "Switch between OLED Dark and Light M3", settings.useDarkTheme) { v ->
                    onUpdateSettings { it.copy(useDarkTheme = v) }
                }
                Text("TTS Tier", color = palette.textMuted, fontSize = 12.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        TtsTier.SYSTEM to "Tier 1 System",
                        TtsTier.OFFLINE_SUPERTONIC to "Tier 2 Supertonic (Coming Soon)",
                        TtsTier.GEMINI_AI to "Tier 3 Gemini AI"
                    ).forEach { (tier, label) ->
                        FilterChip(
                            selected = settings.ttsTier == tier,
                            onClick = { onUpdateSettings { it.copy(ttsTier = tier) } },
                            label = { Text(label, fontSize = 11.sp) }
                        )
                    }
                }
                if (settings.ttsTier == TtsTier.OFFLINE_SUPERTONIC) {
                    Text(
                        "Supertonic 3 ONNX offline voice pack is coming soon; falls back to System TTS for now.",
                        color = palette.warning,
                        fontSize = 11.sp
                    )
                }

                // Editable Gemini Model Pickers
                Text("Gemini Models (editable)", color = palette.textMuted, fontSize = 12.sp)
                OutlinedTextField(
                    value = settings.brainModel,
                    onValueChange = { v -> onUpdateSettings { it.copy(brainModel = v.trim()) } },
                    label = { Text("Brain model") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("gemini-3.8-flash", "gemini-helium", "gemini-3.5-flash-lite").forEach { m ->
                        FilterChip(
                            selected = settings.brainModel == m,
                            onClick = { onUpdateSettings { it.copy(brainModel = m) } },
                            label = { Text(m, fontSize = 10.sp) }
                        )
                    }
                }
                OutlinedTextField(
                    value = settings.ttsModel,
                    onValueChange = { v -> onUpdateSettings { it.copy(ttsModel = v.trim()) } },
                    label = { Text("TTS model") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("gemini-3.8-flash-tts", "gemini-3.8-flash-lite-tts").forEach { m ->
                        FilterChip(
                            selected = settings.ttsModel == m,
                            onClick = { onUpdateSettings { it.copy(ttsModel = m) } },
                            label = { Text(m, fontSize = 10.sp) }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = settings.ttsVoiceName,
                        onValueChange = { v -> onUpdateSettings { it.copy(ttsVoiceName = v.trim()) } },
                        label = { Text("TTS voice") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = settings.liveVoiceName,
                        onValueChange = { v -> onUpdateSettings { it.copy(liveVoiceName = v.trim()) } },
                        label = { Text("Live voice") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = settings.liveModel,
                    onValueChange = { v -> onUpdateSettings { it.copy(liveModel = v.trim()) } },
                    label = { Text("Live assistant model") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Group 3: API & Sync
        item {
            SettingsCard("3 · API & SYNC (KEYSTORE ENCRYPTED)") {
                Text(
                    if (hasGeminiKey) "Gemini API Key: Saved (encrypted)" else "Gemini API Key: Not set",
                    color = if (hasGeminiKey) palette.healthy else palette.textMuted,
                    fontSize = 12.sp
                )
                OutlinedTextField(
                    value = geminiDraft,
                    onValueChange = { geminiDraft = it },
                    label = { Text("Set/replace Gemini API key") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = geminiDraft.isNotBlank(),
                        onClick = {
                            onSaveGeminiKey(geminiDraft)
                            geminiDraft = ""
                        },
                        border = BorderStroke(1.dp, palette.accent)
                    ) { Text("Save Key", fontSize = 12.sp, color = palette.accent) }
                    if (hasGeminiKey) {
                        OutlinedButton(onClick = onTestGeminiKey, border = BorderStroke(1.dp, palette.healthy)) {
                            Text("Test Gemini", fontSize = 12.sp, color = palette.healthy)
                        }
                        OutlinedButton(onClick = onClearGeminiKey, border = BorderStroke(1.dp, palette.border)) {
                            Text("Remove", fontSize = 12.sp, color = palette.care)
                        }
                    }
                }

                Text(
                    if (hasMapsKey) "Maps/Places Key: Saved (optional — OSM map active)" else "Maps/Places Key: Optional (app uses OpenStreetMap)",
                    color = if (hasMapsKey) palette.healthy else palette.textMuted,
                    fontSize = 12.sp
                )
                OutlinedTextField(
                    value = mapsDraft,
                    onValueChange = { mapsDraft = it },
                    label = { Text("Set/replace Maps API key (optional)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = mapsDraft.isNotBlank(),
                        onClick = {
                            onSaveMapsKey(mapsDraft)
                            mapsDraft = ""
                        },
                        border = BorderStroke(1.dp, palette.border)
                    ) { Text("Save Maps Key", fontSize = 12.sp, color = palette.textPrimary) }
                    if (hasMapsKey) {
                        OutlinedButton(onClick = onClearMapsKey, border = BorderStroke(1.dp, palette.border)) {
                            Text("Remove", fontSize = 12.sp, color = palette.care)
                        }
                    }
                }
                ToggleRow(
                    "Google Tasks Sync (Deferred)",
                    "Needs OAuth client setup before cloud push activates",
                    settings.googleTasksSyncEnabled
                ) { v ->
                    onUpdateSettings { it.copy(googleTasksSyncEnabled = v) }
                }
                ToggleRow(
                    "Unified Firebase Memory Hub (Future)",
                    "Sync memory across LBR & other AIs (adapter ready)",
                    settings.cloudMemorySyncEnabled
                ) { v ->
                    onUpdateSettings { it.copy(cloudMemorySyncEnabled = v) }
                }
            }
        }

        // Group 4: Trigger Behavior
        item {
            SettingsCard("4 · TRIGGER BEHAVIOR") {
                Text("Reminder Intensity", color = palette.textMuted, fontSize = 12.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        ReminderIntensity.MINIMAL to "Minimal",
                        ReminderIntensity.BALANCED to "Balanced",
                        ReminderIntensity.PERSISTENT to "Persistent"
                    ).forEach { (mode, label) ->
                        FilterChip(
                            selected = settings.reminderIntensity == mode,
                            onClick = { onUpdateSettings { it.copy(reminderIntensity = mode) } },
                            label = { Text(label, fontSize = 12.sp) }
                        )
                    }
                }
                ToggleRow("Double-Ring (Tier 3)", "Outer ${settings.defaultOuterRadiusMeters}m / Inner ${settings.defaultInnerRadiusMeters}m", settings.doubleRingEnabled) { v ->
                    onUpdateSettings { it.copy(doubleRingEnabled = v) }
                }
                ToggleRow("Speed-Aware Outer Lead", "Expands outer trigger at motorbike/car speeds", settings.speedAwareLeadEnabled) { v ->
                    onUpdateSettings { it.copy(speedAwareLeadEnabled = v) }
                }
                ToggleRow("Outer-Ring Exit Warning", "Remind if leaving with unchecked items", settings.exitWarningEnabled) { v ->
                    onUpdateSettings { it.copy(exitWarningEnabled = v) }
                }
                ToggleRow("Leaving Soon Mode", "Early Home departure cue", settings.leavingSoonEnabled) { v ->
                    onUpdateSettings { it.copy(leavingSoonEnabled = v) }
                }
                ToggleRow("Adaptive Proximity Tracking", "AND-gated PendingIntent location tracking", settings.adaptiveTrackingEnabled) { v ->
                    onUpdateSettings { it.copy(adaptiveTrackingEnabled = v) }
                }
            }
        }

        // Group 5: Delivery & Audio (3-Way Voice Output Mode!)
        item {
            SettingsCard("5 · DELIVERY & AUDIO") {
                Text("Voice TTS Output", color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Text(
                    "Choose Bluetooth-only (any BT audio, not strictly TWS), Bluetooth + phone speaker, or turn voice notifications off.",
                    color = palette.textMuted,
                    fontSize = 11.sp
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        VoiceOutputMode.BLUETOOTH_ONLY to "Bluetooth Only",
                        VoiceOutputMode.BLUETOOTH_AND_SPEAKER to "Bluetooth + Speaker",
                        VoiceOutputMode.OFF to "Off"
                    ).forEach { (mode, label) ->
                        FilterChip(
                            selected = settings.voiceOutputMode == mode,
                            onClick = { onSetVoiceOutputMode(mode) },
                            label = { Text(label, fontSize = 12.sp) }
                        )
                    }
                }
                ToggleRow("Audio Ducking", "Lower music gently during spoken reminders", settings.audioDuckingEnabled) { v ->
                    onUpdateSettings { it.copy(audioDuckingEnabled = v) }
                }
                ToggleRow("Lock-Screen Redaction", "Hide checklist contents while locked", settings.lockscreenRedaction) { v ->
                    onUpdateSettings { it.copy(lockscreenRedaction = v) }
                }
                ToggleRow("Full-Screen Pop-Up", "Open checklist sheet on arrival when allowed", settings.fullScreenPopupEnabled) { v ->
                    onUpdateSettings { it.copy(fullScreenPopupEnabled = v) }
                    if (v && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        runCatching {
                            context.startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                                data = Uri.parse("package:${context.packageName}")
                            })
                        }
                    }
                }
                ToggleRow("Floating Overlay Card", "Show compact card over unlocked apps", settings.overlayEnabled) { v ->
                    onUpdateSettings { it.copy(overlayEnabled = v) }
                    if (v && !Settings.canDrawOverlays(context)) {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                            )
                        }
                    }
                }
            }
        }

        // Group 6: Privacy & Data
        item {
            SettingsCard("6 · PRIVACY & DATA") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        PrivacyMode.STRICT_OFFLINE to "Strict Offline",
                        PrivacyMode.AI_MINIMAL to "AI Minimal",
                        PrivacyMode.PERSONALIZED_AI to "Personalized AI"
                    ).forEach { (mode, label) ->
                        FilterChip(
                            selected = settings.privacyMode == mode,
                            onClick = { onUpdateSettings { it.copy(privacyMode = mode) } },
                            label = { Text(label, fontSize = 12.sp) }
                        )
                    }
                }
                ToggleRow("Share Routine Context with AI", "Only when Personalized AI is active", settings.shareRoutineWithAi) { v ->
                    onUpdateSettings { it.copy(shareRoutineWithAi = v) }
                }
                ToggleRow("Share Memory Notes with AI", "Include saved facts & preferences", settings.shareHabitsWithAi) { v ->
                    onUpdateSettings { it.copy(shareHabitsWithAi = v) }
                }
                ToggleRow("Share Spoken History with AI", "Avoid repeating recent lines", settings.shareSpokenHistoryWithAi) { v ->
                    onUpdateSettings { it.copy(shareSpokenHistoryWithAi = v) }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                val json = onExportJson()
                                clipboard.setText(AnnotatedString(json))
                                Toast.makeText(context, "Full JSON backup copied", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.weight(1f),
                        border = BorderStroke(1.dp, palette.border)
                    ) { Text("Export JSON", fontSize = 12.sp, color = palette.textPrimary) }
                    OutlinedButton(
                        onClick = onResetOnboarding,
                        modifier = Modifier.weight(1f),
                        border = BorderStroke(1.dp, palette.border)
                    ) { Text("Onboarding", fontSize = 12.sp, color = palette.textPrimary) }
                }
                OutlinedButton(
                    onClick = { confirmWipe = true },
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, palette.care.copy(alpha = 0.6f))
                ) {
                    Text("Delete All Local Data", fontSize = 12.sp, color = palette.care)
                }
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable () -> Unit) {
    val palette = LocalLbrPalette.current
    Card(
        colors = CardDefaults.cardColors(containerColor = palette.card),
        border = BorderStroke(1.dp, palette.border),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, color = palette.textMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val palette = LocalLbrPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = palette.textMuted, fontSize = 11.sp)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
