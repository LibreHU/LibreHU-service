package org.librehu.service.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.GetApp
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import org.librehu.service.R

/*
 * Helpers from the UX audit of 20/12/2026 (vault: audits/ux-betas-20261220, skill librehu-ui-checklist): the same
 * ones are meant for every LibreHU app.
 */

/** Long text: past this many characters, only the first sentence shows until the reader asks for the rest. */
const val LONG_TEXT = 140

/**
 * First sentence of [text] and the rest, or (text, null) when it is short. Sentence ends of the 20 languages (". ",
 * "。", "।"…); without one in the first 240 characters (Thai), a cut at a space near 120 characters.
 */
fun splitLong(text: String): Pair<String, String?> {
    if (text.length <= LONG_TEXT) return text to null
    val end = Regex("""[.!?。！？।](\s|$)""").find(text, 20)?.range?.first?.plus(1)
    if (end != null && end <= 240 && end < text.length - 10) return text.substring(0, end).trim() to text.substring(end).trim()
    val cut = text.lastIndexOf(' ', 120)
    return if (cut > 40) text.substring(0, cut).trim() + " …" to text.substring(cut + 1).trim() else text to null
}

/**
 * A long explanation shown by its first sentence; the whole block (76 dp at least) opens or closes the rest, so
 * nothing is cut with "…" and the page stays short (Google Design for Driving: 120 characters at most per element).
 */
@Composable
fun LongText(
    text: String,
    style: TextStyle,
    color: Color,
) {
    val (head, rest) = remember(text) { splitLong(text) }
    if (rest == null) {
        Text(text, style = style, color = color)
        return
    }
    var open by rememberSaveable(text) { mutableStateOf(false) }
    MoreBlock(open, { open = it }) { Text(if (open) text else head, style = style, color = color) }
}

/** The rest of a text whose first sentence is shown elsewhere (a switch row's subtitle), behind "More details". */
@Composable
fun MoreText(
    rest: String,
    style: TextStyle = MaterialTheme.typography.bodySmall,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    var open by rememberSaveable(rest) { mutableStateOf(false) }
    MoreBlock(open, { open = it }) { if (open) Text(rest, style = style, color = color) }
}

@Composable
private fun MoreBlock(
    open: Boolean,
    onOpen: (Boolean) -> Unit,
    body: @Composable () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    val label = stringResource(if (open) R.string.ui_less else R.string.ui_more)
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 76.dp)
            .clip(shape)
            .focusRing(c.primary, shape)
            .clickable(role = Role.Button, onClickLabel = label) { onOpen(!open) },
        verticalArrangement = Arrangement.Center,
    ) {
        body()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = c.primary)
            Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, tint = c.primary, modifier = Modifier.size(28.dp))
        }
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
 * Buttons that read as one connected group (Material 3 Expressive) when they fit on one line, and as separate
 * buttons over several lines when they do not: a connected group broken over two lines loses its shape.
 * [item] draws button [i]; `connected` says which shapes to give it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FitGroup(
    count: Int,
    modifier: Modifier = Modifier,
    item: @Composable (i: Int, connected: Boolean) -> Unit,
) {
    // The slots outlive one measure and are recomposed on their own: they read the current count, never the one
    // of their first composition (with a stale count, item(i) ran past the end of a list that got shorter, and
    // Compose never got idle: crash or frozen screen going from 5 page buttons to 3).
    val n by rememberUpdatedState(count)
    SubcomposeLayout(modifier) { constraints ->
        val gap = ButtonGroupDefaults.ConnectedSpaceBetween.roundToPx()
        val widths = subcompose("probe") { for (i in 0 until n) item(i, true) }.map { it.maxIntrinsicWidth(Constraints.Infinity) }
        val connected = widths.sum() + gap * (n - 1).coerceAtLeast(0) <= constraints.maxWidth
        val content =
            subcompose("content") {
                if (connected) {
                    Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) { for (i in 0 until n) item(i, true) }
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (i in 0 until n) item(i, false)
                    }
                }
            }.map { it.measure(constraints.copy(minWidth = 0)) }
        // At least the minimum width: a smaller layout would be centred by its parent (fillMaxWidth).
        val w = maxOf(content.maxOfOrNull { it.width } ?: 0, constraints.minWidth)
        val h = content.maxOfOrNull { it.height } ?: 0
        layout(w, h) { content.forEach { it.placeRelative(0, 0) } }
    }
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
    Actions { Pill(stringResource(R.string.ui_install), selected = true, icon = Icons.Filled.GetApp) { openInLibreHuApps(context, pkg) } }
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
