package io.github.rasooli.daytracker

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.view.View
import android.widget.RemoteViews

class TaskWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        mgr.updateAppWidget(ids, build(ctx))
    }

    companion object {
        private const val MAX_ROWS = 6

        fun updateAll(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, TaskWidget::class.java))
            if (ids.isNotEmpty()) mgr.updateAppWidget(ids, build(ctx))
        }

        private fun build(ctx: Context): RemoteViews {
            val today = Store.today()
            val tasks = Store.sorted(Store.load(ctx)).filter { it.state(today) != TaskState.FINISHED }
            val views = RemoteViews(ctx.packageName, R.layout.widget)
            views.setOnClickPendingIntent(R.id.widget_header, Notifier.openAppIntent(ctx))
            views.removeAllViews(R.id.widget_rows)

            val due = tasks.filter { it.isDueToday(today) }
            val doneCount = due.count { it.isDoneToday(today) }
            views.setTextViewText(R.id.widget_summary,
                if (due.isEmpty()) "" else ctx.getString(R.string.widget_summary, doneCount, due.size))

            views.setViewVisibility(R.id.widget_empty, if (tasks.isEmpty()) View.VISIBLE else View.GONE)
            views.setOnClickPendingIntent(R.id.widget_empty, Notifier.openAppIntent(ctx))

            tasks.take(MAX_ROWS).forEach { task ->
                val row = RemoteViews(ctx.packageName, R.layout.widget_row)
                if (task.isDueToday(today)) {
                    val done = task.isDoneToday(today)
                    var sub = if (task.forever) task.weekdayLabel()
                              else ctx.getString(R.string.widget_active, task.scheduledCount(today), task.scheduledCount(), task.daysLeft(today))
                    if (task.hasTime) sub = Store.time(ctx, task.timeMin) + " · " + sub
                    row.setTextViewText(R.id.row_title, if (done) Notifier.struck(task.name) else task.name)
                    row.setTextViewText(R.id.row_sub, sub)
                    row.setImageViewResource(R.id.row_check, if (done) R.drawable.ic_check_circle else R.drawable.ic_circle)
                    row.setTextColor(R.id.row_title, ctx.getColor(if (done) R.color.text_muted else R.color.text_primary))
                    row.setOnClickPendingIntent(R.id.row_root, Notifier.toggleIntent(ctx, task.id))
                } else {
                    val next = task.nextDueDay(today)
                    row.setTextViewText(R.id.row_title, task.name)
                    row.setTextViewText(R.id.row_sub,
                        if (next != null) ctx.getString(R.string.next_on, Store.shortDate(next)) else task.weekdayLabel())
                    row.setImageViewResource(R.id.row_check, R.drawable.ic_clock)
                    row.setTextColor(R.id.row_title, ctx.getColor(R.color.text_muted))
                    row.setOnClickPendingIntent(R.id.row_root, Notifier.openAppIntent(ctx))
                }
                views.addView(R.id.widget_rows, row)
            }
            return views
        }
    }
}
