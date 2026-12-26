package com.ubridge.cardlimit

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.graphics.Color
import android.widget.RemoteViews

/**
 * 1x1 widget: the card name small at the top, the 만원-floor remaining amount in the middle
 * (autoSize, up to the same 60sp cap as the 2x2 widget) and the grey "만원" unit underneath
 * (always [CardLimitWidgetFormat.COLOR_UNIT], even when the number turns red). No status badge,
 * progress bar, summary or timestamp.
 */
class CardLimitMiniWidgetProvider : AppWidgetProvider() {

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
                ComponentName(context, CardLimitMiniWidgetProvider::class.java)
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
            val manWon = cfg.remainingManWon
            val views = RemoteViews(context.packageName, R.layout.widget_card_limit_1x1)

            views.setTextViewText(R.id.tvMiniCardName, cfg.cardName)
            views.setTextViewText(R.id.tvMiniRemainingNum, manWon.toString())
            views.setTextColor(
                R.id.tvMiniRemainingNum,
                Color.parseColor(CardLimitWidgetFormat.remainingAmountColor(manWon))
            )
            views.setTextViewText(R.id.tvMiniUnit, CardLimitWidgetFormat.UNIT_MAN_WON)
            // The 만원 unit stays the same grey as the 2x2 and 2x1 widgets, even over limit.
            views.setTextColor(
                R.id.tvMiniUnit,
                Color.parseColor(CardLimitWidgetFormat.COLOR_UNIT)
            )
            views.setOnClickPendingIntent(
                R.id.widgetRoot,
                CardLimitWidgetProvider.openAppPendingIntent(context)
            )

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
