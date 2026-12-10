package io.github.rasooli.daytracker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class TaskTest {
    private val mon = LocalDate.of(2026, 12, 7).toEpochDay()   // a Monday

    @Test(timeout = 2000)
    fun foreverTaskCountsFinishQuickly() {
        val t = Task(1, "Water", mon, 0)
        assertTrue(t.forever)
        assertEquals(10, t.scheduledCount(mon + 9))
        assertTrue(t.scheduledCount() >= 0)        // default: up to today, must not hang
        assertEquals(0, t.daysLeft(mon + 3))
        assertTrue(t.isDueToday(mon + 1000))
    }

    @Test(timeout = 2000)
    fun foreverTaskMarkDone() {
        val t = Task(1, "Water", mon, 0)
        t.done.add(mon + 2)
        assertTrue(t.isDoneToday(mon + 2))
        assertFalse(t.isDoneToday(mon + 3))
        assertEquals(1, t.doneCount())
    }

    @Test
    fun fixedLengthTask() {
        val t = Task(2, "Gym", mon, 30)
        assertEquals(mon + 29, t.endDay)
        assertEquals(30, t.scheduledCount())
        assertEquals(3, t.scheduledCount(mon + 2))
        assertEquals(27, t.daysLeft(mon + 2))
        assertEquals(TaskState.FINISHED, t.state(mon + 30))
        assertEquals(TaskState.UPCOMING, t.state(mon - 1))
    }

    @Test(timeout = 2000)
    fun weekdaysOnly() {
        val monWedFri = 0b0010101
        val t = Task(3, "Run", mon, 30, weekdays = monWedFri)
        assertTrue(t.isDueToday(mon))          // Monday
        assertFalse(t.isDueToday(mon + 1))     // Tuesday
        assertEquals(13, t.scheduledCount())   // 30 days from a Monday
        assertEquals(mon + 2, t.nextDueDay(mon + 1))
        assertEquals("Mon, Wed, Fri", t.weekdayLabel())
        val forever = Task(4, "Run", mon, 0, weekdays = monWedFri)
        assertEquals(3, forever.scheduledCount(mon + 6))
    }
}
