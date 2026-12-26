package com.ubridge.cardlimit

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class CardConfig(
    val cardName: String,
    val keywords: String,
    val monthlyLimit: Long,
    val usedAmount: Long,
    val alertPercent: Int,
    val lastUpdated: String,
    val lastResetMonth: String,
    val resetDay: Int = 1,
    val allowedSenders: String = CardLimitStore.DEFAULT_ALLOWED_SENDERS
) {
    val remaining: Long get() = monthlyLimit - usedAmount

    /** Remaining limit in 만원 units, rounded down so over-limit balances are never understated. */
    val remainingManWon: Long get() = Math.floorDiv(remaining, 10_000L)

    val usagePercent: Int
        get() = if (monthlyLimit <= 0L) 0 else ((usedAmount * 100L) / monthlyLimit).toInt().coerceAtLeast(0)
}

/** A recently applied card event: [signature] identifies the event, [timestampMs] is when it was applied. */
data class RecentEvent(val signature: String, val timestampMs: Long)

object CardLimitStore {
    private const val PREF_NAME = "card_limit_prefs"
    private const val KEY_CARD_NAME = "card_name"
    private const val KEY_KEYWORDS = "keywords"
    private const val KEY_LIMIT = "monthly_limit"
    private const val KEY_USED = "used_amount"
    private const val KEY_ALERT_PCT = "alert_percent"
    private const val KEY_LAST_UPDATED = "last_updated"
    private const val KEY_LAST_RESET_MONTH = "last_reset_month"
    private const val KEY_RESET_DAY = "reset_day"
    private const val KEY_ALLOWED_SENDERS = "allowed_senders"
    private const val KEY_LOGS = "sms_logs"
    private const val KEY_RECENT_EVENTS = "recent_events"
    private const val KEY_LAST_AVAILABLE_MAP = "last_available_map"
    private const val MAX_LOGS = 10
    const val DEFAULT_RESET_DAY = 1
    const val DEFAULT_CARD_NAME = "하나카드"

    /**
     * Default filter keyword. It matches any Hana Card message; put the card's last 4 digits
     * (e.g. "하나0000" or "0000") to count just that one card. (v1.3.10)
     */
    const val DEFAULT_KEYWORDS = "하나"

    /** Hana Card's official card-notice SMS sender number (기본 허용 발신번호). (v1.3.9) */
    const val DEFAULT_ALLOWED_SENDERS = "1800-1111"

    /** Key used for the last seen available amount when a message has no card suffix. */
    const val AVAILABLE_KEY_DEFAULT = "default"
    private val AVAILABLE_ENTRY_REGEX = Regex("""\"([^\"]+)\"\s*:\s*(-?[0-9]+)""")
    private val AVAILABLE_KEY_ESCAPE_REGEX = Regex("""[\\\"]""")

    /** Widget title to use: the saved value, or [DEFAULT_CARD_NAME] when missing/blank. */
    fun resolveCardName(raw: String?): String = if (raw.isNullOrBlank()) DEFAULT_CARD_NAME else raw

    /** Keyword CSV to use: the saved value, or [DEFAULT_KEYWORDS] when nothing was saved yet. */
    fun resolveKeywords(raw: String?): String = raw ?: DEFAULT_KEYWORDS

    /**
     * Allowed sender CSV to use (v1.3.9): a missing key (fresh install or an existing install
     * upgraded from v1.3.8 or earlier) falls back to [DEFAULT_ALLOWED_SENDERS] (1800-1111).
     * An explicitly saved blank value stays blank, which means "keyword filter only".
     */
    fun resolveAllowedSenders(raw: String?): String = if (raw == null) DEFAULT_ALLOWED_SENDERS else raw.trim()

    /**
     * Normalises a phone number / sender label to digits only (v1.3.9): removes "-", spaces and
     * brackets, and turns the +82 / 82 country code into a leading 0 so that
     * "1800-1111" == "18001111" and "+82 10-1234-5678" == "01012345678".
     */
    fun normalizePhoneNumber(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        var digits = raw.filter { it.isDigit() }
        if (digits.startsWith("82") && digits.length >= 10) {
            digits = "0" + digits.substring(2)
        }
        return digits
    }

    /** Splits the allowed-sender CSV (comma / newline / semicolon) into normalised numbers. */
    fun parseAllowedSenders(allowedSenders: String?): List<String> =
        allowedSenders.orEmpty()
            .split(',', '\n', ';')
            .map { normalizePhoneNumber(it) }
            .filter { it.isNotEmpty() }

    /**
     * True when [senderOrTitle] matches one of the configured allowed sender numbers (v1.3.9).
     *
     * - No numbers configured (blank) → true: fall back to the keyword filter only.
     * - Otherwise the normalised sender digits must equal or contain one of the allowed numbers.
     * - A sender with no digits (e.g. the RCS label "하나카드") does not match here; the
     *   notification listener checks [CardSmsParser.isOfficialCardSender] for that case.
     */
    fun isAllowedSender(senderOrTitle: String?, allowedSenders: String?): Boolean {
        val allowed = parseAllowedSenders(allowedSenders)
        if (allowed.isEmpty()) return true
        val normalized = normalizePhoneNumber(senderOrTitle)
        if (normalized.isEmpty()) return false
        return allowed.any { number -> normalized == number || normalized.contains(number) }
    }

    /** The same card event arriving twice (SMS_RECEIVED + notification listener) within this window is counted once. */
    const val DEDUP_WINDOW_MS = 15_000L
    private const val RECENT_EVENT_MAX_AGE_MS = 60_000L
    private const val RECENT_EVENT_MAX_COUNT = 8
    private const val EVENT_ENTRY_SEPARATOR = "\n"
    private const val EVENT_TIME_SEPARATOR = "#"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun currentMonthKey(): String =
        SimpleDateFormat("yyyy-MM", Locale.KOREA).format(Date())

    fun nowShort(): String =
        SimpleDateFormat("MM/dd HH:mm", Locale.KOREA).format(Date())

    /**
     * Cycle key ("yyyy-MM") of the monthly usage period that [now] belongs to, given a
     * monthly reset day (1~31).
     *
     * - With resetDay = 15: 2026-03-14 belongs to the "2026-02" cycle, 2026-03-15 starts "2026-03".
     * - Days past the end of a month (e.g. 31 in February) fall back to that month's last day.
     */
    fun currentCycleKey(resetDay: Int, now: Calendar = Calendar.getInstance()): String {
        val cal = now.clone() as Calendar
        val effectiveDay = resetDay.coerceIn(1, cal.getActualMaximum(Calendar.DAY_OF_MONTH))
        if (cal.get(Calendar.DAY_OF_MONTH) < effectiveDay) {
            cal.set(Calendar.DAY_OF_MONTH, 1)
            cal.add(Calendar.MONTH, -1)
        }
        return SimpleDateFormat("yyyy-MM", Locale.KOREA).format(cal.time)
    }

    /**
     * Checks if the configured monthly reset day passed since the last reset.
     * Guarantees monthly reset even if the device was off or Doze delayed alarms.
     */
    fun ensureMonthRolledOver(context: Context): Boolean {
        val p = prefs(context)
        val resetDay = p.getInt(KEY_RESET_DAY, DEFAULT_RESET_DAY).coerceIn(1, 31)
        val cur = currentCycleKey(resetDay)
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
                // New cycle restores the card's available amount, so the previous cycle's
                // baseline must be forgotten or the first approval would look like a cancel.
                .remove(KEY_LAST_AVAILABLE_MAP)
                .apply()
            appendLog(context, "[월간 자동 초기화] ${last} -> $cur (매월 ${resetDay}일 기준) 사용누계 0원")
            return true
        }
        return false
    }

    fun load(context: Context): CardConfig {
        ensureMonthRolledOver(context)
        val p = prefs(context)
        val resetDay = p.getInt(KEY_RESET_DAY, DEFAULT_RESET_DAY).coerceIn(1, 31)
        return CardConfig(
            cardName = resolveCardName(p.getString(KEY_CARD_NAME, null)),
            keywords = resolveKeywords(p.getString(KEY_KEYWORDS, null)),
            monthlyLimit = p.getLong(KEY_LIMIT, 2_000_000L),
            usedAmount = p.getLong(KEY_USED, 0L),
            alertPercent = p.getInt(KEY_ALERT_PCT, 80).coerceIn(10, 100),
            lastUpdated = p.getString(KEY_LAST_UPDATED, "업데이트 전") ?: "업데이트 전",
            lastResetMonth = p.getString(KEY_LAST_RESET_MONTH, currentCycleKey(resetDay)) ?: currentCycleKey(resetDay),
            resetDay = resetDay,
            allowedSenders = resolveAllowedSenders(p.getString(KEY_ALLOWED_SENDERS, null))
        )
    }

    fun saveSettings(
        context: Context,
        cardName: String,
        keywords: String,
        monthlyLimit: Long,
        usedAmount: Long,
        alertPercent: Int,
        resetDay: Int,
        allowedSenders: String = DEFAULT_ALLOWED_SENDERS
    ) {
        val clampedResetDay = resetDay.coerceIn(1, 31)
        prefs(context).edit()
            .putString(KEY_CARD_NAME, resolveCardName(cardName))
            .putString(KEY_KEYWORDS, keywords.trim())
            .putString(KEY_ALLOWED_SENDERS, allowedSenders.trim())
            .putLong(KEY_LIMIT, monthlyLimit.coerceAtLeast(0L))
            .putLong(KEY_USED, usedAmount.coerceAtLeast(0L))
            .putInt(KEY_ALERT_PCT, alertPercent.coerceIn(10, 100))
            .putInt(KEY_RESET_DAY, clampedResetDay)
            .putString(KEY_LAST_UPDATED, nowShort())
            .putString(KEY_LAST_RESET_MONTH, currentCycleKey(clampedResetDay))
            .apply()
    }

    /** Identifies a card event so the same approval/cancel delivered via two channels is counted once. */
    fun eventSignature(parsed: ParsedSms): String = buildString {
        append(if (parsed.isCancel) 1 else 0)
        append('|').append(parsed.amount)
        append('|').append(parsed.cumulativeAmount ?: -1L)
        if (parsed.availableAmount != null) append('|').append(parsed.availableAmount)
    }

    /** Per-card key for the last seen available amount: [cardKey] or [AVAILABLE_KEY_DEFAULT]. */
    fun availableKey(cardKey: String?): String =
        if (cardKey.isNullOrBlank()) AVAILABLE_KEY_DEFAULT else cardKey

    /**
     * Decides whether an event is really a cancel.
     *
     * - An explicit cancel keyword/negative amount ([explicitCancel]) is always trusted.
     * - Otherwise, the card's available amount trend decides: up = cancel/refund, down = approval.
     *   (RCS card notices sometimes arrive without the leading 취소 header line.)
     * - With no usable baseline, the explicit flag is kept.
     */
    fun resolveEffectiveCancel(explicitCancel: Boolean, availableAmount: Long?, lastAvailable: Long?): Boolean {
        if (explicitCancel) return true
        if (availableAmount != null && lastAvailable != null && lastAvailable > 0L) {
            if (availableAmount > lastAvailable) return true
            if (availableAmount < lastAvailable) return false
        }
        return explicitCancel
    }

    /** Short reason label for how the cancel flag was decided (null when not by available trend). */
    fun availableDecisionLabel(explicitCancel: Boolean, availableAmount: Long?, lastAvailable: Long?): String? {
        if (explicitCancel) return null
        if (availableAmount != null && lastAvailable != null && lastAvailable > 0L) {
            return when {
                availableAmount > lastAvailable -> "가능액 증가"
                availableAmount < lastAvailable -> "가능액 감소"
                else -> null
            }
        }
        return null
    }

    /** Result of deciding a message with the per-card available-amount memory. */
    data class AvailableOutcome(
        val effectiveCancel: Boolean,
        val decisionLabel: String?,
        val nextMap: Map<String, Long>
    )

    /**
     * Pure combination of [resolveEffectiveCancel] and the next per-card available-amount map.
     * A non-null [availableAmount] replaces that card's remembered value.
     */
    fun applyAvailableTracking(
        explicitCancel: Boolean,
        cardKey: String?,
        availableAmount: Long?,
        map: Map<String, Long>
    ): AvailableOutcome {
        val key = availableKey(cardKey)
        val lastAvailable = map[key]
        val effectiveCancel = resolveEffectiveCancel(explicitCancel, availableAmount, lastAvailable)
        val label = availableDecisionLabel(explicitCancel, availableAmount, lastAvailable)
        val nextMap = if (availableAmount != null) map + (key to availableAmount) else map
        return AvailableOutcome(effectiveCancel, label, nextMap)
    }

    /** Available-amount memory after a monthly rollover or manual reset: all baselines forgotten. */
    fun clearedAvailableMap(): Map<String, Long> = emptyMap()

    /** Serializes the per-card available-amount map as a JSON object ({"card_0000":9990000}). */
    fun serializeAvailableMap(map: Map<String, Long>): String =
        map.entries.joinToString(prefix = "{", postfix = "}", separator = ",") { (k, v) ->
            val key = AVAILABLE_KEY_ESCAPE_REGEX.replace(k) { m ->
                if (m.value == "\\") "\\\\" else "\\\""
            }
            "\"$key\":$v"
        }

    /** Parses the JSON object produced by [serializeAvailableMap]; malformed input yields an empty map. */
    fun parseAvailableMap(raw: String?): Map<String, Long> {
        if (raw.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<String, Long>()
        AVAILABLE_ENTRY_REGEX.findAll(raw).forEach { m ->
            val key = m.groupValues[1]
            val value = m.groupValues[2].toLongOrNull() ?: return@forEach
            if (key.isNotBlank()) out[key] = value
        }
        return out
    }

    /** Pure check: has [signature] already been applied within [windowMs] of [nowMs]? */
    fun isDuplicateEvent(
        signature: String,
        nowMs: Long,
        recent: List<RecentEvent>,
        windowMs: Long = DEDUP_WINDOW_MS
    ): Boolean = recent.any { it.signature == signature && nowMs - it.timestampMs in 0..windowMs }

    /** Pure cleanup: drops stale entries and keeps at most [maxCount] newest signatures. */
    fun pruneRecentEvents(
        recent: List<RecentEvent>,
        nowMs: Long,
        maxAgeMs: Long = RECENT_EVENT_MAX_AGE_MS,
        maxCount: Int = RECENT_EVENT_MAX_COUNT
    ): List<RecentEvent> {
        val fresh = recent.filter { nowMs - it.timestampMs in 0..maxAgeMs }
        return if (fresh.size <= maxCount) fresh else fresh.takeLast(maxCount)
    }

    fun parseRecentEvents(raw: String?): List<RecentEvent> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(EVENT_ENTRY_SEPARATOR).mapNotNull { line ->
            val idx = line.lastIndexOf(EVENT_TIME_SEPARATOR)
            if (idx <= 0) return@mapNotNull null
            val sig = line.substring(0, idx)
            val ts = line.substring(idx + 1).toLongOrNull() ?: return@mapNotNull null
            RecentEvent(sig, ts)
        }
    }

    fun serializeRecentEvents(events: List<RecentEvent>): String =
        events.joinToString(EVENT_ENTRY_SEPARATOR) {
            "${it.signature}$EVENT_TIME_SEPARATOR${it.timestampMs}"
        }

    /**
     * Applies a parsed card event to the monthly usage total.
     *
     * Returns the new used amount, or null when the identical event was already applied within
     * [DEDUP_WINDOW_MS] (nothing is counted or logged twice).
     */
    fun applyParsedSms(
        context: Context,
        parsed: ParsedSms,
        nowMs: Long = System.currentTimeMillis()
    ): Long? {
        ensureMonthRolledOver(context)
        val p = prefs(context)
        val signature = eventSignature(parsed)
        val recent = parseRecentEvents(p.getString(KEY_RECENT_EVENTS, null))
        if (isDuplicateEvent(signature, nowMs, recent)) return null

        val availableMap = parseAvailableMap(p.getString(KEY_LAST_AVAILABLE_MAP, null))
        val outcome = applyAvailableTracking(parsed.isCancel, parsed.cardKey, parsed.availableAmount, availableMap)
        val effectiveIsCancel = outcome.effectiveCancel
        val decisionSuffix = outcome.decisionLabel?.let { " ($it)" } ?: ""

        val currentUsed = p.getLong(KEY_USED, 0L)
        val newUsed = when {
            parsed.cumulativeAmount != null -> parsed.cumulativeAmount.coerceAtLeast(0L)
            effectiveIsCancel -> (currentUsed - parsed.amount).coerceAtLeast(0L)
            else -> currentUsed + parsed.amount
        }
        val tag = if (effectiveIsCancel) "취소" else "승인"
        val amtText = String.format(Locale.KOREA, "%,d원", parsed.amount)
        val label = if (parsed.cumulativeAmount != null) {
            "누적 기준 ${String.format(Locale.KOREA, "%,d원", newUsed)}"
        } else {
            "$tag$decisionSuffix $amtText"
        }
        val nextRecent = pruneRecentEvents(recent + RecentEvent(signature, nowMs), nowMs)
        p.edit()
            .putLong(KEY_USED, newUsed)
            .putString(KEY_LAST_UPDATED, "${nowShort()} ($label)")
            .putString(KEY_RECENT_EVENTS, serializeRecentEvents(nextRecent))
            .putString(KEY_LAST_AVAILABLE_MAP, serializeAvailableMap(outcome.nextMap))
            .apply()

        val summary = buildString {
            append(nowShort())
            append(" · ")
            append(tag)
            append(decisionSuffix)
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
        val p = prefs(context)
        val resetDay = p.getInt(KEY_RESET_DAY, DEFAULT_RESET_DAY).coerceIn(1, 31)
        p.edit()
            .putLong(KEY_USED, 0L)
            .putString(KEY_LAST_UPDATED, "${nowShort()} 초기화")
            .putString(KEY_LAST_RESET_MONTH, currentCycleKey(resetDay))
            // Forget previous available-amount baselines so the first approval after the reset
            // (when the limit is restored and available jumps up) is not treated as a cancel.
            .remove(KEY_LAST_AVAILABLE_MAP)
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
