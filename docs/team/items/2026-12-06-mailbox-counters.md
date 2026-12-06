# [laptop, before the public start] Sync host: mailbox use counted on every request – keep the counters in the mailbox row

- **What:** every GET and every PUT of `/sync/v1/<mailbox>` runs `SELECT COUNT(*), SUM(length(blob)) FROM item WHERE
  mailbox = ?` (`web/host/src/sync.js:140` for the use hint, `:158` for the 507 check). D1 counts every row of the
  mailbox as read.
- **Numbers (measurement 2026-12-06, `tourengrenze-500-messung.md` in the project files):**
  - a mailbox with 1 000 items costs 1 000 rows read per request; with the new limit of 2 000 items, twice that;
  - a browser tab open 8 h (a GET a minute) ≈ 480 000 rows a day, ~10 % of the D1 free plan's 5 M a day, for one user;
  - a first upload of 500 tours ≈ 500 PUTs × up to 500 rows ≈ 125 000 rows.
- **Fix:** keep `items` and `bytes` in the `mailbox` row:
  - on each PUT, change both in the same statement batch as the item (new / replaced / its size);
  - on DELETE, set them to 0;
  - a migration fills them once from the items.
  - Then GET and PUT read 1 row for the use instead of N. Host tests: counters match a recount after PUT / replace /
    409 / 413 / 507 / unpair; the migration on a filled table.
- **Why not now (captain 2026-12-06):** a migration of the sync D1 under time pressure is the bigger risk; with few
  testers the rows read are harmless. Needed before many users.
- **Parity:** host only, no app or planner change.
- **Context:** the owner set the tour cap to 500 for phone and browser (2026-12-06); the mailbox limits go to 2 000
  items / 10 MiB with feat/tour-cap-500.
