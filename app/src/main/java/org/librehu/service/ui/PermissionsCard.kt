package org.librehu.service.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Security
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.librehu.service.R
import org.librehu.service.perm.PermGroup
import org.librehu.service.perm.Permissions

/*
 * The permissions LibreHU still lacks, each with why it is needed and its own Allow button (a dialog, or the page of
 * Android's Settings for the special ones). Nothing is shown when everything is granted: on the LibreHU LineageOS ROM
 * (all granted at boot) or once root granted them.
 */

/** Missing permissions, refreshed when the activity comes back (MainActivity.onResume). */
@Composable
fun missingPermissions(): List<PermGroup> {
    val missing by Permissions.missing.collectAsStateWithLifecycle()
    return missing
}

/** Rows of the missing permissions; empty list = nothing drawn. */
@Composable
fun PermissionRows(
    missing: List<PermGroup>,
    actions: AppActions,
) {
    if (missing.isEmpty()) return
    Group(
        missing.map { g ->
            { shape: Shape ->
                RowBox(shape) {
                    Texts(stringResource(g.title), stringResource(g.reason))
                    Pill(stringResource(R.string.perm_allow), icon = Icons.Filled.Security) { actions.requestPermission(g) }
                }
            }
        },
    )
}

/** Card at the top of the home page while something is missing. */
@Composable
fun PermissionsCard(actions: AppActions) {
    val missing = missingPermissions()
    if (missing.isEmpty()) return
    GroupHeader(stringResource(R.string.perm_title))
    Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 12.dp)) { Hint(stringResource(R.string.perm_missing_hint)) }
    PermissionRows(missing, actions)
}
