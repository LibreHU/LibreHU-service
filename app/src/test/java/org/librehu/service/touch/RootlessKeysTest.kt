package org.librehu.service.touch

import android.accessibilityservice.AccessibilityService
import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RootlessKeysTest {
    @Test
    fun `back, home and recent apps`() {
        assertEquals(AccessibilityService.GLOBAL_ACTION_BACK, RootlessKeys.globalAction(KeyEvent.KEYCODE_BACK, false))
        assertEquals(AccessibilityService.GLOBAL_ACTION_HOME, RootlessKeys.globalAction(KeyEvent.KEYCODE_HOME, false))
        assertEquals(AccessibilityService.GLOBAL_ACTION_RECENTS, RootlessKeys.globalAction(KeyEvent.KEYCODE_APP_SWITCH, false))
    }

    @Test
    fun `power held opens the power menu, a short press never turns the screen off`() {
        assertEquals(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG, RootlessKeys.globalAction(KeyEvent.KEYCODE_POWER, true))
        assertNull(RootlessKeys.globalAction(KeyEvent.KEYCODE_POWER, false))
        assertNull(RootlessKeys.globalAction(KeyEvent.KEYCODE_SLEEP, false))
    }

    @Test
    fun `a key without an equivalent`() = assertNull(RootlessKeys.globalAction(KeyEvent.KEYCODE_A, false))
}
