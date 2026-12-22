package org.librehu.service.root

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** [RootShell.writeCommand] run by a real shell. */
class WriteCommandTest {
    @get:Rule
    val dir = TemporaryFolder()

    private fun run(
        path: String,
        size: Int,
        input: String,
    ): Int {
        val p = ProcessBuilder("sh", "-c", RootShell.writeCommand(path, size)).redirectErrorStream(true).start()
        p.outputStream.use { it.write(input.toByteArray()) }
        p.inputStream.readBytes()
        return p.waitFor()
    }

    @Test
    fun `new and replaced file`() {
        val f = File(dir.root, "it's a file.xml")
        assertEquals(0, run(f.path, 5, "hello"))
        assertEquals("hello", f.readText())
        assertEquals(0, run(f.path, 2, "ok"))
        assertEquals("ok", f.readText())
        assertEquals(listOf(f.name), dir.root.list()!!.toList())
    }

    @Test
    fun `input cut short, the old file stays`() {
        val f = dir.newFile("pointercal.xml").apply { writeText("old") }
        assertNotEquals(0, run(f.path, 100, "cut"))
        assertEquals("old", f.readText())
        assertEquals(listOf(f.name), dir.root.list()!!.toList())
    }

    @Test
    fun `driver nodes are written directly`() = assertEquals("cat > '/proc/gt9xx_props'", RootShell.writeCommand("/proc/gt9xx_props", 3))
}
