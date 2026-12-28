package org.librehu.service.phone

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import java.util.Locale
import org.librehu.service.MainActivity
import org.librehu.service.R
import org.librehu.service.ui.ThemeFollower
import org.librehu.service.ui.WidgetColors
import org.librehu.service.ui.appScheme
import org.librehu.service.ui.idsWhenUnlocked

/**
 * Phone widget: the connected iPhone (LibreHU CarPlay app: battery, charge, temperature, cycles) or else the
 * Bluetooth phone (hands-free indicators: battery, signal, operator); a touch opens the Phone page.
 */
class PhoneWidget : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        PhoneInfo.start(context)
        manager.updateAppWidget(appWidgetIds, views(context))
    }

    companion object {
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.idsWhenUnlocked(context, PhoneWidget::class.java)
            if (ids.isNotEmpty()) manager.updateAppWidget(ids, views(context))
        }

        fun views(context: Context): RemoteViews {
            val c = ThemeFollower.current(context).let { (dark, accent) -> WidgetColors(appScheme(context, dark, accent)) }
            val accent = c.accent
            val text = c.text
            val dim = c.dim
            val iphone = PhoneInfo.iphone.value?.takeIf { it.connected }
            val bt = PhoneInfo.bluetooth.value
            val (title, status, active) =
                when {
                    iphone != null -> Triple(iphone.name ?: "iPhone", iphoneLine(context, iphone), true)
                    bt.deviceAddress.isNotEmpty() -> Triple(bt.deviceName.ifEmpty { bt.deviceAddress }, btLine(context, bt), true)
                    else -> Triple(context.getString(R.string.phone_widget_title), context.getString(R.string.phone_none), false)
                }
            return RemoteViews(context.packageName, R.layout.widget_projection).apply {
                c.background(this, R.id.proj_background)
                c.tile(this, R.id.proj_icon_disc)
                setImageViewResource(R.id.proj_icon, R.drawable.ic_widget_phone)
                setInt(R.id.proj_icon, "setColorFilter", accent)
                setTextViewText(R.id.proj_title, title)
                setTextColor(R.id.proj_title, text)
                setTextViewText(R.id.proj_status, status)
                setTextColor(R.id.proj_status, if (active) accent else dim)
                c.button(this, R.id.proj_open_shape)
                setTextColor(R.id.proj_open, c.onButton)
                setTextViewText(R.id.proj_open, context.getString(R.string.phone_details))
                setViewVisibility(R.id.proj_disconnect_box, View.GONE)
                val open =
                    PendingIntent.getActivity(
                        context,
                        "phone-widget".hashCode(),
                        Intent(context, MainActivity::class.java)
                            .putExtra(MainActivity.EXTRA_TAB, "PHONE")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    )
                setOnClickPendingIntent(R.id.proj_open, open)
                setOnClickPendingIntent(R.id.proj_root, open)
            }
        }

        private fun iphoneLine(
            context: Context,
            d: IphoneDetails,
        ): String =
            listOfNotNull(
                d.level?.let { "$it %" + if (d.charging == true) " ⚡" else "" },
                d.temperatureC?.let { String.format(Locale.ROOT, "%.1f °C", it) },
                d.cycles?.let { context.getString(R.string.phone_cycles_short, it) },
                d.healthPercent?.let { context.getString(R.string.phone_health_short, it) },
            ).joinToString(" · ").ifEmpty { context.getString(R.string.phone_iphone_connected) }

        private fun btLine(
            context: Context,
            s: org.librehu.service.bt.BtStatus,
        ): String =
            listOfNotNull(
                s.battery.takeIf { it >= 0 }?.let { context.getString(R.string.phone_battery_bt, it * 20) },
                s.signal.takeIf { it >= 0 }?.let { context.getString(R.string.phone_signal_short, it) },
                s.operator.takeIf { it.isNotEmpty() },
            ).joinToString(" · ").ifEmpty { context.getString(R.string.phone_bt_connected) }
    }
}
