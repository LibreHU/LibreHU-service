@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package org.librehu.service.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.ParentDataModifier
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * The buttons of the pages, after the Material 3 Expressive specs (m3.material.io: Buttons, Icon buttons, Button groups):
 *  - an action is a [Pill], size M; the main one of a block is filled, the others tonal;
 *  - what stays on once pressed is a [TogglePill]: round when off, square when on;
 *  - buttons side by side sit in [Actions], a standard button group: 8 dp apart, the pressed one widens and its
 *    neighbours give way;
 *  - a choice among 2 to 4 is a connected group ([Choices]), among more a drop-down list.
 */

/** Space between the buttons of a standard group of size M (spec: 8 dp). */
internal val GROUP_GAP = 8.dp

/**
 * An on/off button never gets flat: Material moves its corners with a spring, and on a button without a size (a page with
 * no room beside the menu) the bounce goes below zero ("Corner size in Px can't be negative": the app stops).
 */
internal fun Modifier.neverFlat(): Modifier =
    layout { button, c ->
        val least = 12.dp.roundToPx()
        val p =
            button.measure(
                Constraints(
                    minWidth = maxOf(c.minWidth, least),
                    maxWidth = maxOf(c.maxWidth, least),
                    minHeight = maxOf(c.minHeight, least),
                    maxHeight = maxOf(c.maxHeight, least),
                ),
            )
        layout(p.width, p.height) { p.place(0, 0) }
    }

/** Inside a button of size M: 24 dp on the sides (spec); above and below, what leaves it 56 dp high with the car's larger text. */
internal val PADDING_M = PaddingValues(horizontal = 24.dp, vertical = 8.dp)

/** An action: a button of size M, filled when it is the main one of its block ([primary]), tonal otherwise. */
@Composable
fun Pill(
    label: String,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val on = enabled && LocalControlsEnabled.current
    val shapes = ButtonDefaults.shapesFor(SIZE_M)
    val m = modifier.inGroup(interaction).heightIn(min = SIZE_M).focusRing(MaterialTheme.colorScheme.primary, CircleShape)
    val content: @Composable RowScope.() -> Unit = { ButtonLabel(label, icon) }
    if (primary) {
        Button(onClick, shapes, m, on, contentPadding = PADDING_M, interactionSource = interaction, content = content)
    } else {
        FilledTonalButton(onClick, shapes, m, on, contentPadding = PADDING_M, interactionSource = interaction, content = content)
    }
}

/**
 * Something on or off, or one of several choices that are not alike: a toggle button of size M. Its corners go from
 * round to square and its colour to the primary one when [checked]; the icon says it too (never colour alone).
 */
@Composable
fun TogglePill(
    label: String,
    checked: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector = if (checked) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    ToggleButton(
        checked = checked,
        onCheckedChange = { onClick() },
        modifier = modifier.inGroup(interaction).neverFlat().heightIn(min = SIZE_M).focusRing(MaterialTheme.colorScheme.primary, CircleShape),
        enabled = enabled && LocalControlsEnabled.current,
        shapes = ToggleButtonDefaults.shapesFor(SIZE_M),
        colors = choiceColors(),
        contentPadding = PADDING_M,
        interactionSource = interaction,
    ) { ButtonLabel(label, icon) }
}

/** The label of a button of size M, after its icon. */
@Composable
internal fun ButtonLabel(
    label: String,
    icon: ImageVector? = null,
) {
    if (icon != null) {
        Icon(icon, null, Modifier.size(ButtonDefaults.iconSizeFor(SIZE_M)))
        Spacer(Modifier.width(ButtonDefaults.iconSpacingFor(SIZE_M)))
    }
    Text(label, Modifier.oneLine(GIVE), style = ButtonDefaults.textStyleFor(SIZE_M), maxLines = 2, overflow = TextOverflow.Ellipsis)
}

/** An icon alone, size M (56 dp, wide when it is the main one: [primary]), its shape morphing on press; [description] says it. */
@Composable
fun IconKey(
    icon: ImageVector,
    description: String,
    primary: Boolean = false,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val shapes = IconButtonDefaults.shapes(IconButtonDefaults.mediumRoundShape, IconButtonDefaults.mediumPressedShape)
    val width = if (primary) IconButtonDefaults.IconButtonWidthOption.Wide else IconButtonDefaults.IconButtonWidthOption.Uniform
    val size = IconButtonDefaults.mediumContainerSize(width)
    val touch = LocalMinimumInteractiveComponentSize.current
    val m =
        Modifier
            .inGroup(interaction)
            .layout { button, constraints ->
                // The group sets the width of the touch area while a button of the row is pressed: the button follows.
                val area = maxOf(touch, size.width).roundToPx()
                val w = if (constraints.hasFixedWidth) constraints.maxWidth else area
                val p = button.measure(Constraints.fixed((size.width.roundToPx() + w - area).coerceAtLeast(0), size.height.roundToPx()))
                val h = maxOf(touch, size.height).roundToPx()
                layout(w, h) { p.place((w - p.width) / 2, (h - p.height) / 2) }
            }.focusRing(MaterialTheme.colorScheme.primary, CircleShape)
    val on = LocalControlsEnabled.current
    val content: @Composable () -> Unit = { Icon(icon, description, Modifier.size(IconButtonDefaults.mediumIconSize)) }
    if (primary) {
        FilledIconButton(onClick, shapes, m, on, interactionSource = interaction, content = content)
    } else {
        FilledTonalIconButton(onClick, shapes, m, on, interactionSource = interaction, content = content)
    }
}

/** A dialog's answer: a text button of size S, its shape morphing on press. */
@Composable
internal fun DialogButton(
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) = TextButton(
    onClick = onClick,
    shapes = ButtonDefaults.shapes(),
    enabled = enabled,
    modifier = Modifier.focusRing(MaterialTheme.colorScheme.primary, CircleShape),
) { Text(label, style = MaterialTheme.typography.labelLarge) }

/**
 * Buttons side by side: a standard button group. The pressed button widens and its neighbours give way, with the numbers
 * and the spring of Material's own ButtonGroup. That one puts what does not fit on a line into a menu; here every action
 * stays in sight, on as many lines as it takes (each line reacts on its own: groups do not interact vertically). The
 * touch areas leave 20 dp between two lines. What is not a button (a hint) is only laid out.
 */
@Composable
fun Actions(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalInGroup provides true) {
        Layout(content, modifier) { children, constraints ->
            val gap = GROUP_GAP.roundToPx()
            val max = constraints.maxWidth
            val loose = constraints.copy(minWidth = 0, minHeight = 0)
            val placed = arrayOfNulls<Placeable>(children.size)
            val rest =
                IntArray(children.size) { i ->
                    if (children[i].press == null) {
                        children[i].measure(loose).also { placed[i] = it }.width
                    } else {
                        min(children[i].maxIntrinsicWidth(Constraints.Infinity), max)
                    }
                }
            val lines = groupLines(rest, gap, max)
            for (line in lines) {
                val widths =
                    pressedWidths(
                        rest.sliceArray(line),
                        FloatArray(line.count()) { children[line.first + it].press?.value ?: 0f },
                        IntArray(line.count()) { if (children[line.first + it].press == null) 0 else GIVE.roundToPx() },
                        ButtonGroupDefaults.ExpandedRatio,
                    )
                for (i in line) {
                    if (placed[i] == null) placed[i] = children[i].measure(loose.copy(minWidth = widths[i - line.first], maxWidth = widths[i - line.first]))
                }
            }
            val heights = lines.map { line -> line.maxOf { placed[it]!!.height } }
            val width = lines.maxOfOrNull { line -> line.sumOf { rest[it] } + gap * (line.count() - 1) } ?: 0
            layout(constraints.constrainWidth(width), constraints.constrainHeight(heights.sum())) {
                var y = 0
                lines.forEachIndexed { n, line ->
                    var x = 0
                    for (i in line) {
                        val p = placed[i]!!
                        p.placeRelative(x, y + (heights[n] - p.height) / 2)
                        x += p.width + gap
                    }
                    y += heights[n]
                }
            }
        }
    }
}

/** The buttons of each line: as many as fit in [max], [gap] apart. */
internal fun groupLines(
    widths: IntArray,
    gap: Int,
    max: Int,
): List<IntRange> {
    val lines = mutableListOf<IntRange>()
    var start = 0
    var used = 0
    for (i in widths.indices) {
        if (i > start && used + gap + widths[i] > max) {
            lines += start until i
            start = i
            used = 0
        }
        used += (if (i > start) gap else 0) + widths[i]
    }
    if (widths.isNotEmpty()) lines += start..widths.lastIndex
    return lines
}

/**
 * The widths of one line while a button is pressed ([press], 0 to 1 and a little over for the bounce): it takes [ratio]
 * of its width from its neighbours, half on each side between two of them, and never more than what each can give
 * ([give]). The line keeps its length.
 */
internal fun pressedWidths(
    rest: IntArray,
    press: FloatArray,
    give: IntArray,
    ratio: Float,
): IntArray {
    val widths = rest.copyOf()
    val left = give.copyOf()
    for (i in rest.indices) {
        val sides = listOf(i - 1, i + 1).filter { it in rest.indices }
        if (press[i] == 0f || sides.isEmpty()) continue
        val share = (press[i] * min(ratio * rest[i] / sides.size, sides.minOf { give[it] }.toFloat())).roundToInt()
        for (s in sides) {
            val taken = min(share, left[s])
            left[s] -= taken
            widths[s] -= taken
            widths[i] += taken
        }
    }
    return widths
}

/** How much a neighbour may take from a button of size M: its own side padding, so the label is never cut. */
private val GIVE = 24.dp

private val LocalInGroup = staticCompositionLocalOf { false }

/** What a button tells its group: how far it is pressed. */
private class Press(
    val value: State<Float>,
) : ParentDataModifier {
    override fun Density.modifyParentData(parentData: Any?) = this@Press
}

private val IntrinsicMeasurable.press get() = (parentData as? Press)?.value

/** In a group ([Actions]), the button tells it when it is pressed; elsewhere, nothing. */
@Composable
private fun Modifier.inGroup(interaction: InteractionSource): Modifier {
    if (!LocalInGroup.current) return this
    val press = remember { Animatable(0f) }
    val spring = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    LaunchedEffect(interaction, spring) {
        val down = mutableSetOf<PressInteraction.Press>()
        interaction.interactions
            .map {
                when (it) {
                    is PressInteraction.Press -> down += it
                    is PressInteraction.Release -> down -= it.press
                    is PressInteraction.Cancel -> down -= it.press
                }
                down.isNotEmpty()
            }.distinctUntilChanged()
            .collectLatest { pressed ->
                if (pressed) {
                    this@LaunchedEffect.launch { press.animateTo(1f, spring) }
                } else {
                    // A quick tap shows too: the button widens first.
                    snapshotFlow { press.value }.first { it > 0.75f }
                    press.animateTo(0f, spring)
                }
            }
    }
    return this then remember(press) { Press(press.asState()) }
}

/**
 * A label on one line, even while its button is narrower because a neighbour is pressed: it then goes over the side
 * padding by up to [slack]. On two lines only when it is longer than the whole row.
 */
private fun Modifier.oneLine(slack: Dp) =
    layout { text, constraints ->
        val want = text.maxIntrinsicWidth(constraints.maxHeight)
        val fits = constraints.hasBoundedWidth && want <= constraints.maxWidth + slack.roundToPx()
        val p = text.measure(if (fits) constraints.copy(minWidth = 0, maxWidth = maxOf(want, constraints.maxWidth)) else constraints)
        val w = p.width.coerceIn(constraints.minWidth, constraints.maxWidth)
        layout(w, p.height) { p.place((w - p.width) / 2, 0) }
    }
