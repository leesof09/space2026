package com.ubridge.cardlimit

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Reads card approval/cancel notifications that are not plain SMS — 채팅+(RCS) rich cards,
 * messaging-app notifications and card-app push notifications — and reflects them in the widgets.
 *
 * The same event may arrive through both [SmsReceiver] and this listener; [CardLimitStore.applyParsedSms]
 * drops the second delivery when it is identical and within 15 seconds.
 */
class CardNotificationListenerService : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn?.notification ?: return
        val context = applicationContext
        if (sbn.packageName == context.packageName) return

        // Skip notifications replayed when the listener is re-bound or the device boots.
        if (System.currentTimeMillis() - sbn.postTime > STALE_POST_MS) return

        val flags = notification.flags
        if (flags and Notification.FLAG_ONGOING_EVENT != 0) return

        val extras = notification.extras ?: return
        val body = combineNotificationText(
            title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString(),
            text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
            textLines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
                ?.mapNotNull { it?.toString() }
        )
        if (body.isBlank()) return

        // A group summary carries only a rolled-up line; accept it only when it has a concrete amount.
        val isGroupSummary = flags and Notification.FLAG_GROUP_SUMMARY != 0
        if (isGroupSummary && !CardSmsParser.hasWonAmount(body)) return

        val config = CardLimitStore.load(context)
        val parsed = CardSmsParser.parse(body, config.keywords) ?: return
        val newUsed = CardLimitStore.applyParsedSms(context, parsed)
        if (newUsed != null) {
            CardLimitWidgetProvider.updateAllWidgets(context)
        }
    }

    companion object {
        /** Notifications older than this are ignored (e.g. replayed after reboot or re-enabling access). */
        const val STALE_POST_MS = 2 * 60_000L

        /**
         * Combines the notification text fields into one message body: title, sub text, text,
         * big text, and text lines, skipping blanks and shorter duplicates of a fuller field.
         */
        fun combineNotificationText(
            title: String?,
            subText: String?,
            text: String?,
            bigText: String?,
            textLines: List<String>?
        ): String {
            val parts = ArrayList<String>()
            fun add(value: String?) {
                val trimmed = value?.trim().orEmpty()
                if (trimmed.isEmpty()) return
                if (parts.any { it == trimmed || it.contains(trimmed) }) return
                parts.removeAll { trimmed.contains(it) }
                parts.add(trimmed)
            }
            add(title)
            add(subText)
            add(text)
            add(bigText)
            textLines?.forEach { add(it) }
            return parts.joinToString("\n")
        }
    }
}
