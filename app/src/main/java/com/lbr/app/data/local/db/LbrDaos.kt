package com.lbr.app.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PlaceDao {
    @Query("SELECT * FROM places ORDER BY is_home_anchor DESC, is_work_anchor DESC, name ASC")
    fun observeAllPlaces(): Flow<List<PlaceEntity>>

    @Query("SELECT * FROM places ORDER BY is_home_anchor DESC, is_work_anchor DESC, name ASC")
    suspend fun getAllPlacesOnce(): List<PlaceEntity>

    @Query("SELECT * FROM places WHERE id = :placeId")
    suspend fun getPlaceById(placeId: String): PlaceEntity?

    @Query("SELECT * FROM places WHERE id IN (:placeIds)")
    suspend fun getPlacesByIds(placeIds: List<String>): List<PlaceEntity>

    @Query("SELECT * FROM places WHERE is_home_anchor = 1 OR is_work_anchor = 1")
    fun observeAnchors(): Flow<List<PlaceEntity>>

    @Query("SELECT COUNT(*) FROM places")
    fun observePlaceCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlace(place: PlaceEntity)

    @Query("DELETE FROM places WHERE id = :placeId")
    suspend fun deletePlace(placeId: String)

    @Query("DELETE FROM places")
    suspend fun deleteAll()

    // Tags
    @Query("SELECT * FROM place_tags ORDER BY name ASC")
    fun observeAllTags(): Flow<List<PlaceTagEntity>>

    @Query("SELECT * FROM place_tags ORDER BY name ASC")
    suspend fun getAllTagsOnce(): List<PlaceTagEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTag(tag: PlaceTagEntity)

    @Query("DELETE FROM place_tags WHERE id = :tagId")
    suspend fun deleteTag(tagId: String)

    @Query("DELETE FROM place_tags")
    suspend fun deleteAllTags()

    // Place-tag cross refs
    @Query("SELECT * FROM place_tag_cross_ref")
    fun observeAllPlaceTagCrossRefs(): Flow<List<PlaceTagCrossRef>>

    @Query("SELECT tag_id FROM place_tag_cross_ref WHERE place_id = :placeId")
    suspend fun getTagIdsForPlace(placeId: String): List<String>

    @Query("SELECT place_id FROM place_tag_cross_ref WHERE tag_id = :tagId")
    suspend fun getPlaceIdsForTag(tagId: String): List<String>

    @Query("SELECT place_id FROM place_tag_cross_ref WHERE tag_id IN (:tagIds)")
    suspend fun getPlaceIdsForTags(tagIds: List<String>): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlaceTagCrossRefs(refs: List<PlaceTagCrossRef>)

    @Query("DELETE FROM place_tag_cross_ref WHERE place_id = :placeId")
    suspend fun deletePlaceTagsForPlace(placeId: String)
}

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks ORDER BY updated_at DESC")
    fun observeAllTasks(): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks ORDER BY updated_at DESC")
    suspend fun getAllTasksOnce(): List<TaskEntity>

    @Query("SELECT * FROM tasks WHERE status IN ('ACTIVE', 'SKIPPED_TODAY') ORDER BY updated_at DESC")
    suspend fun getActiveOrSkippedTasksOnce(): List<TaskEntity>

    @Query("SELECT * FROM tasks WHERE id = :taskId")
    suspend fun getTaskById(taskId: String): TaskEntity?

    @Query("SELECT * FROM tasks WHERE status = :status ORDER BY updated_at DESC")
    fun observeTasksByStatus(status: String): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE is_recurring = 1 AND status != 'ARCHIVED' ORDER BY updated_at DESC")
    fun observeRecurringTasks(): Flow<List<TaskEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTask(task: TaskEntity)

    @Query("DELETE FROM tasks WHERE id = :taskId")
    suspend fun deleteTask(taskId: String)

    @Query("UPDATE tasks SET status = :status, snoozed_until = NULL, updated_at = :updatedAt WHERE id = :taskId")
    suspend fun updateTaskStatus(taskId: String, status: String, updatedAt: Long)

    @Query("UPDATE tasks SET snoozed_until = :snoozedUntil, snooze_count = snooze_count + 1, updated_at = :updatedAt WHERE id = :taskId")
    suspend fun updateTaskSnooze(taskId: String, snoozedUntil: Long?, updatedAt: Long)

    @Query("UPDATE tasks SET pass_count = pass_count + 1, updated_at = :updatedAt WHERE id = :taskId")
    suspend fun incrementPassCount(taskId: String, updatedAt: Long)

    // Checklist items
    @Query("SELECT * FROM checklist_items ORDER BY sort_order ASC")
    fun observeAllChecklistItems(): Flow<List<ChecklistItemEntity>>

    @Query("SELECT * FROM checklist_items WHERE task_id = :taskId ORDER BY sort_order ASC")
    fun observeChecklistForTask(taskId: String): Flow<List<ChecklistItemEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChecklistItems(items: List<ChecklistItemEntity>)

    @Query("SELECT * FROM checklist_items WHERE task_id = :taskId ORDER BY sort_order ASC")
    suspend fun getChecklistForTask(taskId: String): List<ChecklistItemEntity>

    @Query("DELETE FROM checklist_items WHERE task_id = :taskId")
    suspend fun deleteChecklistForTask(taskId: String)

    @Query("UPDATE checklist_items SET is_checked = :checked WHERE id = :itemId")
    suspend fun setChecklistItemChecked(itemId: String, checked: Boolean)

    @Query("UPDATE checklist_items SET is_checked = 0 WHERE task_id = :taskId")
    suspend fun resetChecklistForTask(taskId: String)

    // Task-place cross refs
    @Query("SELECT * FROM task_place_cross_ref")
    fun observeAllTaskPlaceRefs(): Flow<List<TaskPlaceCrossRef>>

    @Query("SELECT place_id FROM task_place_cross_ref WHERE task_id = :taskId")
    suspend fun getPlaceIdsForTask(taskId: String): List<String>

    @Query("SELECT task_id FROM task_place_cross_ref WHERE place_id = :placeId")
    suspend fun getTaskIdsForPlace(placeId: String): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTaskPlaceRefs(refs: List<TaskPlaceCrossRef>)

    @Query("DELETE FROM task_place_cross_ref WHERE task_id = :taskId")
    suspend fun deleteTaskPlaceRefs(taskId: String)

    // Task-tag cross refs
    @Query("SELECT * FROM task_tag_cross_ref")
    fun observeAllTaskTagRefs(): Flow<List<TaskTagCrossRef>>

    @Query("SELECT tag_id FROM task_tag_cross_ref WHERE task_id = :taskId")
    suspend fun getTagIdsForTask(taskId: String): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTaskTagRefs(refs: List<TaskTagCrossRef>)

    @Query("DELETE FROM task_tag_cross_ref WHERE task_id = :taskId")
    suspend fun deleteTaskTagRefs(taskId: String)

    // Per-place arm/disarm state
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTaskPlaceState(state: TaskPlaceStateEntity)

    @Query("SELECT * FROM task_place_state WHERE task_id = :taskId AND place_id = :placeId")
    suspend fun getTaskPlaceState(taskId: String, placeId: String): TaskPlaceStateEntity?

    @Query("SELECT * FROM task_place_state WHERE task_id = :taskId")
    suspend fun getAllTaskPlaceStatesForTask(taskId: String): List<TaskPlaceStateEntity>

    @Query("UPDATE task_place_state SET arm_state = 'ARMED', last_exited_at = :exitedAt WHERE place_id = :placeId")
    suspend fun rearmPlaceStatesForPlace(placeId: String, exitedAt: Long)

    @Query("UPDATE task_place_state SET arm_state = 'ARMED' WHERE task_id = :taskId")
    suspend fun rearmAllPlacesForTask(taskId: String)

    // Audio cache
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAudioCache(entry: TtsAudioCacheEntity)

    @Query("SELECT * FROM tts_audio_cache WHERE task_id = :taskId AND place_id_key = :placeIdKey AND trigger_type = :triggerType")
    suspend fun getAudioCache(taskId: String, placeIdKey: String, triggerType: String): TtsAudioCacheEntity?

    @Query("SELECT * FROM tts_audio_cache WHERE task_id = :taskId")
    suspend fun getAudioCachesForTask(taskId: String): List<TtsAudioCacheEntity>

    @Query("DELETE FROM tts_audio_cache WHERE task_id = :taskId")
    suspend fun deleteAudioCacheForTask(taskId: String)

    // Occurrences
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOccurrence(occurrence: TaskOccurrenceEntity)

    @Query("SELECT * FROM task_occurrences WHERE task_id = :taskId ORDER BY completed_at DESC LIMIT 20")
    fun observeOccurrencesForTask(taskId: String): Flow<List<TaskOccurrenceEntity>>

    @Query("DELETE FROM tasks")
    suspend fun deleteAll()
}

@Dao
interface VisitAndDeliveryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVisit(visit: ReminderVisitEntity)

    @Query("SELECT * FROM reminder_visits WHERE state != 'EXITED' AND state != 'IDLE'")
    fun observeActiveVisits(): Flow<List<ReminderVisitEntity>>

    @Query("SELECT * FROM reminder_visits WHERE task_id = :taskId AND place_id = :placeId AND state != 'EXITED' AND state != 'IDLE' LIMIT 1")
    suspend fun getActiveVisit(taskId: String, placeId: String): ReminderVisitEntity?

    @Query("SELECT * FROM reminder_visits WHERE place_id = :placeId AND state != 'EXITED' AND state != 'IDLE'")
    suspend fun getActiveVisitsForPlace(placeId: String): List<ReminderVisitEntity>

    @Query("UPDATE reminder_visits SET acknowledged = 1 WHERE task_id = :taskId AND place_id = :placeId AND state != 'EXITED'")
    suspend fun markVisitAcknowledged(taskId: String, placeId: String)

    @Query("UPDATE reminder_visits SET state = 'EXITED', exited_at = :exitedAt WHERE place_id = :placeId AND state != 'EXITED'")
    suspend fun markVisitsExitedForPlace(placeId: String, exitedAt: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDelivery(delivery: ReminderDeliveryEntity)

    @Query("SELECT * FROM reminder_deliveries ORDER BY delivered_at DESC LIMIT 100")
    fun observeRecentDeliveries(): Flow<List<ReminderDeliveryEntity>>

    @Query("DELETE FROM reminder_deliveries WHERE delivered_at < :cutoffMs")
    suspend fun purgeDeliveriesOlderThan(cutoffMs: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertGeofenceRegistration(registration: GeofenceRegistrationEntity)

    @Query("SELECT * FROM geofence_registrations ORDER BY registered_at DESC")
    fun observeGeofenceRegistrations(): Flow<List<GeofenceRegistrationEntity>>

    @Query("SELECT * FROM geofence_registrations ORDER BY registered_at DESC")
    suspend fun getGeofenceRegistrationsOnce(): List<GeofenceRegistrationEntity>

    @Query("DELETE FROM geofence_registrations WHERE fence_id = :fenceId")
    suspend fun deleteGeofenceRegistration(fenceId: String)

    @Query("DELETE FROM reminder_deliveries")
    suspend fun deleteAllDeliveries()

    @Query("DELETE FROM reminder_visits")
    suspend fun deleteAllVisits()

    @Query("DELETE FROM geofence_registrations")
    suspend fun deleteAllGeofences()
}

@Dao
interface MemoryAndSyncDao {
    @Query("SELECT * FROM habit_notes WHERE deleted_at IS NULL ORDER BY updated_at DESC")
    fun observeActiveHabitNotes(): Flow<List<HabitNoteEntity>>

    @Query("SELECT * FROM habit_notes WHERE deleted_at IS NULL ORDER BY updated_at DESC")
    suspend fun getActiveHabitNotesOnce(): List<HabitNoteEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHabitNote(note: HabitNoteEntity)

    @Query("UPDATE habit_notes SET deleted_at = :deletedAt, updated_at = :deletedAt, sync_dirty = 1 WHERE id = :noteId")
    suspend fun softDeleteHabitNote(noteId: String, deletedAt: Long)

    @Query("SELECT * FROM trigger_memory_logs WHERE deleted_at IS NULL ORDER BY triggered_at DESC LIMIT 50")
    fun observeRecentSpokenLogs(): Flow<List<TriggerMemoryLogEntity>>

    @Query("SELECT * FROM trigger_memory_logs WHERE deleted_at IS NULL ORDER BY triggered_at DESC LIMIT :limit")
    suspend fun getRecentSpokenLogsOnce(limit: Int): List<TriggerMemoryLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSpokenLog(log: TriggerMemoryLogEntity)

    @Query("DELETE FROM trigger_memory_logs WHERE triggered_at < :cutoffMs")
    suspend fun purgeSpokenLogsOlderThan(cutoffMs: Long)

    @Query("SELECT * FROM routine_events WHERE deleted_at IS NULL ORDER BY recorded_at DESC LIMIT 100")
    fun observeRoutineEvents(): Flow<List<RoutineEventEntity>>

    @Query("SELECT * FROM routine_events WHERE deleted_at IS NULL ORDER BY recorded_at DESC LIMIT :limit")
    suspend fun getRecentRoutineEventsOnce(limit: Int): List<RoutineEventEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRoutineEvent(event: RoutineEventEntity)

    @Query("SELECT * FROM sync_outbox WHERE status = 'PENDING' ORDER BY created_at ASC")
    fun observePendingOutbox(): Flow<List<SyncOutboxEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun enqueueOutbox(entry: SyncOutboxEntity)

    @Query("DELETE FROM habit_notes")
    suspend fun deleteAllHabitNotes()

    @Query("DELETE FROM trigger_memory_logs")
    suspend fun deleteAllSpokenLogs()

    @Query("DELETE FROM routine_events")
    suspend fun deleteAllRoutineEvents()

    @Query("DELETE FROM sync_outbox")
    suspend fun deleteAllOutbox()
}
