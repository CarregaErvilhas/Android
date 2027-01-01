package com.ocarroeletrico.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateScheduleTest {
    private val hour = UpdateSchedule.HOUR_MS
    private val installed = 1_000_000_000_000L

    @Test
    fun first48HoursCheckEvery8Hours() {
        val s = UpdateSchedule(installed)
        assertEquals(8 * hour, s.intervalMs(installed))
        assertEquals(8 * hour, s.intervalMs(installed + 47 * hour))
        assertTrue(s.isDue(installed, installed + 8 * hour))
        assertFalse(s.isDue(installed, installed + 7 * hour))
    }

    @Test
    fun thenEvery24HoursUntilDay5() {
        val s = UpdateSchedule(installed)
        val day2 = installed + 48 * hour
        assertEquals(24 * hour, s.intervalMs(day2))
        assertEquals(24 * hour, s.intervalMs(installed + 4 * 24 * hour + 23 * hour))
        assertFalse(s.isDue(day2, day2 + 23 * hour))
        assertTrue(s.isDue(day2, day2 + 24 * hour))
    }

    @Test
    fun capIsSevenDaysNeverThirty() {
        val s = UpdateSchedule(installed)
        val day5 = installed + 5 * 24 * hour
        assertEquals(7 * 24 * hour, s.intervalMs(day5))
        assertEquals(7 * 24 * hour, s.intervalMs(installed + 200 * 24 * hour))
        assertFalse(s.isDue(day5, day5 + 6 * 24 * hour))
        assertTrue(s.isDue(day5, day5 + 7 * 24 * hour))
    }

    @Test
    fun neverCheckedOrClockWentBackIsDue() {
        val s = UpdateSchedule(installed)
        assertTrue(s.isDue(null, installed))
        assertTrue(s.isDue(0L, installed))
        assertTrue(s.isDue(installed + 1000, installed))
        assertEquals(installed + 8 * hour, s.nextCheckAt(installed, installed))
        assertEquals(installed + 16 * hour, s.nextCheckAt(installed + 8 * hour, installed + 9 * hour))
    }
}
