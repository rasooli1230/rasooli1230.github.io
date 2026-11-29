package io.github.rasooli.daytracker

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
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
        val daysInput = v.findViewById<EditText>(R.id.days)
        val endBtn = v.findViewById<Button>(R.id.end_date)
        val summary = v.findViewById<TextView>(R.id.summary)

        var start = existing?.startDay ?: Store.today()
        var end = existing?.endDay ?: (start + 29)
        name.setText(existing?.name ?: "")
        daysInput.setText(((existing?.days) ?: 30).toString())

        fun days(): Int? = if (byDays.isChecked) daysInput.text.toString().toIntOrNull()
                           else (end - start + 1).toInt()

        fun refresh() {
            startBtn.text = Store.longDate(start)
            endBtn.text = Store.longDate(end)
            daysInput.visibility = if (byDays.isChecked) View.VISIBLE else View.GONE
            endBtn.visibility = if (byEnd.isChecked) View.VISIBLE else View.GONE
            val d = days()
            summary.text = if (d == null || d < 1) getString(R.string.invalid_days)
                           else getString(R.string.summary, Store.longDate(start), Store.longDate(start + d - 1), d)
        }

        fun pick(initial: Long, onPicked: (Long) -> Unit) {
            val date = LocalDate.ofEpochDay(initial)
            DatePickerDialog(this, { _, y, m, d -> onPicked(LocalDate.of(y, m + 1, d).toEpochDay()); refresh() },
                date.year, date.monthValue - 1, date.dayOfMonth).show()
        }

        startBtn.setOnClickListener { pick(start) { start = it; if (end < start) end = start } }
        endBtn.setOnClickListener { pick(end) { end = it } }
        byDays.setOnCheckedChangeListener { _, _ -> refresh() }
        byEnd.setOnCheckedChangeListener { _, _ -> refresh() }
        daysInput.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) = refresh()
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        byDays.isChecked = true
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
                when {
                    n.isEmpty() -> name.error = getString(R.string.need_name)
                    d == null || d < 1 -> Toast.makeText(this, R.string.invalid_days, Toast.LENGTH_SHORT).show()
                    else -> {
                        val all = Store.load(this)
                        val t = all.firstOrNull { it.id == existing?.id }
                        if (t != null) { t.name = n; t.startDay = start; t.days = d }
                        else all.add(Task(Store.newId(this), n, start, d))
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

            dates.text = getString(R.string.date_range, Store.longDate(task.startDay), Store.longDate(task.endDay))
            progress.max = task.days
            toggle.setOnClickListener { Store.toggleToday(this@MainActivity, task.id); changed() }

            when (task.state(today)) {
                TaskState.UPCOMING -> {
                    val inDays = (task.startDay - today).toInt()
                    title.text = task.name
                    status.text = resources.getQuantityString(R.plurals.starts_in, inDays, inDays, Store.shortDate(task.startDay), task.days)
                    progress.progress = 0
                    toggle.visibility = View.GONE
                }
                TaskState.FINISHED -> {
                    title.text = task.name
                    status.text = getString(R.string.finished, task.doneCount(), task.days)
                    progress.progress = task.days
                    toggle.visibility = View.GONE
                }
                TaskState.ACTIVE -> {
                    val done = task.isDoneToday(today)
                    val day = task.dayNumber(today)
                    title.text = if (done) Notifier.struck(task.name) else task.name
                    status.text = getString(R.string.status_active, day, task.days, task.doneCount(), task.daysLeft(today))
                    progress.progress = day
                    toggle.visibility = View.VISIBLE
                    toggle.text = getString(if (done) R.string.done_undo else R.string.mark_done_today)
                    toggle.isActivated = done
                    toggle.setBackgroundResource(if (done) R.drawable.btn_done else R.drawable.btn_todo)
                    toggle.setTextColor(getColor(if (done) R.color.primary else R.color.on_primary))
                }
            }
            title.setTextColor(getColor(if (task.state(today) == TaskState.ACTIVE && task.isDoneToday(today)) R.color.text_muted else R.color.text_primary))
            return v
        }
    }

    companion object {
        var current: MainActivity? = null
    }
}
