package org.librehu.service.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.librehu.service.R
import org.librehu.service.bt.PhoneInternet
import org.librehu.service.bt.PhoneInternet.Phase

/** The phone's Internet over Bluetooth: by itself or not, and what happens now. Not shown without the network profile. */
@Composable
fun PhoneInternetCard() {
    val context = LocalContext.current
    val s by PhoneInternet.status.collectAsStateWithLifecycle()
    if (!s.available) return
    var on by remember { mutableStateOf(PhoneInternet.enabled(context)) }
    Card(stringResource(R.string.bt_internet)) {
        SwitchRow(stringResource(R.string.bt_internet_auto), on, stringResource(R.string.bt_internet_hint)) {
            on = it
            PhoneInternet.setEnabled(context, it)
        }
        StatusLine(phoneInternetText(context, s), phoneInternetOk(s.phase))
        if (s.phase == Phase.OFF || s.phase == Phase.REFUSED || s.phase == Phase.OTHER_NETWORK) {
            Actions { Pill(stringResource(R.string.bt_internet_connect), primary = true) { PhoneInternet.current?.connect() } }
        }
    }
}

private fun phoneInternetOk(phase: Phase): Boolean? =
    when (phase) {
        Phase.CONNECTED, Phase.OTHER_NETWORK -> true
        Phase.REFUSED, Phase.NO_INTERNET -> false
        else -> null
    }

/** The same words on screen and in the phone app. */
internal fun phoneInternetText(
    context: Context,
    s: PhoneInternet.Status,
): String =
    context.getString(
        when (s.phase) {
            Phase.NO_PHONE -> R.string.bt_no_phone
            Phase.OFF -> R.string.bt_internet_off
            Phase.CONNECTING -> R.string.bt_internet_connecting
            Phase.REFUSED -> R.string.bt_internet_refused
            Phase.NO_INTERNET -> R.string.bt_internet_none
            Phase.CONNECTED -> R.string.bt_internet_on
            Phase.OTHER_NETWORK -> R.string.bt_internet_other
        },
    )
