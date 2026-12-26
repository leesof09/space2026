package com.ubridge.cardlimit

/**
 * Pure text/colour decisions for the widgets. Kept free of Android resources so the JVM logic
 * tests can check them directly.
 */
object CardLimitWidgetFormat {
    const val LABEL_REMAINING = "남은 한도"
    const val LABEL_NOT_SET = "미설정"
    const val UNIT_MAN_WON = "만원"

    /** Text colours on the dark widget cards (2x2, 2x1 and 1x1 share the same dark tone). */
    const val COLOR_TEXT_PRIMARY = "#FFFFFF"
    const val COLOR_TEXT_MUTED = "#9AA0A8"
    const val COLOR_TEXT_OVER = "#FF6B63"

    /** Status badge colours (status text on the left column of the 2x1 and top-right of the 2x2 widgets). */
    const val COLOR_STATUS_OK = "#3DD6A0"
    const val COLOR_STATUS_WARN = "#F5B041"
    const val COLOR_STATUS_DANGER = "#FF6B63"
    const val COLOR_STATUS_UNSET = COLOR_TEXT_MUTED

    /**
     * The "만원" unit on the 2x2, 2x1 and 1x1 widgets is always this grey, even when the
     * number itself is red (over limit) or muted (not set).
     */
    const val COLOR_UNIT = COLOR_TEXT_MUTED

    /** Status badge (text + colour) shared by the 2x2 and 2x1 widgets. */
    data class StatusDisplay(val text: String, val color: String)

    /**
     * Status decision shown at the top-right of the 2x2 widget and the left column of the 2x1
     * widget:
     * - No monthly limit saved ([CardConfig.monthlyLimit] <= 0): "미설정" grey.
     * - Remaining below zero: "초과" red.
     * - Usage at or above max(90, [CardConfig.alertPercent]): "임박" red.
     * - Usage at or above [CardConfig.alertPercent]: "주의" amber.
     * - Otherwise: "여유" green.
     */
    fun formatStatus(cfg: CardConfig): StatusDisplay {
        val rem = cfg.remaining
        val pct = cfg.usagePercent
        return when {
            cfg.monthlyLimit <= 0L -> StatusDisplay(LABEL_NOT_SET, COLOR_STATUS_UNSET)
            rem < 0L -> StatusDisplay("초과", COLOR_STATUS_DANGER)
            pct >= maxOf(90, cfg.alertPercent) -> StatusDisplay("임박", COLOR_STATUS_DANGER)
            pct >= cfg.alertPercent -> StatusDisplay("주의", COLOR_STATUS_WARN)
            else -> StatusDisplay("여유", COLOR_STATUS_OK)
        }
    }

    /** Colour of the big amount on the 2x2 and 1x1 widgets: red when over limit, white otherwise. */
    fun remainingAmountColor(manWon: Long): String =
        if (manWon < 0L) COLOR_TEXT_OVER else COLOR_TEXT_PRIMARY

    /** What the 2x1 wide widget shows in its big number slot. */
    data class WideAmountDisplay(
        val text: String,
        val showUnit: Boolean,
        val overLimit: Boolean,
        val notSet: Boolean
    )

    /**
     * Display decision for the 2x1 wide widget's amount slot.
     *
     * - No monthly limit saved ([CardConfig.monthlyLimit] <= 0): neutral "미설정" with no unit.
     * - Otherwise the 만원-floor number ([CardConfig.remainingManWon]) with the "만원" unit;
     *   a negative (over-limit) value is flagged so it can be drawn in red.
     */
    fun formatWideRemaining(cfg: CardConfig): WideAmountDisplay {
        if (cfg.monthlyLimit <= 0L) {
            return WideAmountDisplay(LABEL_NOT_SET, showUnit = false, overLimit = false, notSet = true)
        }
        val manWon = cfg.remainingManWon
        return WideAmountDisplay(
            text = manWon.toString(),
            showUnit = true,
            overLimit = manWon < 0L,
            notSet = false
        )
    }

    /** Colour of the big amount number on the dark 2x1 card. The 만원 unit stays [COLOR_UNIT]. */
    fun wideAmountColor(display: WideAmountDisplay): String = when {
        display.notSet -> COLOR_TEXT_MUTED
        display.overLimit -> COLOR_TEXT_OVER
        else -> COLOR_TEXT_PRIMARY
    }
}
