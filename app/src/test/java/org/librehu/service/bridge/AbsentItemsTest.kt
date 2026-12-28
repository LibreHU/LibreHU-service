package org.librehu.service.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Settings of another maker's boards: the search greys them out, the phone gets the reason instead. */
class AbsentItemsTest {
    private val reads = mutableListOf<String>()
    private val writes = mutableListOf<String>()

    private fun page(reason: String?) =
        page("p", "Page", "settings") {
            switch("plain", "Plain", get = { true }) { writes += "plain" }
            needs(reason) {
                section("Board")
                switch("board1", "Board 1", get = { reads.add("board1") }) { writes += "board1" }
                needs("inner") { switch("board2", "Board 2", get = { reads.add("board2") }) { writes += "board2" } }
            }
            switch("last", "Last", get = { true }) { writes += "last" }
        }

    @Test
    fun presentFunctionsAreUntouched() {
        val items = page(null).items
        assertNull(items.first { it.id == "board1" }.absent)
        assertEquals("inner", items.first { it.id == "board2" }.absent)
        items.first { it.id == "board1" }.set(true)
        assertEquals(listOf("board1"), writes)
    }

    @Test
    fun absentFunctionsAreNeitherReadNorWritten() {
        val items = page("not here").items
        for (id in listOf("board1", "board2")) {
            val i = items.first { it.id == id }
            assertEquals("not here", i.absent)
            assertNull(i.get())
            i.set(true)
        }
        assertTrue(reads.isEmpty())
        assertTrue(writes.isEmpty())
        assertNull(items.first { it.id == "last" }.absent)
    }

    @Test
    fun thePhoneGetsTheReasonOnce() {
        val sent = page("not here").phoneItems()
        assertEquals(listOf("plain", "section:Board", "absent_board1", "last"), sent.map { if (it.type == "section") "section:${it.label}" else it.id })
        assertEquals("not here", sent.first { it.id == "absent_board1" }.label)
    }
}
