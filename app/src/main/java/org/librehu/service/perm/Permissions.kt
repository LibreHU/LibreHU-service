package org.librehu.service.perm

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.librehu.service.R
import org.librehu.service.root.RootShell

/**
 * The permissions the service needs to work fully, by function, and how to get them:
 * 1. the LibreHU LineageOS ROM grants them all (default-permissions, then librehu_grants.sh at each boot): nothing
 *    is ever asked there;
 * 2. elsewhere, with root, the service grants them to itself at start-up (`pm grant`, `appops set`);
 * 3. without root, the app asks for them when opened (runtime dialogs, Settings pages for the special ones), and
 *    the service posts a notification that opens it.
 */
enum class PermGroup(
    val kind: Kind,
    val title: Int,
    val reason: Int,
    /** First Android version where the permission exists and must be granted. */
    val minSdk: Int,
    /** Runtime permissions to request together (the first ones decide whether the group is granted). */
    val request: List<String> = emptyList(),
    /** Those checked to tell the group is granted (a subset of [request]). */
    val check: List<String> = request,
) {
    OVERLAY(Kind.OVERLAY, R.string.perm_overlay, R.string.perm_overlay_why, 23),
    LOCATION(
        Kind.RUNTIME,
        R.string.perm_location,
        R.string.perm_location_why,
        23,
        // Android 12+ ignores a request for the precise location without the approximate one.
        listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
        listOf(Manifest.permission.ACCESS_FINE_LOCATION),
    ),

    /** Asked after [LOCATION] and alone: Android 11+ answers with the app's location page in Settings. */
    LOCATION_BACKGROUND(Kind.RUNTIME, R.string.perm_location_background, R.string.perm_location_background_why, 29, listOf(BACKGROUND_LOCATION)),
    BLUETOOTH(Kind.RUNTIME, R.string.perm_bluetooth, R.string.perm_bluetooth_why, 31, listOf(BLUETOOTH_CONNECT, BLUETOOTH_SCAN)),
    WIFI(Kind.RUNTIME, R.string.perm_wifi, R.string.perm_wifi_why, 33, listOf(NEARBY_WIFI_DEVICES)),
    CONTACTS(Kind.RUNTIME, R.string.perm_contacts, R.string.perm_contacts_why, 23, listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.READ_CALL_LOG)),
    NOTIFICATIONS(Kind.RUNTIME, R.string.perm_notifications, R.string.perm_notifications_why, 33, listOf(POST_NOTIFICATIONS)),
    WRITE_SETTINGS(Kind.WRITE_SETTINGS, R.string.perm_write_settings, R.string.perm_write_settings_why, 23),
    ;

    enum class Kind { RUNTIME, OVERLAY, WRITE_SETTINGS }
}

// Names as strings: some do not exist in the SDK constants of older Android versions the app still runs on.
private const val BACKGROUND_LOCATION = "android.permission.ACCESS_BACKGROUND_LOCATION"
private const val BLUETOOTH_CONNECT = "android.permission.BLUETOOTH_CONNECT"
private const val BLUETOOTH_SCAN = "android.permission.BLUETOOTH_SCAN"
private const val NEARBY_WIFI_DEVICES = "android.permission.NEARBY_WIFI_DEVICES"
private const val POST_NOTIFICATIONS = "android.permission.POST_NOTIFICATIONS"

object Permissions {
    private const val TAG = "LibreHU-Perms"
    private const val CHANNEL = "permissions"
    private const val NOTIFICATION_ID = 0x5045

    /**
     * How long the start-up waits for root before asking: on a first boot of the LibreHU ROM, KernelSU's root and the
     * ROM's own grants (librehu_grants.sh) both come at sys.boot_completed, after this service started.
     */
    private const val ROOT_WAIT_MS = 2 * 60_000L

    private val _missing = MutableStateFlow<List<PermGroup>>(emptyList())

    /** What is missing right now (refreshed by [refresh]): what the app shows and asks for. */
    val missing: StateFlow<List<PermGroup>> = _missing.asStateFlow()

    fun applies(g: PermGroup): Boolean = Build.VERSION.SDK_INT >= g.minSdk

    fun granted(
        context: Context,
        g: PermGroup,
    ): Boolean =
        !applies(g) ||
            when (g.kind) {
                PermGroup.Kind.RUNTIME -> g.check.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
                PermGroup.Kind.OVERLAY -> Settings.canDrawOverlays(context)
                PermGroup.Kind.WRITE_SETTINGS -> Settings.System.canWrite(context)
            }

    fun refresh(context: Context): List<PermGroup> {
        val m = PermGroup.entries.filter { !granted(context, it) }
        _missing.value = m
        if (m.isEmpty()) cancelNotification(context)
        return m
    }

    /** Runtime permissions to ask in one dialog: all those missing, but the background location (asked after). */
    fun toRequest(groups: List<PermGroup>): Array<String> =
        groups
            .filter { it.kind == PermGroup.Kind.RUNTIME && it != PermGroup.LOCATION_BACKGROUND }
            .flatMap { it.request }
            .distinct()
            .toTypedArray()

    /** The Settings page that grants a special permission (overlay, system settings), else the app's own page. */
    fun settingsIntent(
        context: Context,
        g: PermGroup,
    ): Intent {
        val pkg = Uri.parse("package:${context.packageName}")
        return when (g.kind) {
            PermGroup.Kind.OVERLAY -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg)
            PermGroup.Kind.WRITE_SETTINGS -> Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, pkg)
            PermGroup.Kind.RUNTIME -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)
        }
    }

    /** With root, grants what is missing to this app. Blocking: off the main thread. Returns what is still missing. */
    fun grantWithRoot(context: Context): List<PermGroup> {
        val m = refresh(context)
        if (m.isEmpty()) return m
        val pkg = context.packageName
        val commands =
            m.flatMap { g ->
                when (g.kind) {
                    PermGroup.Kind.RUNTIME -> g.request.map { "pm grant $pkg $it" }
                    PermGroup.Kind.OVERLAY -> listOf("appops set $pkg SYSTEM_ALERT_WINDOW allow")
                    PermGroup.Kind.WRITE_SETTINGS -> listOf("appops set $pkg WRITE_SETTINGS allow")
                }
            }
        // One command failing (a permission this Android version refuses) must not stop the others.
        val out = RootShell.run(commands.joinToString("; ") { "$it 2>/dev/null" } + "; true", timeoutS = 20)
        val left = refresh(context)
        Log.i(TAG, "by root: ${if (out == null) "no root" else "asked ${m.joinToString()}"}, still missing: ${left.joinToString().ifEmpty { "none" }}")
        return left
    }

    /**
     * At the service's start: root grants what is missing (waiting a little for root on a first boot), then a
     * notification opens the app for what is still missing. Nothing at all when everything is granted (LibreHU ROM).
     */
    fun checkAtStart(context: Context) {
        val app = context.applicationContext
        if (refresh(app).isEmpty()) return
        Thread({
            if (RootShell.waitAvailable(ROOT_WAIT_MS)) grantWithRoot(app)
            val left = refresh(app)
            if (left.isNotEmpty()) {
                Log.i(TAG, "missing after start-up: ${left.joinToString()}; the app asks for them")
                notifyMissing(app, left)
            }
        }, "permissions").start()
    }

    private fun notifyMissing(
        context: Context,
        groups: List<PermGroup>,
    ) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        // Android 13+ without POST_NOTIFICATIONS: nothing can be shown; the app asks when it is opened.
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        nm.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.perm_title), NotificationManager.IMPORTANCE_DEFAULT))
        val open =
            Intent(context, org.librehu.service.MainActivity::class.java)
                .putExtra(EXTRA_ASK, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(context, NOTIFICATION_ID, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val names = groups.joinToString(", ") { context.getString(it.title) }
        val n =
            Notification
                .Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_headunit)
                .setContentTitle(context.getString(R.string.perm_notif_title))
                .setContentText(names)
                .setStyle(Notification.BigTextStyle().bigText(names))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build()
        runCatching { nm.notify(NOTIFICATION_ID, n) }.onFailure { Log.w(TAG, "notification: ${it.message}") }
    }

    private fun cancelNotification(context: Context) {
        runCatching { context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID) }
    }

    /** Extra of the notification's intent: the app asks for the missing permissions at once. */
    const val EXTRA_ASK = "ask_permissions"
}
