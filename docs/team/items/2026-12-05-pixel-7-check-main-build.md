# Pixel 7 check 05.12.2026 (donald) – 0.18.19 and the main build against the live planner 1252040c7

Pictures: `/mnt/project-files/pixel7-check-0512-*` (r1, r2, wb, p4). Own test trip (bike, 3 days, 113 km), no trip of the owner's.
No crash, formats fine; 0.18.19 reads a trip of the new planner (tag 11, field 13).

## State (2026-12-08, checked on main 7e2cd59d6)

Done, out of this item: three ascent numbers for a day (one 10 m filter along the whole line, `fix/day-climb-one-number`,
WebPace.rangeStats 955090d76); 112 / 113 km (one total, metres and km round: d3f44e448, a80042ce5); „Speichern unter neuem
Namen“ renames – meant so since 31.10. (owner, parity C18); side find „km behind a straight leg with hidden detour points“
(6531133c3); the profile finger's „↑ … m“ summed every up unfiltered in the app (`ProfileScrub.ascentTo`) and the planner
(`profile.ts ascentTo`) – now both say the plan's climb from one shared number (`ProfileData.climbAlong`, the profile
JSON's `up`), `fix/pixel7-check-points`, `ProfileScrubTest` + `WebRangeClimbTest`; parity: both sides in the same change.

Open – findings only, each needs the owner's word (new behaviour or wording):
1. **A plan link of a synced trip makes a second plan of the same name.** Built so: a link always opens as a new, unsaved
   plan (`PlanLinkFlow`, `RouteRules.linkOpen`); it is not matched against a saved route with the same points. Matching
   (open the saved one instead) would be a new rule.
2. **Offline „not calculated“: the head shows no numbers, the destination row no km.** Built so (`PlanPanel.kt:205–211`):
   no total while a leg is a straight stand-in. A partial sum („mind. 98 km“ or similar) needs new words.
3. WARN „Main thread blocked while leaving the app“ – belongs to the main-thread items, not here.
