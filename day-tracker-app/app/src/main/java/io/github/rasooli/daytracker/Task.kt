package io.github.rasooli.daytracker

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter

enum class TaskState { UPCOMING, ACTIVE, FINISHED }

data class Task(
    val id: Int,
    var name: String,
    var startDay: Long,          // LocalDate.toEpochDay()
    var days: Int,
    val done: MutableSet<Long> = mutableSetOf()
) {
    val endDay: Long get() = startDay + days - 1

    fun state(today: Long = Store.today()): TaskState = when {
        today < startDay -> TaskState.UPCOMING
        today > endDay -> TaskState.FINISHED
        else -> TaskState.ACTIVE
    }

    fun dayNumber(today: Long = Store.today()): Int = (today - startDay + 1).toInt()
    fun isDoneToday(today: Long = Store.today()): Boolean = today in done
    fun doneCount(): Int = done.count { it in startDay..endDay }
    fun daysLeft(today: Long = Store.today()): Int = (endDay - today).toInt().coerceAtLeast(0)

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("name", name); put("start", startDay); put("days", days)
        put("done", JSONArray(done.sorted()))
    }

    companion object {
        fun fromJson(o: JSONObject): Task {
            val arr = o.optJSONArray("done") ?: JSONArray()
            val set = mutableSetOf<Long>()
            for (i in 0 until arr.length()) set.add(arr.getLong(i))
            return Task(o.getInt("id"), o.getString("name"), o.getLong("start"), o.getInt("days"), set)
        }
    }
}

object Store {
    private const val PREFS = "day_tracker"
    private const val KEY_TASKS = "tasks"
    private const val KEY_NEXT_ID = "next_id"

    fun today(): Long = LocalDate.now().toEpochDay()

    private val shortFmt = DateTimeFormatter.ofPattern("MMM d")
    private val longFmt = DateTimeFormatter.ofPattern("EEE, MMM d, yyyy")
    fun shortDate(day: Long): String = LocalDate.ofEpochDay(day).format(shortFmt)
    fun longDate(day: Long): String = LocalDate.ofEpochDay(day).format(longFmt)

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

    /** Tasks in display order: active first, then upcoming, then finished. */
    fun sorted(tasks: List<Task>): List<Task> {
        val t = today()
        return tasks.sortedWith(compareBy<Task>({ it.state(t).let { s -> when (s) {
            TaskState.ACTIVE -> 0; TaskState.UPCOMING -> 1; TaskState.FINISHED -> 2 } } }, { it.startDay }, { it.id }))
    }

    fun toggleToday(ctx: Context, id: Int) {
        val tasks = load(ctx)
        val task = tasks.firstOrNull { it.id == id } ?: return
        val t = today()
        if (task.state(t) != TaskState.ACTIVE) return
        if (!task.done.remove(t)) task.done.add(t)
        save(ctx, tasks)
    }
}
