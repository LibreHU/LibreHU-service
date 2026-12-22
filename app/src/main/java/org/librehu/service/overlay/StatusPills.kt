@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package org.librehu.service.overlay

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChangeHistory
import androidx.compose.material.icons.filled.LocalParking
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** What the vehicle inputs say, side by side: the sign in its badge (the dashboard's colours), then the words. */
@Composable
internal fun StatusPills(items: List<StatusOsd.Item>) {
    val c = MaterialTheme.colorScheme
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        for (item in items) {
            val (badge, sign) = badgeColors(item)
            Surface(shape = CircleShape, color = c.surfaceContainer, contentColor = c.onSurface, border = BorderStroke(1.dp, c.outlineVariant)) {
                Row(Modifier.padding(start = 8.dp, top = 8.dp, bottom = 8.dp, end = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(Modifier.size(48.dp), shape = CircleShape, color = badge, contentColor = sign) {
                        Box(contentAlignment = Alignment.Center) { Sign(item.icon) }
                    }
                    Text(item.text, Modifier.padding(start = 16.dp), style = MaterialTheme.typography.titleMediumEmphasized, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun Sign(icon: StatusOsd.Icon) {
    val image =
        when (icon) {
            StatusOsd.Icon.HEADLIGHT -> HeadlightSign
            StatusOsd.Icon.HANDBRAKE -> Icons.Filled.LocalParking
            StatusOsd.Icon.LEFT -> LeftSign
            StatusOsd.Icon.RIGHT -> RightSign
            StatusOsd.Icon.HAZARD -> Icons.Filled.ChangeHistory
            StatusOsd.Icon.DOOR -> DoorSign
            // The letter of the gear lever.
            StatusOsd.Icon.REVERSE -> null
        }
    if (image != null) Icon(image, null, Modifier.size(28.dp)) else Text("R", style = MaterialTheme.typography.titleLargeEmphasized)
}

/** Badge and sign, at least 4:1: the colours of a dashboard do not follow the theme's. */
@Composable
private fun badgeColors(item: StatusOsd.Item): Pair<Color, Color> {
    val c = MaterialTheme.colorScheme
    val off = c.surfaceContainerHighest to c.onSurfaceVariant
    return when (item.icon) {
        StatusOsd.Icon.HEADLIGHT -> if (item.on) Green to Color.White else off
        StatusOsd.Icon.REVERSE -> if (item.on) c.inverseSurface to c.inverseOnSurface else off
        StatusOsd.Icon.HANDBRAKE -> if (item.on) Red to Color.White else off
        StatusOsd.Icon.LEFT, StatusOsd.Icon.RIGHT -> Green to Color.White
        StatusOsd.Icon.HAZARD -> Red to Color.White
        // Orange for an opening, red when the car moves with a door open.
        StatusOsd.Icon.DOOR -> if (item.on) Red to Color.White else Orange to Color.Black
    }
}

private val Green = Color(0xFF1B873B)
private val Red = Color(0xFFC62828)
private val Orange = Color(0xFFFF9F0A)

private fun sign(
    name: String,
    fill: String? = null,
    lines: String? = null,
): ImageVector =
    ImageVector
        .Builder(name, 24.dp, 24.dp, 24f, 24f)
        .apply {
            if (fill != null) addPath(addPathNodes(fill), fill = SolidColor(Color.Black))
            if (lines != null) {
                addPath(addPathNodes(lines), stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
            }
        }.build()

/** Lamp and its beams. */
private val HeadlightSign = sign("headlight", fill = "M13,5 C18,5 21,8.2 21,12 C21,15.8 18,19 13,19 Z", lines = "M9,7 L3,8.5 M9,12 L3,13.5 M9,17 L3,18.5")

/** Car door seen from the side. */
private val DoorSign = sign("door", lines = "M4,20 L4,11 L11,4 L20,4 L20,20 Z M4,11 L20,11 M14.5,15 L16.5,15")
private val LeftSign = sign("left", fill = "M2,12 L11,4 L11,9 L22,9 L22,15 L11,15 L11,20 Z")
private val RightSign = sign("right", fill = "M22,12 L13,4 L13,9 L2,9 L2,15 L13,15 L13,20 Z")
