package com.onpath.app.ui

/**
 * Where [OverviewPill] sits (owner: „oben, mittig fester Platz“): centred on the row under the credit block;
 * the loading sign stands above it in that block and never moves it. Only a message box in its place pushes it down ([topDp]). Pure, unit-tested.
 */
object OverviewPillPlace {
    /** A note on the map starts this far under the row; under the box itself ([OverviewPill]: question and two buttons) by the measured height. */
    const val HEIGHT_DP = 50
    const val EDGE_DP = 12
    /** The activity button: 48 dp at [EDGE_DP], plus a gap. */
    const val BESIDE_ACTIVITY_DP = EDGE_DP + 48 + 10

    /** Kept free left and right. */
    const val SIDE_DP = 24
    /** From this font on the box grows down to the map's button column: it keeps left of it ([boxEndDp]). */
    const val LARGE_FONT = 1.3f
    /** The button column at the right edge, plus a gap. */
    const val BESIDE_COLUMN_DP = 80
    /** On a wide screen the box grows no further. */
    const val MAX_WIDTH_DP = 360

    fun boxStartDp(fontScale: Float): Int = if (fontScale > LARGE_FONT) EDGE_DP else SIDE_DP
    fun boxEndDp(fontScale: Float): Int = if (fontScale > LARGE_FONT) BESIDE_COLUMN_DP else SIDE_DP

    fun startDp(activityButtonShown: Boolean): Int = if (activityButtonShown) BESIDE_ACTIVITY_DP else EDGE_DP

    /** [rowTopDp]: the activity button's top; [stripBottomDp]: the message box's bottom while one shows, else null. */
    fun topDp(rowTopDp: Int, stripBottomDp: Int?): Int =
        if (stripBottomDp != null) maxOf(rowTopDp, stripBottomDp + MessagePlacement.GAP_DP) else rowTopDp
}
