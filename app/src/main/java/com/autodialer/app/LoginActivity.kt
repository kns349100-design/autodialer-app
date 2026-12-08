package com.autodialer.app

import android.content.ClipboardManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.OvalShape
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import com.autodialer.app.databinding.ActivityLoginBinding

/**
 * Login with email + OTP (mailed by the backend). A correct OTP makes this device the only
 * active device for that email.
 *
 * Screen 1: email card + round "send" button.
 * Screen 2: six OTP boxes with a built-in number pad. The code is verified automatically as soon
 * as the 6th digit is entered. The OTP step survives leaving the app (e.g. to read the mail) and
 * a freshly copied code is pasted automatically.
 */
class LoginActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLoginBinding
    private lateinit var authManager: AuthManager
    private val handler = Handler(Looper.getMainLooper())
    private var slowHintRunnable: Runnable? = null
    private var countdownRunnable: Runnable? = null
    private var busy = false

    /** Digits entered so far (0..6). */
    private val otp = StringBuilder()
    private lateinit var otpBoxes: List<TextView>

    private val pendingPrefs by lazy { SecurePrefs.open(applicationContext, "login_pending") }

    /** While the OTP step is open, Back returns to the email step instead of leaving the app. */
    private val backToEmailCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = backToEmailEntry()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLoginBinding.inflate(layoutInflater)
        setContentView(binding.root)

        authManager = AuthManager(this)

        if (authManager.isLoggedIn()) {
            goToMain()
            return
        }

        // light status-bar icons on the gradient header
        window.statusBarColor = 0xFF6D63F5.toInt()
        WindowCompat.getInsetsController(window, binding.root).isAppearanceLightStatusBars = false

        otpBoxes = listOf(
            binding.otpBox0, binding.otpBox1, binding.otpBox2,
            binding.otpBox3, binding.otpBox4, binding.otpBox5
        )
        onBackPressedDispatcher.addCallback(this, backToEmailCallback)
        applyDesign()

        binding.btnSendOtp.onTap { requestOtp() }
        binding.btnResendOtp.onTap { requestOtp() }
        binding.btnBack.onTap { backToEmailEntry() }
        binding.btnChangeEmail.onTap { backToEmailEntry() }

        // keyboard "Send" key on the email field = send OTP
        binding.etEmail.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND || actionId == EditorInfo.IME_ACTION_DONE) {
                requestOtp(); true
            } else false
        }

        // built-in number pad
        listOf(
            binding.key0 to "0", binding.key1 to "1", binding.key2 to "2", binding.key3 to "3",
            binding.key4 to "4", binding.key5 to "5", binding.key6 to "6", binding.key7 to "7",
            binding.key8 to "8", binding.key9 to "9"
        ).forEach { (key, digit) -> key.onTap { addDigit(digit) } }
        binding.keyBackspace.onTap { removeDigit() }

        renderOtpBoxes()
        restorePendingOtpStep()
    }

    override fun onDestroy() {
        super.onDestroy()
        cancelSlowHint()
        stopCountdown()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && ::binding.isInitialized) pasteFreshOtpFromClipboard()
    }

    // ---------------------------------------------------------------- OTP boxes

    private fun addDigit(digit: String) {
        if (busy || otp.length >= OTP_LENGTH) return
        otp.append(digit)
        renderOtpBoxes()
        if (otp.length == OTP_LENGTH) verifyOtp() // verify automatically on the 6th digit
    }

    private fun removeDigit() {
        if (busy || otp.isEmpty()) return
        otp.deleteCharAt(otp.length - 1)
        renderOtpBoxes()
    }

    private fun setOtp(code: String) {
        otp.setLength(0)
        otp.append(code.filter { it.isDigit() }.take(OTP_LENGTH))
        renderOtpBoxes()
        if (otp.length == OTP_LENGTH && !busy) verifyOtp()
    }

    private fun renderOtpBoxes() {
        otpBoxes.forEachIndexed { i, box ->
            box.text = if (i < otp.length) otp[i].toString() else ""
            box.background = when {
                i < otp.length -> otpBoxBackground(filled = true, active = false)
                i == otp.length && !busy -> otpBoxBackground(filled = false, active = true)
                else -> otpBoxBackground(filled = false, active = false)
            }
        }
    }

    // ---------------------------------------------------------------- look (built in code - no extra drawable files)

    private fun dp(value: Int): Float = value * resources.displayMetrics.density

    private fun otpBoxBackground(filled: Boolean, active: Boolean): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = dp(12)
            setColor(if (filled) Color.WHITE else 0x47FFFFFF)
            if (active) setStroke(dp(2).toInt(), Color.WHITE)
        }

    /** Round press highlight used behind the number-pad keys and the back arrow. */
    private fun keyRipple() = RippleDrawable(
        ColorStateList(arrayOf(intArrayOf()), intArrayOf(0x33FFFFFF)), // plain colour
        null,
        ShapeDrawable(OvalShape()).apply { paint.color = Color.WHITE }
    )

    private fun applyDesign() {
        // gradient header look
        binding.root.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0xFF6D63F5.toInt(), 0xFF4B6FFF.toInt())
        )
        // white email card
        binding.emailSection.background = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = dp(26)
        }
        // round gradient send button with a soft halo
        val halo = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x66FFFFFF) }
        val disc = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(0xFF4B6FFF.toInt(), 0xFF8B5CF6.toInt())
        ).apply { shape = GradientDrawable.OVAL }
        val inset = dp(9).toInt()
        binding.btnSendOtp.background = LayerDrawable(arrayOf(halo, disc)).also {
            it.setLayerInset(1, inset, inset, inset, inset)
        }
        listOf(
            binding.btnBack, binding.key0, binding.key1, binding.key2, binding.key3, binding.key4,
            binding.key5, binding.key6, binding.key7, binding.key8, binding.key9, binding.keyBackspace
        ).forEach { it.background = keyRipple() }
    }

    // ---------------------------------------------------------------- state restore

    private fun savePending(email: String) {
        pendingPrefs.edit().putString("email", email).putLong("sentAt", System.currentTimeMillis()).apply()
    }

    private fun clearPending() {
        pendingPrefs.edit().clear().apply()
    }

    /** If an OTP was sent a few minutes ago, reopen straight on the OTP step. */
    private fun restorePendingOtpStep() {
        val email = pendingPrefs.getString("email", null) ?: return
        val sentAt = pendingPrefs.getLong("sentAt", 0L)
        val ageMs = System.currentTimeMillis() - sentAt
        if (ageMs !in 0..(10 * 60 * 1000L)) { // OTP is valid for 10 min on the server
            clearPending(); return
        }
        binding.etEmail.setText(email)
        showOtpStep(email)
        val left = RESEND_SECONDS - (ageMs / 1000).toInt()
        if (left > 0) startResendCountdown(left) else stopCountdown()
    }

    /** If the user just copied the 6-digit code from the mail, fill it in automatically. */
    private fun pasteFreshOtpFromClipboard() {
        if (binding.otpSection.visibility != View.VISIBLE || busy || otp.isNotEmpty()) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return // cannot tell if the copy is recent
        try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = cm.primaryClip ?: return
            val copiedAt = clip.description.timestamp
            val sentAt = pendingPrefs.getLong("sentAt", 0L)
            if (sentAt == 0L || copiedAt < sentAt) return // copied before this OTP was sent
            val text = clip.getItemAt(0)?.text?.toString() ?: return
            val code = Regex("\\b\\d{6}\\b").find(text)?.value ?: return
            setOtp(code)
        } catch (e: Exception) {
            // Clipboard not readable - the user simply types the code.
        }
    }

    // ---------------------------------------------------------------- actions

    private fun validEmail(): String? {
        val email = EmailValidator.normalize(binding.etEmail.text.toString())
        if (email == null) {
            binding.tvLoginStatus.text = "Please enter a valid email address."
            binding.emailSection.shake()
            binding.etEmail.requestFocus()
        }
        return email
    }

    private fun requestOtp() {
        if (busy) return
        val email = validEmail() ?: return
        busy = true
        binding.btnSendOtp.setActionEnabled(false)
        binding.btnResendOtp.setActionEnabled(false)
        binding.btnResendOtp.text = "Sending..."

        // Open the OTP step immediately - never make the user stare at the email screen while the
        // (slow, free) backend works.
        animateStepChange()
        showOtpStep(email)
        binding.tvLoginStatus.text = "Sending OTP..."
        startSlowHint("Still sending. This can take a few seconds...")

        authManager.sendOtp(email) { success, message ->
            busy = false
            cancelSlowHint()
            renderOtpBoxes()
            if (success) {
                savePending(email)
                binding.tvLoginStatus.text = "OTP sent. Please check your inbox and spam folder."
                startResendCountdown(RESEND_SECONDS)
            } else {
                // stay on the OTP step so the user can simply tap Resend
                stopCountdown()
                binding.btnResendOtp.setActionEnabled(true)
                binding.tvLoginStatus.text = message
            }
        }
    }

    private fun verifyOtp() {
        if (busy) return
        val email = validEmail() ?: return
        if (otp.length != OTP_LENGTH) {
            binding.tvLoginStatus.text = "Please enter the 6-digit OTP."
            return
        }
        busy = true
        renderOtpBoxes()
        binding.tvLoginStatus.text = "Verifying..."
        startSlowHint("Still verifying. This can take a few seconds...")
        authManager.verifyOtp(email, otp.toString()) { success, message, answer ->
            cancelSlowHint()
            if (success) {
                clearPending()
                val subscriptions = SubscriptionManager(this)
                val previous = subscriptions.boundEmail()
                if (previous.isNotEmpty() && previous != email) clearPreviousAccountData()
                subscriptions.bindAccount(email) // plan + trial follow the email, never the phone
                authManager.setLoggedIn(email)
                if (answer != null && subscriptions.hasLoginBundle(answer)) {
                    // Fast path: the sign-in answer already carries this email's plan and trial history.
                    subscriptions.applyLoginBundle(answer)
                    finishLogin(subscriptions)
                } else {
                    // Older server: fetch plan + trial with extra calls, behind the restoring screen.
                    binding.restoreOverlay.visibility = View.VISIBLE
                    hideKeyboard()
                    subscriptions.restoreAfterLogin { finishLogin(subscriptions) }
                }
            } else {
                busy = false
                binding.tvLoginStatus.text = message
                binding.otpSection.shake()
                otp.setLength(0) // ready to enter the code again
                renderOtpBoxes()
            }
        }
    }

    /** Opens the app. A returning customer sees their restored plan for a split second first. */
    private fun finishLogin(subscriptions: SubscriptionManager) {
        busy = false
        if (isFinishing || isDestroyed) return
        if (subscriptions.hasPaidPlan() || subscriptions.isTrialActive()) {
            binding.restoreOverlay.visibility = View.VISIBLE
            binding.pbRestore.visibility = View.GONE
            binding.tvRestoreInfo.text = "Welcome back"
            binding.tvRestorePlan.text = subscriptions.planSummaryForSettings()
            binding.cardRestorePlan.visibility = View.VISIBLE
            handler.postDelayed({ if (!isFinishing && !isDestroyed) goToMain() }, 350)
        } else {
            goToMain()
        }
    }

    /** A different person signing in on this phone must never see the previous account's lists,
     * drafts or call history. Runs only when the email actually changes. */
    private fun clearPreviousAccountData() {
        try {
            SessionStore(this).clear()
            NumberDraftStore(this).clear()
            val logs = CallLogStore(this)
            logs.getDays().forEach { logs.deleteDay(it) }
        } catch (e: Exception) {
            // Best effort - a failed cleanup must never block the login itself.
        }
    }

    // ---------------------------------------------------------------- step switching

    private fun showOtpStep(email: String) {
        binding.emailSection.visibility = View.GONE
        binding.btnSendOtp.visibility = View.GONE
        binding.otpSection.visibility = View.VISIBLE
        binding.btnBack.visibility = View.VISIBLE
        binding.tvTitle.text = "Enter Verification Code"
        binding.tvOtpInfo.text = "We have sent a 6-digit OTP to\n${EmailValidator.mask(email)}"
        binding.etEmail.isEnabled = false
        backToEmailCallback.isEnabled = true
        hideKeyboard()
        renderOtpBoxes()
    }

    private fun backToEmailEntry() {
        if (busy) return
        animateStepChange()
        stopCountdown()
        clearPending()
        otp.setLength(0)
        renderOtpBoxes()
        binding.otpSection.visibility = View.GONE
        binding.btnBack.visibility = View.GONE
        binding.emailSection.visibility = View.VISIBLE
        binding.btnSendOtp.visibility = View.VISIBLE
        binding.btnSendOtp.setActionEnabled(true)
        binding.tvTitle.text = "Log in"
        binding.tvLoginStatus.text = ""
        binding.etEmail.isEnabled = true
        backToEmailCallback.isEnabled = false
        binding.etEmail.requestFocus()
    }

    /** Smooth fade / slide between the email step and the OTP step, so a tap visibly "does something". */
    private fun animateStepChange() {
        android.transition.TransitionManager.beginDelayedTransition(
            binding.root,
            android.transition.AutoTransition().setDuration(220)
        )
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(binding.root.windowToken, 0)
    }

    private fun startResendCountdown(seconds: Int) {
        stopCountdown()
        var left = seconds
        val runnable = object : Runnable {
            override fun run() {
                if (left > 0) {
                    binding.btnResendOtp.setActionEnabled(false)
                    binding.btnResendOtp.text = "Resend OTP in ${left}s"
                    left--
                    handler.postDelayed(this, 1000)
                } else {
                    binding.btnResendOtp.setActionEnabled(true)
                    binding.btnResendOtp.text = "Resend OTP"
                }
            }
        }
        countdownRunnable = runnable
        handler.post(runnable)
    }

    private fun stopCountdown() {
        countdownRunnable?.let { handler.removeCallbacks(it) }
        countdownRunnable = null
        binding.btnResendOtp.alpha = 1f
        binding.btnResendOtp.text = "Resend OTP"
    }

    /** Shows a reassuring message if the backend has not responded within a few seconds. */
    private fun startSlowHint(message: String) {
        cancelSlowHint()
        val runnable = Runnable { binding.tvLoginStatus.text = message }
        slowHintRunnable = runnable
        handler.postDelayed(runnable, 4000)
    }

    private fun cancelSlowHint() {
        slowHintRunnable?.let { handler.removeCallbacks(it) }
        slowHintRunnable = null
    }

    private fun goToMain() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    companion object {
        private const val OTP_LENGTH = 6

        /** Keep in sync with OTP_RESEND_COOLDOWN_SECONDS in backend/Code.gs. */
        private const val RESEND_SECONDS = 30
    }
}
