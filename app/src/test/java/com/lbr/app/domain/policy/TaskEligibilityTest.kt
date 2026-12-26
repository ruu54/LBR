package com.lbr.app.domain.policy

import com.lbr.app.data.local.db.TaskEntity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class TaskEligibilityTest {

    private val zone = ZoneId.of("Asia/Jakarta")

    private fun millis(year: Int, month: Int, day: Int, hour: Int = 10, minute: Int = 0): Long {
        return LocalDateTime.of(year, month, day, hour, minute).atZone(zone).toInstant().toEpochMilli()
    }

    @Test
    fun skippedToday_autoResetsNextCalendarDay() {
        val dec26 = millis(2026, 12, 26, 9, 0)
        val dec26Evening = millis(2026, 12, 26, 20, 0)
        val dec27Morning = millis(2026, 12, 27, 7, 0)

        val task = TaskEntity(id = "t1", title = "Buy milk", status = "SKIPPED_TODAY", updatedAt = dec26)
        assertFalse(TaskEligibility.isEligible(task, dec26Evening, zone))
        assertTrue(TaskEligibility.isEligible(task, dec27Morning, zone))
    }

    @Test
    fun activeDateAndSnooze_gateEligibility() {
        val now = millis(2026, 12, 26, 10, 0)
        val futureTask = TaskEntity(id = "t2", title = "Parcel", activeDate = "2026-12-28")
        assertFalse(TaskEligibility.isEligible(futureTask, now, zone))
        assertTrue(TaskEligibility.isEligible(futureTask, millis(2026, 12, 28, 10, 0), zone))

        val snoozed = TaskEntity(id = "t3", title = "Coffee", snoozedUntil = now + 60_000L)
        assertFalse(TaskEligibility.isEligible(snoozed, now, zone))
        assertTrue(TaskEligibility.isEligible(snoozed, now + 120_000L, zone))
    }

    @Test
    fun daysOfWeekMaskAndTimeWindow_filterProperly() {
        // 2026-12-26 is Saturday (dayOfWeek = 6, bit = 32)
        val sat10 = millis(2026, 12, 26, 10, 0)
        val sat22 = millis(2026, 12, 26, 22, 0)

        val weekdayOnly = TaskEntity(id = "t4", title = "Office", isRecurring = true, daysOfWeekMask = 31)
        assertFalse(TaskEligibility.isEligible(weekdayOnly, sat10, zone))

        val satWindow = TaskEntity(
            id = "t5",
            title = "Market",
            isRecurring = true,
            daysOfWeekMask = 32,
            windowStartMin = 8 * 60,
            windowEndMin = 18 * 60
        )
        assertTrue(TaskEligibility.isEligible(satWindow, sat10, zone))
        assertFalse(TaskEligibility.isEligible(satWindow, sat22, zone))
    }
}
