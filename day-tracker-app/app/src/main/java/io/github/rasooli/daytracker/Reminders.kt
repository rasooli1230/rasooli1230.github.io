package io.github.rasooli.daytracker

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import java.time.LocalDate
import java.time.ZoneId

/** One reminder alert: [task] needs doing on [day]; fires at [atMillis], [minutesBefore] minutes before its time. */
data class ReminderEvent(val task: Task, val day: Long, val minutesBefore: Int, val atMillis: Long)

object Reminders {
    /** Alerts 2 h, 1 h and 30 min before the task's time, then once at the time itself. */
    val OFFSETS = listOf(120, 60, 30, 0)

    private const val CHANNEL = "task_reminders"
    private const val ID_BASE = 500_000
    private const val PREFS = "reminders"
    private const val KEY_LAST = "last_check"
    private const val LOOKBACK_MS = 15 * 60_000L

    fun notificationId(task: Task) = ID_BASE + task.id
    fun isReminderId(id: Int) = id >= ID_BASE

    /** Every alert for [days] whose task is due that day and not yet done. Pure, so it is unit-tested. */
    fun events(tasks: List<Task>, days: List<Long>, zone: ZoneId): List<ReminderEvent> =
        days.flatMap { day ->
            tasks.filter { it.hasTime && it.isDueToday(day) && day !in it.done }.flatMap { task ->
                val start = LocalDate.ofEpochDay(day).atStartOfDay()
                OFFSETS.map { off ->
                    val at = start.plusMinutes((task.timeMin - off).toLong()).atZone(zone).toInstant().toEpochMilli()
                    ReminderEvent(task, day, off, at)
                }
            }
        }.sortedBy { it.atMillis }

    private fun upcoming(ctx: Context): List<ReminderEvent> {
        val today = Store.today()
        return events(Store.load(ctx), listOf(today, today + 1), ZoneId.systemDefault())
    }

    private fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            val ch = NotificationChannel(CHANNEL, ctx.getString(R.string.reminder_channel), NotificationManager.IMPORTANCE_HIGH)
            ch.description = ctx.getString(R.string.reminder_channel_desc)
            ch.enableVibration(true)
            nm.createNotificationChannel(ch)
        }
    }

    private fun alarmIntent(ctx: Context): PendingIntent = PendingIntent.getBroadcast(
        ctx, 3, Intent(ctx, ActionReceiver::class.java).setAction(ActionReceiver.ACTION_REMIND),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Sets one alarm for the next pending alert (or none). Called after every change. */
    fun schedule(ctx: Context) {
        val now = System.currentTimeMillis()
        val p = prefs(ctx)
        // Only look ahead: alerts whose time already passed (e.g. a task just added at 5:45
        // with a 6:00 time) are skipped, except the ones still to come.
        val from = maxOf(p.getLong(KEY_LAST, 0L), now - 60_000)
        if (p.getLong(KEY_LAST, 0L) < from) p.edit().putLong(KEY_LAST, from).apply()

        val am = ctx.getSystemService(AlarmManager::class.java)
        val next = upcoming(ctx).firstOrNull { it.atMillis > from }
        val pi = alarmIntent(ctx)
        if (next == null) { am.cancel(pi); return }
        val exactOk = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        if (exactOk) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, maxOf(next.atMillis, now + 1000), pi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, maxOf(next.atMillis, now + 1000), pi)
    }

    /** Alarm fired: post the alerts that are due now, then schedule the next one. */
    fun fire(ctx: Context) {
        val now = System.currentTimeMillis()
        val p = prefs(ctx)
        val from = maxOf(p.getLong(KEY_LAST, 0L), now - LOOKBACK_MS)
        val until = now + 30_000
        // If several alerts for one task are due at once (phone was off), show only the latest.
        upcoming(ctx).filter { it.atMillis in (from + 1)..until }
            .groupBy { it.task.id }.values.map { it.last() }
            .forEach { post(ctx, it) }
        p.edit().putLong(KEY_LAST, until).apply()
        schedule(ctx)
    }

    private fun post(ctx: Context, e: ReminderEvent) {
        ensureChannel(ctx)
        val time = Store.time(ctx, e.task.timeMin)
        val title = when (e.minutesBefore) {
            0 -> ctx.getString(R.string.remind_now, e.task.name)
            60 -> ctx.getString(R.string.remind_hour, e.task.name)
            in 61..Int.MAX_VALUE -> ctx.getString(R.string.remind_hours, e.task.name, e.minutesBefore / 60)
            else -> ctx.getString(R.string.remind_minutes, e.task.name, e.minutesBefore)
        }
        val n = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_circle)
            .setColor(ctx.getColor(R.color.primary))
            .setContentTitle(title)
            .setContentText(ctx.getString(R.string.remind_text, time))
            .setCategory(Notification.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(Notifier.openAppIntent(ctx))
            .addAction(Notification.Action.Builder(
                Icon.createWithResource(ctx, R.drawable.ic_stat_check),
                ctx.getString(R.string.mark_done), Notifier.toggleIntent(ctx, e.task.id)).build())
            .build()
        ctx.getSystemService(NotificationManager::class.java).notify(notificationId(e.task), n)
    }
}
