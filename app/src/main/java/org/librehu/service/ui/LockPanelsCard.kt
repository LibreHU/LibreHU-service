package org.librehu.service.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.librehu.service.R
import org.librehu.service.overlay.PanelLayer

/** Panels (volume, brightness, sound menu, vehicle indicators, rear view) over the lock screen too ([PanelLayer]). */
@Composable
internal fun LockPanelsCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val on by PanelLayer.onLockScreen(context).collectAsStateWithLifecycle()
    val connected by PanelLayer.connected.collectAsStateWithLifecycle()

    /** With root at once; else Android's accessibility settings, when the user asked for them. */
    fun enable(openSettings: Boolean) {
        scope.launch {
            if (withContext(Dispatchers.IO) { PanelLayer.enableWithRoot(context) } || !openSettings) return@launch
            runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }
    Card(stringResource(R.string.lock_panels_title)) {
        SwitchRow(stringResource(R.string.lock_panels_enable), on, stringResource(R.string.lock_panels_hint)) {
            PanelLayer.setOnLockScreen(context, it)
            if (it) enable(openSettings = false)
        }
        if (on && !connected) {
            Hint(stringResource(R.string.lock_panels_permission, stringResource(R.string.lock_panels_service)))
            Actions { Pill(stringResource(R.string.vol_overlay_allow), primary = true) { enable(openSettings = true) } }
        }
    }
}
