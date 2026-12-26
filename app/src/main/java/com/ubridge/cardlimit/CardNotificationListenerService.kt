package com.ubridge.cardlimit

import android.app.Notification
import android.os.Bundle
import android.os.Parcelable
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Reads card approval/cancel notifications that are not plain SMS — 채팅+(RCS) rich cards and
 * messaging-app notifications — and reflects them in the widgets.
 *
 * v1.3.9 guards, in order:
 * 1. Package allowlist — ONLY SMS/RCS messaging apps may carry a card transaction. App
 *    notifications (하나카드 앱을 포함한 카드사 앱 푸시, 피클, 카카오톡, Teams, Slack, Gmail,
 *    Chrome, 쇼핑 앱 등) are ignored without reading their text.
 * 2. Sender gate — the messaging notification's sender (title / sub text / conversation title)
 *    must match one of the configured allowed sender numbers (default 1800-1111), or be the
 *    official Hana Card RCS sender ("하나카드").
 * 3. [CardSmsParser] then requires the issuer keyword, rejects other card issuers and chat text,
 *    and requires the core card-alert structure.
 *
 * The same event may arrive through both [SmsReceiver] and this listener; [CardLimitStore.applyParsedSms]
 * drops the second delivery when it is identical and within 15 seconds.
 */
class CardNotificationListenerService : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn?.notification ?: return
        val context = applicationContext
        if (sbn.packageName == context.packageName) return

        // v1.3.9 (first guard): ONLY SMS/RCS messaging apps are allowed — every app push
        // notification (하나카드 앱 포함) is rejected here.
        if (!isAllowedNotificationPackage(sbn.packageName)) return

        // Skip notifications replayed when the listener is re-bound or the device boots.
        if (System.currentTimeMillis() - sbn.postTime > STALE_POST_MS) return

        val flags = notification.flags
        if (flags and Notification.FLAG_ONGOING_EVENT != 0) return

        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
        val conversationTitle = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()

        val config = CardLimitStore.load(context)

        // v1.3.9 (sender gate): SMS/RCS notifications do not expose the originating address,
        // so the sender is read from the notification's title / sub text / conversation title.
        // Only allowed sender numbers (default 1800-1111) or the official Hana Card RCS
        // sender (하나카드) may pass; other senders (삼성카드 1588-8700, contacts, ...) are dropped.
        val senderFields = listOfNotNull(title, subText, conversationTitle).joinToString(" ")
        if (!isTrustedNotificationSender(sbn.packageName, senderFields, config.allowedSenders, config.keywords)) return

        @Suppress("DEPRECATION")
        val messageBundles: Array<Parcelable>? = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
        val body = combineNotificationText(
            title = title,
            subText = subText,
            text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
            textLines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
                ?.mapNotNull { it?.toString() },
            messages = extractMessageTexts(messageBundles)
        )
        if (body.isBlank()) return

        // A group summary carries only a rolled-up line; accept it only when it has a concrete amount.
        val isGroupSummary = flags and Notification.FLAG_GROUP_SUMMARY != 0
        if (isGroupSummary && !CardSmsParser.hasWonAmount(body)) return

        val parsed = CardSmsParser.parse(body, config.keywords) ?: return
        val newUsed = CardLimitStore.applyParsedSms(context, parsed)
        if (newUsed != null) {
            CardLimitWidgetProvider.updateAllWidgets(context)
        }
    }

    companion object {
        /** Notifications older than this are ignored (e.g. replayed after reboot or re-enabling access). */
        const val STALE_POST_MS = 2 * 60_000L

        /** SMS / RCS / carrier messaging apps — the ONLY packages allowed to carry card events. */
        val MESSAGING_PACKAGES: List<String> = listOf(
            "com.samsung.android.messaging",
            "com.google.android.apps.messaging",
            "com.skt.prod.messaging",
            "com.kt.olleh.mms",
            "com.lguplus.mms",
            "com.android.mms"
        )

        /** True when [packageName] is an SMS/RCS/carrier messaging app. */
        fun isMessagingPackage(packageName: String?): Boolean {
            if (packageName.isNullOrBlank()) return false
            return MESSAGING_PACKAGES.any { pkg -> packageName == pkg || packageName.startsWith("$pkg.") }
        }

        /**
         * Package allowlist (v1.3.9): SMS/RCS messaging apps ONLY. Card-app pushes — including
         * Hana Card's own apps (com.hanacard.*, kr.co.hanacard.*, com.kebhana.*) — and chat/AI
         * apps (피클, 카카오톡), Teams, Slack, Gmail, Chrome, shopping apps are all rejected.
         */
        fun isAllowedNotificationPackage(packageName: String?): Boolean = isMessagingPackage(packageName)

        /**
         * Sender gate (v1.3.9): the package must be an allowed SMS/RCS messaging app AND
         * [senderFields] (title / sub text / conversation title) must match an allowed sender
         * number or be the official Hana Card RCS sender (하나카드). Any other package is rejected.
         */
        fun isTrustedNotificationSender(
            packageName: String?,
            senderFields: String?,
            allowedSenders: String,
            keywordsCsv: String
        ): Boolean {
            if (!isMessagingPackage(packageName)) return false
            val sender = senderFields.orEmpty()
            return CardLimitStore.isAllowedSender(sender, allowedSenders) ||
                CardSmsParser.isOfficialCardSender(sender, keywordsCsv)
        }

        /** Reads the "text" field of each MessagingStyle message bundle (oldest -> newest). */
        fun extractMessageTexts(bundles: Array<Parcelable>?): List<String> {
            if (bundles == null) return emptyList()
            return bundles.mapNotNull { item ->
                val bundle = item as? Bundle ?: return@mapNotNull null
                bundle.getCharSequence("text")?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            }
        }

        /**
         * Combines the notification text fields into one message body: title, sub text, text,
         * big text, and text lines, skipping blanks and shorter duplicates of a fuller field.
         *
         * When [messages] (MessagingStyle EXTRA_MESSAGES) is present, only the newest message is
         * trusted as the transaction body; other fields are folded in only when they belong to that
         * newest message, so an older message's 취소 header or amount never mixes with it.
         */
        fun combineNotificationText(
            title: String?,
            subText: String?,
            text: String?,
            bigText: String?,
            textLines: List<String>?,
            messages: List<String>? = null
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
            val latestMessage = messages?.lastOrNull { it.isNotBlank() }?.trim()
            if (latestMessage != null) {
                add(latestMessage)
                listOf(text, bigText).forEach { field ->
                    val trimmed = field?.trim().orEmpty()
                    if (trimmed.isNotEmpty() &&
                        (trimmed.contains(latestMessage) || latestMessage.contains(trimmed))
                    ) {
                        add(trimmed)
                    }
                }
                textLines?.forEach { line ->
                    val trimmed = line.trim()
                    if (trimmed.isNotEmpty() &&
                        (latestMessage.contains(trimmed) || trimmed.contains(latestMessage))
                    ) {
                        add(trimmed)
                    }
                }
            } else {
                add(text)
                add(bigText)
                textLines?.forEach { add(it) }
            }
            return parts.joinToString("\n")
        }
    }
}
