package org.librehu.service.ui

import android.widget.RemoteViews
import androidx.annotation.IdRes
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.toArgb

/**
 * Material 3 colours of this app's widgets, from [appScheme]: the same as its screens, light / dark and accent of
 * LibreHU Launcher included. Backgrounds are rounded white pictures behind the content, tinted here: Android 9 widgets
 * cannot tint the background of a view.
 */
class WidgetColors(
    scheme: ColorScheme,
) {
    val text = scheme.onSurface.toArgb()
    val dim = scheme.onSurfaceVariant.toArgb()
    val accent = scheme.primary.toArgb()
    val error = scheme.error.toArgb()

    /** Buttons (tonal). */
    val onButton = scheme.onSecondaryContainer.toArgb()
    private val surface = scheme.surfaceContainer.toArgb()
    private val high = scheme.surfaceContainerHighest.toArgb()
    private val button = scheme.secondaryContainer.toArgb()

    fun background(
        views: RemoteViews,
        @IdRes picture: Int,
    ) = views.setInt(picture, "setColorFilter", surface)

    /** A value's tile, or the disc behind an icon. */
    fun tile(
        views: RemoteViews,
        @IdRes picture: Int,
    ) = views.setInt(picture, "setColorFilter", high)

    fun button(
        views: RemoteViews,
        @IdRes picture: Int,
    ) = views.setInt(picture, "setColorFilter", button)
}
