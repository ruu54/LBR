package com.lbr.app.data.local.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        PlaceEntity::class,
        PlaceTagEntity::class,
        PlaceTagCrossRef::class,
        TaskEntity::class,
        ChecklistItemEntity::class,
        TaskPlaceCrossRef::class,
        TaskTagCrossRef::class,
        TaskPlaceStateEntity::class,
        TtsAudioCacheEntity::class,
        ReminderVisitEntity::class,
        ReminderDeliveryEntity::class,
        TaskOccurrenceEntity::class,
        SyncOutboxEntity::class,
        GeofenceRegistrationEntity::class,
        TriggerMemoryLogEntity::class,
        RoutineEventEntity::class,
        HabitNoteEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class LbrDatabase : RoomDatabase() {
    abstract fun placeDao(): PlaceDao
    abstract fun taskDao(): TaskDao
    abstract fun visitAndDeliveryDao(): VisitAndDeliveryDao
    abstract fun memoryAndSyncDao(): MemoryAndSyncDao
}
