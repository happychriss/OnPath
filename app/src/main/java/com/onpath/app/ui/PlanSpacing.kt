package com.onpath.app.ui

import androidx.compose.ui.unit.dp

/**
 * The plan sheet's gaps (owner, „die Abstände zwischen Plan, T2 und Neu planen ein bisschen größer“, picture
 * planplatz2 – layout, texts and pills unchanged; owner the air above the tab): under the PLANEN tab before the activity row, and between that row and
 * the plan row („✕ Neu planen“). Read by PlanPanel. Smaller since 2026-12-26 (Chriss: the lower windows take less of the map).
 */
internal object PlanSpacing {
    /** Air above the PLANEN tab (tester feedback, owner punkt 12): out of the card's round corner. */
    val ABOVE_TAB = 8.dp
    val UNDER_TAB = 4.dp
    val ABOVE_PILLS = 4.dp
}
