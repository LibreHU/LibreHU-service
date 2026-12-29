package org.librehu.service.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.librehu.service.R
import org.librehu.service.VolumeSafety
import org.librehu.service.VolumeSafetySettings

/** No loud surprise: volume climbing back after a standby, question before a loud volume. */
@Composable
fun VolumeSafetyCard() {
    val safety = VolumeSafety.get(LocalContext.current)
    val s by safety.settings.collectAsStateWithLifecycle()
    Card(stringResource(R.string.volume_safety)) {
        Hint(stringResource(R.string.soft_start_hint))
        Choices(
            VolumeSafetySettings.SOFT_STARTS.map { ms -> ms to if (ms == 0L) stringResource(R.string.off) else stringResource(R.string.bp_seconds, (ms / 1000).toInt()) },
            s.softStartMs,
            stringResource(R.string.soft_start),
        ) { ms -> safety.update { it.copy(softStartMs = ms) } }
        SwitchRow(stringResource(R.string.loud_warn), s.warn, stringResource(R.string.loud_warn_hint)) { on -> safety.update { it.copy(warn = on) } }
        if (s.warn) {
            SliderRow(stringResource(R.string.loud_from), s.warnFrom, VolumeSafetySettings.WARN_MIN..VolumeSafetySettings.WARN_MAX) { v ->
                safety.update { it.copy(warnFrom = v) }
            }
        }
    }
}
