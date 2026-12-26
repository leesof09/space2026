package com.ubridge.cardlimit

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.widget.RemoteViews
import java.util.Locale

class CardLimitWidgetProvider : AppWidgetProvider() {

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
        /** Refreshes the 2x2 widget, the 1x1 mini widget and the 2x1 wide widget. */
        fun updateAllWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(
                ComponentName(context, CardLimitWidgetProvider::class.java)
            )
            for (id in ids) {
                updateWidget(context, manager, id)
            }
            CardLimitMiniWidgetProvider.updateAllWidgets(context)
            CardLimitWideWidgetProvider.updateAllWidgets(context)
        }

        internal fun openAppPendingIntent(context: Context): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            return PendingIntent.getActivity(
                context,
                0,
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
            val views = RemoteViews(context.packageName, R.layout.widget_card_limit)

            views.setTextViewText(R.id.tvWidgetCardName, cfg.cardName)

            // Big number in 만원 units (floored so the remaining balance is never overstated)
            val rem = cfg.remaining
            val manWon = cfg.remainingManWon
            views.setTextViewText(R.id.tvWidgetRemainingNum, manWon.toString())
            views.setTextColor(
                R.id.tvWidgetRemainingNum,
                Color.parseColor(if (manWon < 0L) "#FF6B63" else "#FFFFFF")
            )
            views.setTextViewText(R.id.tvWidgetUnit, "만원")

            val pct = cfg.usagePercent
            val (statusText, statusColor) = when {
                cfg.monthlyLimit <= 0L -> "미설정" to Color.parseColor("#9AA0A8")
                rem < 0L -> "초과" to Color.parseColor("#FF6B63")
                pct >= maxOf(90, cfg.alertPercent) -> "임박" to Color.parseColor("#FF6B63")
                pct >= cfg.alertPercent -> "주의" to Color.parseColor("#F5B041")
                else -> "여유" to Color.parseColor("#3DD6A0")
            }
            views.setTextViewText(R.id.tvWidgetStatus, statusText)
            views.setTextColor(R.id.tvWidgetStatus, statusColor)

            views.setProgressBar(R.id.pbWidgetUsage, 100, pct.coerceIn(0, 100), false)

            // Exact won figures kept in the small summary line for transparency
            val summaryLine = String.format(
                Locale.KOREA,
                "사용 %,d / %,d (%d%%)",
                cfg.usedAmount,
                cfg.monthlyLimit,
                pct
            )
            views.setTextViewText(R.id.tvWidgetSummary, summaryLine)
            views.setTextViewText(R.id.tvWidgetUpdated, cfg.lastUpdated)

            views.setOnClickPendingIntent(R.id.widgetRoot, openAppPendingIntent(context))

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
