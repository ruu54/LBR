package com.lbr.app.data.local.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

// 1. places
@Entity(tableName = "places")
data class PlaceEntity(
    @PrimaryKey val id: String,
    val name: String,
    val lat: Double,
    val lng: Double,
    val address: String = "",
    @ColumnInfo(name = "is_home_anchor") val isHomeAnchor: Boolean = false,
    @ColumnInfo(name = "is_work_anchor") val isWorkAnchor: Boolean = false,
    @ColumnInfo(name = "outer_radius_m") val outerRadiusM: Int = 500,
    @ColumnInfo(name = "inner_radius_m") val innerRadiusM: Int = 150,
    @ColumnInfo(name = "is_muted") val isMuted: Boolean = false,
    @ColumnInfo(name = "created_at") val createdAt: Long = System.currentTimeMillis()
)

// 2. place_tags
@Entity(
    tableName = "place_tags",
    indices = [Index(value = ["name"], unique = true)]
)
data class PlaceTagEntity(
    @PrimaryKey val id: String,
    val name: String,
    @ColumnInfo(name = "color_hex") val colorHex: String = "#8B5CF6"
)

// 3. place_tag_cross_ref
@Entity(
    tableName = "place_tag_cross_ref",
    primaryKeys = ["place_id", "tag_id"],
    foreignKeys = [
        ForeignKey(
            entity = PlaceEntity::class,
            parentColumns = ["id"],
            childColumns = ["place_id"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = PlaceTagEntity::class,
            parentColumns = ["id"],
            childColumns = ["tag_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("place_id"), Index("tag_id")]
)
data class PlaceTagCrossRef(
    @ColumnInfo(name = "place_id") val placeId: String,
    @ColumnInfo(name = "tag_id") val tagId: String
)

// 4. tasks
@Entity(
    tableName = "tasks",
    indices = [Index("status"), Index("active_date")]
)
data class TaskEntity(
    @PrimaryKey val id: String,
    val title: String,
    val notes: String = "",
    @ColumnInfo(name = "trigger_type") val triggerType: String = "ENTER",
    @ColumnInfo(name = "dwell_minutes") val dwellMinutes: Int = 0,
    @ColumnInfo(name = "is_recurring") val isRecurring: Boolean = false,
    @ColumnInfo(name = "active_date") val activeDate: String? = null,
    @ColumnInfo(name = "due_date") val dueDate: String? = null,
    @ColumnInfo(name = "due_time_note") val dueTimeNote: String? = null,
    @ColumnInfo(name = "window_start_min") val windowStartMin: Int? = null,
    @ColumnInfo(name = "window_end_min") val windowEndMin: Int? = null,
    @ColumnInfo(name = "days_of_week_mask") val daysOfWeekMask: Int = 127,
    val status: String = "ACTIVE",
    @ColumnInfo(name = "snoozed_until") val snoozedUntil: Long? = null,
    @ColumnInfo(name = "intensity_override") val intensityOverride: String? = null,
    @ColumnInfo(name = "cooldown_minutes") val cooldownMinutes: Int = 30,
    @ColumnInfo(name = "pass_count") val passCount: Int = 0,
    @ColumnInfo(name = "snooze_count") val snoozeCount: Int = 0,
    @ColumnInfo(name = "carryover_count") val carryoverCount: Int = 0,
    @ColumnInfo(name = "parent_task_id") val parentTaskId: String? = null,
    @ColumnInfo(name = "google_task_id") val googleTaskId: String? = null,
    @ColumnInfo(name = "speaker_override") val speakerOverride: Boolean? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "updated_at") val updatedAt: Long = System.currentTimeMillis()
)

// 5. checklist_items
@Entity(
    tableName = "checklist_items",
    foreignKeys = [
        ForeignKey(
            entity = TaskEntity::class,
            parentColumns = ["id"],
            childColumns = ["task_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("task_id")]
)
data class ChecklistItemEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "task_id") val taskId: String,
    val text: String,
    @ColumnInfo(name = "is_checked") val isChecked: Boolean = false,
    @ColumnInfo(name = "sort_order") val sortOrder: Int = 0
)

// 6. task_place_cross_ref
@Entity(
    tableName = "task_place_cross_ref",
    primaryKeys = ["task_id", "place_id"],
    foreignKeys = [
        ForeignKey(
            entity = TaskEntity::class,
            parentColumns = ["id"],
            childColumns = ["task_id"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = PlaceEntity::class,
            parentColumns = ["id"],
            childColumns = ["place_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("task_id"), Index("place_id")]
)
data class TaskPlaceCrossRef(
    @ColumnInfo(name = "task_id") val taskId: String,
    @ColumnInfo(name = "place_id") val placeId: String
)

// 7. task_tag_cross_ref
@Entity(
    tableName = "task_tag_cross_ref",
    primaryKeys = ["task_id", "tag_id"],
    foreignKeys = [
        ForeignKey(
            entity = TaskEntity::class,
            parentColumns = ["id"],
            childColumns = ["task_id"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = PlaceTagEntity::class,
            parentColumns = ["id"],
            childColumns = ["tag_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("task_id"), Index("tag_id")]
)
data class TaskTagCrossRef(
    @ColumnInfo(name = "task_id") val taskId: String,
    @ColumnInfo(name = "tag_id") val tagId: String
)

// 8. task_place_state (per-place disarm guard)
@Entity(
    tableName = "task_place_state",
    primaryKeys = ["task_id", "place_id"],
    foreignKeys = [
        ForeignKey(
            entity = TaskEntity::class,
            parentColumns = ["id"],
            childColumns = ["task_id"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = PlaceEntity::class,
            parentColumns = ["id"],
            childColumns = ["place_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("task_id"), Index("place_id")]
)
data class TaskPlaceStateEntity(
    @ColumnInfo(name = "task_id") val taskId: String,
    @ColumnInfo(name = "place_id") val placeId: String,
    @ColumnInfo(name = "arm_state") val armState: String = "ARMED",
    @ColumnInfo(name = "last_triggered_at") val lastTriggeredAt: Long? = null,
    @ColumnInfo(name = "last_exited_at") val lastExitedAt: Long? = null
)

// 9. tts_audio_cache (composite PK fixes multi-place audio collision)
@Entity(
    tableName = "tts_audio_cache",
    primaryKeys = ["task_id", "place_id_key", "trigger_type"],
    foreignKeys = [
        ForeignKey(
            entity = TaskEntity::class,
            parentColumns = ["id"],
            childColumns = ["task_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("task_id"), Index("place_id_key")]
)
data class TtsAudioCacheEntity(
    @ColumnInfo(name = "task_id") val taskId: String,
    @ColumnInfo(name = "place_id_key") val placeIdKey: String,
    @ColumnInfo(name = "trigger_type") val triggerType: String,
    @ColumnInfo(name = "content_hash") val contentHash: String,
    @ColumnInfo(name = "file_path") val filePath: String,
    @ColumnInfo(name = "spoken_summary_text") val spokenSummaryText: String = "",
    @ColumnInfo(name = "provider_tier") val providerTier: String = "GEMINI_AI",
    @ColumnInfo(name = "generated_at") val generatedAt: Long = System.currentTimeMillis()
)

// 10. reminder_visits (persisted state machine surviving process death)
@Entity(
    tableName = "reminder_visits",
    foreignKeys = [
        ForeignKey(
            entity = TaskEntity::class,
            parentColumns = ["id"],
            childColumns = ["task_id"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = PlaceEntity::class,
            parentColumns = ["id"],
            childColumns = ["place_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("task_id"), Index("place_id"), Index("state")]
)
data class ReminderVisitEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "task_id") val taskId: String,
    @ColumnInfo(name = "place_id") val placeId: String,
    val state: String = "IDLE",
    @ColumnInfo(name = "outer_entered_at") val outerEnteredAt: Long? = null,
    @ColumnInfo(name = "inner_entered_at") val innerEnteredAt: Long? = null,
    @ColumnInfo(name = "exited_at") val exitedAt: Long? = null,
    val acknowledged: Boolean = false,
    @ColumnInfo(name = "effective_outer_m") val effectiveOuterM: Int = 500
)

// 11. reminder_deliveries (powers Reminder Health delivery history)
@Entity(
    tableName = "reminder_deliveries",
    foreignKeys = [
        ForeignKey(
            entity = ReminderVisitEntity::class,
            parentColumns = ["id"],
            childColumns = ["visit_id"],
            onDelete = ForeignKey.SET_NULL
        ),
        ForeignKey(
            entity = TaskEntity::class,
            parentColumns = ["id"],
            childColumns = ["task_id"],
            onDelete = ForeignKey.SET_NULL
        ),
        ForeignKey(
            entity = PlaceEntity::class,
            parentColumns = ["id"],
            childColumns = ["place_id"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [Index("visit_id"), Index("task_id"), Index("place_id"), Index("delivered_at")]
)
data class ReminderDeliveryEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "visit_id") val visitId: String? = null,
    @ColumnInfo(name = "task_id") val taskId: String? = null,
    @ColumnInfo(name = "place_id") val placeId: String? = null,
    val channel: String,
    val outcome: String,
    @ColumnInfo(name = "failure_reason") val failureReason: String? = null,
    @ColumnInfo(name = "latency_ms") val latencyMs: Long? = null,
    @ColumnInfo(name = "provider_tier") val providerTier: String? = null,
    @ColumnInfo(name = "delivered_at") val deliveredAt: Long = System.currentTimeMillis()
)

// 12. task_occurrences (preserves recurring completion history)
@Entity(
    tableName = "task_occurrences",
    foreignKeys = [
        ForeignKey(
            entity = TaskEntity::class,
            parentColumns = ["id"],
            childColumns = ["task_id"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = PlaceEntity::class,
            parentColumns = ["id"],
            childColumns = ["place_id"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [Index("task_id"), Index("place_id"), Index("completed_at")]
)
data class TaskOccurrenceEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "task_id") val taskId: String,
    @ColumnInfo(name = "place_id") val placeId: String? = null,
    val outcome: String,
    @ColumnInfo(name = "checked_items_json") val checkedItemsJson: String = "[]",
    @ColumnInfo(name = "unchecked_items_json") val uncheckedItemsJson: String = "[]",
    @ColumnInfo(name = "completed_at") val completedAt: Long = System.currentTimeMillis()
)

// 13. sync_outbox (offline queue for Google Tasks & future Firebase Memory Hub)
@Entity(
    tableName = "sync_outbox",
    indices = [Index("status"), Index("entity_type")]
)
data class SyncOutboxEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "entity_type") val entityType: String,
    @ColumnInfo(name = "entity_id") val entityId: String,
    @ColumnInfo(name = "op_type") val opType: String,
    @ColumnInfo(name = "payload_json") val payloadJson: String,
    val status: String = "PENDING",
    @ColumnInfo(name = "retry_count") val retryCount: Int = 0,
    @ColumnInfo(name = "next_retry_at") val nextRetryAt: Long = 0L,
    @ColumnInfo(name = "last_error") val lastError: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long = System.currentTimeMillis()
)

// 14. geofence_registrations (tracks active OS geofences & failures)
@Entity(
    tableName = "geofence_registrations",
    foreignKeys = [
        ForeignKey(
            entity = PlaceEntity::class,
            parentColumns = ["id"],
            childColumns = ["place_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("place_id"), Index("reg_status")]
)
data class GeofenceRegistrationEntity(
    @PrimaryKey @ColumnInfo(name = "fence_id") val fenceId: String,
    @ColumnInfo(name = "place_id") val placeId: String,
    @ColumnInfo(name = "ring_type") val ringType: String,
    @ColumnInfo(name = "radius_m") val radiusM: Int,
    @ColumnInfo(name = "reg_status") val regStatus: String = "PENDING",
    @ColumnInfo(name = "error_message") val errorMessage: String? = null,
    @ColumnInfo(name = "registered_at") val registeredAt: Long = System.currentTimeMillis()
)

// 15. trigger_memory_logs (sync-ready for future Firebase Memory Hub)
@Entity(
    tableName = "trigger_memory_logs",
    foreignKeys = [
        ForeignKey(
            entity = TaskEntity::class,
            parentColumns = ["id"],
            childColumns = ["task_id"],
            onDelete = ForeignKey.SET_NULL
        ),
        ForeignKey(
            entity = PlaceEntity::class,
            parentColumns = ["id"],
            childColumns = ["place_id"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [Index("task_id"), Index("place_id"), Index("triggered_at"), Index("sync_dirty")]
)
data class TriggerMemoryLogEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "task_id") val taskId: String? = null,
    @ColumnInfo(name = "place_id") val placeId: String? = null,
    @ColumnInfo(name = "event_type") val eventType: String,
    @ColumnInfo(name = "spoken_text") val spokenText: String,
    @ColumnInfo(name = "style_used") val styleUsed: String = "",
    @ColumnInfo(name = "triggered_at") val triggeredAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "source_app") val sourceApp: String = "lbr_android",
    @ColumnInfo(name = "updated_at") val updatedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null,
    @ColumnInfo(name = "sync_dirty") val syncDirty: Boolean = true
)

// 16. routine_events (sync-ready for future Firebase Memory Hub)
@Entity(
    tableName = "routine_events",
    indices = [Index("recorded_at"), Index("sync_dirty")]
)
data class RoutineEventEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "anchor_type") val anchorType: String,
    val transition: String,
    @ColumnInfo(name = "day_of_week") val dayOfWeek: Int,
    @ColumnInfo(name = "minute_of_day") val minuteOfDay: Int,
    @ColumnInfo(name = "recorded_at") val recordedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "source_app") val sourceApp: String = "lbr_android",
    @ColumnInfo(name = "updated_at") val updatedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null,
    @ColumnInfo(name = "sync_dirty") val syncDirty: Boolean = true
)

// 17. habit_notes (sync-ready for future unified Firebase Memory Hub)
@Entity(
    tableName = "habit_notes",
    indices = [Index("memory_type"), Index("deleted_at"), Index("sync_dirty")]
)
data class HabitNoteEntity(
    @PrimaryKey val id: String,
    val content: String,
    val source: String = "USER",
    @ColumnInfo(name = "memory_type") val memoryType: String = "FACT",
    @ColumnInfo(name = "source_app") val sourceApp: String = "lbr_android",
    @ColumnInfo(name = "created_at") val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "updated_at") val updatedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null,
    @ColumnInfo(name = "sync_dirty") val syncDirty: Boolean = true
)
