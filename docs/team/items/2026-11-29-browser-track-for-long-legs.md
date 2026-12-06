# Proposal: the browser sends its routed line along (sync field `track`) – parked

laptop, 2026-11-29 (captain's question 18:44; parked 18:47 – the München → Hilden tour had short legs and the phone
routed them). Kept for when a plan with a leg over the phone's 300 km really comes from the browser.

**Problem.** A plan with a leg over 300 km (the app's limit; the planner routes up to 1500 km straight-line) arrives on
the phone as points only; the phone cannot route that leg and shows a straight line.

**What exists.** `SyncItem.track` (field 4, today only kind TRACK – imported GPX, `TrackCode`) and `routing` (field 7,
the routing fingerprint). The planner also adds support anchors about every 50 km on legs over 150 km
(`PlanAnchors.supportsFor` / `PlanStitch.withSupports`), carried in the plan code – check first whether the app's
long-leg check (`longAsk`) weighs those anchors; if it does not, a small app change may be enough and no track is needed.

**Proposal.**
- Format: for a plan with a leg over 300 km the browser writes its routed line into `track` of the PLAN item, encoded
  like imported tracks (`TrackCode`: deltas to the previous point, compact varints).
- Size for 480 km: about 20,000 routed points ≈ 70–95 KB raw; simplified to 5 m deviation about 5,000 points ≈
  **20–25 KB** (estimate, not measured). Fits one sync item.
- Matching: the phone shows the browser's line while the plan's points are unchanged; an edit on the phone routes the
  legs itself as today and the line goes. Field 7 stays only for the newer-data check (no grey line any more, owner
  2026-11-29).
- Needs: donald (app reading + showing it), laptop (writing it), one shared test in `core/sync`.
