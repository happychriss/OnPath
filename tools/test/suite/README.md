# Full suite – the browser part (Ablauf 2)

Functional stories as a hiker lives them (docs/team/testing.md, VISION 2026-12-11), run before a release on the owner's
word by `tools/test/full-suite.sh` (donald). Real: the TEST planner, the TEST map server, real clicks. Set: only the rough
place the page gets from the internet address (`/near`), because the laptop is not in the new country.

| File | What |
| --- | --- |
| `suite-config.json` | planner URL, language, the candidate areas (next unbuilt one is taken), the T2 fallback, the times |
| `lib/steps.mjs` | the shared helpers: named steps, `--only`, a picture at red, `waitState`, texts from the strings XML, the hand-over |
| `ablauf2-browser.mjs` | Ablauf 2 (a day tour), browser steps 1–4 and 7 |
| `ablauf4-browser.mjs` | Ablauf 4 (München → Venedig, a multi-day tour), browser steps 1, 2, 4 and 5 (5: a long GPX with a free end made into a trip) |
| `ablauf3-browser.mjs` | Ablauf 3, the browser's part of step 6: the recorded tour's link, GPX out and in again |
| `lib/planner.mjs` | the planner helpers (browser profile, open, calm, planned, red line, GPX export / import, how far two lines lie apart) |
| `report.mjs` | `bericht.md` from every `Ablauf*.json`: one line a step, at red the sentence and the picture |

Output in `--out` (default `build/full-suite`): `waits.jsonl` (every wait: where, how long, its limit – the limits in
`suite-config.json` are the longest measured × 2, at least 15 s), `Ablauf2.json`, `Ablauf2.log`, `Ablauf2-SchrittN.png` (red only),
`ablauf2-profile/` (the browser's own profile – step 7 needs the pairing of step 4; Ablauf 4 has its own), `handoff/`.

## Calls (donald's runner)

```
node tools/test/suite/ablauf2-browser.mjs --steps 1-4 --out <dir>   # waits in step 4 for the phone (handoff below)
… the phone: steps 5–6 …
node tools/test/suite/ablauf2-browser.mjs --steps 7 --out <dir>
node tools/test/suite/ablauf4-browser.mjs --steps 1-2 --out <dir>   # pairs in step 1 (ablauf4-pair / -paired)
… the phone: step 3 …
node tools/test/suite/ablauf4-browser.mjs --steps 4 --out <dir>
node tools/test/suite/report.mjs --out <dir>
node tools/test/suite/ablauf2-browser.mjs --only Ablauf2:Schritt3 --out <dir>   # one red step again (looking, not greening)
```
Exit code 1 when a step was red. A red step ends only Ablauf 2 (the later steps „nicht gelaufen“).

## Hand-over with the phone (`<out>/handoff/*.json`)

| File | Written by | Content | Waited for by |
| --- | --- | --- | --- |
| `ablauf2-t2line.json` | browser, step 3 | `{ line, point }` – the red line at T1 for the T2 path | the phone (the same line) |
| `ablauf2-pair.json` | browser, step 4 | `{ link, check }` – the pairing link (= the QR code) and the check digits | the phone: opens `link`, „Verbinden“ |
| `ablauf2-paired.json` | phone | `{ check }` – the digits the phone shows | browser, step 4 (`minutes.pair`) |
| `ablauf2-day-done.json` | phone, after step 6 | `{ recording }` – the title of the tour's recording | browser, step 7 (`minutes.phoneDay`) |
| `ablauf2-unpaired.json` | browser, step 7 | `{ at }` – Trennen pressed | the phone: saves something new |
| `ablauf2-phone-after-unpair.json` | phone | `{}` – the new thing saved | browser, step 7: nothing may arrive |
| `ablauf4-pair.json` / `ablauf4-paired.json` | browser / phone, Ablauf 4 step 1 | as in Ablauf 2 | each other |
| `ablauf4-tour.json` | browser, Ablauf 4 step 2 | `{ title, days }` – the saved trip | the phone: opens it, Tag 1 |
| `ablauf4-gpx.json` | browser, Ablauf 4 step 5 | `{ title, days }` – the trip from the GPX | the phone: opens every day |
| `ablauf4-days-done.json` | phone, after step 3 | `{ recordings: [titles] }` | browser, Ablauf 4 step 4 (`ablauf4.minutes.phoneDays`) |
| `ablauf3-link.json` | phone, step 6 | `{ link, km, title, gpx? }` – the tour's link, its km on the phone, optionally the path of the phone's GPX export | browser, Ablauf 3 step 6 (`ablauf3.minutes.phoneEvening`) |

Texts are read from `strings/…/values(-de)` and `web/strings/…` by key – a changed wording changes no test. A new
place: one entry in `suite-config.json` (`near`, `start`, `goal`, `offWay`, optional `t2Path`).
