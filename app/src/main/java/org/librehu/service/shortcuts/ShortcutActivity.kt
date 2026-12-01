package org.librehu.service.shortcuts

import android.app.Activity
import android.os.Bundle
import org.librehu.service.LibreHuService

/**
 * Target of the one-tap app shortcuts (res/xml/shortcuts.xml, LibreHU-service#2): hands the action (the intent's
 * action) to the service and closes at once, without a screen. Not exported: launchers start a shortcut as this app
 * (LauncherApps.startShortcut).
 */
class ShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LibreHuService.runShortcut(this, intent?.action)
        finish()
    }
}
