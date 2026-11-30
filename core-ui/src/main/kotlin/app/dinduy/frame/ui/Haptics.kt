package app.dinduy.frame.ui

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView

/** Distinct feel for distinct events, so the hands learn what happened without looking. */
enum class HapticKind {
    /** A light tick while scrubbing through values. */
    TICK,
    /** A firmer click when something snaps to a guide or edge. */
    SNAP,
    /** A detent on a dial or slider stop. */
    DETENT,
    /** Success: an action completed. */
    CONFIRM,
    /** Failure or a blocked action. */
    ERROR,
    /** A gesture began (long-press picked something up). */
    START,
    /** A gesture ended. */
    END,
}

/** Whether haptic feedback is enabled in app settings. */
val LocalHapticsEnabled = compositionLocalOf { true }

class Haptics(private val view: View, private val enabled: Boolean) {
    fun perform(kind: HapticKind) {
        if (!enabled) return
        val constant = when (kind) {
            HapticKind.TICK, HapticKind.DETENT -> HapticFeedbackConstants.CLOCK_TICK
            HapticKind.SNAP -> HapticFeedbackConstants.KEYBOARD_TAP
            HapticKind.CONFIRM -> if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY
            HapticKind.ERROR -> if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS
            HapticKind.START -> if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.GESTURE_START else HapticFeedbackConstants.LONG_PRESS
            HapticKind.END -> if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.GESTURE_END else HapticFeedbackConstants.KEYBOARD_TAP
        }
        view.performHapticFeedback(constant)
    }
}

@Composable
fun rememberHaptics(): Haptics {
    val view = LocalView.current
    val enabled = LocalHapticsEnabled.current
    return remember(view, enabled) { Haptics(view, enabled) }
}
