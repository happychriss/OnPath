package com.onpath.app.ui

import androidx.compose.ui.unit.dp

/**
 * The plan sheet's gaps (owner 2026-11-27, „die Abstände zwischen Plan, T2 und Neu planen ein bisschen größer“, picture
 * planplatz2 – layout, texts and pills unchanged; owner 2026-12-13 the air above the tab): under the PLANEN tab before the activity row, and between that row and
 * the plan row („✕ Neu planen“). Read by PlanPanel.
 */
internal object PlanSpacing {
    /** Air above the PLANEN tab (tester feedback, owner 2026-12-13 punkt 12): out of the card's round corner. */
    val ABOVE_TAB = 8.dp
    val UNDER_TAB = 8.dp
    val ABOVE_PILLS = 10.dp
}
