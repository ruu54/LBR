package com.lbr.app.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lbr.app.data.local.db.PlaceTagEntity
import com.lbr.app.data.local.db.TaskEntity
import com.lbr.app.data.repository.PlaceWithTags
import com.lbr.app.data.repository.TaskWithDetails
import com.lbr.app.domain.model.ReminderIntensity
import com.lbr.app.domain.model.TriggerType
import com.lbr.app.ui.theme.LocalLbrPalette
import java.time.LocalDate
import java.util.UUID
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TaskEditorSheet(
    existing: TaskWithDetails?,
    places: List<PlaceWithTags>,
    tags: List<PlaceTagEntity>,
    onDismiss: () -> Unit,
    onSave: (task: TaskEntity, checklist: List<Pair<String, Boolean>>, placeIds: List<String>, tagIds: List<String>) -> Unit,
    onDelete: ((String) -> Unit)? = null
) {
    val palette = LocalLbrPalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var title by remember(existing) { mutableStateOf(existing?.task?.title.orEmpty()) }
    var notes by remember(existing) { mutableStateOf(existing?.task?.notes.orEmpty()) }
    var triggerType by remember(existing) {
        mutableStateOf(
            existing?.task?.triggerType?.let { runCatching { TriggerType.valueOf(it) }.getOrNull() }
                ?: TriggerType.ENTER
        )
    }
    var dwellMinutes by remember(existing) { mutableIntStateOf(existing?.task?.dwellMinutes?.takeIf { it > 0 } ?: 5) }
    var isRecurring by remember(existing) { mutableStateOf(existing?.task?.isRecurring ?: false) }
    var daysMask by remember(existing) { mutableIntStateOf(existing?.task?.daysOfWeekMask ?: 127) }
    var dateOption by remember(existing) {
        val active = existing?.task?.activeDate
        mutableStateOf(
            when {
                active.isNullOrBlank() -> "ANY"
                active == LocalDate.now().toString() -> "TODAY"
                active == LocalDate.now().plusDays(1).toString() -> "TOMORROW"
                else -> "CUSTOM"
            }
        )
    }
    var customDate by remember(existing) { mutableStateOf(existing?.task?.activeDate.orEmpty()) }
    var dueTimeNote by remember(existing) { mutableStateOf(existing?.task?.dueTimeNote.orEmpty()) }
    var intensityOverride by remember(existing) { mutableStateOf(existing?.task?.intensityOverride) }
    var speakerOverride by remember(existing) { mutableStateOf(existing?.task?.speakerOverride) }

    val selectedPlaceIds = remember(existing) {
        mutableStateListOf<String>().apply { existing?.directPlaceIds?.let { addAll(it) } }
    }
    val selectedTagIds = remember(existing) {
        mutableStateListOf<String>().apply { existing?.tagIds?.let { addAll(it) } }
    }
    val checklist = remember(existing) {
        mutableStateListOf<Pair<String, Boolean>>().apply {
            existing?.checklist?.forEach { add(it.text to it.isChecked) }
        }
    }
    var itemDraft by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    if (existing == null) "New Reminder" else "Edit Reminder",
                    color = palette.textPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = "Close", tint = palette.textMuted)
                }
            }

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Task title (e.g. Beli kebutuhan mandi)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text("Notes (optional)") },
                modifier = Modifier.fillMaxWidth()
            )

            // Checklist Builder
            Text("CHECKLIST ITEMS", color = palette.textMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = itemDraft,
                    onValueChange = { itemDraft = it },
                    label = { Text("Add item (e.g. Sabun mandi)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = {
                    val t = itemDraft.trim()
                    if (t.isNotEmpty()) {
                        checklist.add(t to false)
                        itemDraft = ""
                    }
                }) {
                    Icon(Icons.Filled.Add, contentDescription = "Add item", tint = palette.accent)
                }
            }
            checklist.forEachIndexed { idx, (text, _) ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = palette.card),
                    border = BorderStroke(1.dp, palette.border),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(text, color = palette.textPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        IconButton(onClick = { checklist.removeAt(idx) }) {
                            Icon(Icons.Filled.Close, contentDescription = "Remove item", tint = palette.textMuted)
                        }
                    }
                }
            }

            // Places picker
            Text("LINKED PLACES", color = palette.textMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            if (places.isEmpty()) {
                Text("No saved places yet — add places on the Map tab.", color = palette.textMuted, fontSize = 12.sp)
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    places.forEach { pwt ->
                        val sel = pwt.place.id in selectedPlaceIds
                        FilterChip(
                            selected = sel,
                            onClick = {
                                if (sel) selectedPlaceIds.remove(pwt.place.id) else selectedPlaceIds.add(pwt.place.id)
                            },
                            label = { Text(pwt.place.name, fontSize = 12.sp) }
                        )
                    }
                }
            }

            // Tags picker
            if (tags.isNotEmpty()) {
                Text("OR LINK BY PLACE #TAG", color = palette.textMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    tags.forEach { tag ->
                        val sel = tag.id in selectedTagIds
                        FilterChip(
                            selected = sel,
                            onClick = {
                                if (sel) selectedTagIds.remove(tag.id) else selectedTagIds.add(tag.id)
                            },
                            label = { Text("#${tag.name}", fontSize = 12.sp) }
                        )
                    }
                }
            }

            // Trigger type
            Text("TRIGGER", color = palette.textMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(TriggerType.ENTER to "On Enter", TriggerType.EXIT to "On Exit", TriggerType.DWELL to "On Dwell").forEach { (t, lbl) ->
                    FilterChip(
                        selected = triggerType == t,
                        onClick = { triggerType = t },
                        label = { Text(lbl, fontSize = 12.sp) }
                    )
                }
            }
            if (triggerType == TriggerType.DWELL) {
                Text("Dwell duration: $dwellMinutes min", color = palette.textMuted, fontSize = 12.sp)
                Slider(
                    value = dwellMinutes.toFloat(),
                    onValueChange = { dwellMinutes = it.roundToInt().coerceIn(2, 30) },
                    valueRange = 2f..30f
                )
            }

            // Active date & recurring
            Text("DATE & SCHEDULE (OPTIONAL)", color = palette.textMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("ANY" to "Any day", "TODAY" to "Today", "TOMORROW" to "Tomorrow", "CUSTOM" to "Specific Date").forEach { (k, lbl) ->
                    FilterChip(
                        selected = dateOption == k,
                        onClick = { dateOption = k },
                        label = { Text(lbl, fontSize = 12.sp) }
                    )
                }
            }
            if (dateOption == "CUSTOM") {
                OutlinedTextField(
                    value = customDate,
                    onValueChange = { customDate = it },
                    label = { Text("YYYY-MM-DD") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            OutlinedTextField(
                value = dueTimeNote,
                onValueChange = { dueTimeNote = it },
                label = { Text("Optional time note (e.g. before 19:00)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Recurring task", color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Text("Stays active after you mark Done", color = palette.textMuted, fontSize = 11.sp)
                }
                Switch(checked = isRecurring, onCheckedChange = { isRecurring = it })
            }
            if (isRecurring) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").forEachIndexed { idx, day ->
                        val bit = 1 shl idx
                        val selected = (daysMask and bit) != 0
                        FilterChip(
                            selected = selected,
                            onClick = { daysMask = if (selected) daysMask and bit.inv() else daysMask or bit },
                            label = { Text(day, fontSize = 11.sp) }
                        )
                    }
                }
            }

            // Intensity override
            Text("INTENSITY OVERRIDE", color = palette.textMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = intensityOverride == null,
                    onClick = { intensityOverride = null },
                    label = { Text("Default", fontSize = 12.sp) }
                )
                listOf(ReminderIntensity.MINIMAL to "Minimal", ReminderIntensity.BALANCED to "Balanced", ReminderIntensity.PERSISTENT to "Persistent").forEach { (i, lbl) ->
                    FilterChip(
                        selected = intensityOverride == i.name,
                        onClick = { intensityOverride = i.name },
                        label = { Text(lbl, fontSize = 12.sp) }
                    )
                }
            }

            // Voice speaker override
            Text("VOICE OUTPUT OVERRIDE", color = palette.textMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = speakerOverride == null,
                    onClick = { speakerOverride = null },
                    label = { Text("App Default", fontSize = 12.sp) }
                )
                FilterChip(
                    selected = speakerOverride == false,
                    onClick = { speakerOverride = false },
                    label = { Text("BT Only", fontSize = 12.sp) }
                )
                FilterChip(
                    selected = speakerOverride == true,
                    onClick = { speakerOverride = true },
                    label = { Text("Allow Speaker", fontSize = 12.sp) }
                )
            }

            Button(
                onClick = {
                    val activeDate = when (dateOption) {
                        "TODAY" -> LocalDate.now().toString()
                        "TOMORROW" -> LocalDate.now().plusDays(1).toString()
                        "CUSTOM" -> customDate.trim().takeIf { it.isNotBlank() }
                        else -> null
                    }
                    val draftItem = itemDraft.trim()
                    val finalChecklist = if (draftItem.isNotEmpty()) checklist + (draftItem to false) else checklist.toList()
                    val base = existing?.task ?: TaskEntity(
                        id = UUID.randomUUID().toString(),
                        title = title.trim().ifBlank { "New Reminder" }
                    )
                    val updated = base.copy(
                        title = title.trim().ifBlank { "New Reminder" },
                        notes = notes.trim(),
                        triggerType = triggerType.name,
                        dwellMinutes = if (triggerType == TriggerType.DWELL) dwellMinutes else 0,
                        isRecurring = isRecurring,
                        activeDate = activeDate,
                        dueTimeNote = dueTimeNote.trim().takeIf { it.isNotBlank() },
                        daysOfWeekMask = if (daysMask == 0) 127 else daysMask,
                        intensityOverride = intensityOverride,
                        speakerOverride = speakerOverride
                    )
                    onSave(updated, finalChecklist, selectedPlaceIds.toList(), selectedTagIds.toList())
                },
                enabled = title.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(if (existing == null) "Save Reminder" else "Update Reminder", fontWeight = FontWeight.SemiBold)
            }

            if (existing != null && onDelete != null) {
                OutlinedButton(
                    onClick = { onDelete(existing.task.id) },
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, palette.care.copy(alpha = 0.6f))
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = null, tint = palette.care)
                    Text("  Delete Reminder", color = palette.care, fontSize = 13.sp)
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}
