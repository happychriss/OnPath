# 250 tours: hard, for phone and browser together – pairing refused above

- **Owner (Chriss, 2026-12-06 09:40 UTC, donald thread, his words):** „ok 250 touren sind hart und gelten für beide zusammen. der browser schickt die fehlermeldung beim koppeln und lehnt die kopplung ab, bis 250 unterschritten ist, die fehlermeldung: Onpath verwaltet bis zu 250 touren für dich, lösche touren vom browser oder vom handy um aufzuräumen?“
- **Rule:** `SyncLimits.MAX_TOURS` = 250 counts the ONE shared list (phone + browser together, after the join). Today the app never checks it (b665df147, 2026-11-06; earlier item `2026-11-07-250-tours-per-phone-in-the-app-owner-202.md`), and the browser joins without asking (`sync.ts` adopt / joinHidden) – both change.
- **Pairing:** the browser counts phone + browser tours before it joins; above 250 it shows his message and does not pair until the sum is ≤ 250.
- **Message (Chriss 2026-12-06 09:42, his choice – keep exactly; the number = sum − 250):** „OnPath verwaltet bis zu 250 Touren für dich. Lösche 121 Touren im Browser oder auf dem Handy, um aufzuräumen.“ (example for 371). English text still open (proposal: "OnPath manages up to 250 tours for you. Delete 121 tours in the browser or on the phone to tidy up.").
- **Open, not decided by the owner yet:** (1) pairings already over 250 today (e.g. his own browser after the 2026-12-06 join, 371) – refused / frozen / allowed until under; (2) a NEW tour on the phone at 250 (refuse like the browser – follows from „hart, für beide“); (3) the mailbox caps (1000 entries / 4 MiB, tombstones never removed) so that 250 tours with tracks always fit.
- **Evidence:** `tourengrenze-250-pruefung.md` in the project library (donald, 2026-12-06).
- **Parity:** app + planner (count, counter line, refusal texts).

## 2026-12-06 13:21 UTC – the owner raised the cap to 500 (captain)
„500, hart, für beide“: 500 planned + imported tours for phone and browser together; recorded tracks never count and
are never refused. In this release: `SyncLimits.MAX_TOURS = 500`, the texts take the number as a placeholder, the
mailbox's safety net is 2 000 items / 10 MiB (feat/tour-cap-500, live since 14:40 UTC). Next release: the phone itself
refuses the 501st (donald's proposal with pictures), and what happens to an existing pairing above the cap (the
laptop's flow page: after unpairing the browser still holds every tour and saving stays blocked – the owner decides).
