package org.librehu.service.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The start of a long explanation: 120 characters at most, never cut inside brackets or quotes. */
class SplitLongTest {
    @Test
    fun shortTextsStayWhole() {
        val t = "Copies the screen to the rear display."
        assertEquals(t to false, splitLong(t))
    }

    @Test
    fun cutAfterASentence() {
        val (head, more) = splitLong("Read at each start-up. " + "The rest explains why, with the names of the files, of the properties it reads and of the head units concerned by it.")
        assertEquals("Read at each start-up.", head)
        assertTrue(more)
    }

    @Test
    fun neverInsideBracketsOrQuotes() {
        val overlay =
            "Needs “Display over other apps” (or: adb shell appops set org.librehu.service SYSTEM_ALERT_WINDOW allow), which Android asks for once"
        assertEquals("Needs “Display over other apps”", splitLong(overlay).first)
        val tools = "MediaTek Engineer Mode (hardware tests, audio, logs: with care, the values go to NVRAM), settings of the board and the log recorder of the ROM"
        val head = splitLong(tools).first
        assertEquals(head.count { it == '(' }, head.count { it == ')' })
        assertTrue(head.length <= LONG_TEXT)
    }

    @Test
    fun withoutPunctuationBetweenTwoWords() {
        val (head, more) = splitLong("word ".repeat(60).trim())
        assertTrue(more)
        assertTrue(head.endsWith(" …"))
        assertFalse(head.contains("wor …"))
        assertTrue(head.length <= LONG_TEXT)
    }
}
