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
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.StrikethroughSpan
import java.time.LocalDate
import java.time.ZoneId

object Notifier {
    private const val CHANNEL = "daily_tasks"
    private const val GROUP = "today"
    private const val SUMMARY_ID = 999_999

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

    /** Re-posts the notification group, updates widgets and schedules the next midnight refresh. */
    fun refreshAll(ctx: Context) {
        ensureChannel(ctx)
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val today = Store.today()
        val all = Store.sorted(Store.load(ctx))
        val due = all.filter { it.isDueToday(today) }
        val keep = mutableSetOf(SUMMARY_ID)

        if (due.isEmpty()) {
            // Nothing to do today: one plain notification so the bar entry is always there.
            val next = all.mapNotNull { t -> t.nextDueDay(today + 1)?.let { it to t } }.minByOrNull { it.first }
            nm.notify(SUMMARY_ID, base(ctx)
                .setSmallIcon(if (all.isEmpty()) R.drawable.ic_stat_circle else R.drawable.ic_stat_check)
                .setContentTitle(ctx.getString(if (all.isEmpty()) R.string.no_tasks_title else R.string.nothing_today))
                .setContentText(
                    if (all.isEmpty()) ctx.getString(R.string.no_tasks_text)
                    else if (next != null) ctx.getString(R.string.next_up, next.second.name, Store.shortDate(next.first))
                    else ctx.getString(R.string.no_tasks_text))
                .build())
        } else {
            val doneCount = due.count { it.isDoneToday(today) }
            val allDone = doneCount == due.size

            // One child notification per task, all bundled into the same group.
            due.forEachIndexed { index, task ->
                nm.notify(task.id, child(ctx, task, today, index))
                keep.add(task.id)
            }

            // Group summary: lists every task, shown when the group is collapsed.
            val inbox = Notification.InboxStyle()
            due.forEach { t ->
                inbox.addLine(if (t.isDoneToday(today)) struck("✓  " + t.name) else "○  " + t.name)
            }
            val title = ctx.getString(R.string.summary_title, doneCount, due.size)
            inbox.setBigContentTitle(title)
            val line = SpannableStringBuilder()
            due.forEachIndexed { i, t ->
                if (i > 0) line.append("   ")
                line.append(if (t.isDoneToday(today)) struck("✓ " + t.name) else "○ " + t.name)
            }
            nm.notify(SUMMARY_ID, base(ctx)
                .setSmallIcon(if (allDone) R.drawable.ic_stat_check else R.drawable.ic_stat_circle)
                .setContentTitle(title)
                .setContentText(line)
                .setStyle(inbox)
                .setGroup(GROUP)
                .setGroupSummary(true)
                .build())
        }
        // Keep a reminder alert only while its task is still due today and not done.
        due.filter { it.hasTime && !it.isDoneToday(today) }.forEach { keep.add(Reminders.notificationId(it)) }
        try {
            nm.activeNotifications.filter { it.id !in keep }.forEach { nm.cancel(it.id) }
        } catch (_: Exception) { }

        Reminders.schedule(ctx)
        TaskWidget.updateAll(ctx)
        scheduleMidnight(ctx)
    }

    private fun base(ctx: Context): Notification.Builder = Notification.Builder(ctx, CHANNEL)
        .setColor(ctx.getColor(R.color.primary))
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setShowWhen(false)
        .setCategory(Notification.CATEGORY_REMINDER)
        .setContentIntent(openAppIntent(ctx))
        // If the user swipes it away (possible on Android 14+), put it straight back.
        .setDeleteIntent(refreshIntent(ctx, 1))

    private fun child(ctx: Context, task: Task, today: Long, index: Int): Notification {
        val done = task.isDoneToday(today)
        var info = if (task.forever) task.weekdayLabel()
                   else ctx.getString(R.string.day_of, task.scheduledCount(today), task.scheduledCount())
        if (task.hasTime) info += " · " + Store.time(ctx, task.timeMin)
        val status = ctx.getString(if (done) R.string.done_today else R.string.not_done_yet)
        val b = base(ctx)
            .setSmallIcon(if (done) R.drawable.ic_stat_check else R.drawable.ic_stat_circle)
            .setGroup(GROUP)
            .setSortKey(String.format("%03d", index))
            .setContentTitle(if (done) struck("✓ " + task.name) else "○ " + task.name)
            .setContentText(if (done) struck("$info · $status") else "$info · $status")
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(ctx, if (done) R.drawable.ic_stat_circle else R.drawable.ic_stat_check),
                    ctx.getString(if (done) R.string.undo else R.string.mark_done),
                    toggleIntent(ctx, task.id)
                ).build()
            )
        if (!task.forever) {
            b.setSubText(ctx.getString(R.string.ends_on, Store.shortDate(task.endDay)))
                .setProgress(task.scheduledCount(), task.scheduledCount(today), false)
        }
        return b.build()
    }

    private fun scheduleMidnight(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val next = LocalDate.now().plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() + 5_000
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, refreshIntent(ctx, 2))
    }
}
