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

        val fullBody = messages.joinToString(separator = "") { it.messageBody ?: "" }
        val config = CardLimitStore.load(context)
        val parsed = CardSmsParser.parse(fullBody, config.keywords) ?: return

        CardLimitStore.applyParsedSms(context, parsed) ?: return
        CardLimitWidgetProvider.updateAllWidgets(context)
    }
}
