package org.librehu.service.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties

/*
 * Helpers kept from the launcher-styled kit (until 03/12/2026 the app redrew itself in LibreHU Launcher's factory and
 * ambient styles). The service now has one look, Material 3 Expressive (Theme.kt, Kit.kt); the home screen widgets
 * still follow the launcher ([LauncherClick], [ThemeFollower]).
 */

/** Rounded corners of a block. */
internal fun carShape(radius: Dp): Shape = RoundedCornerShape(radius)

/** A panel's background: [color], rounded. */
internal fun Modifier.carPanel(
    radius: Dp = 28.dp,
    color: Color = CarColors.Surface,
): Modifier = clip(RoundedCornerShape(radius)).background(color)

/** The Material dialog with the car's type and touch areas (76 dp). Same slots as AlertDialog. */
@Composable
internal fun CarAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: @Composable (() -> Unit)? = null,
    icon: @Composable (() -> Unit)? = null,
    title: @Composable (() -> Unit)? = null,
    text: @Composable (() -> Unit)? = null,
    properties: DialogProperties = DialogProperties(),
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = { WindowTouch(confirmButton) },
        modifier = modifier.heightIn(max = 680.dp),
        dismissButton = dismissButton?.let { { WindowTouch(it) } },
        icon = icon,
        title = title,
        text = text?.let { { WindowTouch(it) } },
        shape = RoundedCornerShape(28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        properties = properties,
    )
}

/** A screen's own frame (the launcher-styled frame is gone): the content as is. */
@Composable
internal fun StyledPage(
    @Suppress("UNUSED_PARAMETER") title: String,
    content: @Composable () -> Unit,
) = content()

/** Plain dialog text at the car's size; a long one opens on demand. */
@Composable
internal fun DialogText(text: String) = LongText(text, MaterialTheme.typography.bodyLarge, MaterialTheme.colorScheme.onSurfaceVariant)
