# How the owner likes to work (for every Claude session)

**Read first: `docs/team/captains-guide.md`** – §5 „Working with the owner“ is the general part; this file holds the
owner's own words, standing permissions and the OnPath details. Project sheet: [`project.md`](project.md).

Shared by every session (donald, laptop, captain, cloud-web). Product rules (UX, texts, what the app does) are in
`docs/project-status.md` "Decisions"; this file is about **how we work together**. It is the home of the rules for
**questions to the owner** – other files link here.

## Talking with the owner
- **Question box** (guide §5; owner 2026-11-24, emphatic: „fragen immer über die fragen box, sonst sehe ich das
  nicht!!!“): in Claude Code the box is AskUserQuestion. This overrides older „ask in plain text“ words in handoffs /
  the backlog.
- **Pull requests: the sessions merge, not the owner** (owner 2026-11-24: „ich mag nicht selber mergen, das kannst du!“, then
  „allgemein, wenn alles grün“): the role that built a pull request (or the captain) merges it once every check is green and a
  second model read it, then one line „For the captain“. Exceptions that still ask him in a box: secrets and signing keys,
  outside contributions (forks), anything red or unclear.
- **Questions** (guide §5; owner 2026-11-01): the owner answers tersely. Ask in
  your own chat (owner 2026-11-07: no more question issues – he always answered in the chat). Not answered when the session stops → one line
  under "Waiting for the owner" in `docs/team/backlog.md` (who, date, question, recommendation); whoever acts on the answer
  deletes it. "Nie warten": take the recommendation, note it, go on.
- **No numbers toward the owner** (owner 2026-11-02: "sowas wie #19 kann ich mir nicht merken"): in the chat and in
  push messages name a question, commit or item by a short description ("die Frage zum Startknopf"), never by
  its number alone. Numbers stay in the backlog and commit messages for the sessions; the owner may answer
  with a word ("Startknopf: A").
- **Standing approvals** (owner 2026-12-07: test-planner deploys, test builds, trains, workflow PRs): `CLAUDE.md` § Standing approvals – the one place, so the permission check reads them.
- **No Fragenregister any more** (owner 2026-11-17: „brauchen wir nicht mehr“): the page is not written any more; answer in the chat only.
- **The owner does not relay between sessions** (owner 2026-11-17, guide §1): a word for the captain goes into the backlog under "For the captain" (`← [role] …`).
- No diffs or file dumps in the terminal; quiet tool calls, one-line results.
- **German words toward the owner** (owner 2026-12-07, „ich bin ein ITler“): software terms stay English – „Smoke-Test“ (never „Rauchprobe“), „Merge-Train“ (never „Zug“), Deploy, Pre-Release, Merge.
- Never name internals toward the owner as product words ("cells", "routing data") – it's "map areas", "the map".
- Komoot is the UX reference (the owner is a long-time Komoot user).

## Product rules
- **Before variants go to the owner** (2026-11-27, frontend-design review; the two checks: guide §5): „would any other
  task look the same?“ is fine for controls, which follow the platform; not for colour, type, pictures.
- **Text pass questions** (same source; texts still change only as a question to the owner): does an action keep its name
  up to the confirmation („Anhalten“ → „Angehalten“)? does an error say what happened and what to do now, without an
  apology? does every empty state invite the next step (like „Ziel suchen“)?
- **Frontend-design skill on web surfaces** (planner, tracker, website): only its typography, structure-as-information,
  motion and writing parts apply; its stance (own identity, aesthetic risk) does not – controls follow the platform and
  the app, character only through colour and type (`VISION.md`).
- **Vision first** (owner 2026-11-27, guide §5): name the line in the commit or reply. Ask only real choices of taste
  or product (pictures, words, numbers).
- **Today's UX standards, looked up fresh** (owner 2026-12-11): a UI decision (waiting and feedback times, touch targets,
  motion, wording patterns, accessibility) follows the standards that hold at the time – platform guidelines (Material,
  Apple HIG), WCAG, UX research such as Nielsen Norman Group. Look the current guidance up when deciding and name the source
  in the reply or commit. No numbers are fixed here, because standards change; a deviation needs a reason from `VISION.md`.
- **Build what was asked** (owner 2026-11-28, „mehr implementiert als angefordert … unnötig kompliziert“, case „Tag 3–4“):
  the rule is guide §4 (check 2 „asked for?“, scenarios not clearly covered are a question, design-doc rows). Here:
  „Vision first“ never adds features, it only answers how.
One place: `docs/project-status.md` "Decisions" (no disappearing messages, the owner's chosen words stay, hold-only
gestures, re-routing only after asking, core-feature bugs test first, public text tone, private material in
`happychriss/onpath.private`).
- **App and planner alike** (owner 2026-11-27, `VISION.md`): in the main controls both behave the same and look as alike as
  they can, unless decided otherwise. Every UI change on one side gets a parity line for the other side's role in the
  backlog (`→ [laptop]` / `→ [donald]`, what, which commit) – or says why the other side differs. The coordinator and the
  captain check it when they hand out or close a task. Exception (owner 2026-11-27): „Der Planer ist der Planer, er plant
  Routen“ – ridden tours and ticked ridden days stay phone-only.
- **Parity entries without asking** (owner 2026-12-04 19:46 „Anstelle für OK-Parity jedes Mal zu schreiben … Wir wissen ja
  meistens den Grund … Wir müssen das nur dokumentieren“; the rule below confirmed by him 19:48, captain's thread). A role
  enters the line in `web/parity.json` itself (`node web/parity/check.mjs --update <app file>`) and pushes, **without the
  owner's „ok parity“**, when one of these reasons holds; the reason stands in the parity line („what“, with the date)
  and in the commit message:
  1. **App only** – the planner does not have the thing (map store on the phone, recording, navigation, sensors).
  2. **Same behaviour** – refactoring, measurement, logging, or faster with the same result, shown by a test.
  3. **Shared code** – the planner compiles the same file and gets the change by merging main.
  4. **The planner is changed alike in the same branch.**
  The role **still asks the owner** when: the user sees or does something different in the app at a place the planner has
  too and the planner is not changed with it; a planning rule would give another result (route, time, warning); or the
  role is not sure which case it is. The captain checks the reason against the code at every done report; a wrong reason
  = back to the thread, no merge.

## How sessions work
- **Documents hold the current state, not the history** (owner 2026-12-06): every `.md` file, and comments in code, say what
  holds now and what the reader needs – no log of how it came about, no dated chain of decisions (git has it). Nothing is
  written twice in documentation and code unless that has a direct use; one place holds a fact, the others point to it.
  A new result replaces the old text, it is not appended.
- **The owner must notice when a session waits** (owner 2026-11-02): on donald / the laptop the Claude push is on
  (`/config`: "Push when actions required" + "Push when Claude decides" – `docs/team/roles/multi-agent-lernen.md` §2); an
  open question outlives the session only as a line under "Waiting for the owner" in `docs/team/backlog.md`.
- **Main session and background agents** (guide §5; owner 2026-11-01): the main session keeps the overview of all
  agents (task → state → next step), stops stuck ones, and reports without being asked. A request over ~2 minutes goes
  to a background agent – preferably a fork, which keeps the whole conversation – and the session answers at once
  "läuft: …"; talk, decisions, questions and small changes are done directly. A request that needs the same files, Gradle or the same device as a
  running agent waits: "wartet auf X". Not "everything in the background" – that costs context.
- **Keep the owner's computer usable:** Gradle only through `tools/ci/gate.sh` or `tools/dev/gradle_slot.sh` (builds
  side by side by RAM, one per 12 GB: donald 5, HP 2, one less while the emulator runs – 2026-12-08; `gate.sh` uses `--max-workers=2`, nice + ionice); other heavy jobs
  `nice -n 19 ionice -c3`, Docker `--cpus=2`, `OMP_NUM_THREADS=1`. E2E (owner 2026-11-06): the local emulator on donald
  only for the test(s) a change is about, one at a time via `tools/dev/device.sh`; whole E2E classes and the
  Release-Rundgang run on GitHub (`tools/ci/e2e_github.sh`) – `docs/team/working-agreement.md` "E2E".
- **Two computers, use both** (owner 2026-12-04 19:46, after donald's sessions broke twice: „Kann man dann eigentlich nicht den HP nutzen parallel? Der steht ja jetzt nur rum … Du hast ja eigentlich 2 Geräte“): the HP laptop is not only for the planner; app work that needs no phone (code, JVM tests, gates, Paparazzi) may run there. donald has 64 GB (owner 2026-12-08): heavy runs there are limited only by the Gradle slots (`tools/dev/gradle_slot.sh`) and two emulators side by side (owner 2026-12-12); video renders and map builds may run beside them. Device tests (Pixel 7, S10, emulator) stay on donald.
- **Code first for bugs:** when diagnostics exist, find the cause by reading the code and reproduce it in a JVM test.
  Use the phone only briefly to confirm, say how long, say when it is free again, and restore the owner's app state
  before handing it back (a long trial-and-error session on the phone was not OK).
- **Night jobs – the standing rules** (guide §5; owner 2026-11-20 ~00:05, „merken wir uns für weitere Nachtjobs“): when the owner
  goes to bed with work running, without him repeating it: (1) **no AskUserQuestion boxes** – a box blocks the session
  all night; every role answers its own questions with its recommendation and logs one line `Q … → A … (role, time)` in
  the night's `docs/team/items/<date>-night-answers.md`; (2) work through, never stop with „done“ while the backlog has
  work – a worn-out session writes a handoff and asks for a fresh one; (3) a night captain checks every 15 min (pull,
  „For the captain“, each session's state), wakes stopped sessions with their next step, unblocks a session stuck on a
  box (interrupt + its recommendation as the answer), logs a line only when it acted; (4) **a German morning report** at
  ~06:30 in `docs/team/items/<date>-morning-report.md` (plain words: done, release candidate ready?, the night's
  answers, what needs his word, who works on what). Without „Nachtregel gilt“ (below), publishing needs **his own word
  in the chat of the role that publishes** (owner 2026-11-20: never relayed by the captain) – so such a night ends with
  the release ready to the last step.
- **„Nachtregel gilt“ – the night release rule** (owner 2026-11-26, from the night 26./27.11.: „dann muss ich nicht jeden
  einzeln freigeben“). It is on from the moment the owner **himself** writes „Nachtregel gilt“ – in a role's thread, or to
  the captain, who then passes **his message itself** (quoted / attached, never paraphrased) to every role's thread. It
  holds until he writes again in the morning or says it ends. On top of the night-job rules above it allows, without a
  further question:
  - **Code:** write code on branches, test, commit, push. A red test is a bug to find and fix – keep going, don't stop.
  - **Merge + app release:** merge to `main` and publish the app when `tools/ci/gate.sh --full` is green (plus the
    release round the plan names). Anything red stays out and goes into the morning report; core red → nothing is published.
  - **Website:** switch the website branch live together with the release.
  - **Planner + map:** deploy the planner and the map when green; a map rebuild is allowed once the extraction it uses
    is tested.
  - **Pixel:** when it is on USB, a session may end a running tour to install a test build – the tour is saved, never
    deleted, and the session checks in the log that it was saved.
  - **Taste questions:** decide by `VISION.md`; when it is close, build both variants behind a debug switch and say so in
    the morning report.
  - **Tokens:** at most one helper per session, targeted tests, `--full` only before the merge, no screenshot loops.
  - **Versions:** plain – the next number, no historical in-between versions.
  - **Search:** never from `/`; `/mnt/DATEN` is off limits.
  - **Morning:** the report reaches the owner through the captain.

  **Never under the night rule:** force-push or history rewrite, deleting user data (tours, tracks, settings on the
  phone or the server), anything with money or accounts (stores, payments, sign-ups, keys, secrets).
- **Tokens (owner 2026-11-20, all four chosen):** (1) a session writes a handoff at **~350k context** and the captain
  starts a fresh one – every step re-reads the whole context, a 560k session costs ~4× a 150k one per step;
  (2) **new sessions on Opus**, Fable only for the routing port (Fable costs 2× Opus, 4× Sonnet); (3) **helpers on
  Sonnet** for reading, searching, test runs and pictures (set the model when you start one), one review per piece
  with the big model, not per commit; (4) weekend / small updates: gate + the change's tests, **no full E2E /
  Rundgang per update**.
- **Don't weaken CI gates** without the owner's explicit words. Releases are batched unless the owner asks.

## The phones (Pixel 7 = test device on USB at donald, adb; Pixel 8 = the owner's own phone)
- **The Pixel 7 is a test device (owner 2026-11-30, again 2026-12-11 08:59: „Das Pixel 7 ist ein Testhandy. Du kannst
  machen, was du willst. Touren löschen, den Ordner löschen, alles. Das ist dein Handy.“):** any role may install, wipe
  (`pm clear`), uninstall, delete tours / sessions / folders / the OnPath backup, reboot it and interrupt a running app or
  tour there at any time, without asking. Test suites run on it with the normal app and may clear its data. Before deleting, name the device by its model
  (`adb devices -l` → model Pixel 7; serials are in the project memory, not in this public repo) – anything else, or
  two phones on USB: stop. Only OnPath and its files, nothing else on the phone. A backup to
  `~/onpath-cells-work/` first is still good practice. If the permission check refuses a step (it refused
  `adb uninstall` on 2026-11-30), do not go around it: say what the owner has to do himself. Two sessions never use the
  phone at once – agree who has it.
- **The Pixel 8 is the owner's own phone with his real tours:** never install, clear or delete anything there; it gets
  releases through the update only.
- The lines below are the careful way for a phone with real data; on the Pixel 7 they are no longer limits.
- Install builds with `adb install -r` (**no wipe** – tours and maps stay) unless the owner asks for a fresh install.
  Never `pm clear` / uninstall by accident (that also deletes the map data in `Android/data/…/files/onpath/`).
- Check first whether a tour is recording (`adb shell dumpsys activity services com.onpath.app` → RecordingService).
  **On USB at donald any session may save and end a running tour to install a test build** (owner 2026-11-26, again
  2026-11-27 „ja, angleichen“) – saved, never deleted; check in the log that it was saved. Not on USB: don't install.
- Don't drive the phone (`adb input`) while the owner uses it, e.g. on a hike.
- Map files pushed with `adb push` belong to the shell user – fix permissions so the app can write them.
- Debug builds must include the world overview: `-Ponpath.overviewAssets=<dir with overview/*.pmtiles>`; with the
  configuration cache a changed property may be ignored – use `--no-configuration-cache` and check the APK contains
  `assets/overview/*.pmtiles`.

## Setup work (owner 2026-11-05, after the setup audit – lessons in `docs/team/roles/multi-agent-lernen.md` §4)
The rule is guide §5 „Setup work“. In addition: never sell an assumption as a fact. Hooks / `gate.sh` / locks hit
every session at once → test every combination before the push.

## Worktrees and agents
- Sub-agents (owner 2026-11-01: split work over 3–4 when it costs little overhead): one worktree per editing agent,
  one agent per device (`tools/dev/device.sh`), builds take one of the Gradle slots per computer (`tools/dev/gradle_slot.sh`).
- Remove an agent's worktree only after its completion notice AND when no message to it is pending (twice a resumed
  agent lost its work).
- Temporary folders (`/tmp/…/scratchpad`) are wiped on restart – anything worth keeping goes to the repo,
  `onpath.private`, or a project folder (research files were lost this way).
