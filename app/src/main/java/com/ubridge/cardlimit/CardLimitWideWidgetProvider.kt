package com.ubridge.cardlimit

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.view.View
import android.widget.RemoteViews
import android.widget.Toast

/**
 * 2x1 wide (horizontal) widget, laid out like the T-money traffic-card widget:
 * white rounded card with the card name top-left, a small "잔여한도" label top-right,
 * the big 만원 amount bottom-right, and a small refresh icon (↻) that refreshes right away.
 * Tapping the rest of the card opens the app, same as the 2x2 widget.
 */
class CardLimitWideWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (appWidgetId in appWidgetIds) {
            updateWidget(context, appWidgetManager, appWidgetId)
        }
    }

    override fun onReceive(context: Context, intent: Intent?) {
        super.onReceive(context, intent)
        if (intent?.action == ACTION_REFRESH) {
            CardLimitWidgetProvider.updateAllWidgets(context)
            Toast.makeText(context, "위젯을 새로고침했어요.", Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        /** Broadcast action sent by the widget's refresh icon (↻) to reload the widgets immediately. */
        const val ACTION_REFRESH = "com.ubridge.cardlimit.action.REFRESH_WIDGETS"

        private const val REQUEST_REFRESH = 2001
        private const val LABEL_REMAINING = CardLimitWidgetFormat.LABEL_REMAINING

        fun updateAllWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(
                ComponentName(context, CardLimitWideWidgetProvider::class.java)
            )
            for (id in ids) {
                updateWidget(context, manager, id)
            }
        }

        private fun refreshPendingIntent(context: Context): PendingIntent {
            val intent = Intent(context, CardLimitWideWidgetProvider::class.java).apply {
                action = ACTION_REFRESH
            }
            return PendingIntent.getBroadcast(
                context,
                REQUEST_REFRESH,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val cfg = CardLimitStore.load(context)
            val views = RemoteViews(context.packageName, R.layout.widget_card_limit_2x1)

            views.setTextViewText(R.id.tvWideCardName, cfg.cardName)
            views.setTextViewText(R.id.tvWideLabel, LABEL_REMAINING)

            val display = CardLimitWidgetFormat.formatWideRemaining(cfg)
            val amountColor = Color.parseColor(CardLimitWidgetFormat.wideAmountColor(display))
            views.setTextViewText(R.id.tvWideRemainingNum, display.text)
            views.setTextColor(R.id.tvWideRemainingNum, amountColor)
            if (display.showUnit) {
                views.setViewVisibility(R.id.tvWideUnit, View.VISIBLE)
                views.setTextViewText(R.id.tvWideUnit, CardLimitWidgetFormat.UNIT_MAN_WON)
                views.setTextColor(R.id.tvWideUnit, amountColor)
            } else {
                views.setViewVisibility(R.id.tvWideUnit, View.GONE)
            }

            views.setOnClickPendingIntent(
                R.id.widgetRoot,
                CardLimitWidgetProvider.openAppPendingIntent(context)
            )
            views.setOnClickPendingIntent(R.id.ivWideRefresh, refreshPendingIntent(context))

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
