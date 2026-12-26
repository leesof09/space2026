package com.ubridge.cardlimit

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony

class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        if (messages.isEmpty()) return

        val config = CardLimitStore.load(context)

        // v1.3.9: only parse SMS whose originating address is one of the allowed sender numbers
        // (default 1800-1111 하나카드). Other senders (삼성카드 1588-8700, contacts, ...) are dropped.
        val sender = messages.firstOrNull()?.originatingAddress
        if (!CardLimitStore.isAllowedSender(sender, config.allowedSenders)) return

        val fullBody = messages.joinToString(separator = "") { it.messageBody ?: "" }
        val parsed = CardSmsParser.parse(fullBody, config.keywords) ?: return

        CardLimitStore.applyParsedSms(context, parsed) ?: return
        CardLimitWidgetProvider.updateAllWidgets(context)
    }
}
