package org.librehu.service.overlay

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.librehu.core.unit.EnabledServices
import org.librehu.service.root.RootShell
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Where the panels over the apps are drawn (volume, brightness, sound menu, vehicle indicators, rear view).
 *
 * "Display over other apps" (TYPE_APPLICATION_OVERLAY) is below the lock screen and the screen saver in Android's order
 * of windows (`WindowManagerPolicy.getWindowLayerFromTypeLw`: 12, against 13 / 14 for the screen saver and 17 for the
 * lock screen), and Android hides every window below the lock screen (`canBeHiddenByKeyguardLw`). The only type above
 * them that an app without Android's own signature may use is TYPE_ACCESSIBILITY_OVERLAY (30), with the window manager
 * of an accessibility service: [PanelLayerService]. While that service is not enabled, or with [onLockScreen] off,
 * the panels keep the usual type.
 */
object PanelLayer {
    /** A window manager with the token it adds, and the type of the windows it takes. */
    class Layer(
        val windows: WindowManager,
        val type: Int,
    ) {
        /** Android removed the windows of this layer (accessibility service stopped). */
        var gone = false
            internal set
    }

    private const val TAG = "LibreHU-Panels"
    private const val PREF = "panels_on_lock_screen"

    /** The LibreHU ROM enables the accessibility services of its apps after the start: its list is written first. */
    private const val START_DELAY_MS = 3 * 60_000L

    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    /** Layer of the accessibility service, while Android keeps it connected. */
    @Volatile
    private var top: Layer? = null

    @Volatile
    private var usual: Layer? = null

    /** The accessibility service itself, while Android keeps it connected. */
    @Volatile
    private var service: AccessibilityService? = null

    private var loaded = false
    private val _onLockScreen = MutableStateFlow(true)

    private val _connected = MutableStateFlow(false)

    /** True while the accessibility service is there: the panels can show over the lock screen. */
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    /** Option of the user: panels over the lock screen too (on by default). */
    fun onLockScreen(context: Context): StateFlow<Boolean> {
        load(context)
        return _onLockScreen.asStateFlow()
    }

    fun setOnLockScreen(
        context: Context,
        on: Boolean,
    ) {
        load(context)
        prefs(context).edit().putBoolean(PREF, on).apply()
        _onLockScreen.value = on
        main.post { changed() }
    }

    /** False when Android lets no panel show at all. Any thread. */
    fun canShow(context: Context): Boolean = overLockScreen(context) != null || Settings.canDrawOverlays(context)

    /** The layer for a new window. Main thread. */
    fun current(context: Context): Layer = overLockScreen(context) ?: usual(context)

    /** [layer] took no window (service being stopped): the usual one from now on. */
    fun refused(layer: Layer) {
        if (layer === top) dropTop()
    }

    /**
     * Back, recent apps, power menu… (`AccessibilityService.GLOBAL_ACTION_*`): Android does them for an accessibility
     * service, without root. False when the service is not connected or Android refused. Any thread.
     */
    fun globalAction(action: Int): Boolean = service?.performGlobalAction(action) == true

    /** Told, on the main thread, each time [current] may have changed. */
    fun onChange(listener: () -> Unit) {
        listeners += listener
    }

    internal fun connected(service: AccessibilityService) {
        this.service = service
        // Connected again: its windows were in the layer before, gone with it.
        top?.gone = true
        top = Layer(service.getSystemService(WindowManager::class.java), WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY)
        _connected.value = true
        changed()
    }

    /** Android has already removed the windows of the service: their views are dropped by the listeners. */
    internal fun disconnected() {
        service = null
        dropTop()
    }

    private fun dropTop() {
        val old = top ?: return
        old.gone = true
        top = null
        _connected.value = false
        changed()
    }

    fun component(context: Context): String = ComponentName(context, PanelLayerService::class.java).flattenToString()

    private fun enabled(context: Context) =
        EnabledServices.contains(Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), component(context))

    /** Enables the accessibility service with root, the others kept. Blocking: off the main thread. False without root. */
    fun enableWithRoot(context: Context): Boolean {
        if (enabled(context)) return true
        if (!RootShell.isAvailable()) return false
        val list = EnabledServices.add(Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), component(context))
        val put = "settings put secure"
        RootShell.run("$put ${Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES} ${RootShell.quote(list)} && $put ${Settings.Secure.ACCESSIBILITY_ENABLED} 1")
        return enabled(context).also { Log.i(TAG, "accessibility service by root: ${if (it) "enabled" else "refused"}") }
    }

    /** At the service's start: with root, the panels reach the lock screen without asking anything. */
    fun enableAtStart(context: Context) {
        val app = context.applicationContext
        load(app)
        if (!_onLockScreen.value || enabled(app)) return
        Thread({
            if (!RootShell.waitAvailable()) return@Thread
            val wait = START_DELAY_MS - SystemClock.elapsedRealtime()
            if (wait > 0) SystemClock.sleep(wait)
            if (_onLockScreen.value) enableWithRoot(app)
        }, "panel-layer").start()
    }

    private fun overLockScreen(context: Context): Layer? {
        load(context)
        return top.takeIf { _onLockScreen.value }
    }

    private fun usual(context: Context): Layer =
        usual ?: Layer(
            context.applicationContext.getSystemService(WindowManager::class.java),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        ).also { usual = it }

    private fun changed() = listeners.forEach { it() }

    @Synchronized
    private fun load(context: Context) {
        if (loaded) return
        _onLockScreen.value = prefs(context).getBoolean(PREF, true)
        loaded = true
    }

    /** Readable before the first unlock: the lock screen is there from the start. */
    private fun prefs(context: Context) =
        context.applicationContext.createDeviceProtectedStorageContext().getSharedPreferences("panel_layer", Context.MODE_PRIVATE)
}

/**
 * Accessibility service that lends its window layer to the panels ([PanelLayer]) and does the Back, recent apps and power
 * menu buttons of a unit without root ([PanelLayer.globalAction]): it asks for no event and cannot read the screen
 * (res/xml/panel_layer_service.xml).
 */
class PanelLayerService : AccessibilityService() {
    override fun onServiceConnected() = PanelLayer.connected(this)

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        PanelLayer.disconnected()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        PanelLayer.disconnected()
        super.onDestroy()
    }
}
