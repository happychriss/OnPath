# Gap search after the patterns of 2026-12-04 (cloud, read only)

Asked by the captain on 2026-12-04. Read on `main` at `2cc177a`. No code changed. Four patterns from today's field tests:
(1) wired in one mode only, (2) data dropped when passed on, (3) hidden planner states that hold data, (4) silent
returns in core flows. The four known cases (offline box only in Plan, multi-day share without days, planner's hidden
folders on pair/unpair, the silent "Los geht's" tap) are not repeated.

Severity: **data lost** / **function missing** / **cosmetic**. Heaviest first. Each line was checked in the code; nothing
was run on a device. Where the user effect is inferred from the code, a test is the first step (core-features rule).

## Findings

| # | File:line | Pattern | What the user sees | Severity | Proposal |
| --- | --- | --- | --- | --- | --- |
| 1 | `state/src/main/kotlin/com/onpath/app/ui/routes/SaveState.kt:178` | 2 | My routes → ⋮ → "Speichern als Kopie" on a multi-day tour: the copy is one long normal route. Days, limits, night marks with hotels and the description are not in it (`PlannedRow` gets no `days`). The browser then gets the copy without days too. | data lost (in the copy) | Pass `days = t.days` in `copyRoute` (anchors and trails are already passed), and add a SaveFlow test "copy of a multi-day tour keeps its days". |
| 2 | `app/src/main/java/com/onpath/app/ui/ImportExport.kt:189` + `core/.../gpx/PlanGpx.kt:52` + `state/.../routes/TrackToPlanState.kt:90` | 2 | Export GPX of a planned route, then import it again ("Als Plan übernehmen"): the plan comes back with points, names and pins only. Hidden via points (`anchors`, detour-stitch), the "Markierten Wegen folgen" level (`trails`) and a multi-day tour's days/hotels are not in the file. The re-imported plan is routed again without them, so it can take a **different way** than the line in the file. | data lost | Write anchors, trails and days into an `<extensions><onpath:plan>` block (as the backup record does, other apps ignore it) and read it in `planFromShownNow`; a round-trip test in `PlanGpx`. Same for the planner's `exportGpx` and `gpximport.ts` (parity line). |
| 3 | `state/src/main/kotlin/com/onpath/app/ui/routes/RoutesGoSlice.kt:215` | 2 | Gemacht → overview → share → "Plan exportieren": same gap as #2 for the followed plan. The `TourPlan` copy holds anchors and trails, the file does not. | data lost | Same fix as #2, one shared writer. |
| 4 | `state/src/main/kotlin/com/onpath/app/ui/routes/RoutesGoSlice.kt:158-160` | 2 | Gemacht → "Planen" / "Los geht's" on a ridden **day** of a multi-day tour: the stand-in `Tour(-1, …)` is built without the copy's `sourceUuid` and `day`. It is opened as a plain plan, not through `multiDay.followDay`, so `followedDay()` is null and the new recording is not tied to the day. Geplant's day sheet does not tick it off and Gemacht does not say "Tag n von …". | function missing | When `p.day != null` and the trip still exists, open it through the day path (`DayPickSlice.ride`-like, with `followDay`); otherwise carry `planUuid`/`day` into the copy. Test first: "ride a day again from Gemacht → the day is ✓". |
| 5 | `app/src/main/java/com/onpath/app/ui/MapScreen.kt:227` (tap) vs `MapScreen.kt:405-413` + `MapScreen.kt:520-532, 557` (drawn) | 1 | Plan mode with a **shown GPX track**, an open **place card** (tapped POI / search result) or the round-trip suggestions: the offline sign / map-loading label top right is still shown and tappable, but `MapBackgroundWindow` is drawn only inside `PlanBottom`, which returns early for a shown track and is not composed at all for a place card or suggestions. The tap does nothing. The window then appears unasked once the card or track closes. | function missing | Draw `MapBackgroundWindow` (and `LoadAskDialog`) at the `MapScreen` level, as `LongRouteDialog` is, or hide the label while the window cannot show. |
| 6 | `app/src/main/java/com/onpath/app/ui/MapScreen.kt:227` (`vm::toggleOfflineInfo`) vs `MapScreen.kt:573` | 1 | Same states as #5: the "Offline verfügbar ✓" / "Karten fehlen" word toggles `offlineInfo`, but the explanation is shown only in `PlanPanel`. With a track or place card open, the tap does nothing. The text then shows later in the plan sheet. | cosmetic | Same fix as #5, or show the explanation in the track panel / place card too. |
| 7 | `docs/team/items/2026-12-04-planner-pairing-model.md` case 7 vs `web/app/src/recent.ts:36`, `web/app/src/sync.ts:336-345, 416-421` | 3 | The new "Auch aus diesem Browser löschen" checkbox lists planned tours, tracks, favourites, home and recent searches. Plan data also lives in three other places that the list does not name: **Zuletzt drafts and their bin** (`localStorage onpath.recent`), the **recycle bin of saved routes** (IndexedDB key `bin`, whole items incl. plan code and routing), and the **open route's unsaved draft per folder** (`fach:<folder>:draft`). On a shared computer these would stay after a "delete everything". | data lost (privacy: data stays) | Add the three stores to case 7 before HP builds it; the dialog's count should include them. |
| 8 | `web/app/src/sync.ts:39-44, 375` | 3 | The saved-route bin keeps the `folder` each route came from, but Wiederherstellen always puts it back into the **open** folder. With the folder rework this field becomes a hidden state that no longer means anything. | cosmetic | Drop `folder` from `BinnedRoute` in HP's rework (new, not part of the four known cases, but the same area – for HP only). |
| 9 | `state/src/main/kotlin/com/onpath/app/ui/sync/SyncDriver.kt:99` | 4 | My routes → Geplant pulled down during a recording, or while the server asked for quiet: `pull()` returns at once, no line, no `Problems.trace`. The user pulls and nothing happens. Sync is paused for the whole tour, which the user cannot see. | cosmetic | A trace line and a short line in My routes ("Abgleich nach der Tour"). |

## Checked and fine (no gap found)

- Backup / restore (`BackupCodec`, `Backups.restore`): every stored field of a planned route goes out and comes back
  (days, anchors, trails, favourite, pins, the followed plan with its day). `difficulty` is not backed up, which is
  documented on `Tour.difficulty`.
- Sync phone → browser → phone (`RouteItems.planOf`, `planContent`, `DbTourStore`): days, anchors, open ends, trails
  and favourite (item field 9) travel both ways.
- Plan link with days (`openSharedTrip`) and without (`RoutesOpenState.openSharedPlan`): anchors and trails are applied.
- Save, overwrite and Zuletzt drafts (`AppViewModel` `toursStore`, `RecentPlans`): all fields written.
- Navigate's own callbacks (`NavigateScreen.kt:1132-1140`): every window it opens is drawn there or by `MainActivity`
  (settings on the way, update during a tour), apart from the known offline box.
- `DayPickSlice.ride` during a tour returns silently, but the sheet shows "daypick_touring" and the rows take no tap.
- `TourSession.startNavigation` / `checkStart` / `continueNavigation`: every return is traced or opens a box.

## Not checked (suspicions only)

- `MapLoadModal`, `RouteWaitWindow` and `LoadAskDialog` live in `PlanBottom` too (`MapScreen.kt:556-562`). Whether a
  map load or a route actually starts while a track or place card is shown (so its wait window stays hidden) was not
  followed through; if yes, it is #5 again with a hidden wait.
- `slowPlanAsk` is drawn only in `PlanMessageHost` (Plan). Whether a plan run can reach its time limit while the user is
  in Navigate (an edit made in Plan, then "Weiter geht's" before the route is there) was not checked.
- The sync item drops the stops' elevation (`PlanContent.stops`), the line comes from routing, so this looks harmless.
- The planner's `onpath.planShapes` / `onpath.planStats` in localStorage may hold plan-derived data; not read.
