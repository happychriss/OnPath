# „Markierten Wegen folgen“ is treated like the T level, everywhere (one gap, open – Chriss decides after his test)

Read from the code on 2026-11-30 (main 9e2ec3a5c, branch state 0b3087e7e); nothing here was tried on a device. Not built.

**Owner's words.** 2026-11-29 21:40 / 21:43 (thread „Tag 4 …“): the parameters go along with a multi-day plan; yes to „the
level belongs to the plan“ – with activity and T level it decides the line. 2026-11-28: a changed activity or T level in an
opened day → the day becomes its own tour, the trip stays unchanged. The repo's source for that is the decision card of
2026-11-28 09:37 (MD-12, `docs/design/multi-day-tours.md`), not the 07:59 message; it replaced the 10:13 reading.
The captain's conclusion: the level is handled like the T level everywhere.

**The places where it is not.**

1. **App, saved mark** – `PlanDocument.unsaved` compares the points and the detour points only (`RouteRules.isUnsaved`).
   Changing „Markierten Wegen folgen“ in Settings re-routes the open plan and the line still says saved.
2. **App, opened day of a trip** – `MultiDaySlice.leaveReason` knows start / goal, activity and T level, not the level.
   With another level and, say, a via point moved, Save runs `overwriteWhole`: the day's line of the other level is spliced
   into the trip's line while the trip keeps its own level (`w.trails`). So the trip changes – against MD-12 applied to the level.
   With only the level changed, nothing is saved at „Los geht's“ (not `unsaved`); an explicit Save does splice.
3. **Planner, opening a saved route** – `open` in `web/app/src/main.ts`: a saved route with exactly the shown plan's points and
   detour points is only renamed; its own level is not taken.
4. **Activity and T level, both sides** – the saved mark ignores them too (`unsaved`; planner `savedPlanChanged`). The level
   now counts in the planner (0b3087e7e, waits for main).

**What the app does today when the T level is changed.**

| | shown | Save | „Los geht's“ |
| --- | --- | --- | --- |
| Opened day of a trip | notice „Schwierigkeit geändert – wird als eigene Tour gespeichert“ | own tour, trip unchanged (`leavesTrip`) – fits MD-12 | nothing is saved when only the T level changed (`unsaved` is false); with another change a new route (`SaveMode.NEW_ROUTE`) |
| Single saved route | still „saved“ | the route is overwritten with the new T level | nothing, with only the T level changed |

Fits the owner's word of 2026-11-28: yes for the trip and an explicit Save (read, not tried). Not answered by it: a single saved
route – his word is about a trip's day – and „Los geht's“ after only the T level changed (nothing is saved anywhere).

**If the level is simply added to `unsaved`:** for a single saved route „Los geht's“ would then overwrite it
(`PlanAutoSave.SAVE_OVERWRITE`, the version before under Zuletzt) and sync the change, only because a device setting changed;
leaving it would add a Zuletzt entry. For a trip's day place 2 must come first, else the level would count as „unsaved“ and
save over the trip.

**One question for Chriss (captain asks after his test):** another level in an opened day = like another T level (notice, own
tour, trip unchanged)? And for a single saved route, the same for activity, T level and level: changed means „not saved“ and
„Los geht's“ updates the route – or stays as today?

Also open: an old plan without a level (a / b) – backlog, „Parity, open“.
