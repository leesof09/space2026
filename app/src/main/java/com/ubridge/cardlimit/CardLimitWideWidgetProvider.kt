package com.ubridge.cardlimit

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.graphics.Color
import android.view.View
import android.widget.RemoteViews

/**
 * 2x1 wide (horizontal) widget on a dark rounded card, matching the 2x2 and 1x1 widgets:
 * the card name top-left, a small "잔여한도" label top-right, and the big white 만원 amount
 * bottom-right. Tapping the card opens the app, same as the 2x2 widget.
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

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
