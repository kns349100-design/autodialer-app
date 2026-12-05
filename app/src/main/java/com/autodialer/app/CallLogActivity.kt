package com.autodialer.app

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.autodialer.app.databinding.ActivityCallLogBinding

/**
 * One day's call sheet: every call with its outcome, one-tap call / WhatsApp, CSV export and delete.
 * Opened from the Call Sheets list (EXTRA_DAY) or from Settings > Call Dashboard (today).
 */
class CallLogActivity : AppCompatActivity() {

    private lateinit var binding: ActivityCallLogBinding
    private lateinit var store: CallLogStore
    private lateinit var adapter: CallLogAdapter
    private var day: String = ""

    // Maps each displayed (sorted) row back to its real index in storage, so delete / collected /
    // call actions always affect the correct record even after grouping.
    private var displayToStorageIndex: List<Int> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCallLogBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyHeaderStatusBar()

        store = CallLogStore(this)
        day = intent.getStringExtra(EXTRA_DAY) ?: store.todayKey()

        adapter = CallLogAdapter(
            mutableListOf(),
            OutcomeStore(this),
            onDelete = { position -> confirmDeleteRow(position) },
            onToggleCollected = { position -> toggleCollected(position) },
            onCall = { position -> callFromSheet(position) },
            onWhatsApp = { position -> whatsAppFromSheet(position) }
        )
        binding.rvCallLog.layoutManager = LinearLayoutManager(this)
        binding.rvCallLog.adapter = adapter

        binding.btnBack.onTap { finish() }
        binding.btnDeleteSheet.onTap { confirmDeleteSheet() }
        binding.btnExportCsv.onTap { exportDayCsv() }
    }

    override fun onResume() {
        super.onResume()
        loadEntries()
    }

    private fun entryAt(displayPosition: Int): CallLogEntry? {
        val storageIndex = displayToStorageIndex.getOrNull(displayPosition) ?: return null
        return store.loadDay(day).getOrNull(storageIndex)
    }

    /** A single, one-off call for a number in this sheet - separate from the autodialer, it does not
     * touch any list or the already-called exclusion. */
    private fun callFromSheet(displayPosition: Int) {
        val phone = entryAt(displayPosition)?.phone?.takeIf { it.isNotBlank() } ?: return
        val hasPermission = ContextCompat.checkSelfPermission(this, android.Manifest.permission.CALL_PHONE) ==
            PackageManager.PERMISSION_GRANTED
        val uri = Uri.parse("tel:${PhoneUtils.toDialable(phone)}")
        val intent = if (hasPermission) Intent(Intent.ACTION_CALL, uri) else Intent(Intent.ACTION_DIAL, uri)
        try {
            startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(this, "Could not start the call.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun whatsAppFromSheet(displayPosition: Int) {
        val phone = entryAt(displayPosition)?.phone?.takeIf { it.isNotBlank() } ?: return
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/${PhoneUtils.toWhatsAppId(phone)}")))
        } catch (e: Exception) {
            Toast.makeText(this, "WhatsApp is not installed on this phone.", Toast.LENGTH_SHORT).show()
        }
    }

    /** Resume first, then Positive, then the other defaults, then any custom outcomes, untagged last. */
    private fun outcomePriority(outcome: String?): Int = when (outcome) {
        Outcome.RESUME.id -> 0
        Outcome.POSITIVE.id -> 1
        Outcome.INFO.id -> 2
        Outcome.NO.id -> 3
        null -> 100
        else -> 50 // custom outcomes
    }

    private fun loadEntries() {
        val rawEntries = store.loadDay(day)
        val sorted = rawEntries.withIndex().toList()
            .sortedWith(compareBy({ outcomePriority(it.value.outcome) }, { it.value.time }))

        displayToStorageIndex = sorted.map { it.index }
        adapter.setEntries(sorted.map { it.value })

        binding.tvSheetHeading.text = SheetLabels.title(day, store.todayKey())
        binding.tvDaySummary.text = "${SheetLabels.dateLabel(day)}  |  ${rawEntries.size} calls"
        binding.rvCallLog.visibility = if (rawEntries.isEmpty()) View.GONE else View.VISIBLE
        binding.tvEmptyState.visibility = if (rawEntries.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun toggleCollected(displayPosition: Int) {
        val storageIndex = displayToStorageIndex.getOrNull(displayPosition) ?: return
        store.toggleCollected(day, storageIndex)
        loadEntries()
    }

    private fun exportDayCsv() {
        val entries = store.loadDay(day)
        if (entries.isEmpty()) {
            Toast.makeText(this, "There is nothing to export for this day.", Toast.LENGTH_SHORT).show()
            return
        }
        if (!CallLogCsv.share(this, day, entries)) {
            Toast.makeText(this, "Could not export the file. Please try again.", Toast.LENGTH_LONG).show()
        }
    }

    private fun confirmDeleteRow(displayPosition: Int) {
        val storageIndex = displayToStorageIndex.getOrNull(displayPosition) ?: return
        AlertDialog.Builder(this)
            .setTitle("Delete this call record?")
            .setMessage("This action cannot be undone.")
            .setPositiveButton("Delete") { _, _ ->
                store.deleteEntry(day, storageIndex)
                loadEntries()
                Toast.makeText(this, "Record deleted", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun confirmDeleteSheet() {
        AlertDialog.Builder(this)
            .setTitle("Delete the whole sheet?")
            .setMessage("The entire call log for ${SheetLabels.dateLabel(day)} will be deleted. This action cannot be undone.")
            .setPositiveButton("Delete sheet") { _, _ ->
                store.deleteDay(day)
                Toast.makeText(this, "Sheet deleted", Toast.LENGTH_SHORT).show()
                finish()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    companion object {
        const val EXTRA_DAY = "day"
    }
}
