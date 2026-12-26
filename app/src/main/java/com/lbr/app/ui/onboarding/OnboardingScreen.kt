package com.lbr.app.ui.onboarding

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.lbr.app.domain.model.CompanionSettings
import com.lbr.app.domain.model.PrivacyMode
import com.lbr.app.domain.model.ReminderIntensity
import com.lbr.app.domain.model.TtsTier
import com.lbr.app.ui.components.CompanionAvatar
import com.lbr.app.ui.theme.LbrColors
import com.lbr.app.ui.theme.LocalLbrPalette
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnboardingScreen(
    settings: CompanionSettings,
    hasGeminiKey: Boolean,
    placeCount: Int,
    onUpdateSettings: ((CompanionSettings) -> CompanionSettings) -> Unit,
    onPickAvatarUri: (Uri) -> Unit,
    onRemoveAvatar: () -> Unit,
    onPinAnchorHere: (name: String, lat: Double, lng: Double, isHome: Boolean, isWork: Boolean) -> Unit,
    onSaveGeminiKey: (String) -> Unit,
    onFinish: () -> Unit
) {
    val palette = LocalLbrPalette.current
    val context = LocalContext.current
    var step by remember { mutableIntStateOf(0) }
    var permTick by remember { mutableIntStateOf(0) }
    var geminiDraft by remember { mutableStateOf("") }
    var anchorStatus by remember { mutableStateOf<String?>(null) }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onPickAvatarUri(uri)
    }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        permTick++
    }

    val stepTitles = listOf(
        "Meet ${settings.identity.companionName}",
        "Rings & Anchors",
        "Guided Permissions",
        "Privacy & Voice Tier"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvas)
            .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        Text(
            text = "Step ${step + 1} of 4 · ${stepTitles[step]}",
            color = palette.textMuted,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium
        )
        Spacer(Modifier.height(8.dp))
        LinearProgressIndicator(
            progress = { (step + 1) / 4f },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp)),
            color = palette.accent,
            trackColor = palette.card
        )
        Spacer(Modifier.height(16.dp))

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            when (step) {
                0 -> {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = palette.card),
                            border = BorderStroke(1.dp, palette.border),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CompanionAvatar(
                                    companionName = settings.identity.companionName,
                                    avatarPath = settings.identity.companionAvatarPath,
                                    avatarUpdatedAt = settings.identity.companionAvatarUpdatedAt,
                                    size = 92.dp,
                                    borderColor = palette.accent,
                                    onClick = {
                                        photoPicker.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    }
                                )
                                Text(
                                    text = "Customize ${settings.identity.companionName}'s profile picture",
                                    color = palette.textMuted,
                                    fontSize = 12.sp
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = {
                                            photoPicker.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                            )
                                        },
                                        border = BorderStroke(1.dp, palette.accent)
                                    ) {
                                        Text("Choose Photo", fontSize = 12.sp, color = palette.accent)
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
                    }

                    item {
                        OutlinedTextField(
                            value = settings.identity.companionName,
                            onValueChange = { v ->
                                onUpdateSettings { it.copy(identity = it.identity.copy(companionName = v.take(32))) }
                            },
                            label = { Text("Companion Name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    item {
                        OutlinedTextField(
                            value = settings.identity.userNickname,
                            onValueChange = { v ->
                                onUpdateSettings { it.copy(identity = it.identity.copy(userNickname = v.take(32))) }
                            },
                            label = { Text("Your Nickname") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    item {
                        Text("Companion Accent", color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            LbrColors.AccentSwatches.forEach { (label, hex) ->
                                val selected = settings.identity.accentHex == hex
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(Color(hex))
                                        .border(
                                            width = if (selected) 3.dp else 1.dp,
                                            color = if (selected) palette.textPrimary else Color.Transparent,
                                            shape = CircleShape
                                        )
                                        .clickable {
                                            onUpdateSettings {
                                                it.copy(identity = it.identity.copy(accentHex = hex))
                                            }
                                        }
                                )
                            }
                        }
                    }

                    item {
                        Text("Vibe Preset", color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("Casual sister-like", "Best friend", "Playful nag", "Calm & polite").forEach { vibe ->
                                FilterChip(
                                    selected = settings.identity.vibe == vibe,
                                    onClick = {
                                        onUpdateSettings { it.copy(identity = it.identity.copy(vibe = vibe)) }
                                    },
                                    label = { Text(vibe, fontSize = 12.sp) }
                                )
                            }
                        }
                    }

                    item {
                        Text("Reminder Intensity", color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    }
                }

                1 -> {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = palette.card),
                            border = BorderStroke(1.dp, palette.border),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    "Outer Ring Radius: ${settings.defaultOuterRadiusMeters} m",
                                    color = palette.textPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Slider(
                                    value = settings.defaultOuterRadiusMeters.toFloat(),
                                    onValueChange = { raw ->
                                        val outer = ((raw / 50f).roundToInt() * 50).coerceIn(200, 1500)
                                        val inner = settings.defaultInnerRadiusMeters.coerceAtMost(outer - 50)
                                        onUpdateSettings {
                                            it.copy(defaultOuterRadiusMeters = outer, defaultInnerRadiusMeters = inner)
                                        }
                                    },
                                    valueRange = 200f..1500f
                                )

                                Text(
                                    "Inner Ring Radius: ${settings.defaultInnerRadiusMeters} m",
                                    color = palette.textPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Slider(
                                    value = settings.defaultInnerRadiusMeters.toFloat(),
                                    onValueChange = { raw ->
                                        val maxInner = (settings.defaultOuterRadiusMeters - 50).coerceAtLeast(100)
                                        val inner = ((raw / 25f).roundToInt() * 25).coerceIn(100, maxInner)
                                        onUpdateSettings { it.copy(defaultInnerRadiusMeters = inner) }
                                    },
                                    valueRange = 100f..400f
                                )
                                Text(
                                    "Outer triggers live creative reminders with speed-aware lead; Inner plays brief cached reminders.",
                                    color = palette.textMuted,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }

                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = palette.card),
                            border = BorderStroke(1.dp, palette.border),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    "Home & Work Anchors ($placeCount saved)",
                                    color = palette.textPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    "Pin your current location so ${settings.identity.companionName} knows when you leave home or arrive at work. You can edit or add more anytime in the Map tab.",
                                    color = palette.textMuted,
                                    fontSize = 12.sp
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = {
                                            pinCurrentLocation(context, "Home", true, false, onPinAnchorHere) {
                                                anchorStatus = it
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                        border = BorderStroke(1.dp, palette.healthy)
                                    ) {
                                        Text("Pin Home Here", fontSize = 12.sp, color = palette.healthy)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            pinCurrentLocation(context, "Work", false, true, onPinAnchorHere) {
                                                anchorStatus = it
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                        border = BorderStroke(1.dp, palette.accent)
                                    ) {
                                        Text("Pin Work Here", fontSize = 12.sp, color = palette.accent)
                                    }
                                }
                                anchorStatus?.let {
                                    Text(it, color = palette.textMuted, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }

                2 -> {
                    item {
                        // Force recomposition on permission changes
                        val _tick = permTick
                        val fineOk = hasPerm(context, Manifest.permission.ACCESS_FINE_LOCATION)
                        val bgOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            hasPerm(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                        } else true
                        val notifOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            hasPerm(context, Manifest.permission.POST_NOTIFICATIONS)
                        } else true
                        val btOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            hasPerm(context, Manifest.permission.BLUETOOTH_CONNECT)
                        } else true
                        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
                        val batExempt = pm.isIgnoringBatteryOptimizations(context.packageName)

                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            PermRow(
                                title = "Location, Bluetooth & Notifications",
                                detail = "Core permissions (recommended)",
                                ok = fineOk && notifOk && btOk,
                                actionLabel = "Grant"
                            ) {
                                val req = mutableListOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                )
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) req.add(Manifest.permission.ACTIVITY_RECOGNITION)
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) req.add(Manifest.permission.BLUETOOTH_CONNECT)
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) req.add(Manifest.permission.POST_NOTIFICATIONS)
                                permLauncher.launch(req.toTypedArray())
                            }
                            PermRow(
                                title = "Background Location",
                                detail = "Allow all the time for locked-screen triggers",
                                ok = bgOk,
                                actionLabel = if (fineOk) "Grant" else null
                            ) {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                    permLauncher.launch(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION))
                                }
                            }
                            PermRow(
                                title = "Battery Optimization Exemption",
                                detail = "Prevents OEM background freezing",
                                ok = batExempt,
                                actionLabel = "Exempt"
                            ) {
                                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                    data = Uri.parse("package:${context.packageName}")
                                }
                                runCatching { context.startActivity(intent) }
                            }
                            Text(
                                "Optional enhancements (Full-Screen Pop-Up & Floating Overlay) can be toggled anytime in Settings → Reminder Health.",
                                color = palette.textMuted,
                                fontSize = 12.sp
                            )
                        }
                    }
                }

                3 -> {
                    item {
                        Text("Privacy Mode", color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    }

                    item {
                        Text("Voice Engine Tier", color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                TtsTier.SYSTEM to "Tier 1 · System (0 MB)",
                                TtsTier.OFFLINE_SUPERTONIC to "Tier 2 · Supertonic (M4)",
                                TtsTier.GEMINI_AI to "Tier 3 · Gemini AI"
                            ).forEach { (tier, label) ->
                                FilterChip(
                                    selected = settings.ttsTier == tier,
                                    onClick = {
                                        onUpdateSettings { s ->
                                            s.copy(
                                                ttsTier = tier,
                                                privacyMode = if (tier == TtsTier.GEMINI_AI && s.privacyMode == PrivacyMode.STRICT_OFFLINE) {
                                                    PrivacyMode.AI_MINIMAL
                                                } else s.privacyMode
                                            )
                                        }
                                    },
                                    label = { Text(label, fontSize = 12.sp) }
                                )
                            }
                        }
                    }

                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = palette.card),
                            border = BorderStroke(1.dp, palette.border),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    if (hasGeminiKey) "Gemini API Key saved (Keystore encrypted)"
                                    else "Optional: Gemini API Key (BYOK, encrypted)",
                                    color = if (hasGeminiKey) palette.healthy else palette.textPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                OutlinedTextField(
                                    value = geminiDraft,
                                    onValueChange = { geminiDraft = it },
                                    label = { Text("Paste key (optional)", fontSize = 12.sp) },
                                    visualTransformation = PasswordVisualTransformation(),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                if (geminiDraft.isNotBlank()) {
                                    OutlinedButton(
                                        onClick = {
                                            onSaveGeminiKey(geminiDraft)
                                            geminiDraft = ""
                                        },
                                        border = BorderStroke(1.dp, palette.accent)
                                    ) {
                                        Text("Save Encrypted Key", fontSize = 12.sp, color = palette.accent)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (step > 0) {
                TextButton(onClick = { step-- }) {
                    Text("Back", color = palette.textMuted)
                }
            } else {
                TextButton(onClick = onFinish) {
                    Text("Skip", color = palette.textMuted)
                }
            }
            Button(
                onClick = {
                    if (step < 3) step++ else onFinish()
                },
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(
                    if (step < 3) "Next" else "Start with ${settings.identity.companionName}",
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun PermRow(
    title: String,
    detail: String,
    ok: Boolean,
    actionLabel: String?,
    onAction: () -> Unit
) {
    val palette = LocalLbrPalette.current
    Card(
        colors = CardDefaults.cardColors(containerColor = palette.card),
        border = BorderStroke(1.dp, palette.border),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .background(if (ok) palette.healthy else palette.warning, CircleShape)
                )
                Column {
                    Text(title, color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Text(detail, color = palette.textMuted, fontSize = 12.sp)
                }
            }
            if (!ok && actionLabel != null) {
                OutlinedButton(
                    onClick = onAction,
                    border = BorderStroke(1.dp, palette.accent)
                ) {
                    Text(actionLabel, fontSize = 12.sp, color = palette.accent)
                }
            }
        }
    }
}

private fun hasPerm(context: Context, perm: String): Boolean =
    ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED

@SuppressLint("MissingPermission")
private fun pinCurrentLocation(
    context: Context,
    name: String,
    isHome: Boolean,
    isWork: Boolean,
    onPin: (String, Double, Double, Boolean, Boolean) -> Unit,
    onStatus: (String) -> Unit
) {
    if (!hasPerm(context, Manifest.permission.ACCESS_FINE_LOCATION)) {
        onStatus("Grant Location permission in Step 3 first (or pin later in Map tab).")
        return
    }
    LocationServices.getFusedLocationProviderClient(context).lastLocation
        .addOnSuccessListener { loc ->
            if (loc != null) {
                onPin(name, loc.latitude, loc.longitude, isHome, isWork)
                onStatus("$name pinned at current location.")
            } else {
                onStatus("GPS fix unavailable yet — open Maps once or pin later.")
            }
        }
        .addOnFailureListener {
            onStatus("Could not fetch GPS fix yet.")
        }
}
