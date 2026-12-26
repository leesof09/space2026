package com.ubridge.cardlimit

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.graphics.Color
import android.view.View
import android.widget.RemoteViews

/**
 * 2x1 wide (horizontal) widget on a dark rounded card, laid out as two columns:
 * the left column stacks the card name (13sp bold), the "남은 한도" label and the status text
 * (same shared status logic/colours as the 2x2 widget); the right column (weight 1, baseline
 * aligned) holds the big 만원 amount, autoSized up to 60sp like the 2x2 and 1x1 widgets so it
 * uses the full height of the cell, with the grey 만원 unit on its right. Tapping the card opens
 * the app, same as the 2x2.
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

    companion object {
        fun updateAllWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(
                ComponentName(context, CardLimitWideWidgetProvider::class.java)
            )
            for (id in ids) {
                updateWidget(context, manager, id)
            }
        }

        private fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val cfg = CardLimitStore.load(context)
            val views = RemoteViews(context.packageName, R.layout.widget_card_limit_2x1)

            views.setTextViewText(R.id.tvWideCardName, cfg.cardName)
            views.setTextViewText(R.id.tvWideLabel, CardLimitWidgetFormat.LABEL_REMAINING)

            // Same status decision and colours as the 2x2 widget.
            val status = CardLimitWidgetFormat.formatStatus(cfg)
            views.setTextViewText(R.id.tvWideStatus, status.text)
            views.setTextColor(R.id.tvWideStatus, Color.parseColor(status.color))

            val display = CardLimitWidgetFormat.formatWideRemaining(cfg)
            val amountColor = Color.parseColor(CardLimitWidgetFormat.wideAmountColor(display))
            views.setTextViewText(R.id.tvWideRemainingNum, display.text)
            views.setTextColor(R.id.tvWideRemainingNum, amountColor)
            if (display.showUnit) {
                views.setViewVisibility(R.id.tvWideUnit, View.VISIBLE)
                views.setTextViewText(R.id.tvWideUnit, CardLimitWidgetFormat.UNIT_MAN_WON)
                // The 만원 unit stays the shared grey even when the number is red.
                views.setTextColor(
                    R.id.tvWideUnit,
                    Color.parseColor(CardLimitWidgetFormat.COLOR_UNIT)
                )
            } else {
                views.setViewVisibility(R.id.tvWideUnit, View.GONE)
            }

            views.setOnClickPendingIntent(
                R.id.widgetRoot,
                CardLimitWidgetProvider.openAppPendingIntent(context)
            )

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
