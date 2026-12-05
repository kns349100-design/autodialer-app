package com.autodialer.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.autodialer.app.databinding.ActivitySettingsBinding

/**
 * Light, card-based settings screen (see activity_settings.xml) that replaced the old
 * PopupMenu. Simple navigation items (Sheets/Dashboard/Plan) are handled directly here.
 * Items that need MainActivity's own state (its dialogs read/write in-memory stores that
 * live on MainActivity) are reported back via setResult() + an action extra, and
 * MainActivity opens the actual dialog in onActivityResult - this avoids duplicating any
 * of that logic here or exposing MainActivity internals just for this screen.
 */
class SettingsActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_ACTION = "settings_action"
        const val ACTION_EDIT_INFO_MESSAGE = "edit_info_message"
        const val ACTION_CUSTOM_OUTCOME = "custom_outcome"
        const val ACTION_BATCH_LIMIT = "batch_limit"

        private const val COLOR_BLUE = 0xFF4B6FFF.toInt()
        private const val COLOR_VIOLET = 0xFF8B5CF6.toInt()
        private const val COLOR_GREEN = 0xFF2ED47A.toInt()
        private const val COLOR_RED = 0xFFFF3B5C.toInt()
        private const val COLOR_GREY = 0xFF7B82A8.toInt()
    }

    private lateinit var binding: ActivitySettingsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyHeaderStatusBar()

        binding.btnBack.onTap { finish() }

        // GENERAL
        setupRow(binding.rowSheets, R.drawable.ic_calendar, "Call Sheets", "Day-wise call records") {
            startActivity(Intent(this, HistoryActivity::class.java))
        }
        setupRow(binding.rowDashboard, R.drawable.ic_sliders, "Call Dashboard", "Today at a glance") {
            startActivity(Intent(this, CallLogActivity::class.java))
        }
        setupRow(binding.rowPlan, R.drawable.ic_bolt, "Plan", SubscriptionManager(this).planSummaryForSettings(), violet = true) {
            startActivity(Intent(this, SubscriptionActivity::class.java))
        }

        // CALLING
        setupRow(binding.rowInfoMessage, R.drawable.ic_message, "Follow-up message", "WhatsApp template") {
            finishWithAction(ACTION_EDIT_INFO_MESSAGE)
        }
        setupRow(binding.rowCustomOutcome, R.drawable.ic_sliders, "Call outcomes", "Customize how calls flow") {
            finishWithAction(ACTION_CUSTOM_OUTCOME)
        }
        setupRow(binding.rowBatchLimit, R.drawable.ic_stop, "Batch limit", "Calls per session before pausing") {
            finishWithAction(ACTION_BATCH_LIMIT)
        }
        setupRow(binding.rowBattery, R.drawable.ic_battery, "Keep app running", "Stop the phone closing the app") {
            requestIgnoreBatteryOptimizations()
        }

        // Sign out (red row, signed-in email on the right)
        val email = AuthManager(this).email()
        binding.rowAccount.root.setBackgroundResource(R.drawable.ad_btn_red_faint)
        binding.rowAccount.root.elevation = 0f
        binding.rowAccount.rowIconChip.setBackgroundResource(R.drawable.ad_icon_chip_red)
        binding.rowAccount.rowIcon.setImageResource(R.drawable.ic_logout)
        binding.rowAccount.rowIcon.setColorFilter(COLOR_RED)
        binding.rowAccount.rowTitle.text = "Sign out"
        binding.rowAccount.rowTitle.setTextColor(COLOR_RED)
        binding.rowAccount.rowSubtitle.visibility = View.GONE
        binding.rowAccount.rowChevron.visibility = View.GONE
        binding.rowAccount.rowChip.apply {
            text = if (email.isBlank()) "Not signed in" else email
            textSize = 10.5f
            setTextColor(COLOR_GREY)
            visibility = View.VISIBLE
        }
        binding.rowAccount.root.onTap { confirmSignOut() }
    }

    override fun onResume() {
        super.onResume()
        // Refresh the live plan status every time this screen is shown - e.g. after coming back
        // from buying or redeeming a plan.
        val plan = SubscriptionManager(this)
        binding.rowPlan.rowSubtitle.text = plan.planSummaryForSettings()
        binding.rowPlan.rowChip.apply {
            if (plan.hasPaidPlan() || plan.isTrialActive()) {
                text = "Active"
                textSize = 10f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setPadding(dp(12), 0, dp(12), 0)
                minHeight = dp(22)
                gravity = android.view.Gravity.CENTER
                softChip(COLOR_GREEN)
                visibility = View.VISIBLE
            } else {
                visibility = View.GONE
            }
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun confirmSignOut() {
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Sign out?")
            .setMessage("You will need to sign in again with an email OTP. Your plan stays safely on your account. A running call list will stop.")
            .setPositiveButton("Sign out") { _, _ ->
                AuthManager(this).logout()
                startActivity(
                    Intent(this, LoginActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                )
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun setupRow(
        row: com.autodialer.app.databinding.RowSettingsItemBinding,
        icon: Int,
        title: String,
        subtitle: String,
        violet: Boolean = false,
        onClick: () -> Unit
    ) {
        row.rowIcon.setImageResource(icon)
        if (violet) {
            row.rowIconChip.setBackgroundResource(R.drawable.ad_icon_chip_violet)
            row.rowIcon.setColorFilter(COLOR_VIOLET)
        } else {
            row.rowIcon.setColorFilter(COLOR_BLUE)
        }
        row.rowTitle.text = title
        row.rowSubtitle.text = subtitle
        row.root.onTap { onClick() }
    }

    private fun finishWithAction(action: String) {
        setResult(RESULT_OK, Intent().putExtra(EXTRA_ACTION, action))
        finish()
    }

    /** Self-contained (doesn't need any MainActivity state), so handled directly here rather
     * than round-tripping through onActivityResult like the dialog-based items above. */
    private fun requestIgnoreBatteryOptimizations() {
        BatteryExemptionFlow.openFromSettings(this)
    }
}
