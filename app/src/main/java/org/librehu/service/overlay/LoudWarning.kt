package org.librehu.service.overlay

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.librehu.core.audio.LoudGuard
import org.librehu.service.R
import org.librehu.service.ui.Pill
import kotlin.math.roundToInt

/**
 * The question before a loud volume, over every app. A few seconds only, at the bottom of the screen (a map stays in
 * sight): without an answer, or with a touch elsewhere, the volume stays at the threshold. Any thread.
 */
class LoudWarning(
    context: Context,
    /** The user wants it louder; true with "do not ask again". */
    private val onRaise: (Boolean) -> Unit,
    private val onStay: (Boolean) -> Unit,
) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var threshold by mutableStateOf(0)
    private var never by mutableStateOf(false)
    private val timeout = Runnable { answer(raise = false) }
    private val window =
        OverlayWindow(app, "loud volume", onOutside = { hideIn(OverlayWindow.OUTSIDE_DELAY_MS) }, onHeld = ::held) {
            LoudWarningPanel(threshold, never, onNever = { never = it }, onRaise = { answer(raise = true) }, onStay = { answer(raise = false) })
        }

    fun ask(q: LoudGuard.Question) {
        main.post {
            if (!window.visible) never = false
            threshold = q.threshold
            // No panel possible (permission taken back): nobody could answer, the volume is not held for nothing.
            if (window.show { place() }) hideIn(TIMEOUT_MS) else onRaise(false)
        }
    }

    /** The question has no object any more (answered with the volume key, volume lowered, standby). */
    fun close() {
        main.post {
            main.removeCallbacks(timeout)
            window.hide()
        }
    }

    private fun answer(raise: Boolean) {
        main.removeCallbacks(timeout)
        window.hide()
        if (raise) onRaise(never) else onStay(never)
    }

    private fun android.view.WindowManager.LayoutParams.place() {
        // At the other end of a volume panel kept at the bottom.
        val top = LevelOverlay.volume(app).settings.value.run { enabled && edge == OverlayEdge.BOTTOM }
        gravity = (if (top) Gravity.TOP else Gravity.BOTTOM) or Gravity.CENTER_HORIZONTAL
        y = (24 * app.resources.displayMetrics.density).roundToInt()
    }

    private fun hideIn(ms: Long) {
        main.removeCallbacks(timeout)
        main.postDelayed(timeout, ms)
    }

    /** A finger on the panel keeps it open. */
    private fun held(down: Boolean) = if (down) main.removeCallbacks(timeout) else hideIn(TIMEOUT_MS)

    private companion object {
        /** Panels over a map or a projection: 6 s at most. */
        const val TIMEOUT_MS = 6_000L
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LoudWarningPanel(
    threshold: Int,
    never: Boolean,
    onNever: (Boolean) -> Unit,
    onRaise: () -> Unit,
    onStay: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val screen = LocalConfiguration.current
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = c.surfaceContainerHigh,
        contentColor = c.onSurface,
        border = BorderStroke(1.dp, c.outlineVariant),
        modifier = Modifier.width(minOf(WIDTH, screen.screenWidthDp.dp - 32.dp)).heightIn(max = screen.screenHeightDp.dp - 48.dp),
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp)) {
            Row(
                Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.AutoMirrored.Filled.VolumeUp, null, Modifier.size(32.dp), tint = c.primary)
                Column {
                    Text(stringResource(R.string.loud_title), style = MaterialTheme.typography.headlineSmallEmphasized)
                    Text(stringResource(R.string.loud_text), style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant)
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = LocalMinimumInteractiveComponentSize.current)
                    .clip(MaterialTheme.shapes.large)
                    .toggleable(never, role = Role.Checkbox, onValueChange = onNever)
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(never, onCheckedChange = null)
                Text(stringResource(R.string.loud_never), style = MaterialTheme.typography.bodyLarge)
            }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
                Pill(stringResource(R.string.loud_stay, threshold), onClick = onStay)
                Pill(stringResource(R.string.loud_raise), selected = true, onClick = onRaise)
            }
        }
    }
}

private val WIDTH = 640.dp
