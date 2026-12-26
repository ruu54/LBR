package com.lbr.app.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lbr.app.data.local.db.TaskEntity
import com.lbr.app.domain.model.CompanionSettings
import com.lbr.app.domain.model.PrivacyMode
import com.lbr.app.ui.components.CompanionAvatar
import com.lbr.app.ui.theme.LocalLbrPalette
import java.util.Calendar

@Composable
fun TasksHomeScreen(
    settings: CompanionSettings,
    tasks: List<TaskEntity>,
    placeCount: Int,
    healthAllGood: Boolean,
    onOpenReminderHealth: () -> Unit,
    onOpenSettings: () -> Unit,
    onAddManualHint: () -> Unit,
    onLiveMicHint: () -> Unit
) {
    val palette = LocalLbrPalette.current
    var filter by remember { mutableStateOf("Active") }

    val greeting = remember {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        when {
            hour < 12 -> "Good morning"
            hour < 17 -> "Good afternoon"
            else -> "Good evening"
        }
    }

    val filteredTasks = remember(tasks, filter) {
        when (filter) {
            "Recurring" -> tasks.filter { it.isRecurring && it.status != "ARCHIVED" }
            "Done" -> tasks.filter { it.status == "COMPLETED" }
            else -> tasks.filter { it.status == "ACTIVE" || it.status == "SKIPPED_TODAY" }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvas)
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { Spacer(Modifier.height(10.dp)) }

            // Calm Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CompanionAvatar(
                            companionName = settings.identity.companionName,
                            avatarPath = settings.identity.companionAvatarPath,
                            avatarUpdatedAt = settings.identity.companionAvatarUpdatedAt,
                            size = 48.dp,
                            borderColor = palette.accent,
                            onClick = onOpenSettings
                        )
                        Column {
                            Text(
                                text = "$greeting, ${settings.identity.userNickname}",
                                color = palette.textPrimary,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Row(
                                modifier = Modifier.clickable(onClick = onOpenReminderHealth),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${settings.identity.companionName} is watching $placeCount ${if (placeCount == 1) "place" else "places"}",
                                    color = palette.textMuted,
                                    fontSize = 12.sp
                                )
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .background(
                                            if (healthAllGood) palette.healthy else palette.warning,
                                            CircleShape
                                        )
                                )
                            }
                        }
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            imageVector = Icons.Filled.Settings,
                            contentDescription = "Settings",
                            tint = palette.textMuted
                        )
                    }
                }
            }

            // Single clean lifecycle filter strip
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Active", "Recurring", "Done").forEach { label ->
                        FilterChip(
                            selected = filter == label,
                            onClick = { filter = label },
                            label = { Text(label, fontSize = 13.sp) }
                        )
                    }
                }
            }

            if (filteredTasks.isEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = palette.card),
                        border = BorderStroke(1.dp, palette.border),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(22.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "All clear for now",
                                color = palette.textPrimary,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "No $filter reminders yet. Milestone M2 will enable manual task creation, checklists, multi-place links, and Smart Carry-Over — and M5 connects ${settings.identity.companionName}'s live voice creator.",
                                color = palette.textMuted,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            } else {
                items(filteredTasks, key = { it.id }) { task ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = palette.card),
                        border = BorderStroke(1.dp, palette.border),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(task.title, color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = "${if (task.triggerType == "EXIT") "On departure" else "On arrival"} · ${if (task.isRecurring) "Recurring" else "${settings.defaultOuterRadiusMeters} m"}",
                                color = palette.textMuted,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(92.dp)) }
        }

        // Calm FAB cluster: Gemini Live Mic + Manual Add
        Row(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val aiEnabled = settings.privacyMode != PrivacyMode.STRICT_OFFLINE
            SmallFloatingActionButton(
                onClick = onLiveMicHint,
                containerColor = if (aiEnabled) palette.card else palette.surface,
                contentColor = if (aiEnabled) palette.accent else palette.textMuted
            ) {
                Icon(Icons.Filled.Mic, contentDescription = "Talk to ${settings.identity.companionName}")
            }
            FloatingActionButton(
                onClick = onAddManualHint,
                containerColor = palette.accent,
                contentColor = Color.White
            ) {
                Icon(Icons.Filled.Add, contentDescription = "Add reminder")
            }
        }
    }
}
