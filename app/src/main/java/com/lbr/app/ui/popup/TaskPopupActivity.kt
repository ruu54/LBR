package com.lbr.app.ui.popup

import android.app.NotificationManager
import android.content.Context
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lbr.app.data.local.prefs.SettingsStore
import com.lbr.app.data.repository.LbrRepository
import com.lbr.app.data.repository.PlaceWithTags
import com.lbr.app.data.repository.TaskWithDetails
import com.lbr.app.domain.model.CompanionSettings
import com.lbr.app.engine.delivery.ReminderDeliveryEngine
import com.lbr.app.engine.geofence.GeofenceRegistryManager
import com.lbr.app.engine.orchestrator.ReminderTriggerOrchestrator
import com.lbr.app.engine.tts.EscapePlanCacheWorker
import com.lbr.app.ui.components.CompanionAvatar
import com.lbr.app.ui.theme.LbrTheme
import com.lbr.app.ui.theme.LocalLbrPalette
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

/**
 * Companion-branded arrival pop-up task sheet with interactive checklist,
 * Replay voice button, and Smart Carry-Over sheet when Done is pressed with unchecked items.
 */
@AndroidEntryPoint
class TaskPopupActivity : ComponentActivity() {

    @Inject lateinit var repository: LbrRepository
    @Inject lateinit var settingsStore: SettingsStore
    @Inject lateinit var orchestrator: ReminderTriggerOrchestrator
    @Inject lateinit var geofenceRegistryManager: GeofenceRegistryManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge()

        val taskId = intent.getStringExtra(ReminderDeliveryEngine.EXTRA_TASK_ID)
        val placeId = intent.getStringExtra(ReminderDeliveryEngine.EXTRA_PLACE_ID)
        val message = intent.getStringExtra(ReminderDeliveryEngine.EXTRA_MESSAGE)
        val notifId = intent.getIntExtra(ReminderDeliveryEngine.EXTRA_NOTIF_ID, -1)
        val startCarryover = intent.getBooleanExtra(EXTRA_OPEN_CARRYOVER, false)

        if (taskId.isNullOrBlank()) {
            finish()
            return
        }

        setContent {
            val settings by settingsStore.settings.collectAsState(initial = CompanionSettings())
            val allTasks by repository.tasksWithDetails.collectAsState(initial = emptyList())
            val allPlaces by repository.placesWithTags.collectAsState(initial = emptyList())
            val scope = rememberCoroutineScope()

            val currentTask = remember(allTasks, taskId) { allTasks.firstOrNull { it.task.id == taskId } }
            val currentPlace = remember(allPlaces, placeId) { allPlaces.firstOrNull { it.place.id == placeId }?.place }

            LbrTheme(
                darkTheme = settings.useDarkTheme,
                accentColor = Color(settings.identity.accentHex)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .safeDrawingPadding()
                ) {
                    if (currentTask == null) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("Loading reminder...", color = LocalLbrPalette.current.textMuted)
                        }
                    } else {
                        TaskPopupContent(
                            settings = settings,
                            details = currentTask,
                            placeName = currentPlace?.name ?: currentTask.resolvedPlaces.firstOrNull()?.name ?: "Nearby",
                            message = message,
                            allPlaces = allPlaces,
                            initialShowCarryover = startCarryover,
                            onClose = { finish() },
                            onReplay = {
                                scope.launch { orchestrator.replayTaskVoice(taskId, placeId) }
                            },
                            onToggleItem = { itemId, checked ->
                                scope.launch { repository.toggleChecklistItem(itemId, checked) }
                            },
                            onComplete = { createCarryover, targetPlaceIds, activeDate ->
                                scope.launch {
                                    val outcome = repository.completeTask(
                                        taskId = taskId,
                                        placeId = placeId,
                                        createCarryover = createCarryover,
                                        carryoverPlaceIds = targetPlaceIds,
                                        carryoverActiveDate = activeDate
                                    )
                                    outcome.carryoverTaskId?.let { newId ->
                                        EscapePlanCacheWorker.enqueue(this@TaskPopupActivity, newId)
                                    }
                                    geofenceRegistryManager.syncGeofences()
                                    if (notifId > 0) {
                                        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(notifId)
                                    }
                                    val toastText = if (outcome.carryoverTaskId != null) {
                                        "Done! Carried over ${outcome.uncheckedRemaining.size} item(s)"
                                    } else {
                                        "Task completed!"
                                    }
                                    Toast.makeText(this@TaskPopupActivity, toastText, Toast.LENGTH_SHORT).show()
                                    finish()
                                }
                            },
                            onNextVisit = {
                                scope.launch {
                                    repository.markNextVisit(taskId, placeId)
                                    if (notifId > 0) {
                                        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(notifId)
                                    }
                                    Toast.makeText(this@TaskPopupActivity, "Okay, I'll remind you next visit!", Toast.LENGTH_SHORT).show()
                                    finish()
                                }
                            },
                            onSkipToday = {
                                scope.launch {
                                    repository.skipToday(taskId, placeId)
                                    if (notifId > 0) {
                                        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(notifId)
                                    }
                                    Toast.makeText(this@TaskPopupActivity, "Skipped for today", Toast.LENGTH_SHORT).show()
                                    finish()
                                }
                            },
                            onSnooze = {
                                scope.launch {
                                    repository.snoozeTask(taskId, placeId, minutes = 15)
                                    if (notifId > 0) {
                                        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(notifId)
                                    }
                                    Toast.makeText(this@TaskPopupActivity, "Snoozed for 15 min", Toast.LENGTH_SHORT).show()
                                    finish()
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    companion object {
        const val EXTRA_OPEN_CARRYOVER = "extra_open_carryover"
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaskPopupContent(
    settings: CompanionSettings,
    details: TaskWithDetails,
    placeName: String,
    message: String?,
    allPlaces: List<PlaceWithTags>,
    initialShowCarryover: Boolean,
    onClose: () -> Unit,
    onReplay: () -> Unit,
    onToggleItem: (String, Boolean) -> Unit,
    onComplete: (createCarryover: Boolean, targetPlaceIds: List<String>, activeDate: String?) -> Unit,
    onNextVisit: () -> Unit,
    onSkipToday: () -> Unit,
    onSnooze: () -> Unit
) {
    val palette = LocalLbrPalette.current
    var showCarryover by remember { mutableStateOf(initialShowCarryover && details.uncheckedItems.isNotEmpty()) }
    val selectedCarryPlaces = remember(details.task.id) {
        mutableStateListOf<String>().apply { addAll(details.directPlaceIds.ifEmpty { details.resolvedPlaces.map { it.id } }) }
    }
    var selectedDateMode by remember { mutableStateOf("ANY") } // ANY | TODAY | TOMORROW

    LaunchedEffect(initialShowCarryover, details.uncheckedItems.size) {
        if (initialShowCarryover && details.uncheckedItems.isNotEmpty()) showCarryover = true
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvas)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Companion Header (NO app name!)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                CompanionAvatar(
                    companionName = settings.identity.companionName,
                    avatarPath = settings.identity.companionAvatarPath,
                    avatarUpdatedAt = settings.identity.companionAvatarUpdatedAt,
                    size = 48.dp,
                    borderColor = palette.accent
                )
                Column {
                    Text(
                        text = settings.identity.companionName,
                        color = palette.textPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "near $placeName",
                        color = palette.accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
            Row {
                IconButton(onClick = onReplay) {
                    Icon(Icons.Filled.VolumeUp, contentDescription = "Replay voice", tint = palette.accent)
                }
                IconButton(onClick = onClose) {
                    Icon(Icons.Filled.Close, contentDescription = "Close", tint = palette.textMuted)
                }
            }
        }

        if (!showCarryover) {
            Card(
                colors = CardDefaults.cardColors(containerColor = palette.card),
                border = BorderStroke(1.dp, palette.border),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(details.task.title, color = palette.textPrimary, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                    if (!message.isNullOrBlank()) {
                        Text(message, color = palette.textMuted, fontSize = 13.sp)
                    } else if (details.task.notes.isNotBlank()) {
                        Text(details.task.notes, color = palette.textMuted, fontSize = 13.sp)
                    }
                }
            }

            if (details.checklist.isNotEmpty()) {
                Text(
                    "CHECKLIST (${details.checkedCount}/${details.checklist.size})",
                    color = palette.textMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(details.checklist, key = { it.id }) { item ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = palette.card),
                            border = BorderStroke(1.dp, palette.border),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onToggleItem(item.id, !item.isChecked) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = item.isChecked,
                                    onCheckedChange = { onToggleItem(item.id, it) }
                                )
                                Text(
                                    text = item.text,
                                    color = if (item.isChecked) palette.textMuted else palette.textPrimary,
                                    fontSize = 15.sp,
                                    textDecoration = if (item.isChecked) TextDecoration.LineThrough else TextDecoration.None
                                )
                            }
                        }
                    }
                }
            } else {
                Spacer(Modifier.weight(1f))
            }

            Button(
                onClick = {
                    if (details.uncheckedItems.isNotEmpty()) {
                        showCarryover = true
                    } else {
                        onComplete(false, emptyList(), null)
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text(
                    if (details.uncheckedItems.isNotEmpty() && details.checkedCount > 0) "Done & Carry Over" else "Done",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(onClick = onNextVisit, modifier = Modifier.weight(1f)) {
                    Text("Next Visit", fontSize = 12.sp)
                }
                OutlinedButton(onClick = onSkipToday, modifier = Modifier.weight(1f)) {
                    Text("Skip Today", fontSize = 12.sp)
                }
                OutlinedButton(onClick = onSnooze, modifier = Modifier.weight(1f)) {
                    Text("Snooze 15m", fontSize = 12.sp)
                }
            }
        } else {
            // Smart Carry-Over Sheet
            Card(
                colors = CardDefaults.cardColors(containerColor = palette.card),
                border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Carry over ${details.uncheckedItems.size} unchecked item(s)?",
                        color = palette.textPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        details.uncheckedItems.joinToString(" · ") { it.text },
                        color = palette.textMuted,
                        fontSize = 13.sp
                    )
                }
            }

            Text("RECOMMENDED PLACE(S)", color = palette.textMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                allPlaces.forEach { pwt ->
                    val selected = pwt.place.id in selectedCarryPlaces
                    FilterChip(
                        selected = selected,
                        onClick = {
                            if (selected) selectedCarryPlaces.remove(pwt.place.id)
                            else selectedCarryPlaces.add(pwt.place.id)
                        },
                        label = { Text(pwt.place.name, fontSize = 12.sp) }
                    )
                }
            }

            Text("WHEN TO REMIND", color = palette.textMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("ANY" to "Any day", "TODAY" to "Today", "TOMORROW" to "Tomorrow").forEach { (key, label) ->
                    FilterChip(
                        selected = selectedDateMode == key,
                        onClick = { selectedDateMode = key },
                        label = { Text(label, fontSize = 12.sp) }
                    )
                }
            }

            Spacer(Modifier.weight(1f))

            Button(
                onClick = {
                    val activeDate = when (selectedDateMode) {
                        "TODAY" -> LocalDate.now().toString()
                        "TOMORROW" -> LocalDate.now().plusDays(1).toString()
                        else -> null
                    }
                    onComplete(true, selectedCarryPlaces.toList(), activeDate)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text("Save Carry-Over", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }

            OutlinedButton(
                onClick = { onComplete(false, emptyList(), null) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Finish Without Carry-Over", fontSize = 13.sp, color = palette.textMuted)
            }
            OutlinedButton(
                onClick = { showCarryover = false },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Back to Checklist", fontSize = 13.sp)
            }
        }
    }
}
