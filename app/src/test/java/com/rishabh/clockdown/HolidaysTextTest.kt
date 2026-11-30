package com.rishabh.clockdown

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class HolidaysTextTest {
    @Test
    fun daysAway() {
        val d = LocalDate.of(2026, 10, 12)
        assertEquals(listOf("Today", "Tomorrow", "in 8 days"), listOf(0L, 1L, 8L).map { daysAwayText(d, d.plusDays(it)) })
    }
}
