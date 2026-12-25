package com.onpath.app.ui

/**
 * Where [OverviewPill] sits (owner: „oben, mittig fester Platz“): centred on the row under the credit block;
 * the loading sign stands above it in that block and never moves it. Only a message box in its place pushes it down ([topDp]). Pure, unit-tested.
 */
object OverviewPillPlace {
    /** Two lines: what is there, and the action with how much it is. */
    const val HEIGHT_DP = 50
    const val EDGE_DP = 12
    /** The activity button: 48 dp at [EDGE_DP], plus a gap. */
    const val BESIDE_ACTIVITY_DP = EDGE_DP + 48 + 10

    /** Kept free left and right: wide enough for „Detailkarte laden“ on one line at the largest font. */
    const val SIDE_DP = 24

    fun startDp(activityButtonShown: Boolean): Int = if (activityButtonShown) BESIDE_ACTIVITY_DP else EDGE_DP

    /** [rowTopDp]: the activity button's top; [stripBottomDp]: the message box's bottom while one shows, else null. */
    fun topDp(rowTopDp: Int, stripBottomDp: Int?): Int =
        if (stripBottomDp != null) maxOf(rowTopDp, stripBottomDp + MessagePlacement.GAP_DP) else rowTopDp
}
