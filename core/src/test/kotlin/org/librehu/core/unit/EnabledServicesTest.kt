package org.librehu.core.unit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EnabledServicesTest {
    private val ours = "org.librehu.service/org.librehu.service.overlay.PanelLayerService"
    private val oursShort = "org.librehu.service/.overlay.PanelLayerService"
    private val keys = "org.librehu.btnremap/.KeyService"

    @Test
    fun `an empty list gets the service alone`() {
        for (empty in listOf(null, "", "null", ":")) {
            assertFalse(EnabledServices.contains(empty, ours))
            assertEquals(ours, EnabledServices.add(empty, ours))
        }
    }

    @Test
    fun `the services already enabled stay`() {
        assertEquals("$keys:$ours", EnabledServices.add(keys, ours))
        assertEquals("$keys:com.other/com.other.S:$ours", EnabledServices.add("$keys:com.other/com.other.S", ours))
    }

    @Test
    fun `short and full names are the same service`() {
        assertTrue(EnabledServices.contains("$keys:$oursShort", ours))
        assertTrue(EnabledServices.contains("$ours:$keys", oursShort))
        assertEquals("$oursShort:$keys", EnabledServices.add("$oursShort:$keys", ours))
    }

    @Test
    fun `another service of the same package is not ours`() {
        assertFalse(EnabledServices.contains("org.librehu.service/.Other", ours))
        assertFalse(EnabledServices.contains("org.librehu.service.overlay.PanelLayerService", ours))
    }
}
