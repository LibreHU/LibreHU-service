package org.librehu.service

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.librehu.service.display.DisplayController
import org.librehu.service.perm.PermGroup
import org.librehu.service.perm.Permissions
import org.librehu.service.touch.TouchCalibrationActivity
import org.librehu.service.ui.AppActions
import org.librehu.service.ui.AppScreen
import org.librehu.service.ui.CarTheme
import org.librehu.service.ui.ServiceClient
import org.librehu.service.ui.SystemBars
import org.librehu.service.ui.Tab
import org.librehu.service.ui.ThemeFollower
import org.librehu.service.ui.UiPrefs
import org.librehu.service.ui.exportCanVehicle
import org.librehu.service.ui.exportObdCar
import org.librehu.service.ui.exportProfile
import org.librehu.service.ui.importCanVehicle
import org.librehu.service.ui.importObdCar
import org.librehu.service.ui.importProfile
import org.librehu.service.ui.profileFileName

/**
 * LibreHU settings in Material 3 Expressive: categories on the left, the page on the right, a quick setup at the first
 * opening, simple or advanced mode. Talks to the service through its public API.
 */
class MainActivity : ComponentActivity() {
    /** A click on each tap, the sound chosen in LibreHU Launcher (see KeyClick). */
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        org.librehu.service.ui.KeyClick.onTouch(this, ev, org.librehu.service.ui.LauncherClick.sound)
        return super.dispatchTouchEvent(ev)
    }

    private lateinit var client: ServiceClient
    private lateinit var theme: ThemeFollower
    private val tab = mutableStateOf(Tab.HOME)
    private var exporting: String? = null

    private val importLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) toast(importProfile(this, uri))
        }

    private val exportLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            val id = exporting
            exporting = null
            if (uri != null && id != null) toast(exportProfile(this, id, uri))
        }

    private var exportingVehicle: String? = null

    private val canImportLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) toast(importCanVehicle(this, uri))
        }

    private val canExportLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            val id = exportingVehicle
            exportingVehicle = null
            if (uri != null && id != null) toast(exportCanVehicle(this, id, uri))
        }

    private var obdCarInto = false
    private var exportingObdCar: String? = null

    private val obdCarImportLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@registerForActivityResult
            val into = obdCarInto
            lifecycleScope.launch {
                toast(withContext(Dispatchers.IO) { importObdCar(this@MainActivity, uri, into) })
            }
        }

    private val obdCarExportLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            val id = exportingObdCar
            exportingObdCar = null
            if (uri != null && id != null) toast(exportObdCar(this, id, uri))
        }

    private val logLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
            if (uri == null) return@registerForActivityResult
            try {
                contentResolver.openOutputStream(uri)?.use { it.write(ServiceState.dump().toByteArray()) }
                toast(getString(R.string.diag_exported))
            } catch (e: Exception) {
                toast(getString(R.string.mcu_import_error, e.message ?: e.javaClass.simpleName))
            }
        }

    private val reverseSoundLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@registerForActivityResult
            // Kept readable after a restart (the sound plays from the service).
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            org.librehu.service.car.ReverseView
                .get(this)
                .update { it.copy(soundUri = uri.toString(), sound = org.librehu.service.car.EngageSound.CUSTOM) }
        }

    private val logoLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@registerForActivityResult
            val state = org.librehu.service.ui.AtcLogoState.status
            state.value = getString(R.string.atc_working) to null
            Thread({
                val r =
                    org.librehu.service.atc.AtcTools
                        .writeLogo(applicationContext, uri, org.librehu.service.ui.AtcLogoState.extraRotation.value)
                val text =
                    when {
                        r.ok -> getString(R.string.atc_logo_done, r.detail.orEmpty(), r.backup.orEmpty())
                        r.detail == "backup" -> getString(R.string.atc_logo_backup_failed)
                        r.detail == "root" -> getString(R.string.atc_no_root)
                        else -> getString(R.string.atc_logo_failed, r.detail.orEmpty(), r.backup ?: "-")
                    }
                runOnUiThread { state.value = text to r.ok }
            }, "logo").start()
        }

    private val permissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            markAsked(result.keys)
            client.refreshDevices()
            Permissions.refresh(this)
        }

    private fun permPrefs() = getSharedPreferences("permissions", MODE_PRIVATE)

    private fun markAsked(names: Collection<String>) {
        if (names.isEmpty()) return
        val asked = permPrefs().getStringSet("asked", emptySet()).orEmpty() + names
        permPrefs().edit().putStringSet("asked", asked).apply()
    }

    /** Refused for good: asked before, still refused, and Android shows no dialog any more (only Settings can grant it). */
    private fun refusedForGood(name: String): Boolean =
        checkSelfPermission(name) != PackageManager.PERMISSION_GRANTED &&
            name in permPrefs().getStringSet("asked", emptySet()).orEmpty() &&
            !shouldShowRequestPermissionRationale(name)

    /**
     * What the ROM or root did not grant, asked in one dialog when the app opens (or from the service's notification).
     * Those refused for good, the background location and the special ones stay on the home page's card.
     */
    private fun askMissing() {
        val ask = Permissions.toRequest(Permissions.refresh(this)).filterNot { refusedForGood(it) }
        if (ask.isNotEmpty()) permissions.launch(ask.toTypedArray())
    }

    private fun requestPermission(g: PermGroup) {
        when {
            g.kind != PermGroup.Kind.RUNTIME -> openIntent(Permissions.settingsIntent(this, g))
            // The background location is granted only on top of the location in use.
            g == PermGroup.LOCATION_BACKGROUND && !Permissions.granted(this, PermGroup.LOCATION) -> requestPermission(PermGroup.LOCATION)
            g.request.any { refusedForGood(it) } -> openIntent(Permissions.settingsIntent(this, g))
            else -> permissions.launch(g.request.toTypedArray())
        }
    }

    private fun openIntent(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: android.content.ActivityNotFoundException) {
            // A ROM without the overlay or system settings page: the app's page of Settings instead.
            try {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$packageName")))
            } catch (e2: android.content.ActivityNotFoundException) {
                toast(e.message ?: intent.action.orEmpty())
            }
        }
    }

    /** The fingerprint of the head unit (properties and files, no serial number), to write a profile for it. */
    private val fingerprintLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            if (uri == null) return@registerForActivityResult
            try {
                val json = org.librehu.service.platform.PlatformStore.get(this).fingerprintJson()
                contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) }
                toast(getString(R.string.platform_saved))
            } catch (e: Exception) {
                toast(getString(R.string.mcu_import_error, e.message ?: e.javaClass.simpleName))
            }
        }

    private val platformImportLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@registerForActivityResult
            lifecycleScope.launch {
                val message =
                    withContext(Dispatchers.IO) {
                        try {
                            val text =
                                contentResolver.openInputStream(uri)?.use { input ->
                                    // A profile is small (64 KiB at most): read one byte more to refuse a bigger file.
                                    val bytes = input.readNBytesCompat(org.librehu.core.platform.PlatformProfiles.MAX_BYTES + 1)
                                    require(bytes.size <= org.librehu.core.platform.PlatformProfiles.MAX_BYTES) { "file over 64 KiB" }
                                    String(bytes, Charsets.UTF_8)
                                } ?: error("unreadable file")
                            val p = org.librehu.service.platform.PlatformStore.get(this@MainActivity).import(text)
                            getString(R.string.platform_imported, p.name)
                        } catch (e: Exception) {
                            getString(R.string.mcu_import_error, e.message ?: e.javaClass.simpleName)
                        }
                    }
                toast(message)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        client = ServiceClient(this)
        UiPrefs.load(this)
        theme =
            ThemeFollower(this) { dark, accent ->
                // Light / dark and the launcher's accent (ui/Theme.kt); without the launcher, the wallpaper's colours
                // (Android 12+) or the seed scheme.
                org.librehu.service.ui.CarThemeState.dark = dark
                org.librehu.service.ui.CarThemeState.accent = accent
            }
        theme.start()
        savedInstanceState?.getString(STATE_TAB)?.let { name -> Tab.entries.firstOrNull { it.name == name }?.let { tab.value = it } }
        openTab(intent)
        // Without the LibreHU ROM or root: the missing permissions are asked here (Bluetooth on Android 12+, location,
        // notifications on Android 13+…); the service starts what waited for them once given.
        if (savedInstanceState == null || intent?.getBooleanExtra(Permissions.EXTRA_ASK, false) == true) askMissing()

        val actions =
            AppActions(
                importProfile = { importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                exportProfile = { id ->
                    exporting = id
                    exportLauncher.launch(profileFileName(id))
                },
                requestBtPermissions = {
                    val groups = listOf(PermGroup.BLUETOOTH, PermGroup.CONTACTS, PermGroup.LOCATION).filter { Permissions.applies(it) }
                    permissions.launch(Permissions.toRequest(groups))
                },
                openWriteSettings = { startActivity(DisplayController.get(this).writeSettingsIntent()) },
                restartLink = { LibreHuService.start(this, restart = true) },
                openLocationSettings = { openSettings(Settings.ACTION_LOCATION_SOURCE_SETTINGS) },
                openDateSettings = { openSettings(Settings.ACTION_DATE_SETTINGS) },
                calibrateTouch = { startActivity(Intent(this, TouchCalibrationActivity::class.java)) },
                importCanVehicle = { canImportLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                exportCanVehicle = { id ->
                    exportingVehicle = id
                    canExportLauncher.launch("$id.json")
                },
                importObdCar = { into ->
                    obdCarInto = into
                    obdCarImportLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                },
                exportObdCar = { id ->
                    exportingObdCar = id
                    obdCarExportLauncher.launch("$id.json")
                },
                exportLog = {
                    val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.ROOT).format(java.util.Date())
                    logLauncher.launch("librehu-$stamp.log")
                },
                requestAudioPermission = { permissions.launch(arrayOf(Manifest.permission.RECORD_AUDIO)) },
                openNotificationAccess = { openSettings("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS") },
                requestCameraPermission = { permissions.launch(arrayOf(Manifest.permission.CAMERA)) },
                pickReverseSound = { reverseSoundLauncher.launch(arrayOf("audio/*")) },
                pickLogo = { logoLauncher.launch(arrayOf("image/*")) },
                exportFingerprint = { fingerprintLauncher.launch("librehu-fingerprint.json") },
                importPlatform = { platformImportLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                requestPermission = { requestPermission(it) },
            )
        setContent {
            CarTheme {
                SystemBars(this)
                AppScreen(tab.value, { tab.value = it }, client, actions)
            }
        }
        client.bind()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openTab(intent)
        // From the service's notification: the home page (its permissions card) and the dialog at once.
        if (intent.getBooleanExtra(Permissions.EXTRA_ASK, false)) {
            tab.value = Tab.HOME
            askMissing()
        }
    }

    override fun onResume() {
        super.onResume()
        // Back from Settings (overlay, system settings, the app's page): the card shows what is still missing. Once
        // more a second later: canDrawOverlays can still answer false during the transition back from Settings.
        Permissions.refresh(this)
        window.decorView.postDelayed({ if (!isDestroyed) Permissions.refresh(this) }, 1_000)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_TAB, tab.value.name)
    }

    override fun onDestroy() {
        client.unbind()
        theme.stop()
        super.onDestroy()
    }

    private fun openTab(intent: Intent?) {
        // The extra of LibreHU's apps, or the page of the entry of Android's Settings the activity was opened from.
        val name =
            intent?.getStringExtra(EXTRA_TAB)
                ?: org.librehu.service.systemsettings.SystemSettings
                    .tabOf(this, intent?.component)
                ?: return
        Tab.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }?.let { tab.value = it }
    }

    private fun openSettings(action: String) {
        try {
            startActivity(Intent(action))
        } catch (e: android.content.ActivityNotFoundException) {
            toast(e.message ?: action)
        }
    }

    /** InputStream.readNBytes is API 33: reads up to [max] bytes on API 28. */
    private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (out.size() < max) {
            val n = read(buf, 0, minOf(buf.size, max - out.size()))
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    companion object {
        /** Tab to open: a [Tab] name (`OBD`, `BLUETOOTH`…). */
        const val EXTRA_TAB = "tab"
        const val TAB_OBD = "OBD"
        private const val STATE_TAB = "tab"
    }
}
