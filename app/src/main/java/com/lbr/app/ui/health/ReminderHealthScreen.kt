package com.lbr.app.ui.health

import android.Manifest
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.lbr.app.data.local.db.GeofenceRegistrationEntity
import com.lbr.app.data.local.db.ReminderDeliveryEntity
import com.lbr.app.domain.model.CompanionSettings
import com.lbr.app.engine.audio.BluetoothAudioMonitor
import com.lbr.app.engine.audio.CallStateGuard
import com.lbr.app.engine.delivery.DeliveryLogStore
import com.lbr.app.engine.delivery.ReminderDeliveryEngine
import com.lbr.app.engine.tts.OfflineModelProbe
import com.lbr.app.ui.theme.LocalLbrPalette

data class DiagnosticRow(
    val title: String,
    val detail: String,
    val ok: Boolean,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null
)

fun evaluateCoreHealth(context: Context, geofenceCount: Int): List<DiagnosticRow> {
    fun has(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    val fineOk = has(Manifest.permission.ACCESS_FINE_LOCATION)
    val bgOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) has(Manifest.permission.ACCESS_BACKGROUND_LOCATION) else true
    val notifOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) has(Manifest.permission.POST_NOTIFICATIONS) else true
    val btPermOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) has(Manifest.permission.BLUETOOTH_CONNECT) else true
    val fsiOk = ReminderDeliveryEngine.canUseFullScreenIntentCompat(context)
    val overlayOk = Settings.canDrawOverlays(context)
    val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    val batExempt = pm.isIgnoringBatteryOptimizations(context.packageName)
    val headset = BluetoothAudioMonitor(context).currentHeadsetStatus()
    val inCall = CallStateGuard(context).isInActiveCall()
    val offline = OfflineModelProbe.inspectSupertonic3(context)
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val caps = cm.getNetworkCapabilities(cm.activeNetwork)
    val netOk = caps != null &&
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)

    return listOf(
        DiagnosticRow("Location Permission", if (fineOk) "Granted" else "Missing fine location", fineOk),
        DiagnosticRow("Background Location", if (bgOk) "Allow all the time" else "Needed for locked triggers", bgOk),
        DiagnosticRow("Notifications (Baseline)", if (notifOk) "Enabled" else "Required baseline alert", notifOk),
        DiagnosticRow(
            "Full-Screen Pop-Up (Optional)",
            if (fsiOk) "Allowed" else "Falls back to notification",
            fsiOk,
            actionLabel = if (!fsiOk && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) "Settings" else null
        ) {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                        data = Uri.parse("package:${context.packageName}")
                    }
                )
            }
        },
        DiagnosticRow(
            "Floating Overlay (Optional)",
            if (overlayOk) "Allowed over unlocked apps" else "Disabled",
            overlayOk,
            actionLabel = if (!overlayOk) "Settings" else null
        ) {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                )
            }
        },
        DiagnosticRow(
            "Battery Optimization",
            if (batExempt) "Unrestricted" else "Restricted — may delay geofences",
            batExempt,
            actionLabel = if (!batExempt) "Exempt" else null
        ) {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                        data = Uri.parse("package:${context.packageName}")
                    }
                )
            }
        },
        DiagnosticRow(
            "Bluetooth Audio",
            when {
                !btPermOk -> "BLUETOOTH_CONNECT missing"
                headset.connected -> "Connected: ${headset.deviceNames.joinToString()}"
                else -> "None connected (speaker muted)"
            },
            btPermOk
        ),
        DiagnosticRow("Call Safety Guard", if (inCall) "Active call" else "Idle (ready)", !inCall),
        DiagnosticRow("Offline Voice", offline.label, true),
        DiagnosticRow("Geofences Registered", "$geofenceCount active in Room registry", true),
        DiagnosticRow("Network Connectivity", if (netOk) "Online (validated)" else "Offline / restricted", netOk)
    )
}

@Composable
fun ReminderHealthScreen(
    settings: CompanionSettings,
    geofences: List<GeofenceRegistrationEntity>,
    deliveries: List<ReminderDeliveryEntity>,
    hasCrashLog: Boolean,
    onBack: () -> Unit,
    onTestReminder: () -> Unit,
    onTestVoice: () -> Unit,
    onResyncGeofences: () -> Unit,
    onOpenM0Lab: () -> Unit,
    onExportDebugLog: (List<String>) -> Unit,
    onBuildDebugLog: (List<String>) -> String,
    onClearDebugLogs: () -> Unit
) {
    val palette = LocalLbrPalette.current
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    var tick by remember { mutableIntStateOf(0) }
    val rows = remember(tick, geofences.size, settings.voiceOutputMode) {
        evaluateCoreHealth(context, geofences.size) + DiagnosticRow(
            title = "Voice Output Mode",
            detail = when (settings.voiceOutputMode) {
                com.lbr.app.domain.model.VoiceOutputMode.BLUETOOTH_ONLY -> "Bluetooth / Headset only"
                com.lbr.app.domain.model.VoiceOutputMode.BLUETOOTH_AND_SPEAKER -> "Bluetooth + phone speaker"
                com.lbr.app.domain.model.VoiceOutputMode.OFF -> "Off (visual notifications only)"
            },
            ok = true
        )
    }
    val healthLines = remember(rows) {
        rows.map { "${if (it.ok) "OK" else "WARN"} | ${it.title}: ${it.detail}" }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvas)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = palette.textPrimary)
                    }
                    Column {
                        Text("Reminder Health", color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        Text("Why ${settings.identity.companionName}'s reminders fire or stay silent", color = palette.textMuted, fontSize = 12.sp)
                    }
                }
                OutlinedButton(
                    onClick = { tick++ },
                    border = BorderStroke(1.dp, palette.border)
                ) {
                    Text("Refresh", fontSize = 12.sp, color = palette.textPrimary)
                }
            }
        }

        if (hasCrashLog) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = palette.care.copy(alpha = 0.14f)),
                    border = BorderStroke(1.dp, palette.care.copy(alpha = 0.65f)),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "Recent crash captured",
                            color = palette.care,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "Export the crash log to share stack trace details (API keys and GPS coordinates are redacted).",
                            color = palette.textMuted,
                            fontSize = 12.sp
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { onExportDebugLog(healthLines) },
                                colors = ButtonDefaults.buttonColors(containerColor = palette.care)
                            ) {
                                Text("Export Crash Log", fontSize = 12.sp, color = Color.White)
                            }
                            OutlinedButton(
                                onClick = onClearDebugLogs,
                                border = BorderStroke(1.dp, palette.border)
                            ) {
                                Text("Clear", fontSize = 12.sp, color = palette.textPrimary)
                            }
                        }
                    }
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
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    rows.forEach { row ->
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
                                        .size(9.dp)
                                        .background(if (row.ok) palette.healthy else palette.warning, CircleShape)
                                )
                                Column {
                                    Text(row.title, color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                    Text(row.detail, color = palette.textMuted, fontSize = 12.sp)
                                }
                            }
                            if (row.actionLabel != null && row.onAction != null) {
                                OutlinedButton(
                                    onClick = row.onAction,
                                    border = BorderStroke(1.dp, palette.accent)
                                ) {
                                    Text(row.actionLabel, fontSize = 12.sp, color = palette.accent)
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onTestReminder,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent)
                ) {
                    Text("Test Reminder", fontSize = 12.sp)
                }
                Button(
                    onClick = onTestVoice,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.healthy)
                ) {
                    Text("Test Voice", fontSize = 12.sp, color = Color.Black)
                }
            }
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { onExportDebugLog(healthLines) },
                    modifier = Modifier.weight(1f),
                    border = BorderStroke(1.dp, palette.accent)
                ) {
                    Text("Export Debug Log", fontSize = 12.sp, color = palette.accent)
                }
                OutlinedButton(
                    onClick = {
                        val report = onBuildDebugLog(healthLines)
                        clipboardManager.setText(AnnotatedString(report))
                        Toast.makeText(context, "Debug log copied (no API key or GPS)", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.weight(1f),
                    border = BorderStroke(1.dp, palette.border)
                ) {
                    Text("Copy Debug Log", fontSize = 12.sp, color = palette.textPrimary)
                }
            }
        }

        item {
            OutlinedButton(
                onClick = onOpenM0Lab,
                modifier = Modifier.fillMaxWidth(),
                border = BorderStroke(1.dp, palette.border)
            ) {
                Text("Open M0 Lab", fontSize = 12.sp, color = palette.textPrimary)
            }
        }

        item {
            OutlinedButton(
                onClick = onResyncGeofences,
                modifier = Modifier.fillMaxWidth(),
                border = BorderStroke(1.dp, palette.healthy)
            ) {
                Text("Re-Sync OS Geofences (${geofences.size})", fontSize = 12.sp, color = palette.healthy)
            }
        }

        if (geofences.isNotEmpty()) {
            item {
                Text("REGISTERED GEOFENCES (${geofences.size})", color = palette.textMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            items(geofences.take(12), key = { it.fenceId }) { g ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = palette.surface),
                    border = BorderStroke(1.dp, palette.border),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("${g.ringType} · ${g.radiusM} m", color = palette.textPrimary, fontSize = 12.sp)
                        Text(
                            g.regStatus,
                            color = if (g.regStatus == "ACTIVE") palette.healthy else palette.warning,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        item {
            Text("DELIVERY HISTORY (${deliveries.size})", color = palette.textMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }

        if (deliveries.isEmpty()) {
            item {
                Text(
                    "No persisted delivery events yet. Live probe logs are available inside Open M0 Lab.",
                    color = palette.textMuted,
                    fontSize = 12.sp
                )
            }
        } else {
            items(deliveries, key = { it.id }) { d ->
                val timeStr = remember(d.deliveredAt) {
                    java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date(d.deliveredAt))
                }
                Card(
                    colors = CardDefaults.cardColors(containerColor = palette.surface),
                    border = BorderStroke(1.dp, palette.border),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            "[$timeStr] ${d.channel} · ${d.outcome}${d.providerTier?.let { " · $it" }.orEmpty()}",
                            color = palette.textPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                        d.latencyMs?.let { Text("Latency: ${it}ms", color = palette.textMuted, fontSize = 11.sp) }
                        d.failureReason?.let { Text(it, color = palette.warning, fontSize = 12.sp) }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(20.dp)) }
    }
}
