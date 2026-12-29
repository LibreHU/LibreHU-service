package org.librehu.service.overlay

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import org.librehu.core.audio.LoudGuard
import org.librehu.service.R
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
    private var shown by mutableIntStateOf(0)
    private val timeout = Runnable { answer(raise = false) }
    private val window =
        OverlayWindow(app, "loud volume", onOutside = { hideIn(OverlayWindow.OUTSIDE_DELAY_MS) }, onHeld = ::held) {
            LoudWarningPanel(threshold, never, shown, onNever = { never = it }, onRaise = { answer(raise = true) }, onStay = { answer(raise = false) })
        }

    fun ask(q: LoudGuard.Question) {
        main.post {
            if (!window.visible) {
                never = false
                shown++
            }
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
        // The panel brings the rest of the margin (its shadow).
        y = (12 * app.resources.displayMetrics.density).roundToInt()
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

/**
 * The question, in Material 3 Expressive (sizes of m3.material.io, Dialogs and Buttons > Specs): what it is about in a
 * burst shape that opens when the panel comes, the choice to silence it as a list item, and the two answers as a
 * standard button group of size L (the pressed one grows, its neighbour gives way). The answer that raises the volume
 * is the filled one, at the end; on a narrow screen it goes above the other.
 */
@Composable
internal fun LoudWarningPanel(
    threshold: Int,
    never: Boolean,
    /** Changes each time the panel comes back: its window stays composed in between. */
    shown: Int,
    onNever: (Boolean) -> Unit,
    onRaise: () -> Unit,
    onStay: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val screen = LocalConfiguration.current
    val wide = screen.screenWidthDp >= WIDE
    Surface(
        shape = MaterialTheme.shapes.extraLargeIncreased,
        color = c.surfaceContainerHigh,
        contentColor = c.onSurface,
        // The elevation of a dialog; the window leaves its shadow the margin.
        shadowElevation = AlertDialogDefaults.TonalElevation,
        modifier = Modifier.padding(SHADOW).width(minOf(WIDTH, screen.screenWidthDp.dp - 32.dp)).heightIn(max = screen.screenHeightDp.dp - 72.dp),
    ) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            // On a low screen the text scrolls, never the answers.
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(
                    Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Assertive },
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LoudBadge(shown, if (wide) 104.dp else 72.dp)
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.loud_title), style = if (wide) t.headlineMediumEmphasized else t.headlineSmallEmphasized)
                        Text(stringResource(R.string.loud_text), style = t.bodyLarge, color = c.onSurfaceVariant)
                    }
                }
                SegmentedListItem(
                    checked = never,
                    onCheckedChange = onNever,
                    shapes = ListItemDefaults.segmentedShapes(0, 1),
                    modifier = Modifier.fillMaxWidth().heightIn(min = LocalMinimumInteractiveComponentSize.current).semantics { role = Role.Checkbox },
                    leadingContent = { Checkbox(never, onCheckedChange = null) },
                    verticalAlignment = Alignment.CenterVertically,
                    colors = ListItemDefaults.segmentedColors(containerColor = c.surfaceContainerHighest),
                ) { Text(stringResource(R.string.loud_never), style = t.bodyLarge) }
            }
            val stay = stringResource(R.string.loud_stay, threshold)
            val raise = stringResource(R.string.loud_raise)
            if (wide) {
                // 8 dp between buttons of size L (Button groups > Specs); Compose's default is the 12 dp of size S.
                ButtonGroup(overflowIndicator = {}, modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    customItem({ Answer(stay, false, ButtonDefaults.LargeContainerHeight, Modifier.weight(1f), { animateWidth(it) }, onStay) }) {}
                    customItem({ Answer(raise, true, ButtonDefaults.LargeContainerHeight, Modifier.weight(1f), { animateWidth(it) }, onRaise) }) {}
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Answer(raise, true, ButtonDefaults.MediumContainerHeight, Modifier.fillMaxWidth(), onClick = onRaise)
                    Answer(stay, false, ButtonDefaults.MediumContainerHeight, Modifier.fillMaxWidth(), onClick = onStay)
                }
            }
        }
    }
}

/** An answer of [size]; [reacts] ties its width to its neighbour's in a button group. */
@Composable
private fun Answer(
    label: String,
    filled: Boolean,
    size: Dp,
    modifier: Modifier,
    reacts: Modifier.(InteractionSource) -> Modifier = { this },
    onClick: () -> Unit,
) {
    val press = remember { MutableInteractionSource() }
    val style = ButtonDefaults.textStyleFor(size)
    val small = MaterialTheme.typography.labelLarge.fontSize
    Button(
        onClick = onClick,
        shapes = ButtonDefaults.shapesFor(size),
        colors = if (filled) ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors(),
        contentPadding = PaddingValues(horizontal = 24.dp),
        interactionSource = press,
        modifier = modifier.heightIn(min = size).reacts(press),
    ) {
        // Long languages: smaller first, then two lines, never cut.
        Text(label, style = style, textAlign = TextAlign.Center, maxLines = 2, autoSize = TextAutoSize.StepBased(minFontSize = small, maxFontSize = style.fontSize))
    }
}

/** The speaker in a shape that bursts open each time the panel comes ([shown]): the one movement of the panel. */
@Composable
private fun LoudBadge(
    shown: Int,
    size: Dp,
) {
    val c = MaterialTheme.colorScheme
    val spring = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    val open = remember(shown) { Animatable(0f) }
    LaunchedEffect(open) { open.animateTo(1f, spring) }
    Box(Modifier.size(size).clip(MorphShape(BURST, open.value)).background(c.tertiaryContainer), contentAlignment = Alignment.Center) {
        Icon(Icons.AutoMirrored.Filled.VolumeUp, null, Modifier.size(size * 0.46f), tint = c.onTertiaryContainer)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private val BURST by lazy { Morph(MaterialShapes.Circle, MaterialShapes.SoftBurst) }

/** [morph] at [progress] (past 1 while the spring goes over), centred in the component. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private class MorphShape(
    private val morph: Morph,
    private val progress: Float,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val path = morph.toPath(progress)
        path.transform(Matrix().apply { scale(size.width, size.height) })
        path.translate(size.center - path.getBounds().center)
        return Outline.Generic(path)
    }
}

private val WIDTH = 720.dp
private val SHADOW = 12.dp

/** Screens at least this wide (dp) have room for the two answers side by side. */
private const val WIDE = 600
