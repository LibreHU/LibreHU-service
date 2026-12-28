package org.librehu.service.platform

import android.content.Context
import android.content.pm.ApplicationInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.librehu.core.mcu.McuProfile
import org.librehu.core.mcu.McuProfiles
import org.librehu.core.mcu.ProfileException
import org.librehu.core.platform.Capability
import org.librehu.core.platform.CapabilityReport
import org.librehu.core.platform.CapabilityStatus
import org.librehu.core.platform.Fingerprints
import org.librehu.core.platform.HardwareSpec
import org.librehu.core.platform.McuPorts
import org.librehu.core.platform.PlatformMatch
import org.librehu.core.platform.PlatformMatcher
import org.librehu.core.platform.PlatformProfile
import org.librehu.core.platform.PlatformProfiles
import org.librehu.core.platform.RomDeclaration
import org.librehu.core.platform.RomTraits
import org.librehu.core.platform.SocInfo
import org.librehu.core.platform.Socs
import org.librehu.core.platform.UnitFingerprint
import org.librehu.service.ServiceState
import org.librehu.service.mcu.ProfileStore
import org.librehu.service.root.RootShell
import java.io.File

/**
 * The head unit's platform, chosen once per fingerprint (a new ROM recomputes it): the user's choice, else what the
 * ROM declares, else the detection, else GENERIC. Kept in device-protected storage, readable before the first unlock
 * (the MCU link starts at LOCKED_BOOT_COMPLETED). Also holds the platform profiles the user imported.
 */
class PlatformStore private constructor(
    context: Context,
) {
    private val app = context.applicationContext
    private val storage = app.createDeviceProtectedStorageContext()
    private val prefs = storage.getSharedPreferences("platform", Context.MODE_PRIVATE)
    private val dir = File(storage.filesDir, "platforms").apply { mkdirs() }

    val fingerprint: UnitFingerprint = AndroidFingerprint.read(app)
    val soc: SocInfo? = Socs.identify(fingerprint)
    val rom: RomDeclaration? = AndroidFingerprint.romDeclaration(app, fingerprint, ::log)

    private val _userProfiles = MutableStateFlow(loadUserProfiles(dir, mcuIds(app), ::log))
    val userProfiles: StateFlow<List<PlatformProfile>> = _userProfiles.asStateFlow()

    /** Built-in, then the ROM's own profile, then the imported ones. */
    val profiles: List<PlatformProfile>
        get() = PlatformProfiles.BUILT_IN + listOfNotNull(rom?.profile) + _userProfiles.value

    private val _manual = MutableStateFlow(prefs.getString(KEY_MANUAL, null))
    val manualId: StateFlow<String?> = _manual.asStateFlow()

    private val _match = MutableStateFlow(resolve())
    val match: StateFlow<PlatformMatch> = _match.asStateFlow()

    private val runtime = mutableMapOf<Capability, CapabilityStatus>()

    @Volatile
    private var rights = RomTraits(systemApp = (app.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0, root = true)

    private val _capabilities = MutableStateFlow(report())
    val capabilities: StateFlow<Map<Capability, CapabilityStatus>> = _capabilities.asStateFlow()

    /** [c] works here as is (AVAILABLE): what the service checks before starting a maker-specific function. */
    fun available(c: Capability): Boolean = _capabilities.value[c]?.support == org.librehu.core.platform.Support.AVAILABLE

    /**
     * This head unit has [c] at all, whatever the rights of the moment (root may still be missing): its profile, or the
     * MCU the user picked by hand on the MCU page.
     */
    fun has(c: Capability): Boolean = _match.value.has(c) || c in pickedMcu()

    private fun pickedMcu(): Set<Capability> =
        ProfileStore.get(app).run { selected.value?.let(::byId)?.let(Capability::ofMcu).orEmpty() }

    /** The MCU sets the volume itself (Topway): it works without a sound processor driven by LibreHU. */
    fun mcuVolume(): Boolean = "volume" in mcuProfile()?.outputs.orEmpty()

    /** Why a function of another maker's boards is greyed out here, for the user. */
    fun notHere(): String = _match.value.absentReason(app)

    /** Null when this head unit has [c]; else why it is greyed out, for the user. */
    fun absent(c: Capability): String? = if (has(c)) null else notHere()

    /** The user turned the experimental MCU link of this platform on (no frame is written before that). */
    fun mcuConfirmed(): Boolean = prefs.getString(KEY_MCU_CONFIRMED, null) == _match.value.profile.id

    fun setMcuConfirmed(on: Boolean) {
        prefs.edit().putString(KEY_MCU_CONFIRMED, if (on) _match.value.profile.id else null).apply()
    }

    /** MCU serial port chosen by hand on the MCU page; null = automatic. Takes effect at the next start of the link. */
    private val _mcuPort = MutableStateFlow(prefs.getString(KEY_MCU_PORT, null)?.takeIf(McuPorts::isPort))
    val mcuPort: StateFlow<String?> = _mcuPort.asStateFlow()

    fun setMcuPort(path: String?) {
        val port = path?.takeIf(McuPorts::isPort)
        prefs.edit().putString(KEY_MCU_PORT, port).remove(KEY_MCU_PORT_ANSWERED).apply()
        _mcuPort.value = port
    }

    /** An MCU answered at least once on the port chosen by hand (see [McuPorts.silenceIsIgnitionOff]). */
    fun mcuPortAnswered(): Boolean = _mcuPort.value.let { it != null && prefs.getString(KEY_MCU_PORT_ANSWERED, null) == it }

    fun setMcuPortAnswered() {
        val port = _mcuPort.value ?: return
        if (!mcuPortAnswered()) prefs.edit().putString(KEY_MCU_PORT_ANSWERED, port).apply()
    }

    /** What is particular to this head unit's hardware (`hardware` of its profile). */
    val hardware: HardwareSpec get() = _match.value.profile.hardware

    /** null = automatic (ROM declaration, then detection). Takes effect at the next start of the hardware. */
    fun select(id: String?) {
        prefs.edit().putString(KEY_MANUAL, id).apply()
        _manual.value = id
        refresh()
    }

    /** Validates and stores an imported profile; same id = replaced, a built-in id is refused. */
    fun import(text: String): PlatformProfile {
        val p = PlatformProfiles.fromJson(text, mcuIds(app))
        if (PlatformProfiles.BUILT_IN.any { it.id == p.id }) throw ProfileException("\"${p.id}\" is a built-in profile: change the id")
        File(dir, "${p.id}.json").writeText(PlatformProfiles.toJson(p))
        _userProfiles.value = loadUserProfiles(dir, mcuIds(app), ::log)
        refresh()
        return p
    }

    fun delete(id: String) {
        File(dir, "$id.json").delete()
        _userProfiles.value = loadUserProfiles(dir, mcuIds(app), ::log)
        if (_manual.value == id) select(null) else refresh()
    }

    /** What the service saw at run time (vendor service holding the port…); null = back to the profile's state. */
    fun setRuntime(
        c: Capability,
        s: CapabilityStatus?,
    ) {
        synchronized(runtime) { if (s == null) runtime.remove(c) else runtime[c] = s }
        _capabilities.value = report()
    }

    /** Checks root for real (off the main thread): the capabilities that need it say so afterwards. */
    fun refreshRights() {
        rights = rights.copy(root = RootShell.isAvailable())
        _capabilities.value = report()
    }

    /** The MCU profile to run: the one the user picked on the MCU page, else the platform's (or the ROM's). */
    fun mcuProfile(): McuProfile? = ProfileStore.get(app).resolve(_match.value.mcuProfileId)

    fun fingerprintJson(): String = Fingerprints.toJson(fingerprint)

    private fun refresh() {
        _match.value = resolve()
        _capabilities.value = report()
    }

    private fun resolve(): PlatformMatch {
        val m = PlatformMatcher.resolve(fingerprint, profiles, _manual.value, rom)
        val how =
            when (m) {
                is PlatformMatch.Detected -> "detected" + if (m.alternatives.isEmpty()) "" else ", alternatives ${m.alternatives}"
                is PlatformMatch.Declared -> "declared by the ROM (${m.source})"
                is PlatformMatch.Manual -> "chosen by the user"
                is PlatformMatch.Fallback -> "generic: ${m.reason}"
            }
        log("Platform: ${m.profile.id} ($how), SoC ${soc?.let { "${it.vendor} ${it.name}" } ?: "unknown"}, MCU ${m.mcuProfileId ?: "none"} ${m.profile.mcuMode}")
        if (prefs.getString(KEY_FP_HASH, null) != fingerprint.hash()) {
            prefs.edit().putString(KEY_FP_HASH, fingerprint.hash()).apply()
            log("Platform: new fingerprint ${fingerprint.hash().take(12)}")
        }
        return m
    }

    private fun report(): Map<Capability, CapabilityStatus> =
        CapabilityReport.build(_match.value, rights, synchronized(runtime) { runtime.toMap() }, profiles)

    private fun log(text: String) = ServiceState.addLog(text)

    companion object {
        private const val KEY_MANUAL = "platform_manual"
        private const val KEY_FP_HASH = "platform_fp_hash"
        private const val KEY_MCU_CONFIRMED = "platform_mcu_confirmed"
        private const val KEY_MCU_PORT = "mcu_port"
        private const val KEY_MCU_PORT_ANSWERED = "mcu_port_answered"

        @Volatile
        private var instance: PlatformStore? = null

        fun get(context: Context): PlatformStore =
            instance ?: synchronized(this) { instance ?: PlatformStore(context).also { instance = it } }

        /** MCU profiles a platform profile may name: the built-in ones and the imported ones. */
        fun mcuIds(context: Context): Set<String> =
            runCatching { ProfileStore.get(context).profiles.value.map { it.id }.toSet() }.getOrDefault(McuProfiles.BUILT_IN.map { it.id }.toSet())

        /** Imported profiles; a broken one, or one that reuses a built-in id, is skipped and logged. */
        internal fun loadUserProfiles(
            dir: File,
            mcuIds: Set<String>,
            log: (String) -> Unit,
        ): List<PlatformProfile> =
            dir
                .listFiles { f -> f.extension == "json" }
                .orEmpty()
                .sortedBy { it.name }
                .mapNotNull { f ->
                    try {
                        PlatformProfiles.fromJson(f.readText(), mcuIds, stored = true).takeIf { p -> PlatformProfiles.BUILT_IN.none { it.id == p.id } }
                            ?: run {
                                log("Platform: ${f.name} reuses a built-in id, skipped")
                                null
                            }
                    } catch (e: Exception) {
                        log("Platform: ${f.name} refused: ${e.message}")
                        null
                    }
                }
    }
}

/** Whether the service may start what needs [c]. */
object Gates {
    /** AVAILABLE starts; EXPERIMENTAL only once the user confirmed it; anything else never. */
    fun canStart(
        c: Capability,
        caps: Map<Capability, CapabilityStatus>,
        userConfirmed: Boolean,
    ): Boolean {
        val s = caps[c] ?: return false
        return when (s.support) {
            org.librehu.core.platform.Support.AVAILABLE -> true
            org.librehu.core.platform.Support.EXPERIMENTAL -> userConfirmed
            else -> false
        }
    }
}
