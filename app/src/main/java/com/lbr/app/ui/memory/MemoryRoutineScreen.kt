package com.lbr.app.ui.memory

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lbr.app.data.local.db.HabitNoteEntity
import com.lbr.app.data.local.db.RoutineEventEntity
import com.lbr.app.data.local.db.TriggerMemoryLogEntity
import com.lbr.app.domain.model.CompanionSettings
import com.lbr.app.domain.model.MemoryType
import com.lbr.app.ui.theme.LocalLbrPalette

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MemoryRoutineScreen(
    settings: CompanionSettings,
    habitNotes: List<HabitNoteEntity>,
    spokenLogs: List<TriggerMemoryLogEntity>,
    routineEvents: List<RoutineEventEntity> = emptyList(),
    syncProviderName: String,
    onToggleRoutineLearning: (Boolean) -> Unit,
    onAddHabitNote: (String, MemoryType) -> Unit,
    onDeleteHabitNote: (String) -> Unit
) {
    val palette = LocalLbrPalette.current
    var noteDraft by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf(MemoryType.FACT) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvas)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { Spacer(Modifier.height(10.dp)) }

        item {
            Text(
                "${settings.identity.companionName}'s Memory",
                color = palette.textPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                "Sync-ready local memory · Retention: ${settings.historyRetentionDays} days",
                color = palette.textMuted,
                fontSize = 12.sp
            )
        }

        // Routine learning master toggle
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = palette.card),
                border = BorderStroke(1.dp, palette.border),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Routine Learning", color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text(
                            "Learn Home/Work schedules locally for timely care nudges",
                            color = palette.textMuted,
                            fontSize = 12.sp
                        )
                    }
                    Switch(
                        checked = settings.routineLearningEnabled,
                        onCheckedChange = onToggleRoutineLearning
                    )
                }
            }
        }

        // Unified Firebase Memory Hub roadmap card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = palette.card),
                border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.45f)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        "Unified Memory Hub (Future Plug-In)",
                        color = palette.accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "Status: $syncProviderName",
                        color = palette.textPrimary,
                        fontSize = 12.sp
                    )
                    Text(
                        "All memory notes already carry UUIDs, memory_type, source_app, timestamps, and soft-delete tombstones so a private Firebase Hub (shared across LBR, ChatGPT, and other AIs) can plug in cleanly later.",
                        color = palette.textMuted,
                        fontSize = 12.sp
                    )
                }
            }
        }

        // Add Memory Note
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
                    Text("Add Memory Note", color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = noteDraft,
                        onValueChange = { noteDraft = it },
                        label = { Text("e.g. Prefers cold brew over latte") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(MemoryType.FACT, MemoryType.PREFERENCE, MemoryType.ROUTINE, MemoryType.PERSONA).forEach { type ->
                            FilterChip(
                                selected = selectedType == type,
                                onClick = { selectedType = type },
                                label = { Text(type.name.lowercase().replaceFirstChar(Char::uppercase), fontSize = 12.sp) }
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            if (noteDraft.isNotBlank()) {
                                onAddHabitNote(noteDraft, selectedType)
                                noteDraft = ""
                            }
                        },
                        border = BorderStroke(1.dp, palette.accent)
                    ) {
                        Text("+ Save Note", fontSize = 12.sp, color = palette.accent)
                    }
                }
            }
        }

        item {
            Text("MEMORY NOTES (${habitNotes.size})", color = palette.textMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }

        if (habitNotes.isEmpty()) {
            item {
                Text(
                    "No memory notes yet — add notes above so ${settings.identity.companionName} remembers your preferences.",
                    color = palette.textMuted,
                    fontSize = 12.sp
                )
            }
        } else {
            items(habitNotes, key = { it.id }) { note ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = palette.card),
                    border = BorderStroke(1.dp, palette.border),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(note.content, color = palette.textPrimary, fontSize = 13.sp)
                            Text(
                                "${note.memoryType} · ${note.sourceApp}${if (note.syncDirty) " · local" else " · synced"}",
                                color = palette.textMuted,
                                fontSize = 11.sp
                            )
                        }
                        IconButton(onClick = { onDeleteHabitNote(note.id) }) {
                            Icon(Icons.Filled.Close, contentDescription = "Remove note", tint = palette.textMuted)
                        }
                    }
                }
            }
        }

        item {
            Text("RECENT SPOKEN LINES (${spokenLogs.size})", color = palette.textMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }

        if (spokenLogs.isEmpty()) {
            item {
                Text(
                    "Spoken reminders will appear here after arrival triggers.",
                    color = palette.textMuted,
                    fontSize = 12.sp
                )
            }
        } else {
            items(spokenLogs, key = { it.id }) { log ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = palette.surface),
                    border = BorderStroke(1.dp, palette.border),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(log.eventType, color = palette.accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        Text(log.spokenText, color = palette.textPrimary, fontSize = 13.sp)
                    }
                }
            }
        }

        item {
            Text("LEARNED ROUTINE EVENTS (${routineEvents.size})", color = palette.textMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }

        if (routineEvents.isEmpty()) {
            item {
                Text(
                    "Home/Work transitions will appear here once you pin anchors and move around.",
                    color = palette.textMuted,
                    fontSize = 12.sp
                )
            }
        } else {
            items(routineEvents.take(15), key = { it.id }) { ev ->
                val hh = ev.minuteOfDay / 60
                val mm = ev.minuteOfDay % 60
                val timeStr = "%02d:%02d".format(hh, mm)
                Card(
                    colors = CardDefaults.cardColors(containerColor = palette.surface),
                    border = BorderStroke(1.dp, palette.border),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("${ev.anchorType} · ${ev.transition}", color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        Text(timeStr, color = palette.textMuted, fontSize = 12.sp)
                    }
                }
            }
        }

        item { Spacer(Modifier.height(20.dp)) }
    }
}
