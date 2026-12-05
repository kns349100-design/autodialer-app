package com.autodialer.app

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

/** Builds and shares the CSV of one day's call sheet (used by the sheet screen and the completion screen). */
object CallLogCsv {

    fun build(entries: List<CallLogEntry>): String {
        val csv = StringBuilder("Time,Name,Phone,Status,Outcome,Collected\n")
        entries.forEach { e ->
            val name = (e.name ?: "").replace(",", " ")
            csv.append("${e.time},$name,${e.phone},${e.status},${e.outcome ?: ""},${e.collected}\n")
        }
        return csv.toString()
    }

    /** Opens the Android share sheet with the CSV. Returns false when there is nothing to export or sharing failed. */
    fun share(context: Context, day: String, entries: List<CallLogEntry>): Boolean {
        if (entries.isEmpty()) return false
        return try {
            val dir = File(context.cacheDir, "exports").apply { mkdirs() }
            val file = File(dir, "call_log_$day.csv")
            file.writeText(build(entries))
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/csv"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(send, "Share call log").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e: Exception) {
            false
        }
    }
}
