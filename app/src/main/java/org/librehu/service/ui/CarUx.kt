package org.librehu.service.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.GetApp
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButtonColors
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import org.librehu.service.R

/*
 * Helpers from the UX audit of 20/12/2026: the same
 * ones are meant for every LibreHU app.
 */

/** The most a driver reads at once (Google Design for Driving: 120 characters): past it, the rest is on demand. */
internal const val LONG_TEXT = 120

private val SENTENCE_END = Regex("""[.!?।](?=\s)|[。！？]""")
private val PAIRS = listOf('(' to ')', '（' to '）', '«' to '»', '“' to '”', '「' to '」')
private val CLAUSE_ENDS = listOf(Regex("""\s?[:;](?=\s)|[：；]"""), Regex("""\s?[(（]"""), Regex(""",(?=\s)|[，、]"""))

/**
 * The start of [text], [LONG_TEXT] characters at most, and whether there is more: cut after a sentence, else before a
 * colon, a bracket or a comma (punctuation of the 20 languages), else between two words.
 */
internal fun splitLong(text: String): Pair<String, Boolean> {
    if (text.length <= LONG_TEXT) return text to false

    fun outside(at: Int) = PAIRS.all { (open, close) -> (0 until at).sumOf { (if (text[it] == open) 1 else if (text[it] == close) -1 else 0).toInt() } <= 0 }
    SENTENCE_END.findAll(text).map { it.range.last + 1 }.lastOrNull { it in 20..LONG_TEXT && outside(it) }?.let { return text.substring(0, it) to true }
    for (clause in CLAUSE_ENDS) {
        clause.findAll(text).map { it.range.first }.lastOrNull { it in 30..LONG_TEXT && outside(it) }?.let { return text.substring(0, it).trim() to true }
    }
    val cut = text.lastIndexOf(' ', LONG_TEXT - 2).takeIf { it > 40 } ?: (LONG_TEXT - 2)
    return text.substring(0, cut).trim() + " …" to true
}

/**
 * An explanation: whole when it is short, else its start and "More details", so nothing is cut with "…" and the page
 * stays short.
 */
@Composable
fun LongText(
    text: String,
    style: TextStyle,
    color: Color,
) {
    val (head, more) = remember(text) { splitLong(text) }
    if (!more) {
        Text(text, style = style, color = color)
        return
    }
    var open by rememberSaveable(text) { mutableStateOf(false) }
    Column {
        Text(if (open) text else head, style = style, color = color)
        MoreButton(open) { open = !open }
    }
}

/** "More details" / "Fewer details": a Material 3 Expressive text button, size S (its touch area: the theme's 76 dp). */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MoreButton(
    open: Boolean,
    onClick: () -> Unit,
) {
    val h = ButtonDefaults.MinHeight
    TextButton(
        onClick = onClick,
        shapes = ButtonDefaults.shapesFor(h),
        contentPadding = ButtonDefaults.contentPaddingFor(h),
        modifier = Modifier.heightIn(min = h).focusRing(MaterialTheme.colorScheme.primary, CircleShape),
    ) {
        Text(stringResource(if (open) R.string.ui_less else R.string.ui_more), style = MaterialTheme.typography.labelMedium)
        Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, Modifier.padding(start = 4.dp).size(24.dp))
    }
}

/**
 * Focus for the steering wheel and front keys: as soon as a key is used (input mode Keyboard), the element carrying
 * this modifier takes the focus, so the first key press lands on something visible. Touch use is unchanged (no ring).
 */
@Composable
fun Modifier.initialFocus(key: Any? = Unit): Modifier {
    val requester = remember { FocusRequester() }
    val input = LocalInputModeManager.current
    LaunchedEffect(key) {
        snapshotFlow { input.inputMode }.collect { if (it == InputMode.Keyboard) runCatching { requester.requestFocus() } }
    }
    return focusRequester(requester)
}

/**
 * Buttons that read as one connected group (Material 3 Expressive) when they fit on one line, and as a standard group
 * ([Actions]) over several lines when they do not (or [fallback], a drop-down list): a connected group broken over two
 * lines loses its shape.
 * [item] draws button [i]; `connected` says which shapes to give it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FitGroup(
    count: Int,
    modifier: Modifier = Modifier,
    fallback: (@Composable () -> Unit)? = null,
    item: @Composable (i: Int, connected: Boolean) -> Unit,
) {
    // The slots outlive one measure and are recomposed on their own: they read the current count, never the one
    // of their first composition (with a stale count, item(i) ran past the end of a list that got shorter, and
    // Compose never got idle: crash or frozen screen going from 5 page buttons to 3).
    val n by rememberUpdatedState(count)
    SubcomposeLayout(modifier) { constraints ->
        val gap = ButtonGroupDefaults.ConnectedSpaceBetween.roundToPx()
        val buttons = subcompose("connected") { for (i in 0 until n) item(i, true) }
        val widths = buttons.map { it.maxIntrinsicWidth(Constraints.Infinity) }
        val gaps = gap * (n - 1).coerceAtLeast(0)
        if (n > 0 && widths.sum() + gaps <= constraints.maxWidth) {
            // Spec: the connected group spans the surface it is on, up to a maximum width, its buttons sharing the place.
            val span = minOf(constraints.maxWidth, maxOf(widths.sum() + gaps, GROUP_SPAN.roundToPx() * n + gaps))
            val each = spread(widths.toIntArray(), span - gaps)
            val row = buttons.mapIndexed { i, b -> b.measure(constraints.copy(minWidth = each[i], maxWidth = each[i])) }
            return@SubcomposeLayout layout(maxOf(span, constraints.minWidth), row.maxOf { it.height }) {
                var x = 0
                for (b in row) {
                    b.placeRelative(x, 0)
                    x += b.width + gap
                }
            }
        }
        // Not shown, but measured: Material moves the corners of a chosen button with a spring, and on a button without a
        // size the bounce goes below zero ("Corner size in Px can't be negative": the app stops).
        buttons.forEach { it.measure(Constraints()) }
        val content =
            subcompose("content") {
                if (fallback != null) {
                    fallback()
                } else {
                    Actions { for (i in 0 until n) item(i, false) }
                }
            }.map { it.measure(constraints.copy(minWidth = 0)) }
        // At least the minimum width: a smaller layout would be centred by its parent (fillMaxWidth).
        val w = maxOf(content.maxOfOrNull { it.width } ?: 0, constraints.minWidth)
        val h = content.maxOfOrNull { it.height } ?: 0
        layout(w, h) { content.forEach { it.placeRelative(0, 0) } }
    }
}

/** Width of a button of a connected group on a wide page (a group of 3 stops at about 720 dp). */
private val GROUP_SPAN = 240.dp

/** Buttons that share [span]: the same width each when the longest label fits in it, else what each needs plus its share of the rest. */
internal fun spread(
    needs: IntArray,
    span: Int,
): IntArray {
    val each = span / needs.size
    val out = if (needs.all { it <= each }) IntArray(needs.size) { each } else IntArray(needs.size) { needs[it] + (span - needs.sum()) / needs.size }
    out[out.lastIndex] += span - out.sum()
    return out
}

/** LibreHU Apps' package; it opens an app's page from the extra [OTA_EXTRA_PACKAGE] (LibreHU Apps 20/12/2026+). */
const val OTA_PACKAGE = "org.librehu.ota"
const val OTA_EXTRA_PACKAGE = "org.librehu.ota.extra.PACKAGE"

/** LibreHU Apps on the page of [pkg]; false without LibreHU Apps. */
fun openInLibreHuApps(
    context: Context,
    pkg: String,
): Boolean {
    val launch = context.packageManager.getLaunchIntentForPackage(OTA_PACKAGE) ?: return false
    return runCatching {
        context.startActivity(launch.putExtra(OTA_EXTRA_PACKAGE, pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess
}

/** "Install" for an app that is missing: opens its page in LibreHU Apps (nothing shown without LibreHU Apps). */
@Composable
fun InstallFromApps(pkg: String) {
    val context = LocalContext.current
    val has = remember { context.packageManager.getLaunchIntentForPackage(OTA_PACKAGE) != null }
    if (!has) return
    Actions { Pill(stringResource(R.string.ui_install), primary = true, icon = Icons.Filled.GetApp) { openInLibreHuApps(context, pkg) } }
}

/**
 * Colours of the choice buttons, the same in LibreHU Apps: the chosen one in the primary colour, the others on a
 * container that stands out from the rows (surface container highest).
 */
@Composable
fun choiceColors(): ToggleButtonColors =
    ToggleButtonDefaults.colors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = MaterialTheme.colorScheme.onSurface,
    )
