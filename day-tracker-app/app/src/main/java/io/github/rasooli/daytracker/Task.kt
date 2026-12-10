package io.github.rasooli.daytracker

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

enum class TaskState { UPCOMING, ACTIVE, FINISHED }

const val ALL_WEEKDAYS = 0b1111111

data class Task(
    val id: Int,
    var name: String,
    var startDay: Long,              // LocalDate.toEpochDay()
    var days: Int,                   // 0 = no end date (repeats forever)
    val done: MutableSet<Long> = mutableSetOf(),
    var weekdays: Int = ALL_WEEKDAYS, // bit 0 = Monday … bit 6 = Sunday
    var timeMin: Int = -1            // reminder time as minutes after midnight, -1 = none
) {
    val hasTime: Boolean get() = timeMin >= 0

    val forever: Boolean get() = days <= 0
    val endDay: Long get() = if (forever) Long.MAX_VALUE else startDay + days - 1

    fun state(today: Long = Store.today()): TaskState = when {
        today < startDay -> TaskState.UPCOMING
        today > endDay -> TaskState.FINISHED
        else -> TaskState.ACTIVE
    }

    fun onWeekday(day: Long): Boolean {
        val dow = LocalDate.ofEpochDay(day).dayOfWeek.value - 1
        return weekdays and (1 shl dow) != 0
    }

    /** True when the task is running and today is one of its chosen weekdays. */
    fun isDueToday(today: Long = Store.today()) = state(today) == TaskState.ACTIVE && onWeekday(today)

    fun dayNumber(today: Long = Store.today()): Int = (today - startDay + 1).toInt()
    fun isDoneToday(today: Long = Store.today()): Boolean = today in done
    fun daysLeft(today: Long = Store.today()): Int =
        if (forever) 0 else (endDay - today).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
    fun doneCount(): Int = done.count { it in startDay..endDay && onWeekday(it) }

    /**
     * Number of chosen weekdays between start and [upTo] (inclusive).
     * For a task with no end date the default counts up to today, never to "forever".
     */
    fun scheduledCount(upTo: Long = if (forever) Store.today() else endDay): Int {
        val last = minOf(upTo, endDay)
        if (last < startDay) return 0
        val total = (last - startDay + 1).toInt()
        val fullWeeks = total / 7
        var count = fullWeeks * Integer.bitCount(weekdays)
        var d = startDay + fullWeeks * 7L
        while (d <= last) { if (onWeekday(d)) count++; d++ }
        return count
    }

    fun nextDueDay(from: Long): Long? {
        if (weekdays == 0) return null
        var d = maxOf(from, startDay)
        repeat(8) { if (d > endDay) return null; if (onWeekday(d)) return d; d++ }
        return null
    }

    fun weekdayLabel(): String = when (weekdays) {
        ALL_WEEKDAYS -> "Every day"
        0b0011111 -> "Weekdays"
        0b1100000 -> "Weekends"
        else -> DayOfWeek.values().filter { weekdays and (1 shl (it.value - 1)) != 0 }
            .joinToString(", ") { it.getDisplayName(TextStyle.SHORT, Locale.getDefault()) }
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("name", name); put("start", startDay); put("days", days)
        put("weekdays", weekdays)
        put("time", timeMin)
        put("done", JSONArray(done.sorted()))
    }

    companion object {
        fun fromJson(o: JSONObject): Task {
            val arr = o.optJSONArray("done") ?: JSONArray()
            val set = mutableSetOf<Long>()
            for (i in 0 until arr.length()) set.add(arr.getLong(i))
            return Task(o.getInt("id"), o.getString("name"), o.getLong("start"), o.getInt("days"), set,
                o.optInt("weekdays", ALL_WEEKDAYS), o.optInt("time", -1))
        }
    }
}

object Store {
    private const val PREFS = "day_tracker"
    private const val KEY_TASKS = "tasks"
    private const val KEY_NEXT_ID = "next_id"

    fun today(): Long = LocalDate.now().toEpochDay()

    private val shortFmt = DateTimeFormatter.ofPattern("EEE, MMM d")
    private val longFmt = DateTimeFormatter.ofPattern("EEE, MMM d, yyyy")
    fun shortDate(day: Long): String = LocalDate.ofEpochDay(day).format(shortFmt)
    fun longDate(day: Long): String = LocalDate.ofEpochDay(day).format(longFmt)
    fun time(ctx: Context, min: Int): String {
        val t = java.time.LocalTime.of(min / 60, min % 60)
        val pattern = if (android.text.format.DateFormat.is24HourFormat(ctx)) "HH:mm" else "h:mm a"
        return t.format(DateTimeFormatter.ofPattern(pattern))
    }

    fun load(ctx: Context): MutableList<Task> {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_TASKS, "[]")
        val arr = try { JSONArray(raw) } catch (e: Exception) { JSONArray() }
        return (0 until arr.length()).map { Task.fromJson(arr.getJSONObject(it)) }.toMutableList()
    }

    fun save(ctx: Context, tasks: List<Task>) {
        val arr = JSONArray()
        tasks.forEach { arr.put(it.toJson()) }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_TASKS, arr.toString()).apply()
    }

    fun newId(ctx: Context): Int {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val id = p.getInt(KEY_NEXT_ID, 1)
        p.edit().putInt(KEY_NEXT_ID, id + 1).apply()
        return id
    }

    /** Display order: due today (not done first), then not today, upcoming, finished. */
    fun sorted(tasks: List<Task>): List<Task> {
        val t = today()
        return tasks.sortedWith(compareBy<Task>({
            when {
                it.isDueToday(t) -> 1
                it.state(t) == TaskState.ACTIVE -> 2
                it.state(t) == TaskState.UPCOMING -> 3
                else -> 4
            }
        }, { it.startDay }, { it.id }))
    }

    fun toggleToday(ctx: Context, id: Int) {
        val tasks = load(ctx)
        val task = tasks.firstOrNull { it.id == id } ?: return
        val t = today()
        if (!task.isDueToday(t)) return
        if (!task.done.remove(t)) task.done.add(t)
        save(ctx, tasks)
    }
}
