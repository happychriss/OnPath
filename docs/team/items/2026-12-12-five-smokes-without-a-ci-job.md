# Five planner smokes without a CI job (donald 2026-12-12)

The captain decides which one goes into which group of `.github/workflows/web.yml`. Measured on donald, code f60346d94,
one after the other, other work running (load about 8).

| Smoke | Time on donald | Result | Before it can go into CI |
|---|---|---|---|
| `pairphone` | 13–15 s (3 runs) | green, 47 checks | nothing known |
| `lowmem` | 3 s (3 runs) | green, 4 checks | the runner needs the routing file `E5_N50.rd5` |
| `restore` | 28 s (1 run) | red, 3 of 14 checks | the test is out of date, see below |
| `longleg` | not measured | did not start | needs Playwright's Firefox: missing on donald, and web.yml installs only Chromium |
| `keptlegs` | not measured | did not start | the same |

**`restore`:** it answers „Plan speichern?“ with Verwerfen (the default of `test/replaceask.mjs`) but still expects the
replaced plan under Zuletzt. Since 6cac4615c Verwerfen puts it into the recycle bin. Checked by printing the stored list:
both replaced plans are in the bin, so no plan is lost. The test has to look in the bin.

**Seen on the way (planner, not fixed):** a discarded plan keeps its date name („Plan 12 Dec, 23:08“) in the bin, the place
name („Algund → Lana“) does not follow. Likely cause, read in the code only: `renameRecentIf` renames an entry only while it
is under Zuletzt.

**Captain's decision (2026-12-12):** `pairphone` and (once its test looks in the bin) `restore` go into the group `lang`,
`lowmem` into `sheet` (it has the Ruhr data). All three as steps in PR 62. `longleg` and `keptlegs` stay out of CI: Firefox
on the runner costs more than they find today. The bin's date name is a planner bug: the place name follows into the bin
as it does under Zuletzt (donald, own branch, a smoke check first).
