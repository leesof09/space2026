package com.ubridge.cardlimit

data class ParsedSms(
    val amount: Long,
    val isCancel: Boolean,
    val cumulativeAmount: Long?,
    val snippet: String
)

object CardSmsParser {
    private val CUMULATIVE_REGEX = Regex("""누적\s*([0-9,]+)\s*원""")
    private val AMOUNT_REGEX = Regex("""([0-9][0-9,]*)\s*원""")
    private val CARD_EVENT_REGEX = Regex("""(승인|결제|취소|일시불|할부|해외승인|체크승인)""")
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

        // Require at least one card-like verb when matching keywords to avoid promo spam
        if (!CARD_EVENT_REGEX.containsMatchIn(text) && !text.contains("누적")) return null

        val isCancel = text.contains("취소") || text.contains("환급")

        // Prefer explicit cumulative total when card issuer provides it (e.g. "누적 450,000원")
        val cumulativeMatch = CUMULATIVE_REGEX.find(text)
        val cumulativeAmount = cumulativeMatch?.groupValues?.get(1)?.toWonLong()

        // Extract transaction amount (ignore the cumulative segment so we grab the actual charge)
        val textWithoutCumulative = if (cumulativeMatch != null) {
            text.removeRange(cumulativeMatch.range)
        } else {
            text
        }
        val amountMatch = AMOUNT_REGEX.find(textWithoutCumulative)
        val amount = amountMatch?.groupValues?.get(1)?.toWonLong() ?: 0L

        if (amount <= 0L && cumulativeAmount == null) return null

        val snippet = text
            .replace(WHITESPACE_REGEX, " ")
            .take(40)

        return ParsedSms(
            amount = amount,
            isCancel = isCancel,
            cumulativeAmount = cumulativeAmount,
            snippet = snippet
        )
    }

    private fun String.toWonLong(): Long =
        this.replace(",", "").toLongOrNull() ?: 0L
}
