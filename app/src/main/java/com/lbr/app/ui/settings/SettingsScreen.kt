package com.lbr.app.ui.settings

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
import com.lbr.app.ui.components.CompanionAvatar
import com.lbr.app.ui.theme.LbrColors
import com.lbr.app.ui.theme.LocalLbrPalette

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: CompanionSettings,
    hasGeminiKey: Boolean,
    hasMapsKey: Boolean,
    healthAllGood: Boolean,
    onUpdateSettings: ((CompanionSettings) -> CompanionSettings) -> Unit,
    onPickAvatarUri: (android.net.Uri) -> Unit,
    onRemoveAvatar: () -> Unit,
    onSaveGeminiKey: (String) -> Unit,
    onClearGeminiKey: () -> Unit,
    onSaveMapsKey: (String) -> Unit,
    onClearMapsKey: () -> Unit,
    onOpenReminderHealth: () -> Unit,
    onOpenM0Lab: () -> Unit,
    onExportJson: () -> String,
    onResetOnboarding: () -> Unit,
    onDeleteAllData: () -> Unit
) {
    val palette = LocalLbrPalette.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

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
            Text("LBR M1 · 0.2.0-m1", color = palette.textMuted, fontSize = 12.sp)
        }

        // Group 1: Reminder Health & Diagnostics
        item {
            SettingsCard("1 · REMINDER HEALTH & DIAGNOSTICS") {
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
                OutlinedButton(
                    onClick = onOpenM0Lab,
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, palette.border)
                ) {
                    Text("Open M0 Feasibility Lab (Live AI & GPS Probes)", fontSize = 12.sp, color = palette.textPrimary)
                }
            }
        }

        // Group 2: AI, Voice & Companion (includes Profile Picture!)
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
                        Text(
                            "Profile Picture",
                            color = palette.textPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                },
                                border = BorderStroke(1.dp, palette.accent)
                            ) {
                                Text("Change Photo", fontSize = 12.sp, color = palette.accent)
                            }
                            if (!settings.identity.companionAvatarPath.isNullOrBlank()) {
                                OutlinedButton(
                                    onClick = onRemoveAvatar,
                                    border = BorderStroke(1.dp, palette.border)
                                ) {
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
                        TtsTier.OFFLINE_SUPERTONIC to "Tier 2 Supertonic",
                        TtsTier.GEMINI_AI to "Tier 3 Gemini AI"
                    ).forEach { (tier, label) ->
                        FilterChip(
                            selected = settings.ttsTier == tier,
                            onClick = { onUpdateSettings { it.copy(ttsTier = tier) } },
                            label = { Text(label, fontSize = 12.sp) }
                        )
                    }
                }
            }
        }

        // Group 3: API & Sync (Tink + Android Keystore)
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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = geminiDraft.isNotBlank(),
                        onClick = {
                            onSaveGeminiKey(geminiDraft)
                            geminiDraft = ""
                        },
                        border = BorderStroke(1.dp, palette.accent)
                    ) { Text("Save Key", fontSize = 12.sp, color = palette.accent) }
                    if (hasGeminiKey) {
                        OutlinedButton(onClick = onClearGeminiKey, border = BorderStroke(1.dp, palette.border)) {
                            Text("Remove", fontSize = 12.sp, color = palette.care)
                        }
                    }
                }

                Text(
                    if (hasMapsKey) "Maps/Places Key: Saved (encrypted)" else "Maps/Places Key: Optional (M2)",
                    color = if (hasMapsKey) palette.healthy else palette.textMuted,
                    fontSize = 12.sp
                )
                OutlinedTextField(
                    value = mapsDraft,
                    onValueChange = { mapsDraft = it },
                    label = { Text("Set/replace Maps API key") },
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
                ToggleRow("Google Tasks Sync (M6)", "1-way push via persistent sync_outbox", settings.googleTasksSyncEnabled) { v ->
                    onUpdateSettings { it.copy(googleTasksSyncEnabled = v) }
                }
                ToggleRow("Unified Firebase Memory Hub (Future)", "Sync memory across LBR & other AIs", settings.cloudMemorySyncEnabled) { v ->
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
                ToggleRow("Leaving Soon Mode", "Early Home departure cue (Wi-Fi/BT/motion)", settings.leavingSoonEnabled) { v ->
                    onUpdateSettings { it.copy(leavingSoonEnabled = v) }
                }
                ToggleRow("Adaptive Proximity Tracking", "PendingIntent non-batched location tracking", settings.adaptiveTrackingEnabled) { v ->
                    onUpdateSettings { it.copy(adaptiveTrackingEnabled = v) }
                }
            }
        }

        // Group 5: Delivery & Audio
        item {
            SettingsCard("5 · DELIVERY & AUDIO") {
                ToggleRow("TWS-Only Private Voice", "Immediate abort on Bluetooth disconnect", settings.twsOnlyVoice) { v ->
                    onUpdateSettings { it.copy(twsOnlyVoice = v) }
                }
                ToggleRow("Audio Ducking", "Lower music gently during reminders", settings.audioDuckingEnabled) { v ->
                    onUpdateSettings { it.copy(audioDuckingEnabled = v) }
                }
                ToggleRow("Lock-Screen Redaction", "Hide checklist contents while locked", settings.lockscreenRedaction) { v ->
                    onUpdateSettings { it.copy(lockscreenRedaction = v) }
                }
                ToggleRow("Phone Speaker Opt-In", "Allow speaking without earbuds", settings.speakerFallbackOptIn) { v ->
                    onUpdateSettings { it.copy(speakerFallbackOptIn = v) }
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
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(onExportJson()))
                            Toast.makeText(context, "JSON summary copied", Toast.LENGTH_SHORT).show()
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
