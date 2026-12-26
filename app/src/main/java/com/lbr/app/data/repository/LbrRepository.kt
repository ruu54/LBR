package com.lbr.app.data.repository

import com.lbr.app.data.local.db.ChecklistItemEntity
import com.lbr.app.data.local.db.MemoryAndSyncDao
import com.lbr.app.data.local.db.PlaceDao
import com.lbr.app.data.local.db.PlaceEntity
import com.lbr.app.data.local.db.PlaceTagCrossRef
import com.lbr.app.data.local.db.PlaceTagEntity
import com.lbr.app.data.local.db.TaskDao
import com.lbr.app.data.local.db.TaskEntity
import com.lbr.app.data.local.db.TaskOccurrenceEntity
import com.lbr.app.data.local.db.TaskPlaceCrossRef
import com.lbr.app.data.local.db.TaskPlaceStateEntity
import com.lbr.app.data.local.db.TaskTagCrossRef
import com.lbr.app.data.local.db.VisitAndDeliveryDao
import com.lbr.app.domain.model.CompanionSettings
import com.lbr.app.domain.model.TriggerType
import com.lbr.app.domain.policy.TaskEligibility
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class PlaceWithTags(
    val place: PlaceEntity,
    val tags: List<PlaceTagEntity>
)

data class TaskWithDetails(
    val task: TaskEntity,
    val checklist: List<ChecklistItemEntity>,
    val directPlaceIds: List<String>,
    val tagIds: List<String>,
    val resolvedPlaces: List<PlaceEntity>,
    val resolvedTags: List<PlaceTagEntity>
) {
    val uncheckedItems: List<ChecklistItemEntity> get() = checklist.filter { !it.isChecked }
    val checkedCount: Int get() = checklist.count { it.isChecked }
}

data class DraftReminder(
    val title: String,
    val checklistItems: List<String> = emptyList(),
    val placeNames: List<String> = emptyList(),
    val tagNames: List<String> = emptyList(),
    val triggerType: TriggerType = TriggerType.ENTER,
    val activeDate: String? = null,
    val isRecurring: Boolean = false,
    val notes: String = ""
)

data class CompleteTaskOutcome(
    val completed: Boolean,
    val uncheckedRemaining: List<String>,
    val carryoverTaskId: String? = null
)

@Singleton
class LbrRepository @Inject constructor(
    private val placeDao: PlaceDao,
    private val taskDao: TaskDao,
    private val visitAndDeliveryDao: VisitAndDeliveryDao,
    private val memoryAndSyncDao: MemoryAndSyncDao
) {
    private val json = Json { prettyPrint = true }

    val tags: Flow<List<PlaceTagEntity>> = placeDao.observeAllTags()

    val placesWithTags: Flow<List<PlaceWithTags>> = combine(
        placeDao.observeAllPlaces(),
        placeDao.observeAllTags(),
        placeDao.observeAllPlaceTagCrossRefs()
    ) { places, tags, refs ->
        val tagMap = tags.associateBy { it.id }
        val refsByPlace = refs.groupBy { it.placeId }
        places.map { place ->
            val pTags = refsByPlace[place.id].orEmpty().mapNotNull { tagMap[it.tagId] }
            PlaceWithTags(place = place, tags = pTags)
        }
    }

    val tasksWithDetails: Flow<List<TaskWithDetails>> = combine(
        taskDao.observeAllTasks(),
        taskDao.observeAllChecklistItems(),
        taskDao.observeAllTaskPlaceRefs(),
        taskDao.observeAllTaskTagRefs(),
        placesWithTags
    ) { tasks, items, placeRefs, tagRefs, allPlacesWithTags ->
        val itemsByTask = items.groupBy { it.taskId }
        val placeRefsByTask = placeRefs.groupBy { it.taskId }
        val tagRefsByTask = tagRefs.groupBy { it.taskId }
        val placeMap = allPlacesWithTags.associateBy { it.place.id }
        val allTags = allPlacesWithTags.flatMap { it.tags }.distinctBy { it.id }.associateBy { it.id }
        val placesByTag = mutableMapOf<String, MutableList<PlaceEntity>>()
        allPlacesWithTags.forEach { pwt ->
            pwt.tags.forEach { tag ->
                placesByTag.getOrPut(tag.id) { mutableListOf() }.add(pwt.place)
            }
        }

        tasks.map { task ->
            val directPlaceIds = placeRefsByTask[task.id].orEmpty().map { it.placeId }
            val tagIds = tagRefsByTask[task.id].orEmpty().map { it.tagId }
            val resolvedPlaces = buildList {
                directPlaceIds.forEach { id -> placeMap[id]?.place?.let { add(it) } }
                tagIds.forEach { tid -> placesByTag[tid].orEmpty().forEach { add(it) } }
            }.distinctBy { it.id }
            val resolvedTags = tagIds.mapNotNull { allTags[it] }
            TaskWithDetails(
                task = task,
                checklist = itemsByTask[task.id].orEmpty().sortedBy { it.sortOrder },
                directPlaceIds = directPlaceIds,
                tagIds = tagIds,
                resolvedPlaces = resolvedPlaces,
                resolvedTags = resolvedTags
            )
        }
    }

    suspend fun savePlaceWithTags(
        place: PlaceEntity,
        tagIds: List<String>
    ): PlaceEntity {
        placeDao.upsertPlace(place)
        placeDao.deletePlaceTagsForPlace(place.id)
        if (tagIds.isNotEmpty()) {
            placeDao.upsertPlaceTagCrossRefs(
                tagIds.distinct().map { tid -> PlaceTagCrossRef(place.id, tid) }
            )
        }
        return place
    }

    suspend fun deletePlace(placeId: String) {
        placeDao.deletePlace(placeId)
    }

    suspend fun createOrGetTag(rawName: String, colorHex: String = "#8B5CF6"): PlaceTagEntity {
        val cleaned = rawName.trim().removePrefix("#").ifBlank { "General" }
        val existing = placeDao.getAllTagsOnce().firstOrNull { it.name.equals(cleaned, ignoreCase = true) }
        if (existing != null) return existing
        val entity = PlaceTagEntity(
            id = UUID.randomUUID().toString(),
            name = cleaned,
            colorHex = colorHex
        )
        placeDao.upsertTag(entity)
        return entity
    }

    suspend fun deleteTag(tagId: String) {
        placeDao.deleteTag(tagId)
    }

    suspend fun saveTaskWithDetails(
        task: TaskEntity,
        checklistTexts: List<Pair<String, Boolean>>,
        placeIds: List<String>,
        tagIds: List<String>
    ): TaskEntity {
        val updatedTask = task.copy(updatedAt = System.currentTimeMillis())
        taskDao.upsertTask(updatedTask)

        taskDao.deleteChecklistForTask(updatedTask.id)
        val items = checklistTexts
            .mapNotNull { (txt, checked) -> txt.trim().takeIf { it.isNotEmpty() }?.let { it to checked } }
            .mapIndexed { idx, (txt, checked) ->
                ChecklistItemEntity(
                    id = UUID.randomUUID().toString(),
                    taskId = updatedTask.id,
                    text = txt,
                    isChecked = checked,
                    sortOrder = idx
                )
            }
        if (items.isNotEmpty()) {
            taskDao.upsertChecklistItems(items)
        }

        taskDao.deleteTaskPlaceRefs(updatedTask.id)
        if (placeIds.isNotEmpty()) {
            taskDao.upsertTaskPlaceRefs(
                placeIds.distinct().map { pid -> TaskPlaceCrossRef(updatedTask.id, pid) }
            )
        }

        taskDao.deleteTaskTagRefs(updatedTask.id)
        if (tagIds.isNotEmpty()) {
            taskDao.upsertTaskTagRefs(
                tagIds.distinct().map { tid -> TaskTagCrossRef(updatedTask.id, tid) }
            )
        }

        // Ensure ARMED state exists for newly linked places
        val resolved = resolveLinkedPlaceIds(updatedTask.id)
        resolved.forEach { pid ->
            if (taskDao.getTaskPlaceState(updatedTask.id, pid) == null) {
                taskDao.upsertTaskPlaceState(
                    TaskPlaceStateEntity(
                        taskId = updatedTask.id,
                        placeId = pid,
                        armState = "ARMED"
                    )
                )
            }
        }
        return updatedTask
    }

    suspend fun deleteTask(taskId: String) {
        val caches = taskDao.getAudioCachesForTask(taskId)
        caches.forEach { runCatching { File(it.filePath).delete() } }
        taskDao.deleteAudioCacheForTask(taskId)
        taskDao.deleteTask(taskId)
    }

    suspend fun toggleChecklistItem(itemId: String, checked: Boolean) {
        taskDao.setChecklistItemChecked(itemId, checked)
    }

    suspend fun getTaskWithDetailsOnce(taskId: String): TaskWithDetails? {
        val task = taskDao.getTaskById(taskId) ?: return null
        val checklist = taskDao.getChecklistForTask(taskId)
        val directPlaceIds = taskDao.getPlaceIdsForTask(taskId)
        val tagIds = taskDao.getTagIdsForTask(taskId)
        val allPlaces = placeDao.getAllPlacesOnce().associateBy { it.id }
        val allTags = placeDao.getAllTagsOnce().associateBy { it.id }
        val taggedPlaceIds = if (tagIds.isNotEmpty()) placeDao.getPlaceIdsForTags(tagIds) else emptyList()
        val resolvedPlaces = (directPlaceIds + taggedPlaceIds).distinct().mapNotNull { allPlaces[it] }
        val resolvedTags = tagIds.mapNotNull { allTags[it] }
        return TaskWithDetails(task, checklist, directPlaceIds, tagIds, resolvedPlaces, resolvedTags)
    }

    suspend fun resolveLinkedPlaceIds(taskId: String): List<String> {
        val direct = taskDao.getPlaceIdsForTask(taskId)
        val tagIds = taskDao.getTagIdsForTask(taskId)
        val viaTags = if (tagIds.isNotEmpty()) placeDao.getPlaceIdsForTags(tagIds) else emptyList()
        return (direct + viaTags).distinct()
    }

    suspend fun resolveActiveTaskPlaceIds(nowMs: Long = System.currentTimeMillis()): Set<String> {
        val tasks = taskDao.getActiveOrSkippedTasksOnce()
            .filter { TaskEligibility.isScheduledToday(it, nowMs) }
        val result = mutableSetOf<String>()
        tasks.forEach { task ->
            result.addAll(resolveLinkedPlaceIds(task.id))
        }
        return result
    }

    suspend fun resolveEligibleTasksForPlace(
        placeId: String,
        nowMs: Long = System.currentTimeMillis()
    ): List<TaskWithDetails> {
        val directTaskIds = taskDao.getTaskIdsForPlace(placeId).toSet()
        val placeTagIds = placeDao.getTagIdsForPlace(placeId).toSet()
        val tasks = taskDao.getActiveOrSkippedTasksOnce()
        val matched = mutableListOf<TaskWithDetails>()
        for (task in tasks) {
            if (!TaskEligibility.isEligible(task, nowMs)) continue
            val taskTags = taskDao.getTagIdsForTask(task.id)
            val linked = task.id in directTaskIds || taskTags.any { it in placeTagIds }
            if (!linked) continue
            getTaskWithDetailsOnce(task.id)?.let { matched.add(it) }
        }
        return matched
    }

    suspend fun completeTask(
        taskId: String,
        placeId: String?,
        createCarryover: Boolean,
        carryoverPlaceIds: List<String> = emptyList(),
        carryoverTagIds: List<String> = emptyList(),
        carryoverActiveDate: String? = null
    ): CompleteTaskOutcome {
        val task = taskDao.getTaskById(taskId) ?: return CompleteTaskOutcome(false, emptyList())
        val items = taskDao.getChecklistForTask(taskId)
        val checked = items.filter { it.isChecked }.map { it.text }
        val unchecked = items.filter { !it.isChecked }.map { it.text }
        val now = System.currentTimeMillis()

        taskDao.insertOccurrence(
            TaskOccurrenceEntity(
                id = UUID.randomUUID().toString(),
                taskId = taskId,
                placeId = placeId,
                outcome = if (unchecked.isEmpty()) "COMPLETED" else "PARTIAL_CARRYOVER",
                checkedItemsJson = json.encodeToString(checked),
                uncheckedItemsJson = json.encodeToString(unchecked),
                completedAt = now
            )
        )

        if (placeId != null) {
            visitAndDeliveryDao.markVisitAcknowledged(taskId, placeId)
            taskDao.upsertTaskPlaceState(
                TaskPlaceStateEntity(
                    taskId = taskId,
                    placeId = placeId,
                    armState = "DISARMED_UNTIL_EXIT",
                    lastTriggeredAt = now
                )
            )
        }

        if (task.isRecurring) {
            // Keep recurring task alive; reset checklist items for the next cycle
            taskDao.resetChecklistForTask(taskId)
            taskDao.updateTaskStatus(taskId, "ACTIVE", now)
        } else {
            taskDao.updateTaskStatus(taskId, "COMPLETED", now)
        }

        var carryoverId: String? = null
        if (createCarryover && unchecked.isNotEmpty()) {
            val origPlaces = taskDao.getPlaceIdsForTask(taskId)
            val origTags = taskDao.getTagIdsForTask(taskId)
            val targetPlaces = if (carryoverPlaceIds.isNotEmpty() || carryoverTagIds.isNotEmpty()) {
                carryoverPlaceIds
            } else {
                origPlaces
            }
            val targetTags = if (carryoverPlaceIds.isNotEmpty() || carryoverTagIds.isNotEmpty()) {
                carryoverTagIds
            } else {
                origTags
            }
            val newTask = TaskEntity(
                id = UUID.randomUUID().toString(),
                title = task.title,
                notes = task.notes,
                triggerType = task.triggerType,
                dwellMinutes = task.dwellMinutes,
                isRecurring = false,
                activeDate = carryoverActiveDate,
                dueDate = carryoverActiveDate ?: task.dueDate,
                dueTimeNote = task.dueTimeNote,
                windowStartMin = task.windowStartMin,
                windowEndMin = task.windowEndMin,
                daysOfWeekMask = 127,
                status = "ACTIVE",
                intensityOverride = task.intensityOverride,
                cooldownMinutes = task.cooldownMinutes,
                carryoverCount = task.carryoverCount + 1,
                parentTaskId = task.id,
                speakerOverride = task.speakerOverride,
                createdAt = now,
                updatedAt = now
            )
            saveTaskWithDetails(
                task = newTask,
                checklistTexts = unchecked.map { it to false },
                placeIds = targetPlaces,
                tagIds = targetTags
            )
            carryoverId = newTask.id
        }

        return CompleteTaskOutcome(
            completed = true,
            uncheckedRemaining = unchecked,
            carryoverTaskId = carryoverId
        )
    }

    suspend fun markNextVisit(taskId: String, placeId: String?) {
        val now = System.currentTimeMillis()
        taskDao.incrementPassCount(taskId, now)
        if (placeId != null) {
            visitAndDeliveryDao.markVisitAcknowledged(taskId, placeId)
            taskDao.upsertTaskPlaceState(
                TaskPlaceStateEntity(
                    taskId = taskId,
                    placeId = placeId,
                    armState = "DISARMED_UNTIL_EXIT",
                    lastTriggeredAt = now
                )
            )
        }
    }

    suspend fun skipToday(taskId: String, placeId: String?) {
        val now = System.currentTimeMillis()
        taskDao.updateTaskStatus(taskId, "SKIPPED_TODAY", now)
        if (placeId != null) {
            visitAndDeliveryDao.markVisitAcknowledged(taskId, placeId)
            taskDao.upsertTaskPlaceState(
                TaskPlaceStateEntity(
                    taskId = taskId,
                    placeId = placeId,
                    armState = "DISARMED_UNTIL_EXIT",
                    lastTriggeredAt = now
                )
            )
        }
    }

    suspend fun snoozeTask(taskId: String, placeId: String?, minutes: Int = 15) {
        val now = System.currentTimeMillis()
        taskDao.updateTaskSnooze(taskId, now + minutes * 60_000L, now)
        if (placeId != null) {
            visitAndDeliveryDao.markVisitAcknowledged(taskId, placeId)
        }
    }

    suspend fun saveDraftReminder(draft: DraftReminder): TaskEntity {
        val allPlaces = placeDao.getAllPlacesOnce()
        val matchedPlaceIds = draft.placeNames.mapNotNull { requested ->
            allPlaces.firstOrNull {
                it.name.equals(requested.trim(), ignoreCase = true) ||
                    it.name.contains(requested.trim(), ignoreCase = true)
            }?.id
        }.distinct()
        val matchedTagIds = draft.tagNames.map { raw ->
            createOrGetTag(raw).id
        }.distinct()
        val now = System.currentTimeMillis()
        val entity = TaskEntity(
            id = UUID.randomUUID().toString(),
            title = draft.title.trim().ifBlank { "New Reminder" },
            notes = draft.notes.trim(),
            triggerType = draft.triggerType.name,
            isRecurring = draft.isRecurring,
            activeDate = draft.activeDate?.takeIf { it.isNotBlank() },
            status = "ACTIVE",
            createdAt = now,
            updatedAt = now
        )
        return saveTaskWithDetails(
            task = entity,
            checklistTexts = draft.checklistItems.map { it to false },
            placeIds = matchedPlaceIds,
            tagIds = matchedTagIds
        )
    }

    suspend fun reopenTask(taskId: String) {
        val now = System.currentTimeMillis()
        taskDao.updateTaskStatus(taskId, "ACTIVE", now)
        taskDao.rearmAllPlacesForTask(taskId)
    }

    suspend fun exportFullJson(settings: CompanionSettings): String {
        val allPlaces = placeDao.getAllPlacesOnce()
        val allTags = placeDao.getAllTagsOnce()
        val allTasks = taskDao.getAllTasksOnce()
        val notes = memoryAndSyncDao.getActiveHabitNotesOnce()
        return buildJsonObject {
            put("app", "LBR")
            put("version", "1.0.0")
            put("schema_version", 1)
            put("companion_name", settings.identity.companionName)
            put("user_nickname", settings.identity.userNickname)
            put("vibe", settings.identity.vibe)
            put("language_mode", settings.identity.languageMode)
            put("voice_output_mode", settings.voiceOutputMode.name)
            put("tts_tier", settings.ttsTier.name)
            put("brain_model", settings.brainModel)
            put("tts_model", settings.ttsModel)
            put("live_model", settings.liveModel)
            put("privacy_mode", settings.privacyMode.name)
            put("reminder_intensity", settings.reminderIntensity.name)
            put("default_outer_m", settings.defaultOuterRadiusMeters)
            put("default_inner_m", settings.defaultInnerRadiusMeters)
            put(
                "tags",
                buildJsonArray {
                    allTags.forEach { t ->
                        add(buildJsonObject { put("id", t.id); put("name", t.name); put("color", t.colorHex) })
                    }
                }
            )
            put(
                "places",
                buildJsonArray {
                    allPlaces.forEach { p ->
                        val pTagIds = placeDao.getTagIdsForPlace(p.id)
                        add(
                            buildJsonObject {
                                put("id", p.id)
                                put("name", p.name)
                                put("address", p.address)
                                put("is_home", p.isHomeAnchor)
                                put("is_work", p.isWorkAnchor)
                                put("outer_radius_m", p.outerRadiusM)
                                put("inner_radius_m", p.innerRadiusM)
                                put("is_muted", p.isMuted)
                                put("tag_ids", buildJsonArray { pTagIds.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } })
                            }
                        )
                    }
                }
            )
            put(
                "tasks",
                buildJsonArray {
                    allTasks.forEach { t ->
                        val items = taskDao.getChecklistForTask(t.id)
                        val pIds = taskDao.getPlaceIdsForTask(t.id)
                        val tIds = taskDao.getTagIdsForTask(t.id)
                        add(
                            buildJsonObject {
                                put("id", t.id)
                                put("title", t.title)
                                put("notes", t.notes)
                                put("status", t.status)
                                put("trigger_type", t.triggerType)
                                put("is_recurring", t.isRecurring)
                                t.activeDate?.let { put("active_date", it) }
                                put("place_ids", buildJsonArray { pIds.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } })
                                put("tag_ids", buildJsonArray { tIds.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } })
                                put(
                                    "checklist",
                                    buildJsonArray {
                                        items.forEach { item ->
                                            add(buildJsonObject { put("text", item.text); put("checked", item.isChecked) })
                                        }
                                    }
                                )
                            }
                        )
                    }
                }
            )
            put(
                "habit_notes",
                buildJsonArray {
                    notes.forEach { n ->
                        add(
                            buildJsonObject {
                                put("id", n.id)
                                put("memory_type", n.memoryType)
                                put("source_app", n.sourceApp)
                                put("content", n.content)
                            }
                        )
                    }
                }
            )
        }.toString()
    }
}
