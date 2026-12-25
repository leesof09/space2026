package com.ubridge.cardlimit

data class ParsedSms(
    val amount: Long,
    val isCancel: Boolean,
    val cumulativeAmount: Long?,
    val snippet: String,
    val availableAmount: Long? = null,
    val cardKey: String? = null
)

object CardSmsParser {
    private val CUMULATIVE_REGEX = Regex("""누적\s*([0-9,]+)\s*원""")
    private val AVAILABLE_REGEX = Regex("""가능액\s*([0-9,]+)\s*원""")
    private val AMOUNT_REGEX = Regex("""([0-9][0-9,]*)\s*원""")
    private val CARD_EVENT_REGEX = Regex(
        """(승인|결제|취소|일시불|할부|해외승인|체크승인|환급|환불|반품|철회|거절)"""
    )
    private val CANCEL_KEYWORD_REGEX = Regex("""(취소|환급|환불|반품|철회|거절)""")
    private val MINUS_AMOUNT_REGEX = Regex("""-\s*[0-9][0-9,]*\s*원""")
    private val CARD_KEY_REGEX = Regex("""(?:하나|카드)\s*([0-9]{4})""")
    private val WHITESPACE_REGEX = Regex("""\s+""")

    /** True when [text] carries a concrete won amount such as "29,000원". */
    fun hasWonAmount(text: String): Boolean = AMOUNT_REGEX.containsMatchIn(text)

    fun parse(body: String, keywordsCsv: String): ParsedSms? {
        val text = body.trim()
        if (text.isEmpty() || !text.contains("원")) return null

        val keywords = keywordsCsv
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val normalized = text.replace(WHITESPACE_REGEX, "")
        val matchesKeyword = if (keywords.isEmpty()) {
            CARD_EVENT_REGEX.containsMatchIn(text)
        } else {
            keywords.any { kw -> normalized.contains(kw.replace(" ", ""), ignoreCase = true) }
        }

        if (!matchesKeyword) return null

        // Prefer explicit cumulative/available totals when the card issuer provides them
        // (e.g. "누적 450,000원", "가능액 9,990,000원").
        val cumulativeMatch = CUMULATIVE_REGEX.find(text)
        val cumulativeAmount = cumulativeMatch?.groupValues?.get(1)?.toWonLong()
        val availableMatch = AVAILABLE_REGEX.find(text)
        val availableAmount = availableMatch?.groupValues?.get(1)?.toWonLong()

        // Balance segments must never be read as a transaction amount or as a downside marker.
        val textWithoutBalances = text
            .replace(CUMULATIVE_REGEX, " ")
            .replace(AVAILABLE_REGEX, " ")

        // Cancel detection: explicit keyword anywhere (whitespace-insensitive, so "취 소" matches)
        // or a negative amount such as "-10,000원" outside the balance segments.
        val hasCancelKeyword = CANCEL_KEYWORD_REGEX.containsMatchIn(normalized)
        val hasMinusAmount = MINUS_AMOUNT_REGEX.containsMatchIn(textWithoutBalances)
        val isCancel = hasCancelKeyword || hasMinusAmount

        // Require at least one card-like verb when matching keywords to avoid promo spam.
        // Balance-carrying notices (누적/가능액) and cancel notices are card events even when the
        // issuer drops the approval/cancel header line.
        if (!CARD_EVENT_REGEX.containsMatchIn(text) && !text.contains("누적") &&
            !text.contains("가능액") && !isCancel
        ) {
            return null
        }

        // Extract transaction amount (ignore the cumulative/available segments so we grab the actual charge)
        val amountMatch = AMOUNT_REGEX.find(textWithoutBalances)
        val amount = amountMatch?.groupValues?.get(1)?.toWonLong() ?: 0L

        if (amount <= 0L && cumulativeAmount == null) return null

        // Last 4 digits of the card number, extracted at runtime (never hardcoded).
        val cardKey = CARD_KEY_REGEX.find(text)?.groupValues?.get(1)?.let { digits -> "card_$digits" }

        val snippet = text
            .replace(WHITESPACE_REGEX, " ")
            .take(40)

        return ParsedSms(
            amount = amount,
            isCancel = isCancel,
            cumulativeAmount = cumulativeAmount,
            snippet = snippet,
            availableAmount = availableAmount,
            cardKey = cardKey
        )
    }

    private fun String.toWonLong(): Long =
        this.replace(",", "").toLongOrNull() ?: 0L
}
