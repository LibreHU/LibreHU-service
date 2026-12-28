package org.librehu.core.unit

/** GPIO numbers of board A0_AN (from ivi-services `Platform_AutoChips_8257_Base`). */
object BoardGpio {
    const val REVERSE = 2 // input, active low
    const val BACKLIGHT = 5 // output, 1 = on
    const val TURN_RIGHT = 6 // input, active low
    const val TURN_LEFT = 7 // input, active low
    const val AMP_MUTE = 166 // output, 1 = muted
    const val RADIO_ANTENNA = 110 // output, 1 = antenna powered (with MCU 0x43)
    const val USB_HUB_RESET = 174 // output, low pulse = USB hub reset (`resetUsbHub()`)
}
