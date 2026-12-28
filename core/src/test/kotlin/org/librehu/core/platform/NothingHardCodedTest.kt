package org.librehu.core.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.librehu.core.Resources
import org.librehu.core.mcu.McuProfiles
import org.librehu.core.unit.AudioTables
import java.io.File

/**
 * What is particular to one head unit is in the data files (docs/platforms.md), never in the code: a new head unit is a
 * new file. This test reads the sources of both modules; a line it refuses goes to a profile, or, when it is a driver
 * that the data chooses, to [DRIVERS] with its reason.
 */
class NothingHardCodedTest {
    private val sources =
        listOf("src/main/kotlin", "../app/src/main/java")
            .map(::File)
            .onEach { assertTrue("${it.absolutePath}: no sources", it.isDirectory) }
            .flatMap { d -> d.walkTopDown().filter { it.extension == "kt" || it.extension == "java" } }

    @Test
    fun noValueOfAHeadUnitInTheCode() {
        assertTrue(sources.size > 200)
        val found = mutableListOf<String>()
        val used = mutableSetOf<Pair<String, String>>()
        for (f in sources) {
            codeLines(f.readText()).forEachIndexed { i, line ->
                if ('"' !in line) return@forEachIndexed
                for (m in UNIT_VALUE.findAll(line)) {
                    val driver = DRIVERS.keys.firstOrNull { (file, text) -> file == f.name && text in line }
                    if (driver != null) used += driver else found += "${f.name}:${i + 1}: \"${m.value}\" in ${line.trim().take(140)}"
                }
            }
        }
        assertTrue(found.joinToString("\n", "Move these to a profile (docs/platforms.md):\n"), found.isEmpty())
        // A driver that left the code leaves the list too.
        assertEquals(emptySet<Pair<String, String>>(), DRIVERS.keys - used)
    }

    /** A text shown on every head unit names no maker: the profile gives the name, or the text goes to [TEXTS]. */
    @Test
    fun noMakerInTheTextsOfEveryHeadUnit() {
        val files = File("../app/src/main/res").listFiles()!!.map { File(it, "strings.xml") }.filter { it.isFile && it.parentFile.name.startsWith("values") }
        assertTrue("${files.size} languages", files.size >= 20)
        val found =
            files.flatMap { f ->
                TEXT.findAll(f.readText()).filter { MAKER.containsMatchIn(it.groupValues[2]) }.map { it.groupValues[1] }
            }
        assertEquals(TEXTS, found.toSet())
    }

    @Test
    fun theSearchSeesWhatItLooksFor() {
        val code =
            """
            /* "/dev/ttyS1" */
            val a = "/dev/ttyS1" // "com.jancar.services"
            val url = "http://x" + "com.syu.ms"
            """.trimIndent()
        assertEquals(listOf("/dev/ttyS1", "com.syu"), codeLines(code).flatMap { l -> UNIT_VALUE.findAll(l).map { it.value } })
    }

    /** Android 11 and later show only the packages named in `<queries>`: one missing there would never be found. */
    @Test
    fun theManifestAsksForEveryProgramOfTheProfiles() {
        val manifest = File("../app/src/main/AndroidManifest.xml").readText()
        val packages =
            Fingerprints.PACKAGES + McuProfiles.BUILT_IN.flatMap { it.vendorPackages } +
                PlatformProfiles.BUILT_IN.flatMap { p -> p.hardware.makerApps.let { listOfNotNull(it.service, it.bluetooth) + it.cameras } }
        val visible = "android.permission.QUERY_ALL_PACKAGES" in manifest
        for (p in packages.toSet()) assertTrue("$p is not in <queries>", visible || "\"$p\"" in manifest)
    }

    /** Every data file is listed and readable: a broken one would only be seen on the head unit that needs it. */
    @Test
    fun everyDataFileIsRead() {
        val dir = File("src/main/resources/org/librehu/core")

        fun files(kind: String) = File(dir, kind).list()!!.map { it.removeSuffix(".json") }.toSet() - "index"
        assertEquals(files("platform"), PlatformProfiles.BUILT_IN.map { it.id }.toSet())
        assertEquals(files("mcu"), McuProfiles.BUILT_IN.map { it.id }.toSet())
        assertEquals(files("audio"), AudioTables.ALL.map { it.id }.toSet())
        assertEquals(setOf("fingerprint", "socs"), files("detect"))
        for (kind in listOf("platform", "mcu", "audio")) assertEquals(kind, files(kind), Resources.index(kind).toSet())
    }

    private companion object {
        /** Names, files, ports and pins that belong to one maker or one board. */
        val UNIT_VALUE =
            Regex(
                "/dev/tty[A-Za-z]+[0-9]+|/jancar/|com\\.jancar[a-z.0-9]*|com\\.(syu|qf|fyt|wits|baony|ts)\\b|" +
                    "ujc201|jcac10003|jac_8|gt9xx_|mtk-tpd|mtk-kpd|dual_role|/data_role|persist\\.jancar|" +
                    "jancar_board|GPIO ?[0-9]{2,3}|0x101A2|by-name/",
                RegexOption.IGNORE_CASE,
            )

        /** File and text of the lines that stay in the code: how to talk to a program or a driver, used only when it is there. */
        val DRIVERS =
            mapOf(
                ("HardwareSpec.kt" to "/data_role\")") to "form of the role files a profile may name",
                ("VideoOut.kt" to "com.jancar.usbdisplay") to "protocol of this USB display app, offered when it is installed",
                ("ReverseCamera.kt" to "com.baony.") to "protocol of this 360 app, offered when it is installed",
                ("DisplayController.kt" to "com.jancar.services.") to "driver jancar-icar, chosen by makerApps.headlights",
                ("Standby.kt" to "mtk-kpd") to "power key of the MediaTek keypad driver, looked for by its name",
                ("AtcTools.kt" to "by-name/logo") to "logo partition, looked for by its name",
            )

        val TEXT = Regex("<string name=\"([^\"]+)\"[^>]*>(.*?)</string>", RegexOption.DOT_MATCHES_ALL)
        val MAKER = Regex("jancar|ujc201|jcac10003|hd2cam|ivi-(services|settings)|usbdisplay|gt9xx", RegexOption.IGNORE_CASE)

        /** Texts about a program or a chip driver of the maker they name: true on any head unit, or shown only with it. */
        val TEXTS =
            setOf(
                // Its picture app, its rear view app, its MCU
                "pq_hint", "reverse_hint", "rv_widget_hint", "rv_format_hint", "atc_fr_format_hint", "tools_not_jancar",
                // Greyed out without these pins
                "usb_hub_reset_hint", "turn_gpio_hint",
                // What its ROM leaves out
                "atc_mtp_hint", "zyg_hint",
                // Its app of the USB display chip
                "cvbs_out_hint", "cvbs_out_app_ok", "cvbs_out_app_missing", "cvbs_out_sending", "cvbs_out_stopped", "cvbs_out_enable_hint",
                // Sound processors, set as its drivers do
                "aux_mix_hint", "mic_webrtc_other", "cvbs_audio_out_hint", "ak_driver_hint", "ak_limits",
                "bu_peq", "bu_peq_hint", "bu_surround_hint", "bu_spdif_hint",
            )

        /** The lines of [text] without its comments; quotes keep a `//` that is inside a text. */
        fun codeLines(text: String): List<String> =
            Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL).replace(text) { m -> "\n".repeat(m.value.count { it == '\n' }) }.lines().map { l ->
                var quoted = false
                var i = 0
                while (i < l.length) {
                    when {
                        l[i] == '\\' -> i++
                        l[i] == '"' -> quoted = !quoted
                        !quoted && l.startsWith("//", i) -> return@map l.substring(0, i)
                    }
                    i++
                }
                l
            }
    }
}
