package com.ubridge.cardlimit

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class CardConfig(
    val cardName: String,
    val keywords: String,
    val monthlyLimit: Long,
    val usedAmount: Long,
    val alertPercent: Int,
    val lastUpdated: String,
    val lastResetMonth: String
) {
    val remaining: Long get() = monthlyLimit - usedAmount
    val usagePercent: Int
        get() = if (monthlyLimit <= 0L) 0 else ((usedAmount * 100L) / monthlyLimit).toInt().coerceAtLeast(0)
}

object CardLimitStore {
    private const val PREF_NAME = "card_limit_prefs"
    private const val KEY_CARD_NAME = "card_name"
    private const val KEY_KEYWORDS = "keywords"
    private const val KEY_LIMIT = "monthly_limit"
    private const val KEY_USED = "used_amount"
    private const val KEY_ALERT_PCT = "alert_percent"
    private const val KEY_LAST_UPDATED = "last_updated"
    private const val KEY_LAST_RESET_MONTH = "last_reset_month"
    private const val KEY_LOGS = "sms_logs"
    private const val MAX_LOGS = 10

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun currentMonthKey(): String =
        SimpleDateFormat("yyyy-MM", Locale.KOREA).format(Date())

    fun nowShort(): String =
        SimpleDateFormat("MM/dd HH:mm", Locale.KOREA).format(Date())

    /**
     * Checks if the calendar month rolled over since the last reset.
     * Guarantees monthly reset even if the device was off or Doze delayed alarms.
     */
    fun ensureMonthRolledOver(context: Context): Boolean {
        val p = prefs(context)
        val cur = currentMonthKey()
        val last = p.getString(KEY_LAST_RESET_MONTH, "") ?: ""
        if (last.isEmpty()) {
            p.edit().putString(KEY_LAST_RESET_MONTH, cur).apply()
            return false
        }
        if (last != cur) {
            p.edit()
                .putLong(KEY_USED, 0L)
                .putString(KEY_LAST_RESET_MONTH, cur)
                .putString(KEY_LAST_UPDATED, "${nowShort()} 자동초기화")
                .apply()
            appendLog(context, "[월초 자동 초기화] ${last} -> $cur 사용누계 0원")
            return true
        }
        return false
    }

    fun load(context: Context): CardConfig {
        ensureMonthRolledOver(context)
        val p = prefs(context)
        return CardConfig(
            cardName = p.getString(KEY_CARD_NAME, "법인카드") ?: "법인카드",
            keywords = p.getString(KEY_KEYWORDS, "하나,삼성") ?: "하나,삼성",
            monthlyLimit = p.getLong(KEY_LIMIT, 2_000_000L),
            usedAmount = p.getLong(KEY_USED, 0L),
            alertPercent = p.getInt(KEY_ALERT_PCT, 80).coerceIn(10, 100),
            lastUpdated = p.getString(KEY_LAST_UPDATED, "업데이트 전") ?: "업데이트 전",
            lastResetMonth = p.getString(KEY_LAST_RESET_MONTH, currentMonthKey()) ?: currentMonthKey()
        )
    }

    fun saveSettings(
        context: Context,
        cardName: String,
        keywords: String,
        monthlyLimit: Long,
        usedAmount: Long,
        alertPercent: Int
    ) {
        prefs(context).edit()
            .putString(KEY_CARD_NAME, cardName.ifBlank { "법인카드" })
            .putString(KEY_KEYWORDS, keywords.trim())
            .putLong(KEY_LIMIT, monthlyLimit.coerceAtLeast(0L))
            .putLong(KEY_USED, usedAmount.coerceAtLeast(0L))
            .putInt(KEY_ALERT_PCT, alertPercent.coerceIn(10, 100))
            .putString(KEY_LAST_UPDATED, nowShort())
            .putString(KEY_LAST_RESET_MONTH, currentMonthKey())
            .apply()
    }

    fun applyParsedSms(context: Context, parsed: ParsedSms): Long {
        ensureMonthRolledOver(context)
        val p = prefs(context)
        val currentUsed = p.getLong(KEY_USED, 0L)
        val newUsed = when {
            parsed.cumulativeAmount != null -> parsed.cumulativeAmount.coerceAtLeast(0L)
            parsed.isCancel -> (currentUsed - parsed.amount).coerceAtLeast(0L)
            else -> currentUsed + parsed.amount
        }
        val tag = if (parsed.isCancel) "취소" else "승인"
        val amtText = String.format(Locale.KOREA, "%,d원", parsed.amount)
        val label = if (parsed.cumulativeAmount != null) {
            "누적 기준 ${String.format(Locale.KOREA, "%,d원", newUsed)}"
        } else {
            "$tag $amtText"
        }
        p.edit()
            .putLong(KEY_USED, newUsed)
            .putString(KEY_LAST_UPDATED, "${nowShort()} ($label)")
            .apply()

        val summary = buildString {
            append(nowShort())
            append(" · ")
            append(tag)
            append(" ")
            append(amtText)
            if (parsed.cumulativeAmount != null) {
                append(" (누적 ")
                append(String.format(Locale.KOREA, "%,d원", parsed.cumulativeAmount))
                append(")")
            }
            if (parsed.snippet.isNotBlank()) {
                append(" - ")
                append(parsed.snippet)
            }
        }
        appendLog(context, summary)
        return newUsed
    }

    fun resetUsed(context: Context) {
        prefs(context).edit()
            .putLong(KEY_USED, 0L)
            .putString(KEY_LAST_UPDATED, "${nowShort()} 초기화")
            .putString(KEY_LAST_RESET_MONTH, currentMonthKey())
            .apply()
        appendLog(context, "${nowShort()} · 수동 초기화 (0원)")
    }

    fun getLogs(context: Context): List<String> {
        val raw = prefs(context).getString(KEY_LOGS, "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i -> arr.optString(i).takeIf { it.isNotBlank() } }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun appendLog(context: Context, entry: String) {
        val p = prefs(context)
        val raw = p.getString(KEY_LOGS, "[]") ?: "[]"
        val arr = try { JSONArray(raw) } catch (_: Exception) { JSONArray() }
        val next = JSONArray()
        next.put(JSONObject.wrap(entry))
        for (i in 0 until arr.length()) {
            if (next.length() >= MAX_LOGS) break
            next.put(arr.get(i))
        }
        p.edit().putString(KEY_LOGS, next.toString()).apply()
    }
}
