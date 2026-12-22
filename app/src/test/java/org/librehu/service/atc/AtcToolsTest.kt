package org.librehu.service.atc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Answers of [AtcHelper]: a refusal of the driver is never a value nor a success. */
class AtcToolsTest {
    @Test
    fun `a refused address has no value`() {
        val r = AtcTools.parseRead(mapOf("65607" to "3", "fail.65605" to "-1"), listOf(65607, 65605))
        assertEquals(AtcTools.Result.Values(mapOf(65607 to 3)), r)
    }

    @Test
    fun `a value of 0 is a value`() {
        assertEquals(AtcTools.Result.Values(mapOf(65588 to 0)), AtcTools.parseRead(mapOf("65588" to "0"), listOf(65588)))
    }

    @Test
    fun `errors`() {
        assertEquals(AtcTools.Result.Error("x"), AtcTools.parseRead(mapOf("error" to "x"), listOf(1)))
        assertTrue(AtcTools.parseRead(emptyMap(), listOf(1)) is AtcTools.Result.Error)
    }

    @Test
    fun `writes`() {
        assertNull(AtcTools.parseWrite(mapOf("1" to "0", "2" to "0"), listOf(1, 2)))
        assertEquals("metazone 2: -1", AtcTools.parseWrite(mapOf("1" to "0", "2" to "-1"), listOf(1, 2)))
        assertEquals("metazone 2: no answer", AtcTools.parseWrite(mapOf("1" to "0"), listOf(1, 2)))
        assertEquals("x", AtcTools.parseWrite(mapOf("1" to "0", "error" to "x"), listOf(1)))
    }
}
