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

    /**
     * Other card issuers whose alerts must never be counted as the target Hana Card (v1.3.9).
     * A message naming one of these is dropped unless it is clearly a Hana Card message.
     */
    private val OTHER_ISSUER_REGEX = Regex(
        """(삼성카드|신한카드|현대카드|KB국민카드|국민카드|롯데카드|우리카드|NH농협카드|농협카드|BC카드|비씨카드|씨티카드|카카오뱅크)"""
    )

    /**
     * Chat / assistant / app-release text that can never be a card transaction alert (v1.3.9).
     * For example a chat app notification saying "... 요청하신 UB 카드한도 v1.3.4 ... 승인 4,500원"
     * used to be misread as a card approval.
     */
    private val CHAT_NOISE_REGEX = Regex(
        """(피클|요청하신|고친\s*내용|버전|v\d+\.\d+|UB\s*카드한도)""",
        RegexOption.IGNORE_CASE
    )

    /** Leading "[Web발신]" / "[국제발신]" / "[ONE발신]" style tags before the sender name. */
    private val LEADING_SENDER_TAG_REGEX = Regex(
        """^\[(?:web\s*)?발신\]|^\[[^\]]{1,12}\]""",
        RegexOption.IGNORE_CASE
    )

    /** How many leading (whitespace-stripped) characters count as the "head" of a message. */
    private const val OTHER_ISSUER_HEAD_CHARS = 12

    /** Card number suffix length used to identify one card (e.g. "0000"). */
    private const val CARD_SUFFIX_LENGTH = 4

    /** Keyword used when the configured keyword list is blank, so an empty list never passes. */
    private val DEFAULT_KEYWORDS = listOf(CardLimitStore.DEFAULT_KEYWORDS)

    /** True when [text] carries a concrete won amount such as "29,000원". */
    fun hasWonAmount(text: String): Boolean = AMOUNT_REGEX.containsMatchIn(text)

    /** Splits the keyword CSV and falls back to the default issuer keyword ("하나") when blank. (v1.3.9) */
    fun resolveKeywordList(keywordsCsv: String): List<String> {
        val parsed = keywordsCsv.split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        return parsed.ifEmpty { DEFAULT_KEYWORDS }
    }

    /** True when [keyword] is exactly a 4-digit card suffix such as "0000". (v1.3.10) */
    fun isCardSuffixOnlyKeyword(keyword: String): Boolean {
        val kw = keyword.replace(WHITESPACE_REGEX, "")
        return kw.length == CARD_SUFFIX_LENGTH && kw.all { it.isDigit() }
    }

    /**
     * True when [token] appears in [text] as its own number: not touching another digit and not
     * directly followed by "원", so a price or a date can never be mistaken for a card suffix.
     */
    private fun containsStandaloneCardDigits(text: String, token: String): Boolean {
        var from = 0
        while (true) {
            val idx = text.indexOf(token, from)
            if (idx < 0) return false
            val before = text.getOrNull(idx - 1)
            val after = text.getOrNull(idx + token.length)
            val beforeOk = before == null || !before.isDigit()
            val afterOk = after == null || (!after.isDigit() && after != '원')
            if (beforeOk && afterOk) return true
            from = idx + 1
        }
    }

    /**
     * True when [text] matches one of the configured filter keywords (v1.3.10).
     *
     * The keyword picks the ONE card this widget tracks:
     * - "하나0000" / "9999" / "하나카드" / "하나" — matched as a substring of the
     *   whitespace-stripped text (spaces inside the keyword are ignored).
     * - "0000" alone (the card's last 4 digits) — must stand as its own number in the text, so a
     *   price ("10000원") or a date/time containing the same digits never selects the card.
     *
     * Multiple comma-separated keywords are OR-ed; a blank list falls back to "하나".
     */
    fun matchesFilterKeyword(text: String, keywordsCsv: String): Boolean {
        val normalized = text.replace(WHITESPACE_REGEX, "")
        return resolveKeywordList(keywordsCsv).any { raw ->
            val kw = raw.replace(WHITESPACE_REGEX, "")
            if (kw.isEmpty()) return@any false
            if (isCardSuffixOnlyKeyword(kw)) {
                containsStandaloneCardDigits(normalized, kw)
            } else {
                normalized.contains(kw, ignoreCase = true)
            }
        }
    }

    /**
     * True when [senderLabel] is the official Hana Card RCS sender shown by messaging apps
     * (e.g. "하나카드"): it names the card issuer and no other card issuer is mentioned. (v1.3.9)
     *
     * v1.3.10: when the filter keyword identifies a card by digits ("0000", "하나0000", "9999"),
     * the keyword is checked in the message body by [parse], not in the sender label — the
     * official "하나카드" RCS sender still passes this sender gate. A text-only keyword such as
     * "신한" is still rejected here.
     *
     * Messaging notifications whose sender is a phone number are checked against the allowed
     * sender list instead (see [CardLimitStore.isAllowedSender]).
     */
    fun isOfficialCardSender(senderLabel: String?, keywordsCsv: String): Boolean {
        val label = senderLabel?.trim().orEmpty()
        if (label.isEmpty()) return false
        val normalized = label.replace(WHITESPACE_REGEX, "")
        if (CHAT_NOISE_REGEX.containsMatchIn(normalized)) return false
        if (OTHER_ISSUER_REGEX.containsMatchIn(normalized)) return false
        val isHanaCardLabel = normalized.contains("하나") &&
            (normalized.contains("카드") || normalized.contains("원큐페이"))
        if (!isHanaCardLabel) return false
        val keywords = resolveKeywordList(keywordsCsv)
        val labelMatchesKeyword = keywords.any { kw ->
            val cleaned = kw.replace(WHITESPACE_REGEX, "")
            cleaned.isNotEmpty() && normalized.contains(cleaned, ignoreCase = true)
        }
        val hasCardDigitKeyword = keywords.any { kw -> kw.any { it.isDigit() } }
        return labelMatchesKeyword || hasCardDigitKeyword
    }

    /**
     * True when [text] starts with another card issuer's name after optional "[Web발신]" style
     * tags (e.g. "[Web발신] 삼성카드 승인 ..."). (v1.3.9)
     */
    fun isOtherIssuerLeading(text: String): Boolean {
        val normalized = text.replace(WHITESPACE_REGEX, "")
        val head = normalized.replace(LEADING_SENDER_TAG_REGEX, "")
        return OTHER_ISSUER_REGEX.containsMatchIn(head.take(OTHER_ISSUER_HEAD_CHARS))
    }

    fun parse(body: String, keywordsCsv: String): ParsedSms? {
        val text = body.trim()
        if (text.isEmpty() || !text.contains("원")) return null

        val normalized = text.replace(WHITESPACE_REGEX, "")

        // v1.3.9: an issuer keyword (default "하나") is required — there is no "any card verb"
        // fallback any more, so chat / other issuers' messages can no longer slip through.
        // v1.3.10: the keyword selects ONE card — e.g. "하나0000" or "0000" only matches messages
        // carrying that card number, and another card's alert ("하나9999") is ignored.
        if (!matchesFilterKeyword(text, keywordsCsv)) return null

        // v1.3.9 (second layer): reject chat / release / assistant text and other card issuers.
        if (CHAT_NOISE_REGEX.containsMatchIn(text)) return null
        if (OTHER_ISSUER_REGEX.containsMatchIn(normalized)) {
            if (!normalized.contains("하나")) return null
            if (isOtherIssuerLeading(text)) return null
        }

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

        // v1.3.9 (second layer): require the core card-alert structure —
        // an issuer/card signal (하나0000 card number, "카드" issuer wording) plus a transaction
        // signal (승인/취소/일시불/할부/결제/누적/가능액) — so plain chat lines never parse.
        val hasIssuerOrCardSignal = CARD_KEY_REGEX.containsMatchIn(text) ||
            normalized.contains("카드") || normalized.contains("원큐페이")
        val hasTransactionSignal = CARD_EVENT_REGEX.containsMatchIn(text) ||
            availableAmount != null || cumulativeAmount != null
        if (!hasIssuerOrCardSignal || !hasTransactionSignal) return null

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
