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

    @Test
    fun nextCheckAtIsAlwaysDueEvenWhenTheIntervalGrows() {
        val s = UpdateSchedule(installed)
        // Checked at 47 h (still the 8 h window): last + 8 h is 55 h, but at 55 h the 24 h interval
        // applies, so the next due time is 47 h + 24 h = 71 h.
        val last = installed + 47 * hour
        assertEquals(installed + 71 * hour, s.nextCheckAt(last, last))
        assertTrue(s.isDue(last, s.nextCheckAt(last, last)))
        // And the day-5 boundary: checked at day 4 + 20 h, the 24 h interval ends at day 5 + 20 h,
        // where the 7-day interval applies, so the next due time is day 4 + 20 h + 7 days.
        val late = installed + 4 * 24 * hour + 20 * hour
        val next = s.nextCheckAt(late, late)
        assertTrue(s.isDue(late, next))
        assertFalse(s.isDue(late, next - 1))
    }
}
