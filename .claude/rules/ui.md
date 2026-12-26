---
paths:
  - "app/src/main/java/com/onpath/app/ui/**"
  - "app/src/main/java/com/onpath/app/domain/**"
  - "core/src/main/kotlin/com/onpath/app/domain/**"
  - "core/src/test/kotlin/com/onpath/app/domain/**"
  - "app/src/test/java/com/onpath/app/ui/**"
  - "core/src/main/kotlin/com/onpath/app/ui/**"
  - "core/src/test/kotlin/com/onpath/app/ui/**"
  - "state/src/**"
  - "state/web-ready.txt"
  - "app/src/test/snapshots/**"
  - "strings/**"
  - "docs/design/ui-style.md"
---
# UI, texts, messages (loads when you touch ui/, strings/ or the screenshots)

| Path | What |
| --- | --- |
| `  ui/` | `AppViewModel` (all UI state, Plan ⇄ Navigate switching), `AppMode` (PLAN / NAVIGATE + mode on start, see `docs/requirements.md` §7), `MapScreen` (map + Plan mode controls), `NavigateScreen` (Navigate: remaining strip, recording chip, arrival check), `SmartScreen` + `RestView` (cycling: dim rest view on black far from the next turn, map paused under it – when it shows, `ScreenPolicy` hike vs bike), `TourActionBar` (the tour's one bottom bar `TourBottomBar` "⏸ Anhalten | ✎ Planen", stopped "▶ Weiter · ■ Tour beenden" + the status card's head `StoppedHead` "⏸ Angehalten seit 14:32" over the full width; a large font puts the arrival under the numbers (`CardFit`, never "…") – owner 2026-11-07: the stop state is Anhalten / Angehalten, never "Pause"; hold lock, owner 2026-11-08: **pale = hold, strong = tap** for every button, Weiter too – one held button opens the bar for 10 s (`domain/tour/UnlockWindow`), ▶ Weiter / Planen lock it at once, Tour beenden white with a neutral grey edge (solid = tap, dashed = hold; owner 2026-12-13), never red), `PlanTopBar` (search pill + round ☰ menu; its rows: F-PLAN-38; Import GPX, Save as copy, Export GPX, Share are in My tours → ⋮), `MapFooter` (scale, attribution, map FABs: compass, eye, Show whole route ⛶ – `WholeRoute` (when it shows, bounds) + `FitPaddingRule` (one padding for every route fit), locate with GPS dot; Plan's undo / redo `UndoPill`: two plain round buttons stacked under the column in a kept slot, only while one can act – owner 2026-11-08 late), `TourBar` (Tour running status + End tour, arrival dialogs), `MapHost` (MapView in Compose; map taps edit only when `canEditMap`), `PlanPanel` (plan sheet in three steps – summary with activity + the pill row ✕ New plan · ⇅ Reverse · ↻ Round trip (label beside the icon, no ⋯; during a tour the first step is "Continue navigation" + "Save route"), profile, Points list; one primary button; route lines by kind: red ERROR, amber WARNING, grey INFO; Save's name dialog + "Discard changes?" in `RouteDialogs`), `RouteBreakdown` (way type / surface bars, difficulty badge), `SettingsScreen` (topic list → one page per topic, `SettingsPage` in `SettingsSummary` – six topics since 2026-11-27: Plan (Pace, Follow marked trails, vibration while planning), Map (+ rows to POIs, Offline maps), Navigation (+ Phone setup row), Backup (`BACKUP`; the old „Sicherung & Browser“ `BACKUP_SYNC` is an alias of it); above the groups the browser's own card `PairTopicCard` (sync sign, one line „Nicht verbunden“ / „Verbunden“) that opens the pairing window „Mit Browser verbinden“ (`PairWindow`, `SettingsPage.SYNC` – its own page: Kamera öffnen first, one short instruction; every pairing path lands there, back closes it when opened from outside; F-PLAN-28, owner 2026-11-28), Privacy, About (version + update in one card, rows Help ↗, Diagnostics ›, Legal & credits ›); older pages stay as sub pages (`parent`, back returns there) or aliases (`landing`) so deep links keep working), `Panels`, `Screens`, `ElevationProfile` (gradient colours), `Theme` (`OnPathColors` message tokens + `OnPathType` type scale 12/14/16/22/30 – no hand-set `fontSize` in ui/, `FontSizeRuleTest`), `Notices` (`vm.say(text, kind, place)` → `NoticeRouting`: a line in My routes / Settings where the user acted, else the red HINWEIS box for errors only; `Busy` = spinner where work was started), `MessageCard` (the one message box: FRAGE / HINWEIS kinds, `Messages.pick` one at a time, `MessagePlacement` – `docs/design/ui-style.md`) |
| `strings/` | User texts EN + DE as Compose Multiplatform resources (small KMP module), `Txt` / `str()` – see `docs/i18n.md`; review round trip `tools/i18n/` |

- **`:state` module** (`state/`, rebuild phase 2, `docs/design/umbau-phase-2.md`): the screens' state as plain JVM Kotlin –
  slices of `AppViewModel` (`NoticeBoard`, `routes/RoutesState`, `routes/RecentPlans`, …) with their ports (`ui/Ports.kt`);
  package names stay `com.onpath.app.ui…`. Compose **runtime** only (`mutableStateOf`), no Compose UI, no `@Composable`;
  imports `:core`, never the other way (`:app` → `:state` → `:core`); the planner does not compile it. Files the planner
  may take as they are: `state/web-ready.txt` (`WebReadyRuleTest`). Tests: `:state:test` (also run by `:app:testDebugUnitTest`).
- **UI style + messages** (owner): see **`docs/design/ui-style.md`** (colours, type scale, buttons, dialogs, message
  system, positions). In short: exactly three kinds – **FRAGE** (box, blue edge, two verb buttons, until answered),
  **HINWEIS** (box with one button – OK or the one way out; grey edge, amber ⚠ attention, red ⚠ error; never goes by
  itself), **ANZEIGE** (no box: a line / card in place while the state holds). Boxes = `MessageCard` (`ui/MessageCard.kt`),
  one at a time (`Messages.pick`, FRAGE first), 12 dp under the top element (`MessagePlacement`). Colours from
  `OnPathColors`, sizes from `OnPathType` only. Dialogs only for decisions that can lose something. **No dark message
  bar**: a result goes where the user acted (`vm.say(text, NoticeKind, NoticePlace)` → `NoticeRouting`). Developer tools
  (Settings → About → Diagnostics) appear after 7 taps on the version in Settings → About (remembered; also in debug builds – testers get those).
- **Place names**: the local one first, the app language's small beside it (`docs/i18n.md` „Place names“). **UI texts EN + DE** (owner, `docs/i18n.md`): every user
  text in `strings/…/composeResources/values[-de]/strings_<area>.xml` (Compose Multiplatform resources), used via
  `str(Res.string.x)` in Compose / `Txt.s(…)` elsewhere – no new hard-coded texts; review sheet round trip
  `tools/i18n/i18n.py export|import`. Diagnostics, Developer tools and the problem log stay English.
- **Activities** (the six, their names and profiles): `.claude/rules/routing.md`.

- **Record only the screen you changed** (owner 2026-11-05):
  `tools/dev/gradle_slot.sh -- ./gradlew :app:recordPaparazziDebug --tests 'com.onpath.app.ui.<Class>'`; the full
  check runs once, in `tools/ci/gate.sh`, before the push.
- Screenshot tests: `./gradlew :app:recordPaparazziDebug` / `verifyPaparazziDebug` (map replaced by a placeholder), images in `app/src/test/snapshots/images/` – the way to check layouts without a device. `gate.sh` runs the check when ui / texts / snapshots changed.
