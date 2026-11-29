package io.github.rasooli.daytracker

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StrikethroughSpan
import java.time.LocalDate
import java.time.ZoneId

object Notifier {
    private const val CHANNEL = "daily_tasks"
    private const val EMPTY_ID = 999_999

    fun struck(text: String): CharSequence = SpannableString(text).apply {
        setSpan(StrikethroughSpan(), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            val ch = NotificationChannel(CHANNEL, ctx.getString(R.string.channel_name), NotificationManager.IMPORTANCE_LOW)
            ch.description = ctx.getString(R.string.channel_desc)
            ch.setShowBadge(false)
            nm.createNotificationChannel(ch)
        }
    }

    fun openAppIntent(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    fun toggleIntent(ctx: Context, id: Int): PendingIntent = PendingIntent.getBroadcast(
        ctx, id, Intent(ctx, ActionReceiver::class.java).setAction(ActionReceiver.ACTION_TOGGLE).putExtra(ActionReceiver.EXTRA_ID, id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun refreshIntent(ctx: Context, code: Int): PendingIntent = PendingIntent.getBroadcast(
        ctx, code, Intent(ctx, ActionReceiver::class.java).setAction(ActionReceiver.ACTION_REFRESH),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    /** Re-posts every notification, updates widgets and schedules the next midnight refresh. */
    fun refreshAll(ctx: Context) {
        ensureChannel(ctx)
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val today = Store.today()
        val tasks = Store.sorted(Store.load(ctx)).filter { it.state(today) != TaskState.FINISHED }
        val keep = mutableSetOf<Int>()

        if (tasks.isEmpty()) {
            nm.notify(EMPTY_ID, base(ctx)
                .setContentTitle(ctx.getString(R.string.no_tasks_title))
                .setContentText(ctx.getString(R.string.no_tasks_text))
                .build())
            keep.add(EMPTY_ID)
        } else {
            tasks.forEachIndexed { index, task ->
                nm.notify(task.id, build(ctx, task, today, index))
                keep.add(task.id)
            }
        }
        try {
            nm.activeNotifications.filter { it.id !in keep }.forEach { nm.cancel(it.id) }
        } catch (_: Exception) { }

        TaskWidget.updateAll(ctx)
        scheduleMidnight(ctx)
    }

    private fun base(ctx: Context): Notification.Builder = Notification.Builder(ctx, CHANNEL)
        .setSmallIcon(R.drawable.ic_stat_check)
        .setColor(ctx.getColor(R.color.primary))
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setShowWhen(false)
        .setCategory(Notification.CATEGORY_REMINDER)
        .setContentIntent(openAppIntent(ctx))
        // If the user swipes it away (possible on Android 14+), put it straight back.
        .setDeleteIntent(refreshIntent(ctx, 1))

    private fun build(ctx: Context, task: Task, today: Long, index: Int): Notification {
        val b = base(ctx).setSortKey(String.format("%03d", index))
        when (task.state(today)) {
            TaskState.UPCOMING -> {
                val inDays = (task.startDay - today).toInt()
                b.setContentTitle(task.name)
                    .setContentText(ctx.resources.getQuantityString(R.plurals.starts_in, inDays, inDays, Store.shortDate(task.startDay), task.days))
            }
            else -> {
                val done = task.isDoneToday(today)
                val day = task.dayNumber(today)
                b.setContentTitle(if (done) struck("✓ " + task.name) else task.name)
                    .setContentText(
                        if (done) struck(ctx.getString(R.string.notif_done, day, task.days))
                        else ctx.getString(R.string.notif_todo, day, task.days)
                    )
                    .setSubText(ctx.getString(R.string.ends_on, Store.shortDate(task.endDay)))
                    .setProgress(task.days, day, false)
                    .addAction(
                        Notification.Action.Builder(
                            Icon.createWithResource(ctx, R.drawable.ic_stat_check),
                            ctx.getString(if (done) R.string.undo else R.string.mark_done),
                            toggleIntent(ctx, task.id)
                        ).build()
                    )
            }
        }
        return b.build()
    }

    private fun scheduleMidnight(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val next = LocalDate.now().plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() + 5_000
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, refreshIntent(ctx, 2))
    }
}
