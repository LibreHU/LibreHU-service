package org.librehu.service.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.os.Bundle
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import org.librehu.service.ui.CarMaterial
import org.librehu.service.ui.CarTouchTargets
import org.librehu.service.ui.ThemeFollower
import org.librehu.service.ui.rememberCarScheme

/** Light / dark and the launcher's colour for the panels over the apps (they show without the app's own screen). */
internal object OverlayColors {
    var dark by mutableStateOf(true)
    var accent by mutableIntStateOf(0)
    private var follower: ThemeFollower? = null

    /** Follows the launcher from the first panel on; main thread. */
    fun follow(app: Context) {
        if (follower != null) return
        follower =
            ThemeFollower(app) { d, a ->
                dark = d
                accent = a
            }.also { it.start() }
    }
}

/** The theme of the panels: the service's Material 3 Expressive theme, touch areas of 76 dp (car). */
@Composable
internal fun OverlayTheme(content: @Composable () -> Unit) =
    CarMaterial(rememberCarScheme(OverlayColors.dark, OverlayColors.accent)) {
        CarTouchTargets(content)
    }

/**
 * A Compose panel over every app, the lock screen included when Android lets it ([PanelLayer]). It never takes the
 * focus, and a touch anywhere else closes it as Android's own volume panel does (FLAG_WATCH_OUTSIDE_TOUCH): that touch
 * still reaches the app below. Main thread only.
 *
 * The window stays attached once shown, without a surface while hidden (its root view is GONE): the first composition
 * is the slow part on the head unit, the next key presses show the panel at once.
 */
internal class OverlayWindow(
    private val app: Context,
    private val name: String,
    /** A touch outside the panel. */
    private val onOutside: () -> Unit,
    /** A finger on the panel (true) or lifted (false): it must not close meanwhile. */
    private val onHeld: (Boolean) -> Unit,
    private val content: @Composable () -> Unit,
) {
    private var root: Root? = null

    /** Layer that holds [root]. */
    private var layer: PanelLayer.Layer? = null

    var visible = false
        private set

    init {
        PanelLayer.onChange(::moved)
    }

    /** Shows the panel where [place] puts it; false when Android refuses it (permission taken back). */
    fun show(
        touchable: Boolean = true,
        place: WindowManager.LayoutParams.() -> Unit,
    ): Boolean {
        val r = attach(touchable, place) ?: return false
        if (visible) return true
        visible = true
        r.lifecycle.currentState = Lifecycle.State.RESUMED
        r.visibility = View.VISIBLE
        return true
    }

    fun hide() {
        if (!visible) return
        visible = false
        root?.let {
            it.visibility = View.GONE
            // Stopped: Compose draws no frame for a panel nobody sees.
            it.lifecycle.currentState = Lifecycle.State.CREATED
        }
    }

    /** Composes the panel ahead of its first use, hidden. */
    fun prepare() {
        if (root == null && PanelLayer.canShow(app)) attach(true) {}
    }

    /** Another layer: a hidden panel is composed again there; one on screen stays, unless Android took its window away. */
    private fun moved() {
        val old = layer ?: return
        if (old === PanelLayer.current(app) || (visible && !old.gone)) return
        drop()
        prepare()
    }

    /** Removes the window for good: the type of a window cannot change. */
    private fun drop() {
        val r = root ?: return
        visible = false
        r.lifecycle.currentState = Lifecycle.State.DESTROYED
        runCatching { layer?.windows?.removeViewImmediate(r) }
        root = null
        layer = null
    }

    private fun attach(
        touchable: Boolean,
        place: WindowManager.LayoutParams.() -> Unit,
    ): Root? {
        val wanted = PanelLayer.current(app)
        if (!visible && layer !== wanted) drop()
        val used = layer ?: wanted
        val lp =
            WindowManager
                .LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    used.type,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                        WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
                        (if (touchable) 0 else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE),
                    PixelFormat.TRANSLUCENT,
                ).apply {
                    title = "LibreHU $name"
                    windowAnimations = android.R.style.Animation_Toast
                    place()
                }
        root?.let {
            val now = it.layoutParams as WindowManager.LayoutParams
            if (now.copyFrom(lp) != 0) used.windows.updateViewLayout(it, now)
            return it
        }
        OverlayColors.follow(app)
        val r = Root(app)
        return try {
            used.windows.addView(r, lp)
            root = r
            layer = used
            r
        } catch (e: Exception) {
            Log.w("LibreHU", "$name: ${e.message}")
            r.lifecycle.currentState = Lifecycle.State.DESTROYED
            PanelLayer.refused(used)
            // Refused by the layer above the lock screen: the usual one.
            if (PanelLayer.current(app) !== used) attach(touchable, place) else null
        }
    }

    /** Root view of the window: sees the touches outside, and owns the lifecycle that Compose needs. */
    @SuppressLint("ViewConstructor")
    private inner class Root(
        context: Context,
    ) : FrameLayout(context),
        LifecycleOwner,
        SavedStateRegistryOwner {
        private val saved = SavedStateRegistryController.create(this)
        override val lifecycle = LifecycleRegistry(this)
        override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry

        init {
            saved.performRestore(null as Bundle?)
            lifecycle.currentState = Lifecycle.State.CREATED
            visibility = GONE
            setViewTreeLifecycleOwner(this)
            setViewTreeSavedStateRegistryOwner(this)
            addView(ComposeView(context).apply { setContent { OverlayTheme(content) } })
        }

        override fun dispatchTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_OUTSIDE -> {
                    onOutside()
                    return true
                }
                MotionEvent.ACTION_DOWN -> onHeld(true)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> onHeld(false)
            }
            return super.dispatchTouchEvent(e)
        }
    }

    companion object {
        /**
         * Time left after a touch outside before the panel closes (ms). A volume key drawn by an app (LibreHU
         * Launcher's − / +) is outside too: the new level comes meanwhile and keeps the panel, which does not blink.
         */
        const val OUTSIDE_DELAY_MS = 200L
    }
}
