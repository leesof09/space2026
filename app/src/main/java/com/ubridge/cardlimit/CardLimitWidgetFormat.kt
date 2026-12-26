package com.ubridge.cardlimit

/**
 * Pure text/colour decisions for the widgets. Kept free of Android resources so the JVM logic
 * tests can check them directly.
 */
object CardLimitWidgetFormat {
    const val LABEL_REMAINING = "잔여한도"
    const val LABEL_NOT_SET = "미설정"
    const val UNIT_MAN_WON = "만원"

    /** Amount colours on the dark 2x1 card (same dark tone as the 2x2/1x1 widgets). */
    const val COLOR_TEXT_PRIMARY = "#FFFFFF"
    const val COLOR_TEXT_MUTED = "#9AA0A8"
    const val COLOR_TEXT_OVER = "#FF6B63"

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

    /** Colour of the big amount (and its unit) on the dark 2x1 card. */
    fun wideAmountColor(display: WideAmountDisplay): String = when {
        display.notSet -> COLOR_TEXT_MUTED
        display.overLimit -> COLOR_TEXT_OVER
        else -> COLOR_TEXT_PRIMARY
    }
}
