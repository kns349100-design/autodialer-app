package com.autodialer.app

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDialog
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.autodialer.app.databinding.ActivityMainBinding
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.BufferedReader
import java.io.InputStreamReader

class MainActivity : AppCompatActivity(), CallEngineListener {

    private lateinit var binding: ActivityMainBinding
    private lateinit var adapter: NumberAdapter
    private lateinit var sessionStore: SessionStore
    private lateinit var callLogStore: CallLogStore
    private lateinit var subscriptionManager: SubscriptionManager
    private lateinit var outcomeStore: OutcomeStore
    private lateinit var engine: CallEngine
    private lateinit var infoMessageStore: InfoMessageStore
    private lateinit var authManager: AuthManager
    private lateinit var numberDraftStore: NumberDraftStore

    // True right after we've sent the user to WhatsApp for the INFO outcome - the next call is
    // dialed only once they actually come back to the app (onResume), i.e. after tapping Send.
    private var pendingInfoOutcome = false

    // The paste box is mirrored into durable storage, but only once typing/pasting has paused
    // for half a second (and always when the screen leaves the foreground) - saving the whole
    // text on every single keystroke made pasting/typing a long list laggy.
    private val draftHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val draftSaveRunnable = Runnable { saveDraftNow() }

    private fun saveDraftNow() {
        if (!::binding.isInitialized || !::numberDraftStore.isInitialized) return
        numberDraftStore.setDraft(binding.etNumbers.text.toString())
    }

    // ---- screen state (see refreshDashboard) ----
    /** True from the first dial until the session is paused, stopped, batch-limited or complete. */
    private var sessionRunning = false
    private var callStartedAt = 0L
    private val callDurationsMs = mutableListOf<Long>()
    /** The leads of the current list, kept so the completion screen can still count outcomes after the
     * engine has already cleared its own list. */
    private var leadsSnapshot: List<Lead> = emptyList()
    private val timerHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val timerRunnable = object : Runnable {
        override fun run() {
            updateCallTimer()
            timerHandler.postDelayed(this, 1000)
        }
    }
    private val completeBackCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = hideCompleteScreen()
    }

    // Optional cap on how many calls to dial in one batch. Set via Settings > Batch Limit.
    // 0 = unlimited (dial the whole list).
    private var batchTargetPref = 0

    private val requiredPermissions = arrayOf(
        Manifest.permission.CALL_PHONE,
        Manifest.permission.READ_PHONE_STATE
    )
    private val permissionRequestCode = 101
    private val MAX_SKIPPED_ROWS = 30

    private val filePickerLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                val uri: Uri? = result.data?.data
                if (uri != null) importNumbersFromFile(uri)
            }
        }

    private val imagePickerLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                val data = result.data
                val uris = mutableListOf<Uri>()
                val clipData = data?.clipData
                if (clipData != null) {
                    for (i in 0 until clipData.itemCount) {
                        uris.add(clipData.getItemAt(i).uri)
                    }
                } else {
                    data?.data?.let { uris.add(it) }
                }
                if (uris.isNotEmpty()) extractNumbersFromImages(uris)
            }
        }

    /** Handles results reported back from the new SettingsActivity for the few items whose
     * dialogs need this Activity's own in-memory stores (see SettingsActivity's class doc). */
    private val settingsLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                when (result.data?.getStringExtra(SettingsActivity.EXTRA_ACTION)) {
                    SettingsActivity.ACTION_EDIT_INFO_MESSAGE -> showEditInfoMessageDialog()
                    SettingsActivity.ACTION_CUSTOM_OUTCOME -> showManageOutcomesDialog()
                    SettingsActivity.ACTION_BATCH_LIMIT -> showBatchLimitDialog()
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        authManager = AuthManager(this)
        if (!authManager.isLoggedIn()) {
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
            return
        }

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyHeaderStatusBar()
        onBackPressedDispatcher.addCallback(this, completeBackCallback)

        sessionStore = SessionStore(this)
        callLogStore = CallLogStore(this)
        subscriptionManager = SubscriptionManager(this)
        outcomeStore = OutcomeStore(this)
        infoMessageStore = InfoMessageStore(this)
        numberDraftStore = NumberDraftStore(this)
        subscriptionManager.ensureFirstLaunchRecorded()
        subscriptionManager.refreshStatusInBackground()

        // No free/paid time left (or never picked a plan at all) - send straight to the
        // plan-selection screen instead of showing the dialer. This is the single gate that
        // covers every path into this screen: right after login, and any time a running
        // trial/plan runs out while the app is closed or reopened later.
        if (!subscriptionManager.hasAccess()) {
            startActivity(Intent(this, SubscriptionActivity::class.java))
            finish()
            return
        }

        engine = CallEngine(this, sessionStore, callLogStore, this, AndroidKeepAlive.get(this))
        requestNotificationPermissionOnce()
        Thread {
            // One-time: encrypt call-log files written by older versions; remove leftover shared CSVs.
            FileStore.encryptLegacyFiles(applicationContext)
            FileStore.purgeStaleExports(applicationContext)
        }.also { it.isDaemon = true }.start()

        adapter = NumberAdapter(mutableListOf(), outcomeStore)
        binding.rvNumbers.layoutManager = LinearLayoutManager(this)
        binding.rvNumbers.adapter = adapter

        requestNeededPermissions()

        binding.btnPasteClipboard.onTap { pasteFromClipboard() }
        binding.btnImportFile.onTap { openFilePicker() }
        binding.btnImportImage.onTap { openImagePicker() }
        binding.btnLoadListTop.onTap { loadNumbersFromInput() }
        binding.btnStart.onTap { onStartClicked() }
        binding.btnPause.onTap { engine.pause() }
        binding.btnStop.onTap { engine.stop() }
        binding.btnOutcomeWhatsApp.onTap { engine.pendingLead()?.let { openWhatsAppWithMessage(it.phone) } }
        binding.btnCompleteExport.onTap { exportTodayFromCompleteScreen() }
        binding.btnCompleteNew.onTap { hideCompleteScreen() }
        binding.btnCompleteSheets.onTap {
            hideCompleteScreen()
            startActivity(Intent(this, HistoryActivity::class.java))
        }
        binding.btnSettings.onTap { settingsLauncher.launch(Intent(this, SettingsActivity::class.java)) }
        binding.btnRemoveList.onTap { confirmRemoveList() }

        setLoadButtonActive(false)
        binding.etNumbers.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                // The Load button is only "live" while there is something to load.
                setLoadButtonActive(!s.isNullOrBlank())
                // Always mirror the box into durable storage - this is what survives the app
                // being killed while an image/file picker is open, and what late-arriving OCR
                // results are checked against so nothing silently disappears.
                draftHandler.removeCallbacks(draftSaveRunnable)
                draftHandler.postDelayed(draftSaveRunnable, 500)
            }
        })

        // Restore whatever was in the box before (paste/OCR results not yet loaded into a
        // list) in case this Activity was recreated - e.g. process killed while picking images.
        val draft = numberDraftStore.getDraft()
        if (draft.isNotBlank() && binding.etNumbers.text.isBlank()) {
            binding.etNumbers.setText(draft)
        }

        // Outcome overlay buttons are built dynamically (see renderOutcomeOverlay) so any
        // number of default + custom options fit and adjust automatically.
        renderOutcomeOverlay()

        refreshDashboard()

        if (sessionStore.hasSavedSession()) {
            if (engine.restoreIfAvailable()) {
                adapter.setLeads(engine.leads)
                refreshDashboard()
                Toast.makeText(this, "Your previous session was restored (${engine.restoreSummary ?: "in progress"}). Tap Start to continue. Numbers already called will not be called again.", Toast.LENGTH_LONG).show()
                // If a call had ended but its outcome was never tagged (Stop pressed, app
                // closed, crash, etc.), ask for it right away - don't wait for Start.
                // Exception: if the app was specifically waiting for a WhatsApp return when it
                // got killed, don't show the overlay again - just pick up exactly where it left
                // off (see onResume) instead of making the user redo the WhatsApp step.
                if (engine.isAwaitingWhatsAppReturn()) {
                    pendingInfoOutcome = true
                } else if (engine.pendingLead() != null) {
                    hideKeyboard()
                    showOutcomeOverlay()
                }
            }
        }

    }

    /** Remembers (across app restarts) that the permission dialog was already shown once. */
    private val uiPrefs by lazy { SecurePrefs.open(applicationContext, "autodialer_ui") }

    /** True when Android will no longer show the permission dialog ("Don't ask again" was chosen),
     * so the only way forward is the app's settings page. */
    private fun permissionsBlocked(): Boolean = uiPrefs.getBoolean("permAsked", false) && requiredPermissions.any {
        ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED &&
            !ActivityCompat.shouldShowRequestPermissionRationale(this, it)
    }

    private fun showPermissionSettingsDialog() {
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Permission required")
            .setMessage("AutoDialer needs the Phone permission to place calls. Open Settings > Permissions and allow Phone.")
            .setPositiveButton("Open settings") { _, _ ->
                startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun requestNeededPermissions() {
        val missing = requiredPermissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            uiPrefs.edit().putBoolean("permAsked", true).apply()
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), permissionRequestCode)
        }
    }

    private fun pasteFromClipboard() {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = clipboard.primaryClip
        if (clip != null && clip.itemCount > 0) {
            val text = clip.getItemAt(0).coerceToText(this).toString()
            binding.etNumbers.setText(text)
        } else {
            Toast.makeText(this, "Nothing to paste. Copy your numbers first.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openFilePicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("text/plain", "text/comma-separated-values", "text/csv"))
        }
        filePickerLauncher.launch(intent)
    }

    private fun importNumbersFromFile(uri: Uri) {
        // Reading a big file on the main thread froze the screen - read it in the background.
        Thread {
            try {
                val content = contentResolver.openInputStream(uri)?.use { stream ->
                    stream.bufferedReader().readText()
                }
                runOnUiThread {
                    if (content == null) {
                        if (!isFinishing && !isDestroyed) {
                            Toast.makeText(this, "Could not read this file. Please choose a .txt or .csv file.", Toast.LENGTH_LONG).show()
                        }
                        return@runOnUiThread
                    }
                    if (isFinishing || isDestroyed) {
                        appendToDraftStore(content)
                        return@runOnUiThread
                    }
                    val existing = binding.etNumbers.text.toString()
                    val merged = if (existing.isBlank()) content else "$existing\n$content"
                    binding.etNumbers.setText(merged)
                    Toast.makeText(this, "File imported. Tap the ⬇ icon to load the list.", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        Toast.makeText(this, "Could not read this file. Please choose a .txt or .csv file.", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }.start()
    }

    /** Used when a background import/OCR finishes after this screen was already closed or
     * recreated: the result goes straight into the saved draft so it is never lost - it shows up
     * in the paste box the next time the screen is shown. */
    private fun appendToDraftStore(newText: String) {
        val store = NumberDraftStore(applicationContext)
        val existing = store.getDraft()
        store.setDraft(if (existing.isBlank()) newText else "$existing\n$newText")
    }

    private fun openImagePicker() {
        val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "image/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        imagePickerLauncher.launch(Intent.createChooser(intent, "Select image(s) with numbers"))
    }

    /**
     * Runs on-device OCR (ML Kit, free, works offline) on each selected image, extracts
     * phone-number-like sequences exactly as they appear, and merges the de-duplicated
     * set into the paste box. Numbers are kept exactly as recognized - nothing is invented.
     *
     * Decoding runs off the main thread and downsamples large images first - full-resolution
     * screenshots decoded on the UI thread is what was causing the repeated freezing/lag when
     * a few images were picked at once.
     */
    private fun extractNumbersFromImages(uris: List<Uri>) {
        Toast.makeText(this, "Reading numbers from ${uris.size} image(s)...", Toast.LENGTH_SHORT).show()
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val allNumbers = linkedSetOf<String>()
        val failedCount = java.util.concurrent.atomic.AtomicInteger(0)
        val remaining = java.util.concurrent.atomic.AtomicInteger(uris.size)

        // Called exactly once per image (atomic counter - the old plain counter could be hit
        // from two threads at the same moment). The last one releases the OCR engine and
        // reports the combined result.
        fun oneDone() {
            if (remaining.decrementAndGet() == 0) {
                try {
                    recognizer.close()
                } catch (e: Exception) {
                    // Ignore
                }
                val snapshot = synchronized(allNumbers) { LinkedHashSet(allNumbers) }
                onImagesProcessed(snapshot, failedCount.get())
            }
        }

        Thread {
            uris.forEach { uri ->
                try {
                    val bitmap = decodeSampledBitmap(uri, maxDimension = 2048)
                    if (bitmap == null) {
                        failedCount.incrementAndGet()
                        oneDone()
                        return@forEach
                    }
                    val image = InputImage.fromBitmap(bitmap, 0)
                    recognizer.process(image)
                        .addOnSuccessListener { visionText ->
                            synchronized(allNumbers) {
                                allNumbers.addAll(extractPhoneNumbers(visionText.text))
                            }
                            oneDone()
                        }
                        .addOnFailureListener {
                            failedCount.incrementAndGet()
                            oneDone()
                        }
                } catch (e: Exception) {
                    failedCount.incrementAndGet()
                    oneDone()
                }
            }
        }.start()
    }

    /** Decodes a URI to a Bitmap capped at maxDimension on its longest side, entirely off the
     * main thread - avoids decoding several full-resolution screenshots synchronously, which is
     * what causes the app to freeze/lag when picking multiple images. */
    private fun decodeSampledBitmap(uri: Uri, maxDimension: Int): android.graphics.Bitmap? {
        return try {
            val boundsOptions = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use {
                android.graphics.BitmapFactory.decodeStream(it, null, boundsOptions)
            }
            var sampleSize = 1
            val (w, h) = boundsOptions.outWidth to boundsOptions.outHeight
            if (w > 0 && h > 0) {
                while ((w / sampleSize) > maxDimension || (h / sampleSize) > maxDimension) {
                    sampleSize *= 2
                }
            }
            val decodeOptions = android.graphics.BitmapFactory.Options().apply { inSampleSize = sampleSize }
            contentResolver.openInputStream(uri)?.use {
                android.graphics.BitmapFactory.decodeStream(it, null, decodeOptions)
            }
        } catch (e: Exception) {
            null
        }
    }

    // Parsing lives in NumberParser (regular expressions are built once, not per line).
    private fun extractPhoneNumbers(text: String): Set<String> = NumberParser.extractPhoneNumbers(text)

    private fun onImagesProcessed(numbers: Set<String>, failedCount: Int) {
        runOnUiThread {
            val screenGone = isFinishing || isDestroyed
            if (numbers.isEmpty()) {
                if (screenGone) return@runOnUiThread
                val msg = if (failedCount > 0)
                    "Could not read $failedCount image(s). Try a clear screenshot instead of a cropped or rotated photo."
                else "No valid phone numbers were found in the image(s)."
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                return@runOnUiThread
            }
            val newText = numbers.joinToString("\n")
            if (screenGone) {
                // The screen was closed/recreated while OCR was running - keep the result in
                // the saved draft instead of dropping it.
                appendToDraftStore(newText)
                return@runOnUiThread
            }
            val existing = binding.etNumbers.text.toString()
            val merged = if (existing.isBlank()) newText else "$existing\n$newText"
            binding.etNumbers.setText(merged)
            val summary = StringBuilder("${numbers.size} number(s) found (duplicates removed)")
            if (failedCount > 0) summary.append(", $failedCount image(s) could not be read")
            summary.append(". Tap the ⬇ icon to load the list.")
            Toast.makeText(this, summary.toString(), Toast.LENGTH_LONG).show()
        }
    }

    /** Bottom button while no list is loaded: grey "Load numbers to start" until something is typed or pasted. */
    private fun setLoadButtonActive(active: Boolean) {
        binding.btnLoadListTop.apply {
            setBackgroundResource(if (active) R.drawable.ad_btn_primary else R.drawable.ad_btn_disabled)
            setTextColor(if (active) android.graphics.Color.WHITE else android.graphics.Color.parseColor("#7B82A8"))
            text = if (active) "Load numbers" else "Load numbers to start"
            elevation = if (active) dp(6).toFloat() else 0f
        }
    }

    private fun showBatchLimitDialog() {
        val editText = android.widget.EditText(this)
        editText.inputType = android.text.InputType.TYPE_CLASS_NUMBER
        editText.setText(if (batchTargetPref > 0) batchTargetPref.toString() else "")
        editText.hint = "0 = no limit (call the whole list)"
        editText.setPadding(48, 32, 48, 32)
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Batch limit")
            .setView(editText)
            .setPositiveButton("Save") { _, _ ->
                batchTargetPref = editText.text.toString().trim().toIntOrNull() ?: 0
                Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun extractLeadsFromLine(line: String, startIndex: Int): List<Lead> =
        NumberParser.extractLeadsFromLine(line, startIndex)

    private fun loadNumbersFromInput() {
        if (engine.hasActiveList()) {
            Toast.makeText(
                this,
                "Your current list is not finished yet. Complete it, or remove it, before loading a new one.",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        val raw = binding.etNumbers.text.toString()
        if (raw.isBlank()) {
            Toast.makeText(this, "Paste or type some numbers first.", Toast.LENGTH_SHORT).show()
            return
        }
        hideKeyboard()
        // Permanent, all-time exclusion: once a number has ever been called through this app (any day,
        // any past list) it can never be loaded again - the hard guarantee that nobody is called twice.
        val report = ImportAnalyzer.analyze(raw, callLogStore.allCalledPhones())
        binding.tvDuplicateInfo.text = ""
        binding.tvDuplicateInfo.visibility = android.view.View.GONE
        showImportCheck(report)
    }

    /** Bottom sheet: what will be loaded, what was skipped and why, and the consent confirmation. */
    private fun showImportCheck(report: ImportReport) {
        val view = layoutInflater.inflate(R.layout.dialog_import_check, null)
        val dialog = android.app.Dialog(this, R.style.AdBottomSheetDialog)
        dialog.setContentView(view)
        dialog.window?.apply {
            setGravity(android.view.Gravity.BOTTOM)
            setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        val skippedTotal = report.skipped.size + report.alreadyCalled
        val found = report.ready.size + report.duplicates + skippedTotal
        view.findViewById<android.widget.TextView>(R.id.tvImportTitle).text =
            if (found == 1) "1 number found" else "$found numbers found"
        view.findViewById<android.widget.TextView>(R.id.tvImportReady).text = report.ready.size.toString()
        view.findViewById<android.widget.TextView>(R.id.tvImportDupes).text = report.duplicates.toString()
        view.findViewById<android.widget.TextView>(R.id.tvImportSkipped).text = skippedTotal.toString()

        // skipped entries with their reasons
        val list = view.findViewById<android.widget.LinearLayout>(R.id.llSkippedList)
        val rows = report.skipped.take(MAX_SKIPPED_ROWS).map { it.text to it.reason }.toMutableList()
        if (report.skipped.size > MAX_SKIPPED_ROWS) {
            rows.add("+${report.skipped.size - MAX_SKIPPED_ROWS} more" to "Not valid mobile numbers")
        }
        if (report.alreadyCalled > 0) {
            rows.add("${report.alreadyCalled} number(s)" to "Already called earlier - never called twice")
        }
        rows.forEach { (title, reason) -> list.addView(skippedRow(title, reason)) }
        if (rows.isEmpty()) {
            view.findViewById<android.view.View>(R.id.tvSkippedHeading).visibility = android.view.View.GONE
            view.findViewById<android.view.View>(R.id.svSkipped).visibility = android.view.View.GONE
        } else if (rows.size > 4) {
            view.findViewById<android.view.View>(R.id.svSkipped).layoutParams.height = dp(210)
        }

        val consent = view.findViewById<android.widget.TextView>(R.id.tvImportConsent)
        val confirm = view.findViewById<android.widget.TextView>(R.id.btnImportConfirm)
        if (report.ready.isEmpty()) {
            consent.visibility = android.view.View.GONE
            confirm.text = "Close"
            confirm.onTap { dialog.dismiss() }
        } else {
            consent.text = "Please confirm you are authorized to contact these ${report.ready.size} numbers."
            confirm.text = "Confirm and load ${report.ready.size}"
            confirm.onTap {
                dialog.dismiss()
                engine.loadLeads(report.ready, "Session ${System.currentTimeMillis()}")
                adapter.setLeads(engine.leads)
                binding.etNumbers.setText("") // these numbers are now a committed list, not a draft
                refreshDashboard()
                Toast.makeText(this, "${report.ready.size} numbers loaded.", Toast.LENGTH_SHORT).show()
            }
        }
        dialog.show()
    }

    private fun skippedRow(title: String, reason: String): android.view.View {
        val row = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.ad_skip_row)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            layoutParams = android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        val dot = android.view.View(this).apply {
            setBackgroundResource(R.drawable.ad_circle_red_dot)
            layoutParams = android.widget.LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(12) }
        }
        val texts = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.VERTICAL }
        texts.addView(android.widget.TextView(this).apply {
            text = title
            textSize = 12.5f
            setTextColor(android.graphics.Color.parseColor("#1F2A5C"))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        texts.addView(android.widget.TextView(this).apply {
            text = reason
            textSize = 10.5f
            setTextColor(android.graphics.Color.parseColor("#7B82A8"))
        })
        row.addView(dot)
        row.addView(texts)
        return row
    }

    private fun onStartClicked() {
        hideKeyboard()
        if (!subscriptionManager.hasAccess()) {
            Toast.makeText(this, "Your plan has expired. Please choose a plan to continue.", Toast.LENGTH_LONG).show()
            startActivity(Intent(this, SubscriptionActivity::class.java))
            return
        }
        if (engine.leads.isEmpty()) {
            Toast.makeText(this, "Please load a list of numbers first.", Toast.LENGTH_SHORT).show()
            return
        }
        val missing = requiredPermissions.any {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing) {
            if (permissionsBlocked()) {
                showPermissionSettingsDialog()
            } else {
                requestNeededPermissions()
                Toast.makeText(this, "Please allow the phone permission to start calling.", Toast.LENGTH_SHORT).show()
            }
            return
        }
        engine.batchTarget = batchTargetPref
        // At the moment it matters: explain + offer the battery exemption (never blocks - "Not now" still starts).
        BatteryExemptionFlow.gateThen(this) { engine.start() }
    }

    private fun confirmRemoveList() {
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Remove current list?")
            .setMessage("Numbers already called stay saved in Call Sheets. Numbers not yet called will be discarded.")
            .setPositiveButton("Remove") { _, _ ->
                engine.removeCurrentList()
                clearListUi()
                Toast.makeText(this, "List removed", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** Resets the number-entry UI so a fresh list can be pasted/loaded. */
    private fun clearListUi() {
        binding.etNumbers.setText("")
        binding.tvDuplicateInfo.text = ""
        adapter.setLeads(engine.leads)
        binding.overlayOutcome.visibility = android.view.View.GONE
        sessionRunning = false
        stopCallTimer(freeze = false)
        setLoadButtonActive(false)
        refreshDashboard()
    }

    private fun selectOutcomeAndHide(outcomeId: String) {
        binding.overlayOutcome.visibility = android.view.View.GONE
        if (outcomeId == Outcome.INFO.id) {
            // Don't dial the next number yet - open WhatsApp first and wait for the user to
            // actually tap Send and come back to the app (see onResume). Dialing immediately
            // here would fire the next call while WhatsApp is still on screen.
            val lead = engine.pendingLead()
            if (lead != null) {
                pendingInfoOutcome = true
                engine.markAwaitingWhatsAppReturn()
                openWhatsAppWithMessage(lead.phone)
            } else {
                engine.selectOutcome(outcomeId)
            }
        } else {
            engine.selectOutcome(outcomeId)
        }
    }

    /** Opens WhatsApp Business directly on this number's chat with the info message pre-filled
     *  (editable, just needs Send). Falls back to regular WhatsApp only if Business isn't installed. */
    private fun openWhatsAppWithMessage(phone: String) {
        val withCountryCode = PhoneUtils.toWhatsAppId(phone)
        val message = infoMessageStore.getMessage()
        val encodedMessage = java.net.URLEncoder.encode(message, "UTF-8")
        val uri = Uri.parse("https://wa.me/$withCountryCode?text=$encodedMessage")

        val packagesInPriorityOrder = listOf("com.whatsapp.w4b", "com.whatsapp")
        for (pkg in packagesInPriorityOrder) {
            try {
                val intent = Intent(Intent.ACTION_VIEW, uri)
                intent.setPackage(pkg)
                startActivity(intent)
                return
            } catch (e: android.content.ActivityNotFoundException) {
                // try next package
            }
        }
        // Neither WhatsApp Business nor regular WhatsApp found under those package names -
        // let Android pick whatever handles wa.me links (last resort).
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (e2: android.content.ActivityNotFoundException) {
            Toast.makeText(this, "WhatsApp is not installed on this phone.", Toast.LENGTH_SHORT).show()
        }
    }

    /** Editable from Settings > Edit Info Message. */
    private fun showEditInfoMessageDialog() {
        val editText = android.widget.EditText(this)
        editText.setText(infoMessageStore.getMessage())
        editText.setPadding(48, 32, 48, 32)
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Info message (WhatsApp)")
            .setView(editText)
            .setPositiveButton("Save") { _, _ ->
                infoMessageStore.setMessage(editText.text.toString())
                Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /**
     * Builds the outcome overlay buttons at runtime (2 per row) from whatever outcomes
     * currently exist (4 defaults + any custom ones the user added). This is what lets
     * the layout adjust automatically instead of being stuck at a fixed 4 boxes.
     */
    private fun renderOutcomeOverlay() {
        val container = binding.outcomeButtonsContainer
        container.removeAllViews()
        val outcomes = outcomeStore.allOutcomes()

        outcomes.chunked(2).forEach { rowOutcomes ->
            val row = android.widget.LinearLayout(this).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
                layoutParams = android.widget.LinearLayout.LayoutParams(
                    android.widget.LinearLayout.LayoutParams.MATCH_PARENT, dp(60)
                ).apply { topMargin = dp(6); bottomMargin = dp(6) }
            }
            rowOutcomes.forEachIndexed { i, outcome ->
                val button = android.widget.TextView(this).apply {
                    text = outcome.label
                    setTextColor(outcome.textColor())
                    textSize = 16f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    gravity = android.view.Gravity.CENTER
                    val bg = android.graphics.drawable.GradientDrawable()
                    bg.cornerRadius = dp(18).toFloat()
                    bg.setColor(outcome.color())
                    background = bg
                    layoutParams = android.widget.LinearLayout.LayoutParams(
                        0, android.widget.LinearLayout.LayoutParams.MATCH_PARENT, 1f
                    ).apply {
                        if (i == 0) marginEnd = dp(6) else marginStart = dp(6)
                    }
                    onTap { selectOutcomeAndHide(outcome.id) }
                    if (outcome.id == Outcome.INFO.id) {
                        setOnLongClickListener { showEditInfoMessageDialog(); true }
                    }
                }
                row.addView(button)
            }
            container.addView(row)
        }
    }

    /** Fills in who the finished call was with, then shows the outcome sheet. */
    private fun showOutcomeOverlay() {
        val lead = engine.pendingLead()
        binding.tvOutcomeSubtitle.text = if (lead == null) "" else {
            val name = lead.name?.takeIf { it.isNotBlank() }
            if (name != null) "$name  |  ${PhoneUtils.display(lead.phone)}" else PhoneUtils.display(lead.phone)
        }
        binding.overlayOutcome.visibility = android.view.View.VISIBLE
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun showManageOutcomesDialog() {
        val view = layoutInflater.inflate(R.layout.dialog_manage_outcomes, null)
        val etLabel = view.findViewById<android.widget.EditText>(R.id.etNewOutcomeLabel)
        val btnAdd = view.findViewById<android.widget.TextView>(R.id.btnAddOutcome)
        val addRow = view.findViewById<android.view.View>(R.id.llAddOutcome)
        val btnShowAdd = view.findViewById<android.view.View>(R.id.btnShowAddOutcome)
        val container = view.findViewById<android.widget.LinearLayout>(R.id.existingOutcomesContainer)
        val btnClose = view.findViewById<android.view.View>(R.id.btnCloseManageOutcomes)

        val dialog = AppCompatDialog(this, R.style.AdFullScreenDialog)
        dialog.setContentView(view)
        dialog.window?.apply {
            setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
            setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }

        fun refreshList() {
            container.removeAllViews()
            outcomeStore.allOutcomes().forEach { outcome ->
                val row = android.widget.LinearLayout(this).apply {
                    orientation = android.widget.LinearLayout.HORIZONTAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    setBackgroundResource(R.drawable.ad_card_16)
                    elevation = dp(2).toFloat()
                    setPadding(dp(16), 0, dp(16), 0)
                    layoutParams = android.widget.LinearLayout.LayoutParams(
                        android.widget.LinearLayout.LayoutParams.MATCH_PARENT, dp(56)
                    ).apply { bottomMargin = dp(10) }
                }
                val dot = android.view.View(this).apply {
                    val bg = android.graphics.drawable.GradientDrawable()
                    bg.shape = android.graphics.drawable.GradientDrawable.OVAL
                    bg.setColor(outcome.color())
                    background = bg
                    layoutParams = android.widget.LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(14) }
                }
                val label = android.widget.TextView(this).apply {
                    text = outcome.label
                    textSize = 14.5f
                    setTextColor(android.graphics.Color.parseColor("#1F2A5C"))
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    layoutParams = android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                row.addView(dot)
                row.addView(label)
                if (outcome.isCustom) {
                    val remove = android.widget.ImageView(this).apply {
                        setImageResource(R.drawable.ic_close)
                        setColorFilter(android.graphics.Color.parseColor("#FF3B5C"))
                        contentDescription = "Remove"
                        setPadding(dp(8), dp(8), dp(8), dp(8))
                        layoutParams = android.widget.LinearLayout.LayoutParams(dp(40), dp(40))
                        onTap {
                            outcomeStore.deleteCustom(outcome.id)
                            refreshList()
                            renderOutcomeOverlay()
                        }
                    }
                    row.addView(remove)
                } else {
                    row.addView(android.widget.TextView(this).apply {
                        text = "Default"
                        textSize = 10.5f
                        setTypeface(typeface, android.graphics.Typeface.BOLD)
                        gravity = android.view.Gravity.CENTER
                        setPadding(dp(12), 0, dp(12), 0)
                        minHeight = dp(24)
                        softChip(android.graphics.Color.parseColor("#7B82A8"))
                    })
                }
                container.addView(row)
            }
        }
        refreshList()

        btnShowAdd.onTap {
            addRow.visibility = android.view.View.VISIBLE
            btnShowAdd.visibility = android.view.View.GONE
            etLabel.requestFocus()
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
            imm.showSoftInput(etLabel, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
        }
        btnAdd.onTap {
            val added = outcomeStore.addCustom(etLabel.text.toString())
            if (added != null) {
                etLabel.setText("")
                addRow.visibility = android.view.View.GONE
                btnShowAdd.visibility = android.view.View.VISIBLE
                refreshList()
                renderOutcomeOverlay()
                Toast.makeText(this, "'${added.label}' added", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Please enter a name for the outcome.", Toast.LENGTH_SHORT).show()
            }
        }
        btnClose.onTap { dialog.dismiss() }

        dialog.show()
    }

    /**
     * Drives everything that depends on the current state:
     *   no list  -> header + stats + add-numbers card, grey/active "Load numbers" button
     *   list     -> header summary, list with Remove, "Start calling" button
     *   calling  -> dark header with LIVE, call card with progress, Pause / Stop, UP NEXT / DONE
     */
    private fun refreshDashboard() {
        val leads = engine.leads
        val total = leads.size
        val completed = leads.count { it.status == CallSequencer.Status.COMPLETED }
        val skipped = leads.count { it.status == CallSequencer.Status.SKIPPED }
        val pending = leads.count { it.status == CallSequencer.Status.PENDING }
        val done = completed + skipped

        val hasList = engine.hasActiveList()
        if (hasList) leadsSnapshot = leads.toList()
        val running = sessionRunning && hasList
        val visible = android.view.View.VISIBLE
        val gone = android.view.View.GONE

        // header
        binding.headerBlock.setBackgroundResource(if (running) R.drawable.ad_header_dark_bg else R.drawable.ad_header_bg)
        binding.headerBlock.minimumHeight = dp(if (running) 120 else 150)
        window.statusBarColor = android.graphics.Color.parseColor(if (running) "#2A3680" else "#6D63F5")
        binding.tvHeaderTitle.text = if (running) "Calling" else "AutoDialer"
        binding.tvListSummaryCount.visibility = if (running) gone else visible
        binding.tvListSummaryCount.text = if (hasList) "$total numbers  |  $done called" else "Ready to call?"
        binding.planPill.visibility = if (running) gone else visible
        binding.tvPlanPill.text = subscriptionManager.planPillLabel()
        binding.btnSettings.visibility = if (running) gone else visible
        binding.liveBadge.visibility = if (running) visible else gone

        // stats (home)
        binding.statsRow.visibility = if (running) gone else visible
        if (!running) {
            val today = callLogStore.loadDay(callLogStore.todayKey())
            binding.tvStatCalls.text = today.size.toString()
            binding.tvStatPositive.text = today.count { it.outcome == Outcome.POSITIVE.id }.toString()
            binding.tvStatPending.text = pending.toString()
        }

        // calling card
        binding.llCallingPanel.visibility = if (running) visible else gone
        if (running) {
            val percent = if (total == 0) 0 else (done * 100) / total
            binding.pbCalls.progress = percent
            binding.tvCallProgress.text = "$done of $total called"
            binding.tvCallPercent.text = "$percent%"
        }

        // list + add area + bottom bar
        binding.llListSummary.visibility = if (hasList && !running) visible else gone
        binding.llPasteArea.visibility = if (hasList) gone else visible
        binding.btnLoadListTop.visibility = if (hasList) gone else visible
        binding.dockControls.visibility = if (hasList && !running) visible else gone
        binding.bottomBar.visibility = if (running) gone else visible
        binding.tvStartLabel.text = if (done > 0) "Resume calling" else "Start calling"
        adapter.setGrouped(running)
    }

    private fun updateCallTimer() {
        val seconds = if (callStartedAt > 0) (System.currentTimeMillis() - callStartedAt) / 1000 else 0
        binding.tvCallTimer.text = String.format("%02d:%02d", seconds / 60, seconds % 60)
    }

    private fun startCallTimer() {
        callStartedAt = System.currentTimeMillis()
        timerHandler.removeCallbacks(timerRunnable)
        timerHandler.post(timerRunnable)
    }

    /** Stops the ticking. With [freeze] the call's length is recorded for the "average call" figure. */
    private fun stopCallTimer(freeze: Boolean) {
        timerHandler.removeCallbacks(timerRunnable)
        if (freeze && callStartedAt > 0) {
            updateCallTimer()
            callDurationsMs.add(System.currentTimeMillis() - callStartedAt)
            callStartedAt = 0
        } else if (!freeze) {
            callStartedAt = 0
        }
    }

    // ---------- list complete screen ----------

    private fun showCompleteScreen() {
        val leads = leadsSnapshot
        binding.tvCompleteCalled.text = leads.count { it.status == CallSequencer.Status.COMPLETED }.toString()
        binding.tvCompletePositive.text = leads.count { it.outcome == Outcome.POSITIVE.id }.toString()
        binding.tvCompleteInfo.text = leads.count { it.outcome == Outcome.INFO.id }.toString()
        binding.tvCompleteNo.text = leads.count { it.outcome == Outcome.NO.id }.toString()
        if (callDurationsMs.isNotEmpty()) {
            val avgSeconds = callDurationsMs.average().toLong() / 1000
            binding.tvCompleteAvg.text = "Average call  |  " + if (avgSeconds >= 60) "${avgSeconds / 60}m ${avgSeconds % 60}s" else "${avgSeconds}s"
            binding.tvCompleteAvg.visibility = android.view.View.VISIBLE
            binding.dividerComplete.visibility = android.view.View.VISIBLE
        } else {
            binding.tvCompleteAvg.visibility = android.view.View.GONE
            binding.dividerComplete.visibility = android.view.View.GONE
        }
        callDurationsMs.clear()
        window.statusBarColor = android.graphics.Color.parseColor("#6D63F5")
        binding.completeOverlay.visibility = android.view.View.VISIBLE
        completeBackCallback.isEnabled = true
    }

    private fun hideCompleteScreen() {
        binding.completeOverlay.visibility = android.view.View.GONE
        completeBackCallback.isEnabled = false
    }

    private fun exportTodayFromCompleteScreen() {
        val today = callLogStore.todayKey()
        val entries = callLogStore.loadDay(today)
        if (entries.isEmpty()) {
            Toast.makeText(this, "There is nothing to export yet.", Toast.LENGTH_SHORT).show()
        } else if (!CallLogCsv.share(this, today, entries)) {
            Toast.makeText(this, "Could not export the file. Please try again.", Toast.LENGTH_LONG).show()
        }
    }

    // ---------- CallEngineListener ----------

    override fun onLeadUpdated(index: Int, status: CallSequencer.Status) {
        runOnUiThread {
            adapter.refreshRow(index)
            refreshDashboard()
        }
    }

    override fun onDialing(index: Int, lead: Lead) {
        runOnUiThread {
            sessionRunning = true
            val name = lead.name?.takeIf { it.isNotBlank() }
            binding.tvCallAvatar.text = (name ?: lead.phone).trim().firstOrNull()?.uppercaseChar()?.toString() ?: "#"
            binding.tvCallName.text = name ?: PhoneUtils.display(lead.phone)
            binding.tvCallPhone.text = PhoneUtils.display(lead.phone)
            startCallTimer()
            refreshDashboard()
        }
    }

    override fun onCallEndedAwaitingOutcome(index: Int) {
        runOnUiThread {
            hideKeyboard()
            stopCallTimer(freeze = true)
            showOutcomeOverlay()
        }
    }

    private fun hideKeyboard() {
        currentFocus?.let { focusedView ->
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
            imm.hideSoftInputFromWindow(focusedView.windowToken, 0)
            focusedView.clearFocus()
        }
    }

    override fun onBatchComplete(callsDone: Int) {
        runOnUiThread {
            sessionRunning = false
            stopCallTimer(freeze = false)
            Toast.makeText(this, "Batch limit of $callsDone calls reached. Tap Start to continue.", Toast.LENGTH_LONG).show()
            refreshDashboard()
        }
    }

    override fun onSessionPaused() {
        runOnUiThread {
            sessionRunning = false
            stopCallTimer(freeze = false)
            refreshDashboard()
        }
    }

    override fun onSessionResumed() {
        runOnUiThread {
            sessionRunning = true
            refreshDashboard()
        }
    }

    override fun onSessionStopped() {
        runOnUiThread {
            sessionRunning = false
            stopCallTimer(freeze = false)
            binding.overlayOutcome.visibility = android.view.View.GONE
            refreshDashboard()
        }
    }

    override fun onSessionComplete() {
        runOnUiThread {
            sessionRunning = false
            stopCallTimer(freeze = true)
            showCompleteScreen() // uses the snapshot - the engine has already cleared its own list
            clearListUi()
        }
    }

    override fun onEngineError(message: String) {
        runOnUiThread {
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        }
    }

    override fun onLog(message: String) {
        // Minimal for this scope.
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == permissionRequestCode) {
            val allGranted = grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }
            if (allGranted) requestNotificationPermissionOnce()
            if (!allGranted) {
                if (permissionsBlocked()) showPermissionSettingsDialog()
                else Toast.makeText(this, "Phone and call permissions are required for AutoDialer to work.", Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        subscriptionManager.refreshStatusInBackground()
        if (::engine.isInitialized) refreshDashboard()
        // Catches the case where OCR/file-import finished AFTER this Activity got recreated
        // (e.g. app was killed in the background while picking images) - the result was saved
        // straight to the draft store, so pull it in now instead of it looking "missing".
        val draft = numberDraftStore.getDraft()
        if (draft != binding.etNumbers.text.toString()) {
            binding.etNumbers.setText(draft)
        }
        if (pendingInfoOutcome && ::engine.isInitialized) {
            pendingInfoOutcome = false
            engine.selectOutcome(Outcome.INFO.id)
        }
        authManager.checkSessionInBackground {
            runOnUiThread {
                Toast.makeText(this, "You were signed out because this account was opened on another device.", Toast.LENGTH_LONG).show()
                authManager.logout()
                if (::engine.isInitialized) engine.stop()
                startActivity(Intent(this, LoginActivity::class.java))
                finish()
            }
        }
    }

    /** The "dialer is running" notification needs this on Android 13+. Denying it never blocks dialing -
     * the foreground service still protects the session, the notification is just hidden. */
    private fun requestNotificationPermissionOnce() {
        // Never overlap with the Call / Phone-state request: a second request while one dialog is open cancels it.
        val requiredGranted = requiredPermissions.all {
            androidx.core.content.ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }
        if (requiredGranted && android.os.Build.VERSION.SDK_INT >= 33 &&
            androidx.core.content.ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            androidx.core.app.ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 102)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        draftHandler.removeCallbacks(draftSaveRunnable)
        timerHandler.removeCallbacks(timerRunnable)
        // Guarded: if this Activity is being torn down before `engine` was ever set up (e.g.
        // it redirected straight to SubscriptionActivity because there's no active plan yet -
        // right after login, before engine = CallEngine(...) runs), engine.teardown() would
        // throw and crash the app every single time. This is exactly that safety check.
        if (::engine.isInitialized) engine.teardown()
    }

    override fun onPause() {
        super.onPause()
        draftHandler.removeCallbacks(draftSaveRunnable)
        saveDraftNow()
        // Final safety net: force a save the instant the app leaves the foreground (which
        // happens on every single call, since dialing switches to the Phone app) - so even in
        // the worst case, timing-wise, nothing is ever left un-saved.
        if (::engine.isInitialized) engine.persist()
    }
}
