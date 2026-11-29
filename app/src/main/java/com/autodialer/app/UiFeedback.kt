package com.autodialer.app

import android.annotation.SuppressLint
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View

/**
 * One consistent "this was tapped" feeling for every button in the app: a quick press-in
 * animation plus a short vibration tick on release. The tap itself is delivered to [action] as
 * usual - the touch listener never consumes the event, so scrolling lists and long-presses
 * keep working.
 */
@SuppressLint("ClickableViewAccessibility")
fun View.onTap(action: (View) -> Unit) {
    isClickable = true
    setOnTouchListener { v, event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN ->
                v.animate().scaleX(0.96f).scaleY(0.96f).alpha(0.8f).setDuration(70).start()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                v.animate().scaleX(1f).scaleY(1f).alpha(if (v.isEnabled) 1f else DISABLED_ALPHA).setDuration(120).start()
        }
        false
    }
    setOnClickListener { v ->
        v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        action(v)
    }
}

private const val DISABLED_ALPHA = 0.5f

/** Enables/disables a button AND dims it, so a button that cannot be pressed right now never looks pressable. */
fun View.setActionEnabled(enabled: Boolean) {
    isEnabled = enabled
    alpha = if (enabled) 1f else DISABLED_ALPHA
}
