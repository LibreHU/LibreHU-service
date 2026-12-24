package org.librehu.service.touch

import android.accessibilityservice.AccessibilityService
import android.view.KeyEvent

/** Keys that Android also offers as a "global action" of an accessibility service: they work without root. */
internal object RootlessKeys {
    /**
     * The global action doing the same as the key [code], or null. The screen off keys have none on purpose: on units
     * whose touch panel sleeps with the screen (AC8227L), no button could wake the unit again.
     */
    fun globalAction(
        code: Int,
        longPress: Boolean,
    ): Int? =
        when (code) {
            KeyEvent.KEYCODE_BACK -> AccessibilityService.GLOBAL_ACTION_BACK.takeIf { !longPress }
            KeyEvent.KEYCODE_HOME -> AccessibilityService.GLOBAL_ACTION_HOME.takeIf { !longPress }
            KeyEvent.KEYCODE_APP_SWITCH -> AccessibilityService.GLOBAL_ACTION_RECENTS.takeIf { !longPress }
            KeyEvent.KEYCODE_POWER -> AccessibilityService.GLOBAL_ACTION_POWER_DIALOG.takeIf { longPress }
            else -> null
        }
}
