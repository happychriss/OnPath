# Parity: another marked-trails level is a new route (for the planner, HP)

Chriss 2026-12-02 21:55: „ändern der stufe erzeugte eine neue route – damit automatisch nicht gespeichert, bei mehrtagesplan ein
eigener tag bei änderung der stufe“ (as 2026-11-29 21:43 and MD-12). 21:54: old plans need no special case („wir müssen keine alten
pläne berücksichtigen“) – the open line „an old plan without a level“ is gone.

The app (branch `claude/project-thread-636ae7`, not on main yet): `PlanDocument.unsaved` counts activity, T level (hiking) and
level against the saved ones (`PlanRouteSlice.profile`, kept over a restart; back on the saved values = saved again);
`MultiDaySlice.leaveReason` → `Leave.TRAILS`: a day with another level leaves its trip like another T level, Save makes its own
tour with the new level, nothing goes into the trip's line. „Los geht's“ follows its rule as before.

The planner, same behaviour (web/ is HP's):
(a) `savedPlanChanged` counts activity and T level as it already counts the level (0b3087e7e);
(b) opening a saved route with the same points and detour points (`open` in `main.ts`) takes its own level, not only its name;
(c) a day of a trip with another level becomes its own tour, like another T level.

The notice line for the level waits for Chriss' choice of words (two versions in the thread); until then the app shows the T level's.
Background: [items/2026-11-30-level-like-t-level.md](2026-11-30-level-like-t-level.md).
