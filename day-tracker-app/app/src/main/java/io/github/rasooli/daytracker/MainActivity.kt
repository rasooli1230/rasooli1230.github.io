package io.github.rasooli.daytracker

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.TextView
import android.widget.Toast
import android.widget.ToggleButton
import java.time.LocalDate

class MainActivity : Activity() {

    private lateinit var list: ListView
    private lateinit var empty: View
    private var tasks: List<Task> = emptyList()
    private val adapter = TaskAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        list = findViewById(R.id.list)
        empty = findViewById(R.id.empty)
        list.adapter = adapter
        list.setOnItemClickListener { _, _, pos, _ -> showOptions(tasks[pos]) }
        findViewById<Button>(R.id.add).setOnClickListener { showEditor(null) }

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    override fun onResume() {
        super.onResume()
        current = this
        reload()
        Notifier.refreshAll(this)
    }

    override fun onPause() {
        super.onPause()
        if (current === this) current = null
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) Notifier.refreshAll(this)
        else Toast.makeText(this, R.string.perm_denied, Toast.LENGTH_LONG).show()
    }

    fun reload() {
        tasks = Store.sorted(Store.load(this))
        empty.visibility = if (tasks.isEmpty()) View.VISIBLE else View.GONE
        adapter.notifyDataSetChanged()
    }

    private fun changed() {
        Notifier.refreshAll(this)
        reload()
    }

    private fun showOptions(task: Task) {
        AlertDialog.Builder(this)
            .setTitle(task.name)
            .setItems(arrayOf(getString(R.string.edit), getString(R.string.delete))) { _, which ->
                if (which == 0) showEditor(task)
                else AlertDialog.Builder(this)
                    .setMessage(getString(R.string.delete_confirm, task.name))
                    .setPositiveButton(R.string.delete) { _, _ ->
                        Store.save(this, Store.load(this).filter { it.id != task.id })
                        changed()
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            }
            .show()
    }

    private fun showEditor(existing: Task?) {
        val v = layoutInflater.inflate(R.layout.dialog_task, null)
        val name = v.findViewById<EditText>(R.id.name)
        val startBtn = v.findViewById<Button>(R.id.start_date)
        val byDays = v.findViewById<RadioButton>(R.id.by_days)
        val byEnd = v.findViewById<RadioButton>(R.id.by_end)
        val byForever = v.findViewById<RadioButton>(R.id.by_forever)
        val daysInput = v.findViewById<EditText>(R.id.days)
        val endBtn = v.findViewById<Button>(R.id.end_date)
        val summary = v.findViewById<TextView>(R.id.summary)
        val weekdayHint = v.findViewById<TextView>(R.id.weekday_hint)
        val timeBtn = v.findViewById<Button>(R.id.time)
        val timeClear = v.findViewById<Button>(R.id.time_clear)
        val timeHint = v.findViewById<TextView>(R.id.time_hint)
        var timeMin = existing?.timeMin ?: -1
        val chips = listOf(R.id.wd0, R.id.wd1, R.id.wd2, R.id.wd3, R.id.wd4, R.id.wd5, R.id.wd6)
            .map { v.findViewById<ToggleButton>(it) }

        var start = existing?.startDay ?: Store.today()
        var end = if (existing != null && !existing.forever) existing.endDay else start + 29
        name.setText(existing?.name ?: "")
        daysInput.setText((existing?.days?.takeIf { it > 0 } ?: 30).toString())
        val initialWeekdays = existing?.weekdays ?: ALL_WEEKDAYS
        chips.forEachIndexed { i, c -> c.isChecked = initialWeekdays and (1 shl i) != 0 }

        fun weekdays(): Int = chips.foldIndexed(0) { i, acc, c -> if (c.isChecked) acc or (1 shl i) else acc }
        fun days(): Int? = when {
            byForever.isChecked -> 0
            byDays.isChecked -> daysInput.text.toString().toIntOrNull()?.takeIf { it >= 1 }
            else -> (end - start + 1).toInt().takeIf { it >= 1 }
        }

        fun refresh() {
            timeBtn.text = if (timeMin >= 0) getString(R.string.time_set, Store.time(this, timeMin)) else getString(R.string.no_time)
            timeClear.visibility = if (timeMin >= 0) View.VISIBLE else View.GONE
            timeHint.visibility = timeClear.visibility
            startBtn.text = Store.longDate(start)
            endBtn.text = Store.longDate(end)
            daysInput.visibility = if (byDays.isChecked) View.VISIBLE else View.GONE
            endBtn.visibility = if (byEnd.isChecked) View.VISIBLE else View.GONE
            val preview = Task(0, "", start, days() ?: 1, weekdays = weekdays())
            weekdayHint.text = if (weekdays() == 0) getString(R.string.need_weekday) else preview.weekdayLabel()
            val d = days()
            summary.text = when {
                weekdays() == 0 -> getString(R.string.need_weekday)
                d == null -> getString(R.string.invalid_days)
                d == 0 -> getString(R.string.summary_forever, Store.longDate(start), preview.weekdayLabel())
                else -> getString(R.string.summary_days, Store.longDate(start), Store.longDate(preview.endDay), d,
                    preview.weekdayLabel(), preview.scheduledCount())
            }
        }

        fun pick(initial: Long, onPicked: (Long) -> Unit) {
            val date = LocalDate.ofEpochDay(initial)
            DatePickerDialog(this, { _, y, m, d -> onPicked(LocalDate.of(y, m + 1, d).toEpochDay()); refresh() },
                date.year, date.monthValue - 1, date.dayOfMonth).show()
        }

        startBtn.setOnClickListener { pick(start) { start = it; if (end < start) end = start } }
        endBtn.setOnClickListener { pick(end) { end = it } }
        timeBtn.setOnClickListener {
            val init = if (timeMin >= 0) timeMin else 9 * 60
            TimePickerDialog(this, { _, h, m -> timeMin = h * 60 + m; refresh() }, init / 60, init % 60,
                android.text.format.DateFormat.is24HourFormat(this)).show()
        }
        timeClear.setOnClickListener { timeMin = -1; refresh() }
        listOf(byDays, byEnd, byForever).forEach { it.setOnCheckedChangeListener { _, _ -> refresh() } }
        chips.forEach { it.setOnCheckedChangeListener { _, _ -> refresh() } }
        daysInput.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) = refresh()
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        if (existing?.forever == true) byForever.isChecked = true else byDays.isChecked = true
        refresh()

        val dialog = AlertDialog.Builder(this)
            .setTitle(if (existing == null) R.string.new_task else R.string.edit_task)
            .setView(v)
            .setPositiveButton(R.string.save, null)
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val n = name.text.toString().trim()
                val d = days()
                val w = weekdays()
                when {
                    n.isEmpty() -> name.error = getString(R.string.need_name)
                    w == 0 -> Toast.makeText(this, R.string.need_weekday, Toast.LENGTH_SHORT).show()
                    d == null -> Toast.makeText(this, R.string.invalid_days, Toast.LENGTH_SHORT).show()
                    else -> {
                        val all = Store.load(this)
                        val t = all.firstOrNull { it.id == existing?.id }
                        if (t != null) { t.name = n; t.startDay = start; t.days = d; t.weekdays = w; t.timeMin = timeMin }
                        else all.add(Task(Store.newId(this), n, start, d, weekdays = w, timeMin = timeMin))
                        Store.save(this, all)
                        changed()
                        dialog.dismiss()
                    }
                }
            }
        }
        dialog.show()
    }

    inner class TaskAdapter : BaseAdapter() {
        override fun getCount() = tasks.size
        override fun getItem(position: Int) = tasks[position]
        override fun getItemId(position: Int) = tasks[position].id.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val v = convertView ?: LayoutInflater.from(parent.context).inflate(R.layout.item_task, parent, false)
            val task = tasks[position]
            val today = Store.today()
            val title = v.findViewById<TextView>(R.id.title)
            val dates = v.findViewById<TextView>(R.id.dates)
            val status = v.findViewById<TextView>(R.id.status)
            val progress = v.findViewById<ProgressBar>(R.id.progress)
            val toggle = v.findViewById<Button>(R.id.toggle)

            val range = if (task.forever) getString(R.string.since, Store.longDate(task.startDay))
                        else getString(R.string.date_range, Store.longDate(task.startDay), Store.longDate(task.endDay))
            dates.text = range + "\n" + task.weekdayLabel() +
                (if (task.hasTime) " · ⏰ " + Store.time(this@MainActivity, task.timeMin) else "")
            progress.visibility = if (task.forever) View.GONE else View.VISIBLE
            progress.max = if (task.forever) 1 else maxOf(1, task.scheduledCount())
            toggle.setOnClickListener { Store.toggleToday(this@MainActivity, task.id); changed() }
            toggle.visibility = View.GONE
            val done = task.isDueToday(today) && task.isDoneToday(today)

            when (task.state(today)) {
                TaskState.UPCOMING -> {
                    val inDays = (task.startDay - today).toInt()
                    status.text = resources.getQuantityString(R.plurals.starts_in, inDays, inDays,
                        Store.shortDate(task.startDay), if (task.forever) 0 else task.days)
                    progress.progress = 0
                }
                TaskState.FINISHED -> {
                    status.text = getString(R.string.finished, task.doneCount(), task.scheduledCount())
                    progress.progress = progress.max
                }
                TaskState.ACTIVE -> {
                    if (!task.forever) progress.progress = task.scheduledCount(today)
                    status.text = when {
                        !task.isDueToday(today) -> getString(R.string.not_today,
                            task.nextDueDay(today)?.let { Store.shortDate(it) } ?: "-")
                        task.forever -> getString(R.string.status_forever, getString(R.string.not_done_yet).takeIf { !done }
                            ?: getString(R.string.done_today), task.doneCount())
                        else -> getString(R.string.status_active, task.scheduledCount(today), task.scheduledCount(),
                            task.doneCount(), task.daysLeft(today))
                    }
                    if (task.isDueToday(today)) {
                        toggle.visibility = View.VISIBLE
                        toggle.text = getString(if (done) R.string.done_undo else R.string.mark_done_today)
                        toggle.setBackgroundResource(if (done) R.drawable.btn_done else R.drawable.btn_todo)
                        toggle.setTextColor(getColor(if (done) R.color.primary else R.color.on_primary))
                    }
                }
            }
            title.text = when {
                done -> Notifier.struck("✓ " + task.name)
                task.isDueToday(today) -> "○ " + task.name
                else -> task.name
            }
            title.setTextColor(getColor(if (done || !task.isDueToday(today)) R.color.text_muted else R.color.text_primary))
            return v
        }
    }

    companion object {
        var current: MainActivity? = null
    }
}
