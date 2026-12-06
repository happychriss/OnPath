# Sync: a restart of the mailbox goes unnoticed (bug B)

Found 2026-12-05 night by the random sync days (`SyncRandomStepsFlowTest`, step `MAILBOX_LOST` = the mailbox row and its
items are gone, `MemoryServer.purge`). Captain: not tonight. The three cases stay red on `test/random-steps-2-sync`
(they are not on main: nothing is skipped there). Captain 2026-12-06: open find of class 1 for the owner – how real the trigger is decides whether it is fixed before the release for the closed group.

## Cause
A device notices a lost history only in two ways (`core/.../sync/SyncRound.kt`):
- :78/:83 – a read answers 404 and **this device** claims the mailbox again → `ledger.restart()`.
- :89 – a page's revision is **below** the device's `since` → restart.

The other device sees neither: after the first device claimed anew and uploaded its items again, the new revisions climb
back to (or past) the other's `since`. Its read `since=N` then looks normal; `SyncLedger.apply` (:204) keeps `since` and
`SyncMerge.reconcile` (:89, `r.rev <= e.rev -> Unit`) drops every item whose new revision is not above the old one.

## The three cases (red on test/random-steps-2-sync)
1. `red_afterTheMailboxLostItsHistoryARouteOfThePhoneNeverReachesTheBrowser` – the phone's re-upload ends at revision 3,
   the browser's `since` is 3: it never pulls „Tour 2“.
2. `…ABrowserChangeIsRefusedForEver` – the browser pushes on a base of the old history: 409 every round, for ever.
3. `…AStaleDeleteBeatsAnUnseenEdit` – the browser's delete on an old base revision matches the new history by chance;
   the compare-and-set takes it and an edit the browser never saw is binned.

## When does a mailbox really lose its history today?
- `web/host/src/sync.js` `purgeIdle` (daily, `LIMITS.idleDays: 365`): a mailbox **nobody used for 12 months** is deleted
  with its items. Any read or write by either device updates `seen` (at most daily). For the bug, one device must come
  back after 12 months of total silence, the second one later – and then both had a year without sync.
- Unpair (`DELETE`) does not count: the mailbox answers 410 from then on, both sides see „ended“.
- An operator action on the D1 database (reset, restore of an older backup) – none is planned.

So a tester in the coming weeks hits it only if we reset or restore the sync database. **Rule until fixed: never reset
or restore the sync D1 without unpairing first** (both sides then see 410 and pair anew).

## Proposal (needs the captain's go – it changes the mailbox protocol)
The mailbox gets a generation: `created` (ms of the claim) returned with every read page and claim (`{rev, gen, items}`).
Each device stores the `gen` it read; a different `gen` → `ledger.restart()` (read from 0, every own item dirty again,
which is exactly what the claiming device does today). Format: one extra field in the server's JSON reply – old apps and
old planners ignore it (no behaviour change for them), new clients without a stored `gen` take the first one they see.
Touches: `web/host/src/sync.js` (+ migration: `ALTER TABLE mailbox ADD created`, filled from `seen` for old rows),
`HttpMailbox` + the planner's mailbox client, `SyncRound` (one check next to :89), `SyncFiles` (the stored gen). The red
cases then turn green; seeds 2, 4, 10, 12 go back into the gate list.
