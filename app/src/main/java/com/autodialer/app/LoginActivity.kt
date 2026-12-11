package com.autodialer.app

import android.content.ClipboardManager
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
import com.autodialer.app.databinding.ActivityLoginBinding

/**
 * Sign in with email + OTP (mailed by the backend). A correct OTP makes this device the only
 * active device for that email.
 *
 * Step 1: email card with one clear "Send OTP" button.
 * Step 2: six OTP boxes that always fit the screen, with a built-in number pad. The code is verified
 *         automatically on the 6th digit. This step survives leaving the app to read the mail, and a
 *         freshly copied code is pasted automatically.
 * Then a short "Welcome" screen (with the restored plan, if any) and the app opens.
 */
class LoginActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLoginBinding
    private lateinit var authManager: AuthManager
    private val handler = Handler(Looper.getMainLooper())
    private var slowHintRunnable: Runnable? = null
    private var countdownRunnable: Runnable? = null
    private var busy = false
    private var emailError = false
    private var otpError = false

    /** Digits entered so far (0..6). */
    private val otp = StringBuilder()
    private lateinit var otpBoxes: List<TextView>

    private val pendingPrefs by lazy { SecurePrefs.open(applicationContext, "login_pending") }

    /** While the OTP step is open, Back returns to the email step instead of leaving the app. */
    private val backToEmailCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = backToEmailEntry()
    }

    private enum class Status { INFO, PROGRESS, SUCCESS, ERROR }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLoginBinding.inflate(layoutInflater)
        setContentView(binding.root)

        authManager = AuthManager(this)

        if (authManager.isLoggedIn()) {
            goToMain()
            return
        }

        applyHeaderStatusBar()
        otpBoxes = listOf(
            binding.otpBox0, binding.otpBox1, binding.otpBox2,
            binding.otpBox3, binding.otpBox4, binding.otpBox5
        )
        onBackPressedDispatcher.addCallback(this, backToEmailCallback)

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
        // the field shows a blue border while typing and a red one when the email is not valid
        binding.etEmail.setOnFocusChangeListener { _, _ -> updateEmailField() }
        binding.etEmail.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) = clearEmailError()
        })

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

    // ---------------------------------------------------------------- email field

    private fun updateEmailField() {
        val focused = binding.etEmail.hasFocus()
        binding.emailField.setBackgroundResource(
            when {
                emailError -> R.drawable.ad_input_field_error
                focused -> R.drawable.ad_input_field_active
                else -> R.drawable.ad_input_field
            }
        )
        binding.ivEmailIcon.setColorFilter(if (emailError) COLOR_RED else COLOR_BLUE)
    }

    private fun showEmailError(message: String) {
        emailError = true
        binding.tvEmailError.text = message
        binding.tvEmailError.visibility = View.VISIBLE
        binding.rowEmailInfo.visibility = View.GONE
        updateEmailField()
        binding.emailSection.shake()
        binding.etEmail.requestFocus()
    }

    private fun clearEmailError() {
        if (!emailError) return
        emailError = false
        binding.tvEmailError.visibility = View.GONE
        binding.rowEmailInfo.visibility = View.VISIBLE
        updateEmailField()
    }

    // ---------------------------------------------------------------- OTP boxes

    private fun addDigit(digit: String) {
        if (busy || otp.length >= OTP_LENGTH) return
        if (otpError) { otpError = false; setStatus(Status.INFO, "") }
        otp.append(digit)
        renderOtpBoxes()
        if (otp.length == OTP_LENGTH) verifyOtp() // verify automatically on the 6th digit
    }

    private fun removeDigit() {
        if (busy || otp.isEmpty()) return
        if (otpError) { otpError = false; setStatus(Status.INFO, "") }
        otp.deleteCharAt(otp.length - 1)
        renderOtpBoxes()
    }

    private fun setOtp(code: String) {
        otpError = false
        otp.setLength(0)
        otp.append(code.filter { it.isDigit() }.take(OTP_LENGTH))
        renderOtpBoxes()
        if (otp.length == OTP_LENGTH && !busy) verifyOtp()
    }

    private fun renderOtpBoxes() {
        otpBoxes.forEachIndexed { i, box ->
            box.text = if (i < otp.length) otp[i].toString() else ""
            box.setBackgroundResource(
                when {
                    otpError -> R.drawable.ad_otp_box_error
                    i < otp.length -> R.drawable.ad_otp_box_filled
                    i == otp.length && !busy -> R.drawable.ad_otp_box_active
                    else -> R.drawable.ad_otp_box
                }
            )
        }
    }

    /** One line under the boxes: spinner while working, tick when done, red when something is wrong. */
    private fun setStatus(kind: Status, text: String) {
        binding.pbOtpStatus.visibility = if (kind == Status.PROGRESS) View.VISIBLE else View.GONE
        binding.ivOtpStatus.visibility = if (kind == Status.SUCCESS || kind == Status.ERROR) View.VISIBLE else View.GONE
        when (kind) {
            Status.SUCCESS -> {
                binding.ivOtpStatus.setImageResource(R.drawable.ic_check)
                binding.ivOtpStatus.setColorFilter(COLOR_GREEN)
                binding.tvOtpStatus.setTextColor(COLOR_GREY)
            }
            Status.ERROR -> {
                binding.ivOtpStatus.setImageResource(R.drawable.ic_info)
                binding.ivOtpStatus.setColorFilter(COLOR_RED)
                binding.tvOtpStatus.setTextColor(COLOR_RED)
            }
            Status.PROGRESS -> binding.tvOtpStatus.setTextColor(COLOR_BLUE)
            Status.INFO -> binding.tvOtpStatus.setTextColor(COLOR_GREY)
        }
        binding.tvOtpStatus.text = text
    }

    /** Dims the number pad while a request is running so it is clear nothing more can be typed. */
    private fun setKeypadBusy(isBusy: Boolean) {
        binding.keypadSheet.alpha = if (isBusy) 0.45f else 1f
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
        setStatus(Status.SUCCESS, "Code sent. Check inbox and Spam.")
        val left = RESEND_SECONDS - (ageMs / 1000).toInt()
        if (left > 0) startResendCountdown(left) else stopCountdown()
    }

    /** If the user just copied the 6-digit code from the mail, fill it in automatically. */
    private fun pasteFreshOtpFromClipboard() {
        if (binding.otpStep.visibility != View.VISIBLE || busy || otp.isNotEmpty()) return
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
        if (email == null) showEmailError("Please enter a valid email address.")
        return email
    }

    private fun requestOtp() {
        if (busy) return
        val email = validEmail() ?: return
        busy = true
        binding.btnResendOtp.setActionEnabled(false)
        binding.btnResendOtp.text = "Sending..."

        // Open the OTP step immediately - never make the user stare at the email screen while the
        // (slow, free) backend works.
        showOtpStep(email)
        setStatus(Status.PROGRESS, "Sending code...")
        startSlowHint("Still sending. This can take a few seconds...")

        authManager.sendOtp(email) { success, message ->
            busy = false
            cancelSlowHint()
            renderOtpBoxes()
            if (success) {
                savePending(email)
                setStatus(Status.SUCCESS, "Code sent. Check inbox and Spam.")
                startResendCountdown(RESEND_SECONDS)
            } else {
                // stay on the OTP step so the user can simply tap Resend
                stopCountdown()
                binding.btnResendOtp.setActionEnabled(true)
                setStatus(Status.ERROR, message)
            }
        }
    }

    private fun verifyOtp() {
        if (busy) return
        val email = validEmail() ?: return
        if (otp.length != OTP_LENGTH) {
            setStatus(Status.ERROR, "Please enter the 6-digit code.")
            return
        }
        busy = true
        renderOtpBoxes()
        setKeypadBusy(true)
        setStatus(Status.PROGRESS, "Verifying...")
        startSlowHint("Still verifying. This can take a few seconds...")
        authManager.verifyOtp(email, otp.toString()) { success, message, answer ->
            cancelSlowHint()
            if (success) {
                // Saving the login is several encrypted writes - do them off the main thread so the
                // screen stays smooth, then continue.
                Thread {
                    clearPending()
                    val subscriptions = SubscriptionManager(this)
                    val previous = subscriptions.boundEmail()
                    if (previous.isNotEmpty() && previous != email) clearPreviousAccountData()
                    subscriptions.bindAccount(email) // plan + trial follow the email, never the phone
                    authManager.setLoggedIn(email)
                    val fast = answer != null && subscriptions.hasLoginBundle(answer)
                    // Fast path: the sign-in answer already carries this email's plan and trial history.
                    if (fast && answer != null) subscriptions.applyLoginBundle(answer)
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        if (fast) {
                            finishLogin(subscriptions)
                        } else {
                            // Older server: fetch plan + trial with extra calls, behind the welcome screen.
                            showWelcome()
                            subscriptions.restoreAfterLogin { finishLogin(subscriptions) }
                        }
                    }
                }.start()
            } else {
                busy = false
                setKeypadBusy(false)
                otpError = true
                otp.setLength(0) // ready to enter the code again
                renderOtpBoxes()
                setStatus(Status.ERROR, message)
                binding.otpBoxesRow.shake()
            }
        }
    }

    private fun showWelcome() {
        hideKeyboard()
        binding.restoreOverlay.visibility = View.VISIBLE
    }

    /** Opens the app. A returning customer sees their restored plan for a split second first. */
    private fun finishLogin(subscriptions: SubscriptionManager) {
        busy = false
        if (isFinishing || isDestroyed) return
        val hasPlan = subscriptions.hasPaidPlan() || subscriptions.isTrialActive()
        if (hasPlan) {
            showWelcome()
            binding.tvRestorePlanTitle.text = if (subscriptions.hasPaidPlan())
                "${subscriptions.currentPlanShortName()} plan is active"
            else "Free trial is active"
            binding.tvRestorePlan.text = subscriptions.remainingTimeLabel()
            binding.cardRestorePlan.visibility = View.VISIBLE
            handler.postDelayed({ if (!isFinishing && !isDestroyed) goToMain() }, 250)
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

    /** Gentle fade-and-rise so a tap visibly "does something" (no layout transition: those can leave rows displaced). */
    private fun fadeIn(view: View) {
        view.alpha = 0f
        view.translationY = 18f * resources.displayMetrics.density
        view.animate().alpha(1f).translationY(0f).setDuration(220).start()
    }

    private fun showOtpStep(email: String) {
        binding.loginStep.visibility = View.GONE
        binding.otpStep.visibility = View.VISIBLE
        fadeIn(binding.otpStep)
        binding.tvOtpInfo.text = EmailValidator.mask(email)
        binding.etEmail.isEnabled = false
        backToEmailCallback.isEnabled = true
        hideKeyboard()
        renderOtpBoxes()
    }

    private fun backToEmailEntry() {
        if (busy) return
        stopCountdown()
        clearPending()
        otp.setLength(0)
        otpError = false
        setKeypadBusy(false)
        setStatus(Status.INFO, "")
        renderOtpBoxes()
        binding.otpStep.visibility = View.GONE
        binding.loginStep.visibility = View.VISIBLE
        fadeIn(binding.loginStep)
        binding.etEmail.isEnabled = true
        clearEmailError()
        backToEmailCallback.isEnabled = false
        binding.etEmail.requestFocus()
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
                    binding.btnResendOtp.setTextColor(COLOR_GREY)
                    binding.btnResendOtp.text = "Resend in ${left}s"
                    left--
                    handler.postDelayed(this, 1000)
                } else {
                    binding.btnResendOtp.setActionEnabled(true)
                    binding.btnResendOtp.setTextColor(COLOR_BLUE)
                    binding.btnResendOtp.text = "Resend code"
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
        binding.btnResendOtp.setTextColor(COLOR_BLUE)
        binding.btnResendOtp.text = "Resend code"
    }

    /** Shows a reassuring message if the backend has not responded within a few seconds. */
    private fun startSlowHint(message: String) {
        cancelSlowHint()
        val runnable = Runnable { setStatus(Status.PROGRESS, message) }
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

        private const val COLOR_BLUE = 0xFF4B6FFF.toInt()
        private const val COLOR_GREEN = 0xFF2ED47A.toInt()
        private const val COLOR_RED = 0xFFFF3B5C.toInt()
        private const val COLOR_GREY = 0xFF7B82A8.toInt()
    }
}
