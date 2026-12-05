package com.autodialer.app

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Human labels for a call sheet's "yyyy-MM-dd" key: "Today", "Yesterday", "Sunday", "29 Nov 2026". */
object SheetLabels {
    private fun parse(day: String): Date? = try {
        SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH).parse(day)
    } catch (e: Exception) {
        null
    }

    fun dateLabel(day: String): String {
        val d = parse(day) ?: return day
        return SimpleDateFormat("d MMM yyyy", Locale.ENGLISH).format(d)
    }

    fun title(day: String, todayKey: String): String {
        if (day == todayKey) return "Today"
        val d = parse(day) ?: return day
        val t = parse(todayKey) ?: return dateLabel(day)
        val daysAgo = Math.round((t.time - d.time) / 86_400_000.0)
        return if (daysAgo == 1L) "Yesterday" else SimpleDateFormat("EEEE", Locale.ENGLISH).format(d)
    }
}
