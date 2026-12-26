package com.lbr.app.ui.live

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.lbr.app.data.repository.DraftReminder
import com.lbr.app.domain.model.CompanionSettings
import com.lbr.app.domain.model.PrivacyMode
import com.lbr.app.engine.live.GeminiLiveSessionClient
import com.lbr.app.engine.live.LiveSessionStatus
import com.lbr.app.ui.components.CompanionAvatar
import com.lbr.app.ui.theme.LocalLbrPalette
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GeminiLiveAssistantSheet(
    settings: CompanionSettings,
    apiKey: String?,
    sessionClient: GeminiLiveSessionClient,
    onSaveDraftNow: suspend (DraftReminder) -> String,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalLbrPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val status by sessionClient.status.collectAsState()
    val detail by sessionClient.statusDetail.collectAsState()
    val transcript by sessionClient.transcript.collectAsState()
    val pendingDraft by sessionClient.pendingDraft.collectAsState()
    val isMicActive by sessionClient.isMicActive.collectAsState()
    var textDraft by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) sessionClient.startMic()
    }

    LaunchedEffect(apiKey, settings.privacyMode) {
        if (settings.privacyMode != PrivacyMode.STRICT_OFFLINE && !apiKey.isNullOrBlank()) {
            sessionClient.connect(apiKey, settings)
        } else {
            sessionClient.disconnect()
        }
    }

    LaunchedEffect(transcript.size, transcript.lastOrNull()?.text?.length) {
        if (transcript.isNotEmpty()) {
            listState.animateScrollToItem(transcript.lastIndex)
        }
    }

    DisposableEffect(Unit) {
        onDispose { sessionClient.disconnect() }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    CompanionAvatar(
                        companionName = settings.identity.companionName,
                        avatarPath = settings.identity.companionAvatarPath,
                        avatarUpdatedAt = settings.identity.companionAvatarUpdatedAt,
                        size = 40.dp,
                        borderColor = palette.accent
                    )
                    Column {
                        Text(
                            "Talk to ${settings.identity.companionName}",
                            color = palette.textPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(detail, color = palette.textMuted, fontSize = 11.sp)
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = "Close", tint = palette.textMuted)
                }
            }

            if (settings.privacyMode == PrivacyMode.STRICT_OFFLINE) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = palette.card),
                    border = BorderStroke(1.dp, palette.warning.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Privacy mode is Strict Offline", color = palette.warning, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text("Switch to AI Minimal or Personalized AI in Settings to talk to ${settings.identity.companionName}.", color = palette.textMuted, fontSize = 12.sp)
                        OutlinedButton(onClick = { onDismiss(); onOpenSettings() }) { Text("Open Settings", fontSize = 12.sp) }
                    }
                }
            } else if (apiKey.isNullOrBlank()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = palette.card),
                    border = BorderStroke(1.dp, palette.warning.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Gemini API key needed", color = palette.warning, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text("Add your encrypted Gemini API key in Settings → API & Sync first.", color = palette.textMuted, fontSize = 12.sp)
                        OutlinedButton(onClick = { onDismiss(); onOpenSettings() }) { Text("Open Settings", fontSize = 12.sp) }
                    }
                }
            } else {
                // Pending draft reminder card (if model drafted a task)
                pendingDraft?.let { draft ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = palette.card),
                        border = BorderStroke(1.dp, palette.accent),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("DRAFT REMINDER", color = palette.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Text(draft.title, color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            if (draft.checklistItems.isNotEmpty()) {
                                Text("Items: ${draft.checklistItems.joinToString(", ")}", color = palette.textMuted, fontSize = 12.sp)
                            }
                            if (draft.placeNames.isNotEmpty() || draft.tagNames.isNotEmpty()) {
                                Text(
                                    "Where: ${(draft.placeNames + draft.tagNames.map { "#$it" }).joinToString(", ")}",
                                    color = palette.textMuted,
                                    fontSize = 12.sp
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        scope.launch {
                                            onSaveDraftNow(draft)
                                            sessionClient.clearPendingDraft()
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent)
                                ) { Text("Save Now", fontSize = 12.sp) }
                                OutlinedButton(onClick = { sessionClient.clearPendingDraft() }) {
                                    Text("Discard", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }

                // Transcript
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 260.dp)
                        .background(palette.canvas, RoundedCornerShape(14.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (transcript.isEmpty()) {
                        item {
                            Text(
                                "Try saying: \"Remind me to buy soap at Superindo\", \"Change outer radius to 700 meters\", or \"Switch voice output to speaker too\".",
                                color = palette.textMuted,
                                fontSize = 12.sp
                            )
                        }
                    } else {
                        items(transcript, key = { it.id }) { line ->
                            val who = if (line.speaker == "Companion") settings.identity.companionName else line.speaker
                            Text(
                                text = "$who: ${line.text}",
                                color = when (line.speaker) {
                                    "You" -> palette.textPrimary
                                    "App", "Draft" -> palette.healthy
                                    else -> palette.accent
                                },
                                fontSize = 13.sp
                            )
                        }
                    }
                }

                // Mic & text input controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val ready = status == LiveSessionStatus.CONNECTED || status == LiveSessionStatus.LISTENING
                    OutlinedButton(
                        enabled = ready,
                        onClick = {
                            if (isMicActive) {
                                sessionClient.stopMic()
                            } else {
                                val granted = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.RECORD_AUDIO
                                ) == PackageManager.PERMISSION_GRANTED
                                if (granted) sessionClient.startMic()
                                else micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                        border = BorderStroke(1.dp, if (isMicActive) palette.care else palette.accent)
                    ) {
                        Icon(
                            if (isMicActive) Icons.Filled.MicOff else Icons.Filled.Mic,
                            contentDescription = "Mic",
                            tint = if (isMicActive) palette.care else palette.accent
                        )
                        Text(if (isMicActive) " Stop" else " Speak", fontSize = 12.sp)
                    }

                    OutlinedTextField(
                        value = textDraft,
                        onValueChange = { textDraft = it },
                        placeholder = { Text("Or type a command...", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        enabled = ready && textDraft.isNotBlank(),
                        onClick = {
                            sessionClient.sendText(textDraft)
                            textDraft = ""
                        }
                    ) {
                        Icon(Icons.Filled.Send, contentDescription = "Send", tint = palette.accent)
                    }
                }

                if (status == LiveSessionStatus.ERROR || status == LiveSessionStatus.CLOSED) {
                    OutlinedButton(
                        onClick = { sessionClient.connect(apiKey, settings) },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Reconnect", fontSize = 12.sp) }
                }
            }

            Spacer(Modifier.height(20.dp))
        }
    }
}
