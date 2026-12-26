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
}

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks ORDER BY updated_at DESC")
    fun observeAllTasks(): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE status = :status ORDER BY updated_at DESC")
    fun observeTasksByStatus(status: String): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE is_recurring = 1 AND status != 'ARCHIVED' ORDER BY updated_at DESC")
    fun observeRecurringTasks(): Flow<List<TaskEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTask(task: TaskEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChecklistItems(items: List<ChecklistItemEntity>)

    @Query("SELECT * FROM checklist_items WHERE task_id = :taskId ORDER BY sort_order ASC")
    suspend fun getChecklistForTask(taskId: String): List<ChecklistItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTaskPlaceState(state: TaskPlaceStateEntity)

    @Query("SELECT * FROM task_place_state WHERE task_id = :taskId AND place_id = :placeId")
    suspend fun getTaskPlaceState(taskId: String, placeId: String): TaskPlaceStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAudioCache(entry: TtsAudioCacheEntity)

    @Query("SELECT * FROM tts_audio_cache WHERE task_id = :taskId AND place_id_key = :placeIdKey AND trigger_type = :triggerType")
    suspend fun getAudioCache(taskId: String, placeIdKey: String, triggerType: String): TtsAudioCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOccurrence(occurrence: TaskOccurrenceEntity)

    @Query("DELETE FROM tasks")
    suspend fun deleteAll()
}

@Dao
interface VisitAndDeliveryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVisit(visit: ReminderVisitEntity)

    @Query("SELECT * FROM reminder_visits WHERE state != 'EXITED' AND state != 'IDLE'")
    fun observeActiveVisits(): Flow<List<ReminderVisitEntity>>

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

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHabitNote(note: HabitNoteEntity)

    @Query("UPDATE habit_notes SET deleted_at = :deletedAt, updated_at = :deletedAt, sync_dirty = 1 WHERE id = :noteId")
    suspend fun softDeleteHabitNote(noteId: String, deletedAt: Long)

    @Query("SELECT * FROM trigger_memory_logs WHERE deleted_at IS NULL ORDER BY triggered_at DESC LIMIT 50")
    fun observeRecentSpokenLogs(): Flow<List<TriggerMemoryLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSpokenLog(log: TriggerMemoryLogEntity)

    @Query("DELETE FROM trigger_memory_logs WHERE triggered_at < :cutoffMs")
    suspend fun purgeSpokenLogsOlderThan(cutoffMs: Long)

    @Query("SELECT * FROM routine_events WHERE deleted_at IS NULL ORDER BY recorded_at DESC LIMIT 100")
    fun observeRoutineEvents(): Flow<List<RoutineEventEntity>>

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
