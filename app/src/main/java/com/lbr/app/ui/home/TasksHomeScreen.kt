package com.lbr.app.ui.home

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lbr.app.data.repository.PlaceWithTags
import com.lbr.app.data.repository.TaskWithDetails
import com.lbr.app.domain.model.CompanionSettings
import com.lbr.app.domain.model.PrivacyMode
import com.lbr.app.engine.delivery.DeliveryLogStore
import com.lbr.app.ui.components.CompanionAvatar
import com.lbr.app.ui.theme.LocalLbrPalette
import java.time.LocalDate
import java.util.Calendar

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TasksHomeScreen(
    settings: CompanionSettings,
    tasks: List<TaskWithDetails>,
    allPlaces: List<PlaceWithTags>,
    placeCount: Int,
    healthAllGood: Boolean,
    onOpenReminderHealth: () -> Unit,
    onOpenSettings: () -> Unit,
    onAddTask: () -> Unit,
    onEditTask: (TaskWithDetails) -> Unit,
    onCompleteTask: (taskId: String, createCarryover: Boolean, targetPlaceIds: List<String>, activeDate: String?) -> Unit,
    onReopenTask: (String) -> Unit,
    onTestTriggerTask: (String) -> Unit,
    onOpenLiveAssistant: () -> Unit
) {
    val palette = LocalLbrPalette.current
    val proximityStatus by DeliveryLogStore.proximityStatus.collectAsState()
    var filter by remember { mutableStateOf("Active") }
    var carryoverPromptFor by remember { mutableStateOf<TaskWithDetails?>(null) }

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
            "Recurring" -> tasks.filter { it.task.isRecurring && it.task.status != "ARCHIVED" }
            "Done" -> tasks.filter { it.task.status == "COMPLETED" }
            else -> tasks.filter { it.task.status == "ACTIVE" || it.task.status == "SKIPPED_TODAY" }
        }
    }

    carryoverPromptFor?.let { pending ->
        val selectedPlaces = remember(pending.task.id) {
            mutableStateListOf<String>().apply { addAll(pending.directPlaceIds.ifEmpty { pending.resolvedPlaces.map { it.id } }) }
        }
        var dateChoice by remember { mutableStateOf("ANY") }
        AlertDialog(
            onDismissRequest = { carryoverPromptFor = null },
            title = { Text("Carry over ${pending.uncheckedItems.size} item(s)?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(pending.uncheckedItems.joinToString(" · ") { it.text }, fontSize = 13.sp)
                    if (allPlaces.isNotEmpty()) {
                        Text("Place(s):", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            allPlaces.forEach { pwt ->
                                val sel = pwt.place.id in selectedPlaces
                                FilterChip(
                                    selected = sel,
                                    onClick = { if (sel) selectedPlaces.remove(pwt.place.id) else selectedPlaces.add(pwt.place.id) },
                                    label = { Text(pwt.place.name, fontSize = 11.sp) }
                                )
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("ANY" to "Any", "TODAY" to "Today", "TOMORROW" to "Tomorrow").forEach { (k, lbl) ->
                            FilterChip(selected = dateChoice == k, onClick = { dateChoice = k }, label = { Text(lbl, fontSize = 11.sp) })
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val date = when (dateChoice) {
                        "TODAY" -> LocalDate.now().toString()
                        "TOMORROW" -> LocalDate.now().plusDays(1).toString()
                        else -> null
                    }
                    onCompleteTask(pending.task.id, true, selectedPlaces.toList(), date)
                    carryoverPromptFor = null
                }) { Text("Carry Over", color = palette.accent) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        onCompleteTask(pending.task.id, false, emptyList(), null)
                        carryoverPromptFor = null
                    }) { Text("Finish All") }
                    TextButton(onClick = { carryoverPromptFor = null }) { Text("Cancel") }
                }
            }
        )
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
                                        .background(if (healthAllGood) palette.healthy else palette.warning, CircleShape)
                                )
                            }
                        }
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = "Settings", tint = palette.textMuted)
                    }
                }
            }

            // Live status pill
            if (proximityStatus.isNotBlank() && !proximityStatus.startsWith("Idle")) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = palette.surface),
                        border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.3f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = proximityStatus,
                            color = palette.textMuted,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
            }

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
                                text = "No $filter reminders yet. Tap + to create a reminder with checklists and places, or tap the mic to talk with ${settings.identity.companionName}.",
                                color = palette.textMuted,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            } else {
                items(filteredTasks, key = { it.task.id }) { details ->
                    val task = details.task
                    Card(
                        colors = CardDefaults.cardColors(containerColor = palette.card),
                        border = BorderStroke(1.dp, palette.border),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onEditTask(details) }
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    task.title,
                                    color = palette.textPrimary,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                if (task.status == "COMPLETED") {
                                    IconButton(onClick = { onReopenTask(task.id) }) {
                                        Icon(Icons.Filled.Refresh, contentDescription = "Reopen", tint = palette.accent)
                                    }
                                } else {
                                    Row {
                                        IconButton(onClick = { onTestTriggerTask(task.id) }) {
                                            Icon(Icons.Filled.PlayArrow, contentDescription = "Test trigger", tint = palette.accent)
                                        }
                                        IconButton(onClick = {
                                            if (details.uncheckedItems.isNotEmpty()) {
                                                carryoverPromptFor = details
                                            } else {
                                                onCompleteTask(task.id, false, emptyList(), null)
                                            }
                                        }) {
                                            Icon(Icons.Filled.Check, contentDescription = "Done", tint = palette.healthy)
                                        }
                                    }
                                }
                            }

                            val placeNames = details.resolvedPlaces.joinToString(", ") { it.name }.ifBlank { "No place linked" }
                            val tagNames = details.resolvedTags.joinToString(" ") { "#${it.name}" }
                            val trigLabel = when (task.triggerType) {
                                "EXIT" -> "On exit"
                                "DWELL" -> "Dwell ${task.dwellMinutes}m"
                                else -> "On enter"
                            }
                            Text(
                                text = "$trigLabel · $placeNames${if (tagNames.isNotBlank()) " · $tagNames" else ""}",
                                color = palette.textMuted,
                                fontSize = 12.sp
                            )

                            if (details.checklist.isNotEmpty()) {
                                Text(
                                    text = "${details.checkedCount}/${details.checklist.size} items · ${details.uncheckedItems.take(3).joinToString(", ") { it.text }}",
                                    color = palette.accent,
                                    fontSize = 12.sp
                                )
                            }

                            val badges = buildList {
                                if (task.isRecurring) add("Recurring")
                                task.activeDate?.let { add("From $it") }
                                task.dueTimeNote?.let { add(it) }
                                if (task.status == "SKIPPED_TODAY") add("Skipped today")
                                if (task.carryoverCount > 0) add("Carry-over ×${task.carryoverCount}")
                            }
                            if (badges.isNotEmpty()) {
                                Text(badges.joinToString(" · "), color = palette.warning, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(92.dp)) }
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val aiEnabled = settings.privacyMode != PrivacyMode.STRICT_OFFLINE
            FloatingActionButton(
                onClick = onOpenLiveAssistant,
                shape = RoundedCornerShape(16.dp),
                containerColor = Color.Transparent,
                contentColor = Color.White,
                elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 6.dp),
                modifier = Modifier.size(56.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(16.dp))
                        .then(
                            if (aiEnabled) {
                                Modifier
                                    .background(
                                        Brush.linearGradient(
                                            listOf(Color(0xFF905EF1), Color(0xFFF96F88))
                                        )
                                    )
                                    .border(1.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(16.dp))
                            } else {
                                Modifier
                                    .background(palette.surface)
                                    .border(1.dp, palette.border, RoundedCornerShape(16.dp))
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Filled.Mic,
                        contentDescription = "Talk to ${settings.identity.companionName}",
                        tint = if (aiEnabled) Color.White else palette.textMuted,
                        modifier = Modifier.size(26.dp)
                    )
                    if (aiEnabled) {
                        Icon(
                            Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.92f),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(6.dp)
                                .size(12.dp)
                        )
                    }
                }
            }
            FloatingActionButton(
                onClick = onAddTask,
                shape = RoundedCornerShape(16.dp),
                containerColor = palette.accent,
                contentColor = Color.White,
                modifier = Modifier.size(56.dp)
            ) {
                Icon(
                    Icons.Filled.Add,
                    contentDescription = "Add reminder",
                    modifier = Modifier.size(26.dp)
                )
            }
        }
    }
}
