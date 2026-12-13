package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.ui.navigation.LaunchIntentParser

/**
 * One-tap Home-screen Quick Scan widget that opens ScanKaro directly into live capture.
 * Respects App Lock automatically via MainActivity + ScanKarNavGraph.
 */
class ScanKaroWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (widgetId in appWidgetIds) {
            updateWidget(context, appWidgetManager, widgetId)
        }
    }

    companion object {
        fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val scanIntent = Intent(context, MainActivity::class.java).apply {
                action = LaunchIntentParser.ACTION_QUICK_SCAN
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                REQUEST_CODE_QUICK_SCAN,
                scanIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val views = RemoteViews(context.packageName, R.layout.widget_scan_karo).apply {
                setOnClickPendingIntent(R.id.widget_root, pendingIntent)
                setOnClickPendingIntent(R.id.widget_scan_button, pendingIntent)
            }
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }

        private const val REQUEST_CODE_QUICK_SCAN = 4091
    }
}
