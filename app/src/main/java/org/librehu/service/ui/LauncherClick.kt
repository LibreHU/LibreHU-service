package org.librehu.service.ui

import android.content.Intent
import android.database.Cursor
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Key click sound of LibreHU Launcher, which this app follows (provider `org.librehu.launcher.theme` and its
 * THEME_CHANGED broadcast, columns / extras `click` and `style`). The launcher's accent colour is read by
 * [ThemeFollower]; its styles (fonts, shapes, other colours) are not followed: the app has one look (Theme.kt).
 */
object LauncherClick {
    /** The launcher's style: only for the default click sound of an older launcher. */
    private var style = "modern"

    /** Sound chosen in the launcher (`click`: a name of [KeyClick.SOUNDS] or `off`); null: older launcher. */
    var click: String? by mutableStateOf(null)
        private set

    /** The sound to play on taps: the launcher's choice, else the default of its style. */
    val sound: String get() = click ?: KeyClick.default(style)

    /** From the provider's row (cursor on it). */
    fun read(c: Cursor) {
        fun column(name: String) = runCatching { c.getColumnIndex(name).takeIf { it >= 0 }?.let(c::getString) }.getOrNull()
        click = column("click")
        style = column("style") ?: "modern"
    }

    /** From the launcher's THEME_CHANGED broadcast. */
    fun read(i: Intent) {
        click = i.getStringExtra("click")
        style = i.getStringExtra("style") ?: "modern"
    }
}
