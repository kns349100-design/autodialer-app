package com.autodialer.app

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import com.autodialer.app.databinding.ActivityHistoryBinding

/** Call Sheets: one card per day with call counts. Tap a day to open that day's sheet. */
class HistoryActivity : AppCompatActivity() {

    private lateinit var binding: ActivityHistoryBinding
    private lateinit var store: CallLogStore
    private lateinit var adapter: SheetSummaryAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityHistoryBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyHeaderStatusBar()

        store = CallLogStore(this)
        adapter = SheetSummaryAdapter(emptyList()) { summary ->
            startActivity(Intent(this, CallLogActivity::class.java).putExtra(CallLogActivity.EXTRA_DAY, summary.dayKey))
        }
        binding.rvHistory.layoutManager = LinearLayoutManager(this)
        binding.rvHistory.adapter = adapter
        binding.btnBack.onTap { finish() }
    }

    override fun onResume() {
        super.onResume()
        val today = store.todayKey()
        val items = store.getDays().sortedDescending().mapNotNull { day ->
            val entries = store.loadDay(day)
            if (entries.isEmpty()) null
            else SheetSummary(
                dayKey = day,
                title = SheetLabels.title(day, today),
                dateLabel = SheetLabels.dateLabel(day),
                calls = entries.size,
                positive = entries.count { it.outcome == Outcome.POSITIVE.id }
            )
        }
        adapter.setItems(items)
        binding.tvEmptyState.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        binding.rvHistory.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
    }
}
