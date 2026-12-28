package org.librehu.service.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.librehu.core.platform.Capability
import org.librehu.service.R
import org.librehu.service.mcu.ProfileStore
import org.librehu.service.platform.PlatformStore
import org.librehu.service.platform.Present

/*
 * Functions of one maker's boards (Jancar, Autochips) on another head unit: shown greyed out with the reason, nothing
 * read from nor written to the hardware. One answer for a function, the profile's (PlatformProfile.support), used by
 * the pages, the search and the phone's pages alike. What only the rights hold back (root, the maker's service) is not
 * greyed here: each block says it itself.
 */

/** False inside a block about a function the head unit does not have: every control of the kit is disabled. */
internal val LocalControlsEnabled = compositionLocalOf { true }

/** Why the head unit does not have [c] (null: it has it); follows the choices of the Head unit and MCU pages. */
@Composable
internal fun unitLacks(c: Capability): String? {
    val context = LocalContext.current
    val store = PlatformStore.get(context)
    val match by store.match.collectAsStateWithLifecycle()
    val picked by ProfileStore.get(context).selected.collectAsStateWithLifecycle()
    return remember(match, picked, c) { store.absent(c) }
}

@Composable
internal fun unitHas(c: Capability): Boolean = unitLacks(c) == null

/** [content] when the head unit has [c]; otherwise the reason, then [content] greyed out (one reason when nested). */
@Composable
internal fun NeedsUnit(
    c: Capability,
    content: @Composable () -> Unit,
) = Greyed(unitLacks(c), content)

/** [NeedsUnit] for the blocks of a page: the reason in a block of its own, first. */
@Composable
internal fun PageNeedsUnit(
    c: Capability,
    content: @Composable () -> Unit,
) {
    val reason = unitLacks(c)
    if (reason != null) Card { AbsentLine(reason) }
    CompositionLocalProvider(LocalControlsEnabled provides (reason == null), content = content)
}

/** Why the MediaTek decoder's low latency mode is not here (null: it is). */
@Composable
internal fun lacksMediaTekDecoder(): String? = if (Present.mediaTekDecoder) null else PlatformStore.get(LocalContext.current).notHere()

/** Why an app of the original ROM is not here (null: it is). */
@Composable
internal fun lacksApp(pkg: String): String? {
    val context = LocalContext.current
    return if (remember(pkg) { Present.app(context, pkg) }) null else stringResource(R.string.atc_tools_absent, pkg)
}

/** [content], greyed out after [reason] when there is one. */
@Composable
internal fun Greyed(
    reason: String?,
    content: @Composable () -> Unit,
) {
    val on = LocalControlsEnabled.current
    if (reason != null && on) AbsentLine(reason)
    CompositionLocalProvider(LocalControlsEnabled provides (on && reason == null), content = content)
}

/** Why a block is greyed out: an information, not an error. */
@Composable
internal fun AbsentLine(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Info, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

/** Material's disabled content: on surface at 38 %. */
@Composable
internal fun disabledColor(): Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)

/** Colour of a text that names or gives a value: dimmed in a block that is greyed out. */
@Composable
internal fun textColor(): Color = if (LocalControlsEnabled.current) MaterialTheme.colorScheme.onSurface else disabledColor()
