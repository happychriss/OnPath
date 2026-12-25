package com.onpath.app.ui

import com.onpath.app.domain.AppMode

/**
 * When the map column's eye, whole route, undo and redo can act (owner: they are always there and only greyed –
 * "funktioniert das Ausgrauen immer zuverlässig?"). Pure – MapScreen feeds it, MapControlsEnabledTest walks every state.
 *
 * - **Eye** (hold = hide the route): a line on the map – the plan's route, a shown track or the followed line.
 * - **Whole route**: the same lines as [WholeRoute] (Plan: shown › planned › followed › the plan's points alone; Navigate: followed only).
 * - **Undo / Redo** (Plan only): the plan's history has a step and no track sheet is open (Undo there would change the
 *   hidden plan behind the track). Since they are their own pill, shown only when one of them can act
 *   ([undoPill]).
 * Not in the Points step ([pointsOpen]): the column has no room there and steps back anyway.
 * While a route is calculated the old line stays ([planLine] true) – nothing flickers grey.
 */
object MapControlsEnabled {
    data class In(
        val mode: AppMode,
        val pointsOpen: Boolean = false,
        /** The plan's route has a line (≥ 2 points) – also the old one while a new one is calculated. */
        val planLine: Boolean = false,
        /** The plan has a point, with or without a line: the way back to it from my position. */
        val planPoints: Boolean = planLine,
        /** A track / tour from My routes is shown (its sheet is open) and has a line. */
        val shownLine: Boolean = false,
        /** A track sheet is open at all (with or without a line). */
        val shownOpen: Boolean = shownLine,
        /** The tour follows a line (plan, track, or the way to the start). */
        val followLine: Boolean = false,
        val canUndo: Boolean = false,
        val canRedo: Boolean = false,
        /** A round-trip suggestion's loop is on the map (owner: the eye shows the way under it too). */
        val suggestLine: Boolean = false,
    )

    fun eye(s: In): Boolean = !s.pointsOpen && (s.planLine || s.shownLine || s.followLine || s.suggestLine)
    fun wholeRoute(s: In): Boolean = WholeRoute.shows(s.mode, s.pointsOpen, s.planLine, s.shownLine, s.followLine, s.planPoints && !s.shownOpen)
    fun undo(s: In): Boolean = s.mode == AppMode.PLAN && s.canUndo && !s.shownOpen
    fun redo(s: In): Boolean = s.mode == AppMode.PLAN && s.canRedo && !s.shownOpen

    /**
     * The undo pill (owner: its own pill, shown only when there is something to undo or redo – hidden
     * otherwise; [UndoPill]).
     */
    fun undoPill(s: In): Boolean = undo(s) || redo(s)
}
