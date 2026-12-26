package com.ubridge.cardlimit

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.graphics.Color
import android.view.View
import android.widget.RemoteViews

/**
 * 2x1 wide (horizontal) widget on a dark rounded card (v1.3.8 mockup):
 * top-left stacks the card name (12.5sp bold) and the "남은 한도" label (10.5sp); the top-right
 * holds the status badge (10.5sp bold, same shared status logic/colours as the 2x2 widget) and
 * is shown only for warning states (주의/임박/초과) — 여유 and 미설정 leave it hidden (GONE).
 * Bottom-right: the big 만원 amount (autoSize 24~50sp) with the small grey 12sp 만원 unit on the
 * same bottom baseline, in its own right-hand column so the number can never overlap the label.
 * Tapping the card opens the app, same as the 2x2.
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

            // Same status decision and colours as the 2x2 widget, but the 2x1 badge is shown
            // only for warning states (주의/임박/초과); 여유 and 미설정 hide it (v1.3.8).
            val status = CardLimitWidgetFormat.formatStatus(cfg)
            if (CardLimitWidgetFormat.shouldShowWideStatus(status)) {
                views.setViewVisibility(R.id.tvWideStatus, View.VISIBLE)
                views.setTextViewText(R.id.tvWideStatus, status.text)
                views.setTextColor(R.id.tvWideStatus, Color.parseColor(status.color))
            } else {
                views.setViewVisibility(R.id.tvWideStatus, View.GONE)
            }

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
