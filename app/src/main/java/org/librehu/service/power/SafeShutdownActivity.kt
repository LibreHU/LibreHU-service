package org.librehu.service.power

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.librehu.service.R
import org.librehu.service.ui.CarTheme
import org.librehu.service.ui.Pill
import org.librehu.service.ui.initialFocus

/**
 * Screen of the safe shutdown: shown once the audio is muted, the media paused and the storage written (see
 * LibreHuService.safeShutdown). The SoC keeps running: the user can now cut the ignition or unplug the unit.
 * "Resume" brings the sound back.
 */
class SafeShutdownActivity : ComponentActivity() {
    private var ready by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setShowWhenLocked(true)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        ready = intent.getBooleanExtra(EXTRA_READY, false)
        setContent {
            CarTheme {
                // Back does nothing: Resume brings the unit back.
                BackHandler {}
                SafeShutdownScreen(ready) {
                    startService(Intent(this, org.librehu.service.LibreHuService::class.java).setAction(ACTION_RESUME))
                    finish()
                }
            }
        }
    }

    /** The screen is one and the same (singleTask) from "preparing" to "you can cut the ignition". */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        ready = intent.getBooleanExtra(EXTRA_READY, false)
    }

    companion object {
        const val EXTRA_READY = "ready"
        const val ACTION_RESUME = "org.librehu.service.SAFE_SHUTDOWN_RESUME"

        fun show(
            context: Context,
            ready: Boolean,
        ) {
            context.startActivity(
                Intent(context, SafeShutdownActivity::class.java)
                    .putExtra(EXTRA_READY, ready)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SafeShutdownScreen(
    ready: Boolean,
    onResume: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    Box(Modifier.fillMaxSize().background(c.surface), contentAlignment = Alignment.Center) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(32.dp).widthIn(max = 840.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            if (ready) {
                Surface(Modifier.size(128.dp), shape = MaterialShapes.Cookie9Sided.toShape(), color = c.primaryContainer, contentColor = c.onPrimaryContainer) {
                    Box(contentAlignment = Alignment.Center) { Icon(Icons.Filled.PowerSettingsNew, null, Modifier.size(56.dp)) }
                }
            } else {
                LoadingIndicator(Modifier.size(128.dp))
            }
            Text(
                stringResource(if (ready) R.string.safe_shutdown_ready else R.string.safe_shutdown_preparing),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = c.onSurface,
                style = t.headlineMediumEmphasized,
                textAlign = TextAlign.Center,
            )
            Text(stringResource(R.string.safe_shutdown_hint), color = c.onSurfaceVariant, style = t.bodyLarge, textAlign = TextAlign.Center)
            Pill(stringResource(R.string.safe_shutdown_resume), Modifier.initialFocus(), primary = true, onClick = onResume)
        }
    }
}
