# Flow map – every state, every button, and where it leads (2026-11-06)

Owner 2026-11-06: "alle Abläufe durchspielen … ob wir noch ähnliche Sackgassen oder unlogische Sachen haben". Read from
the code of main 4a8fab4c (AppViewModel, MapScreen, NavigateScreen, PlanPanel, TourBar, TourActionBar, PlanTopBar,
MapOverlays, MapHost, Panels, RouteDialogs, search/PlaceCard). Unsure findings were probed on the emulator
(`FlowMapProbeE2ETest`, kept off main – each probe passes when the suspected behaviour is there). Data-loss paths are in
`docs/design/save-paths.md` and are only referenced here; the Pixel review of 2026-11-06 (backlog "Pixel review
2026-11-06 – open bugs") likewise.

## Main states

```mermaid
stateDiagram-v2
    [*] --> P0: app start, no tour
    [*] --> NU: app start, unfinished tour
    P0: Plan · empty
    P1: Plan · 1 point
    P2: Plan · 2+ points (route)
    PS: Plan · shown track / place card
    N: Navigate · tour follows a line
    NF: Navigate · free tour (record only)
    TP: Plan during a tour
    TS: Plan during a tour · shown track / place card
    END: End sheet / ride summary / arrival
    SAVE: Save dialog (name / overwrite)
    NU: Navigate · unfinished tour question
    P0 --> P1: hold → Start here
    P0 --> P2: hold → Go here (from my position)
    P1 --> P2: hold
    P2 --> P0: ✕ Neu planen (asks when unsaved)
    P0 --> PS: ☰ My tours → item / search → place
    P2 --> PS: ☰ My tours → item / search → place
    PS --> P2: ✕ / Als Plan übernehmen
    P2 --> N: Los geht's
    PS --> N: Los geht's (track)
    N --> TP: slide → Plan
    NF --> TP: slide → Plan
    TP --> N: ‹ Zur Tour / Android back
    TP --> NF: ✕ Neu planen → Plan leeren
    TP --> TS: ☰ My tours / search
    TS --> N: Tour nachfahren / ‹ / Weiter
    N --> END: unlock → Tour beenden / arrival
    TP --> END: (only in TS) Tour beenden
    END --> N: Weiterfahren / ✕
    END --> SAVE: Tour speichern + plan switch ON
    END --> P0: Tour speichern (switch OFF) / Löschen
    SAVE --> P0: Speichern / Abbrechen
    NU --> N: Continue
    NU --> P0: Delete / Save
```

## State table (what is on screen → where each button leads)

Axes: mode (Plan / Navigate locked / unlocked), plan (empty / 1 / 2+ unsaved / saved / saved + changed / track shown),
tour (none / follows a line / free / paused / lead to start / arrived), open layer (sheet step, ☰, dialog, box, My tours,
search, pin card, activity sheet).

| # | State | Buttons and gestures → result (saved / dropped) |
|---|-------|-------------------------------------------------|
| S1 | Plan · empty · no tour | hold → first-point menu (Start here → S2 / Go here → S3, disabled without GPS fix with the reason); tap → "hold to set a point" line; search → S9; ☰ → My tours (S8) / Settings / Pair; activity button → activity dialog; **no start button in any sheet step** (H1) |
| S2 | Plan · 1 point · no tour | hold → second point (S3); hold the point → point menu (Delete…); Undo; **no start button** (H1) |
| S3 | Plan · 2+ points · no tour | green "Los geht's" (sheet foot / rolled-up row) → straight legs? "Navigate anyway?" → N1; ✕ Neu planen → unsaved: "Plan leeren?" (Save · Verwerfen · Abbrechen) else clears (Undo); ⇅ Umkehren; ↻ Rundtour; hold map → smart insert / append as new goal; hold point → point menu; Undo / Redo; ☰ Save route → Save dialog; ☰ My tours → S8 |
| S4 | Plan · shown track (My tours / import) · no tour | ✕ → back to the plan; "Als Plan übernehmen" → plan replaced, no question (save-paths 8); green "Los geht's · <activity>" → follows the track, recording starts (N1) |
| S5 | Plan · place card (search / pin) · no tour | Hierhin / + Hinzufügen / Start / Ziel / Google / ✕ |
| S6 | Plan · during a tour (TP) | band "‹ Zur Tour" (= Android back) → Navigate (pause kept); ✕ Neu planen → "Plan leeren? Deine Tour läuft weiter" → free tour; plan edits → the tour follows the new plan; rolled-up row and foot have **no** green button; **no Pause / End here** (only in S7) |
| S7 | Plan · during a tour · shown track or place card (TS) | tour card on top: green "Weiter · <activity>" (resumes a pause, back to the OLD guidance), "Pausieren", red "Tour beenden"; track sheet: "Als Plan übernehmen", green "Tour nachfahren" → follows the track, **old plan stays in Plan** (M1); place card: its own primary button (F1 in save-paths.md) |
| S8 | My tours (overlay) | Geplant / Gemacht / Tracks tabs, search; tap planned → no tour: "Plan ersetzen?" when unsaved / during a tour: box "Mit dieser Route weiter · Tour beenden und laden · Abbrechen"; tap done / imported → S4 / S7 (no question); ⋮ → export, copy, delete (bin) |
| S9 | Search (full screen) | result → S5 (pin + card); back → Plan |
| N1 | Navigate · locked · follows a line | slide "» Entsperren" → N2; activity in the status card → activity check sheet; ⚙ navigation settings; eye; whole route; locate; off-route boxes (take / keep / via), far start (lead / just record), mid start (join / lead) |
| N2 | Navigate · unlocked (30 s, a map tap or back locks) | status card: Pause, Tour beenden; bottom: Sperren · blue "Plan" → S6 |
| N3 | Navigate · paused | stays unlocked; "Fortsetzen"; Tour beenden; Plan |
| N4 | Navigate · free tour ("Freie Tour · nur Aufnahme") | as N1/N2 without turn card |
| N5 | Arrival sheet (Navigate only; in Plan it waits) | Tour speichern (switch "… Plan auch speichern" when the plan is unsaved) / Weiterfahren / ✕ / Löschen |
| N6 | End sheet "Tour beenden?" | Tour speichern → (rides found: ride summary) → plan switch ON → Save dialog (plan kept until answered, fixed 894ab407) → "Tour gespeichert" box (Löschen · GPX · Fertig) → S1; Weiterfahren / ✕ → back; **Löschen → tour to the bin and the plan leaves, switch ignored** (H2) |
| N7 | Unfinished tour (after a restart / kill) | Continue · Delete · Save |

16 states (S1–S9, N1–N7) plus 5 dialogs / boxes reached from them (Save, "Plan leeren?", "Plan ersetzen?", tour-load box,
ride summary); 39 transitions written out above (gestures that only move the map not counted).

## Inputs for the common goals (from the code)

| Goal | Inputs | Steps |
|------|--------|-------|
| New plan and go (GPS fix) | **3** | hold → Hierhin → Los geht's (+1 when straight legs ask) |
| Record without a plan | **impossible** (H1) | – |
| Pause / resume (locked Navigate) | **2 / 1** | slide → Pause / Fortsetzen |
| End and save the tour | **3–5** | slide → Tour beenden → Tour speichern (→ Save dialog Speichern when the switch is on) → "Tour gespeichert" Fertig |
| Change the destination on the way | **6** | slide → Plan → hold new spot (appended; the old goal becomes a stop) → hold old goal → Delete → ‹ Zur Tour (M3) |
| Follow a saved (planned) route, no tour | **4–5** | ☰ → My tours → tap → (Plan ersetzen? when unsaved) → Los geht's |
| Follow a done tour during a tour | **7** | see save-paths.md "Flow" (F1–F3 there) |
| Clear the plan on the way and start a new one | **7** | slide → Plan → ✕ → Plan leeren (or Speichern first) → hold → Hierhin → ‹ Zur Tour |

## Findings

### High

| # | Finding | Code | Emulator | Proposal (one sentence to decide) |
|---|---------|------|----------|-----------------------------------|
| H1 | **A tour without a plan cannot be started.** With 0 or 1 plan points there is no start button in any sheet step (`PlanBarRow.shown` and `CompactGo` need 2 points since R5, 2026-11-05) and ☰ has no "Aufnahme starten" (removed 2026-11-02, #15, because "the green button records without a route"). The label "Los geht's · ohne Route" (`PlanStart.RECORD_ONLY`) is unreachable; the comment in `PlanBarRow` still says "one point only records: the rolled-up row / ☰". | `PlanPanel.kt:487`, `:650`; `PlanTopBar.kt:264` | **yes** – 0 and 1 point, every sheet step; ☰ = My tours · Pair · Settings | With an empty or one-point plan the sheet shows the green "▶ Los geht's · ohne Route" again (recording only) – yes / no? |
| H2 | **"Löschen" in the end / arrival sheet also drops the unsaved plan, although the switch "… Plan auch speichern" is ON.** `onDelete` sets the switch off and ends the tour; `RecordingService.finished` clears the plan; no question, Undo only. The switch sits right above, so "delete the tour, keep the plan" is what the sheet suggests. | `MapScreen.kt:227`, `:239`; `AppViewModel.kt` finished collector | **yes** – plan 0 points after, nothing in Planned, no question | "Löschen" with the switch ON saves the plan first (same Save dialog as "Tour speichern") – yes / no? |

### Medium

| # | Finding | Code | Emulator | Proposal |
|---|---------|------|----------|----------|
| M1 | **Two routes after "Tour nachfahren" during a tour.** The followed done tour is drawn blue as the guidance, and the old plan stays in Plan (blue line, numbers, km, "Gespeichert als …") – Plan no longer shows what Navigate follows (owner rule "what Plan shows = what Navigate follows"). One edit of that old plan (or Undo) and "‹ Zur Tour" silently switches the guidance from the track back to the plan. | `AppViewModel.followShown` (:3333), `continueNavigation` (:2880), `PlanGuidance.planReplacesTrack` | **yes** – old plan (2 points) in Plan while the track is followed; after ⇅ + ‹ Zur Tour the track is no longer followed | Following a done tour during a tour asks once "Plan durch diese Tour ersetzen?" (Ersetzen = the track becomes the plan via TrackToPlan, like "Als Plan übernehmen") – yes / no? |
| M2 | **Pause / End only sometimes in Plan.** During a tour the plan sheet has no Pause / End (R1: "‹ Zur Tour" leads back), but over a shown track or a place card a tour card with Weiter / Pausieren / red Tour beenden appears (the 14:37 screen). Same tour, two different control sets in Plan. | `MapScreen.kt:348` | no (code is clear) | Take F1 of save-paths.md for both: during a tour Plan never shows tour buttons, only the status line – yes / no? |
| M3 | **Changing the destination on the way = 6 inputs**, and a hold on the open map appends a new goal: the old goal silently becomes a stop that must be deleted by hand. | `MapHost.kt:233` `addPoint`, `PlanEdits` | no | The hold menu during a tour gets "Neues Ziel" (replaces the goal) beside "Als Stopp" – yes / no? |
| M4 | **"‹ Zur Tour" and "Weiter" do different things to a pause.** The band's ← (and Android back) goes to Navigate and keeps the pause; the tour card's green "Weiter" (S7) and the rolled-up `goClick` resume it. | `PlanTopBar onBackToTour` → `continueNavigation`; `TourBar.kt:326`; `PlanPanel.kt:636` | no | Back to the tour never changes the pause (Navigate shows "Fortsetzen" anyway) – yes / no? |

### Small

| # | Finding | Code | Emulator | Proposal |
|---|---------|------|----------|----------|
| K1 | The activity button opens two different things: without a tour the activity dialog (all six + T level), during a tour the check-and-switch sheet (Hike only with the remembered T, Pixel review). | `MapScreen.kt:163` | no | One sheet for both, with T1–T5 during a tour too – yes / no? |
| K2 | `TourStatusRow` (one-row status + red "Beenden") is no longer used anywhere. | `TourBar.kt:368` | – | Delete it (tidy, no owner decision). |
| K3 | `RouteMenuState.startRecording` is computed but no menu item reads it (left over from the removed ☰ item). | `RouteRules.kt:73` | – | Delete with H1's decision. |

Referenced, not repeated: save-paths.md 1 (fixed 894ab407), 2, 6, 8, 12 and the follow-a-done-tour flow (F1–F3); the
Pixel review's "PLAN ÄNDERN" without a plan, "Geänderten Plan" for a new plan, the second "Tour gespeichert" box, the
past arrival time, the triangle over the activity sheet, the pin card text and size.

## How the probes ran

`app/src/androidTest/java/com/onpath/app/e2e/FlowMapProbeE2ETest.kt` on the donald emulator via
`FLOWS=com.onpath.app.e2e.FlowMapProbeE2ETest tools/dev/device.sh emulator -- tools/ci/release_rundgang.sh`: `probeNoWayToRecordWithoutARoute` (H1),
`probeDeleteTourDropsTheUnsavedPlanDespiteTheSwitch` (H2), `probeTrackFollowKeepsOldPlanAndAnEditTakesOver` (M1). Not on
main: a probe asserts the faulty behaviour and would turn red once it is fixed – each finding's fix gets a real test.
