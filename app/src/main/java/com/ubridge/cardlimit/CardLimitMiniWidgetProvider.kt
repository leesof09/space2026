package com.ubridge.cardlimit

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.graphics.Color
import android.widget.RemoteViews

/**
 * 1x1 widget that shows ONLY the remaining limit: the 만원-floor number with a small "만원" unit.
 * No card name, status badge, progress bar, summary or timestamp.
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

            views.setTextViewText(R.id.tvMiniRemainingNum, manWon.toString())
            views.setTextColor(
                R.id.tvMiniRemainingNum,
                Color.parseColor(if (manWon < 0L) "#FF6B63" else "#FFFFFF")
            )
            views.setOnClickPendingIntent(
                R.id.widgetRoot,
                CardLimitWidgetProvider.openAppPendingIntent(context)
            )

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
