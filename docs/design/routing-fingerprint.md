# Routing fingerprint: same routing in app and browser, visibly

## Idea
Routes and plans are always the same in the browser planner and the app: both run the same code. Three things can
still differ between two devices – the routing code's version, the routing profiles and the routing data, which the
data source rebuilds every week. A short fingerprint over code version and profiles, plus the date of each routing
data tile, makes this visible: same fingerprint and same data dates for the plan's tiles means the same route.

The fingerprint and the data dates travel quietly with a synced plan. They are never part of the plan itself: a plan
saved again with newer data is the same plan, never a conflict.

## Requirements
**The fingerprint**
1. The fingerprint covers the routing engine's version, the planner's version, the marked-trails level (with a „Wegwahl“ also its weights) and the bytes
   of every routing profile; line endings do not count, comments do.
2. The planner's version is raised with every change that can give another route for the same points, activity and
   data; refactors that keep every route do not raise it.
3. A test fails when the engine's jars are another version or a profile is added that the fingerprint does not cover.
4. Settings → Diagnostics shows one line: the fingerprint, the engine version, the planner version and the date of
   each routing data tile on the phone. The browser planner can show the same line from the same code.

**In a synced plan**
5. Whoever saves a plan writes its own fingerprint and the dates of the data tiles under the plan's points (the side
   whose route the user saw). The wire format: see `web-sync.md`.
6. Both fields are optional: missing means unknown and never gives a hint; an older reader skips them; a rename keeps
   them; a plan link never carries them.
7. The fields are not content: a re-save with other routing never makes a conflict copy.
8. The phone does not save a plan from the browser again only because its own routing differs.

**What the app does with them**
9. A synced plan routed with another comparable fingerprint gives only a line in the problem log – nothing on screen.
10. When a synced plan names a tile with a newer date than the phone's file, the phone fetches that tile again at
    once, in the background: not during a tour, only on Wi-Fi when the user asked for that, at most every few hours
    per tile, quietly. Tiles not on the phone are not fetched.
11. Opening such a plan checks the same again, so a refresh that failed offline is retried.
12. A synced plan without data dates checks its tiles on the phone that are older than about a week, or have no date.
13. After a refresh the open plan is routed again; the user is told only when the way changed.
14. The browser always reads current routing data, so it has nothing to refresh and shows no hint.
