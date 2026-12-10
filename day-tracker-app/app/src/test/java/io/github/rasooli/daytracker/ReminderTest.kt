package io.github.rasooli.daytracker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

class ReminderTest {
    private val zone = ZoneOffset.UTC
    private val mon = LocalDate.of(2026, 12, 7).toEpochDay()
    private fun at(day: Long, h: Int, m: Int) =
        LocalDateTime.of(LocalDate.ofEpochDay(day), java.time.LocalTime.of(h, m)).toInstant(zone).toEpochMilli()

    @Test
    fun fourAlertsBeforeAndAtTime() {
        val t = Task(1, "Gym", mon, 0, timeMin = 18 * 60)
        val e = Reminders.events(listOf(t), listOf(mon), zone)
        assertEquals(listOf(at(mon, 16, 0), at(mon, 17, 0), at(mon, 17, 30), at(mon, 18, 0)), e.map { it.atMillis })
        assertEquals(listOf(120, 60, 30, 0), e.map { it.minutesBefore })
    }

    @Test
    fun noAlertsOnceDoneOrNoTime() {
        val done = Task(1, "Gym", mon, 0, timeMin = 18 * 60).apply { this.done.add(mon) }
        val noTime = Task(2, "Read", mon, 0)
        assertTrue(Reminders.events(listOf(done, noTime), listOf(mon), zone).isEmpty())
        // Tomorrow still reminds for the task done today.
        assertEquals(4, Reminders.events(listOf(done), listOf(mon + 1), zone).size)
    }

    @Test
    fun skipsDaysNotScheduled() {
        val monOnly = Task(1, "Run", mon, 0, weekdays = 0b0000001, timeMin = 7 * 60)
        assertEquals(4, Reminders.events(listOf(monOnly), listOf(mon), zone).size)
        assertTrue(Reminders.events(listOf(monOnly), listOf(mon + 1), zone).isEmpty())
    }

    @Test
    fun earlyMorningTimeStartsPreviousEvening() {
        val t = Task(1, "Pills", mon, 0, timeMin = 60)   // 1:00 AM
        val e = Reminders.events(listOf(t), listOf(mon + 1), zone)
        assertEquals(at(mon, 23, 0), e.first().atMillis)
    }
}
