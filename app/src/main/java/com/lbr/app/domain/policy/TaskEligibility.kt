package com.lbr.app.domain.policy

import com.lbr.app.data.local.db.TaskEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Pure Kotlin evaluator determining whether a task is eligible to trigger right now.
 * Handles lifecycle status, SKIPPED_TODAY next-day auto-reset, snooze expiry,
 * optional active_date (YYYY-MM-DD), days-of-week bitmask (Mon=1 .. Sun=64),
 * and optional minute-of-day window.
 */
object TaskEligibility {

    fun todayIso(nowMs: Long = System.currentTimeMillis(), zoneId: ZoneId = ZoneId.systemDefault()): String {
        return Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate().toString()
    }

    fun isEligible(
        task: TaskEntity,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Boolean {
        val zoned = Instant.ofEpochMilli(nowMs).atZone(zoneId)
        val today = zoned.toLocalDate()

        // Status & SKIPPED_TODAY calendar-day rollover
        when (task.status) {
            "ACTIVE" -> Unit
            "SKIPPED_TODAY" -> {
                val skippedDate = Instant.ofEpochMilli(task.updatedAt).atZone(zoneId).toLocalDate()
                if (!today.isAfter(skippedDate)) return false
            }
            else -> return false
        }

        // Snooze window
        val snoozedUntil = task.snoozedUntil
        if (snoozedUntil != null && nowMs < snoozedUntil) return false

        // Optional active date (YYYY-MM-DD)
        val activeDateStr = task.activeDate?.takeIf { it.isNotBlank() }
        if (activeDateStr != null) {
            val activeDate = runCatching { LocalDate.parse(activeDateStr) }.getOrNull()
            if (activeDate != null && today.isBefore(activeDate)) return false
        }

        // Recurring day-of-week mask (Mon=bit 0 .. Sun=bit 6)
        if (task.isRecurring || task.daysOfWeekMask != 127) {
            val dayBit = 1 shl (today.dayOfWeek.value - 1)
            if ((task.daysOfWeekMask and dayBit) == 0) return false
        }

        // Optional time-of-day window (minute of day 0..1439)
        val startMin = task.windowStartMin
        val endMin = task.windowEndMin
        if (startMin != null && endMin != null) {
            val nowMin = zoned.hour * 60 + zoned.minute
            val inWindow = if (startMin <= endMin) {
                nowMin in startMin..endMin
            } else {
                nowMin >= startMin || nowMin <= endMin
            }
            if (!inWindow) return false
        }

        return true
    }

    /**
     * Checks whether a task is scheduled for today (ignoring exact time window),
     * used for the adaptive proximity AND-gate.
     */
    fun isScheduledToday(
        task: TaskEntity,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Boolean {
        val zoned = Instant.ofEpochMilli(nowMs).atZone(zoneId)
        val today = zoned.toLocalDate()
        when (task.status) {
            "ACTIVE" -> Unit
            "SKIPPED_TODAY" -> {
                val skippedDate = Instant.ofEpochMilli(task.updatedAt).atZone(zoneId).toLocalDate()
                if (!today.isAfter(skippedDate)) return false
            }
            else -> return false
        }
        val activeDateStr = task.activeDate?.takeIf { it.isNotBlank() }
        if (activeDateStr != null) {
            val activeDate = runCatching { LocalDate.parse(activeDateStr) }.getOrNull()
            if (activeDate != null && today.isBefore(activeDate)) return false
        }
        if (task.isRecurring || task.daysOfWeekMask != 127) {
            val dayBit = 1 shl (today.dayOfWeek.value - 1)
            if ((task.daysOfWeekMask and dayBit) == 0) return false
        }
        return true
    }
}
