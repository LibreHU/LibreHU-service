package org.librehu.service.ui

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/** The arithmetic of the button groups: lines, what a pressed button takes from its neighbours, shared widths. */
class ButtonGroupTest {
    @Test
    fun linesTakeWhatFits() {
        assertEquals(listOf(0..1, 2..2), groupLines(intArrayOf(100, 100, 100), 8, 220))
        assertEquals(listOf(0..2), groupLines(intArrayOf(100, 100, 100), 8, 316))
        assertEquals(listOf(0..1, 2..2), groupLines(intArrayOf(100, 100, 100), 8, 315))
        // Wider than the row: alone on its line, never an empty line before it.
        assertEquals(listOf(0..0, 1..1), groupLines(intArrayOf(500, 50), 8, 300))
        assertEquals(emptyList<IntRange>(), groupLines(intArrayOf(), 8, 300))
    }

    @Test
    fun pressedButtonWidensAndTheLineKeepsItsLength() {
        val rest = intArrayOf(200, 200, 200)
        val middle = pressedWidths(rest, floatArrayOf(0f, 1f, 0f), intArrayOf(24, 24, 24), 0.15f)
        assertArrayEquals(intArrayOf(185, 230, 185), middle)
        val first = pressedWidths(rest, floatArrayOf(1f, 0f, 0f), intArrayOf(24, 24, 24), 0.15f)
        assertArrayEquals(intArrayOf(224, 176, 200), first)
        assertArrayEquals(rest, pressedWidths(rest, floatArrayOf(0f, 0f, 0f), intArrayOf(24, 24, 24), 0.15f))
        assertArrayEquals(intArrayOf(200), pressedWidths(intArrayOf(200), floatArrayOf(1f), intArrayOf(24), 0.15f))
    }

    @Test
    fun aNeighbourNeverGivesMoreThanItsPadding() {
        // The bounce goes over 1, and two fingers press on both sides of the same button.
        val w = pressedWidths(intArrayOf(400, 200, 400), floatArrayOf(1.1f, 0f, 1.1f), intArrayOf(24, 24, 24), 0.15f)
        assertEquals(1000, w.sum())
        assertEquals(200 - 24, w[1])
        // A hint in the row gives nothing.
        assertArrayEquals(intArrayOf(200, 300), pressedWidths(intArrayOf(200, 300), floatArrayOf(1f, 0f), intArrayOf(24, 0), 0.15f))
    }

    @Test
    fun connectedButtonsShareTheWidth() {
        assertArrayEquals(intArrayOf(100, 100, 101), spread(intArrayOf(90, 50, 60), 301))
        assertArrayEquals(intArrayOf(185, 55, 60), spread(intArrayOf(180, 50, 55), 300).also { assertEquals(300, it.sum()) })
    }
}
