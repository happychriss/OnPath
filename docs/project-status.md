# OnPath – project status and decisions

Current release: see "Where things are" below. Open work: `docs/team/backlog.md`. Core features and their tests:
`docs/core-features.md`. What each release changed: GitHub Releases (`docs/release-notes/` holds only the current
release's notes) and the git history – this file keeps only the current state and the decisions that still apply.

## Where things are
- **Last release:** GitHub Releases. Pre-releases `test-<hash>`
  for the owner's dev app: `docs/team/release-cycle.md`.
- **Current work, who does what:** `docs/team/board.md` and `docs/team/backlog.md`.
- **Go-live (two apps, test and production servers, order):** `docs/team/go-live.md`.
- **Google Play:** app `com.onpath.app`, Play App Signing, upload key only on donald; build and upload: `docs/play-build.md`.
  Every new upload needs a higher versionCode.

## Where we are
- Android app, Kotlin + Compose + MapLibre, fully offline: map cells and routing data load per area from the map
  server (`docs/design/map-cells.md`, `docs/design/map-hosting.md`), offline BRouter routing, recording as a
  foreground service, Plan ⇄ Navigate (`docs/requirements.md` §7), voice guidance (`docs/design/voice-guidance.md`), place
  search (offline index + OnPath's own online search), GPX in / out, plan sync with the browser planner (`docs/design/web-sync.md`),
  backups, in-app updates, UI in English and German (`docs/i18n.md`).
- Browser planner plan.onpath.earth (`web/`, `docs/design/web-planner.md`) compiles the app's shared Kotlin – same
  routes, same plan sheet numbers.
- The owner's own phone is a Pixel 8 (Android 17); the test phone is a Pixel 7 on USB at donald. Releases go out from `main` (`.claude/rules/release.md`); E2E (emulator) and
  the full unit suite run after every push.
- Map pipeline and cell builds: `docs/map-pipeline.md`, `tools/cells/`, `tools/cloud/`, dev loop `tools/dev/`.

## Decisions (still valid – the one place for product rules)
How we work together: `docs/team/owner-preferences.md`.

| Topic | Decision |
| --- | --- |
| Platform | Android first (Kotlin, Compose); iPhone later (`docs/design/multiplatform.md`, core logic free of Android) |
| Licence / repo | Apache-2.0, public repo github.com/happychriss/OnPath |
| Distribution | Google Play closed test: anyone joins in two steps on onpath.earth/try (test group, then confirm and install); free download, purchases later in the app. GitHub Releases ship "OnPath Test" (`com.onpath.app.test`, public test key, own updater, installs next to the Play app) for developers only; not offered to the public (owner 2026-12-12) |
| Website | onpath.earth (repo `happychriss/onpath.earth`, Cloudflare Pages): welcome, help, tester guide, privacy, imprint; contact info@onpath.earth. Planner plan.onpath.earth public (no login), "App holen" only after Share / on shared links |
| App ⇄ planner | Same routes and plans: the planner compiles the app's shared files (`app/web-shared-files.txt`); the app leads, the web follows (`docs/design/web-planner.md`) |
| Map | MapLibre Native 13.7.1, PMTiles, own style from `tools/make_style.py` (one style, `tools/themes/classic.json`) |
| Routing | BRouter (MIT) embedded, offline, rd5 segments; profiles per activity (`.claude/rules/routing.md`) |
| Activities | Exactly six: Bike, Gravelbike, E-bike, MTB, E-MTB, Hike T1–T5 |
| Voice | Android text-to-speech, offline voices, only where we vibrate (`docs/design/voice-guidance.md`) |
| Komoot GPX | Imports correctly; `<trk><type>` preselects the activity, export writes it |
| Offline corridor | Map areas and routing data follow the plan (corridor 10 km hike / 20 km bike – `OfflineCorridor`, at most 30 areas) |
| Search | Offline OSM index + OnPath's own online search, alone everywhere: no search goes to another service (owner 2026-12-27; on the TEST address only so far, production needs his word). It gets the rough position (cells of at least 3 × 3 km on every latitude; the first start says it, no note in the search – owner 2026-12-27). No Google Places. How well a hit fits decides its place, never its source or when it came; places picked once are found again offline (owner 2026-12-25) |
| Google | Never store or draw Google content; link out only (exception: a place the user shared from Google Maps into OnPath – shown with the pin, and kept in "Recent" with a share sign, owner 2026-11-02) |
| Place shared from Google Maps | The map flies there, shows the found-place pin with its name chip ("Name ›", preview line to the route) and opens its menu by itself, once per share; a search hit gets the same pin + chip, its menu opens with a tap on the chip (owner 2026-11-02) |
| Footways without a bicycle tag | Bike / Gravel keep avoiding them; the amber "… m pushing" note is enough (owner 2026-10-30) |
| POIs | From OSM, offline; calm defaults like Komoot |
| Pace | Settings pace (5 levels); during a tour the arrival adapts after ~15 min / 1 km; nothing carried across tours |
| Battery | Slower GPS at rest, never lose a point; no battery % in the summary |
| Map ↔ route colours | Green = good, black = possible, red / dashed = forbidden; difficulty = grey line |
| Gestures | Hold-only in Plan, no quick-tap actions; a held point slides with the finger (F-PLAN-04), the route line is not dragged |
| Re-routing | Only after asking; skip passed stops; show the original route grey |
| Navigate | The followed line and, while the tour follows the plan, the plan's numbered points (passed ones grey); what Plan shows = what Navigate follows |
| Deleting all points in a tour | Guidance ends, recording goes on, Undo restores |
| Messages | `docs/design/ui-style.md`: FRAGE box (blue edge, two verbs) / HINWEIS box (one button; grey, amber ⚠, red ⚠) / ANZEIGE (no box); one box at a time, 12 dp under the top; no dark bar. **Nothing disappears by itself** – everything stays until answered or the situation is gone ("we are a hiking app – it can rain, stress…"); nothing may flash. Exception (owner 2026-11-26): a short info line **without a button** may go after a few seconds; anything with a button stays |
| The owner's words | A UI text the owner picked stays (owner 2026-11-01): a review or polish pass never rewords it – it proposes the change as a question |
| Core features | A field bug first gets a reproducing test, then the fix (`docs/core-features.md`) |
| Public texts | README, pitch, store: factual and calm, like telling a friend or a magazine review – what happens, no slogans, no superlatives, no exclamation marks, no competitor bashing; Komoot only as dated, sourced facts with credit where it is stronger. Everyday usability first; internals are basic requirements. Drafts to the owner before anything goes public |
| Private material | Marketing, the owner's GPX / Komoot data, orders, ideas: private repo `happychriss/onpath.private` – never in a public repo |
| Settings | Topic list, one page per topic; developer tools after 7 taps on the version |
| Vehicle detection | Nothing during the ride; a summary with four choices at End tour; raw points kept |
| Ideas for later | `docs/ideas.md` (new ones from users: Discussions, category "Ideas") |
| Ideas dropped | Sunset warning, emergency screen, battery check at start, weather |

## Environment notes (for cloud / AI sessions)
- No Android emulator in the cloud container (no KVM): rely on unit tests, Paparazzi screenshots, JVM routing tests
  (`tools/routing/jvm-test/run.sh`) and headless-browser map renders; E2E on GitHub (`tools/ci/e2e_github.sh`).
  Setup once: `tools/cloud/session_setup.sh`.
- Reachable: download.openstreetmap.fr, AWS S3 terrain tiles, osmdata.openstreetmap.de, naciscdn.org,
  raw.githubusercontent.com, maven.google.com, Maven Central (sometimes HTTP 429 – retry).
  Not reachable: download.geofabrik.de, overpass-api.de.
- A test APK built in the cloud has no map key (`ONPATH_APP_KEYS` is a GitHub secret): it cannot download map areas;
  the in-app updater only sees GitHub releases.
- Maven Central mirror in a cloud session: only `beforeSettings` repositories in `~/.gradle/init.d` – an
  `allprojects { repositories }` line breaks this project's settings (`tools/cloud/session_setup.sh` does it right).
- A dispatched E2E run (`e2e_github.sh`) cancels the pending push E2E runs of the same ref; `e2e.yml` runs only the
  first class of a comma list – one class per run.

## Lessons
- `tools/ci/gate.sh` runs no androidTest: a change to what a button or a page opens follows
  `docs/team/working-agreement.md` §6.
- Never install a build while a tour records (`adb shell dumpsys activity services com.onpath.app` → RecordingService).
- Content that only lives in a chat is lost at the next restart – results go into the repo as a file.
