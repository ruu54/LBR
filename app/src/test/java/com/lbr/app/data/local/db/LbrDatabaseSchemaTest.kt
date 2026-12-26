package com.lbr.app.data.local.db

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LbrDatabaseSchemaTest {

    @Test
    fun exportedSchemaV1_containsAll17TablesCompositeKeysAndSyncColumns() {
        val candidates = listOf(
            File("schemas/com.lbr.app.data.local.db.LbrDatabase/1.json"),
            File("app/schemas/com.lbr.app.data.local.db.LbrDatabase/1.json")
        )
        val schemaFile = candidates.firstOrNull { it.exists() }
            ?: error("Exported Room schema 1.json not found in ${candidates.map { it.absolutePath }}")

        val root = Json.parseToJsonElement(schemaFile.readText()).jsonObject
        val entities = root["database"]!!.jsonObject["entities"]!!.jsonArray
        val byTable = entities.associate { el ->
            val obj = el.jsonObject
            obj["tableName"]!!.jsonPrimitive.content to obj
        }

        val expectedTables = setOf(
            "places",
            "place_tags",
            "place_tag_cross_ref",
            "tasks",
            "checklist_items",
            "task_place_cross_ref",
            "task_tag_cross_ref",
            "task_place_state",
            "tts_audio_cache",
            "reminder_visits",
            "reminder_deliveries",
            "task_occurrences",
            "sync_outbox",
            "geofence_registrations",
            "trigger_memory_logs",
            "routine_events",
            "habit_notes"
        )
        assertEquals(17, byTable.size)
        assertEquals(expectedTables, byTable.keys)

        // Composite PK on tts_audio_cache prevents multi-place clip collisions
        val cachePk = byTable["tts_audio_cache"]!!["primaryKey"]!!.jsonObject["columnNames"]!!.jsonArray
            .map { it.jsonPrimitive.content }
        assertEquals(listOf("task_id", "place_id_key", "trigger_type"), cachePk)

        // Composite PK on task_place_state enables per-place disarm guard
        val statePk = byTable["task_place_state"]!!["primaryKey"]!!.jsonObject["columnNames"]!!.jsonArray
            .map { it.jsonPrimitive.content }
        assertEquals(listOf("task_id", "place_id"), statePk)

        // Sync-ready columns on habit_notes for future Firebase Memory Hub
        val habitCols = byTable["habit_notes"]!!["fields"]!!.jsonArray
            .map { it.jsonObject["columnName"]!!.jsonPrimitive.content }
            .toSet()
        assertTrue(habitCols.containsAll(setOf("memory_type", "source_app", "updated_at", "deleted_at", "sync_dirty")))
    }
}
