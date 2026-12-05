package com.autodialer.app

/** One pasted / imported entry that will NOT be loaded, with a plain-English reason. */
data class SkippedEntry(val text: String, val reason: String)

/** Everything the "check before loading" sheet shows. */
data class ImportReport(
    /** Numbers that will be loaded: valid, de-duplicated and never called before. */
    val ready: List<Lead>,
    val duplicates: Int,
    val alreadyCalled: Int,
    val skipped: List<SkippedEntry>
)

/**
 * Turns the pasted text into an [ImportReport]. Same rules the app always used (valid numbers only,
 * duplicates removed, numbers called before are excluded) - now it also explains every skipped entry
 * so wrong numbers are visible instead of silently disappearing.
 */
object ImportAnalyzer {

    private val digitRun = Regex("\\d+")
    private const val MAX_TEXT = 26

    fun analyze(raw: String, alreadyCalledPhones: Set<String>): ImportReport {
        val lines = raw.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val parsed = mutableListOf<Lead>()
        val skipped = mutableListOf<SkippedEntry>()
        var index = 1
        for (line in lines) {
            val leads = NumberParser.extractLeadsFromLine(line, index)
            if (leads.isEmpty()) {
                skipped.add(explain(line))
            } else {
                parsed.addAll(leads)
                index += leads.size
            }
        }

        val seen = mutableSetOf<String>()
        var duplicates = 0
        val unique = mutableListOf<Lead>()
        for (lead in parsed) {
            val normalized = PhoneUtils.normalize(lead.phone)
            if (seen.add(normalized)) unique.add(lead) else duplicates++
        }
        val ready = unique.filter { !alreadyCalledPhones.contains(PhoneUtils.normalize(it.phone)) }
        return ImportReport(ready, duplicates, unique.size - ready.size, skipped)
    }

    /** Why a line produced no number. */
    internal fun explain(line: String): SkippedEntry {
        val runs = digitRun.findAll(line).map { it.value }.toList()
        val longest = runs.maxByOrNull { it.length } ?: ""
        val shown = (if (longest.isNotEmpty()) longest else line).take(MAX_TEXT)
        val reason = when {
            runs.isEmpty() -> "No phone number found"
            longest.length >= 14 -> "Reference number, not a phone"
            longest.length < 10 -> "Number is too short"
            longest.toSet().size == 1 -> "Repeated digits"
            else -> "Not a valid mobile number"
        }
        return SkippedEntry(shown, reason)
    }
}
