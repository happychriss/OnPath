# 250 tours: hard, for phone and browser together – pairing refused above

- **Owner (Chriss, 2026-12-06 09:40 UTC, donald thread, his words):** „ok 250 touren sind hart und gelten für beide zusammen. der browser schickt die fehlermeldung beim koppeln und lehnt die kopplung ab, bis 250 unterschritten ist, die fehlermeldung: Onpath verwaltet bis zu 250 touren für dich, lösche touren vom browser oder vom handy um aufzuräumen?“
- **Rule:** `SyncLimits.MAX_TOURS` = 250 counts the ONE shared list (phone + browser together, after the join). Today the app never checks it (b665df147, 2026-11-06; earlier item `2026-11-07-250-tours-per-phone-in-the-app-owner-202.md`), and the browser joins without asking (`sync.ts` adopt / joinHidden) – both change.
- **Pairing:** the browser counts phone + browser tours before it joins; above 250 it shows his message and does not pair until the sum is ≤ 250.
- **Message (owner's words – keep them; only open points for him):** „Onpath verwaltet bis zu 250 Touren für dich, lösche Touren vom Browser oder vom Handy, um aufzuräumen.“ Open for Chriss: the trailing „?“ in his message (question or statement?), „Onpath“ vs the product name „OnPath“, the English text.
- **Open, not decided by the owner yet:** (1) pairings already over 250 today (e.g. his own browser after the 2026-12-06 join, 371) – refused / frozen / allowed until under; (2) a NEW tour on the phone at 250 (refuse like the browser – follows from „hart, für beide“); (3) the mailbox caps (1000 entries / 4 MiB, tombstones never removed) so that 250 tours with tracks always fit.
- **Evidence:** `tourengrenze-250-pruefung.md` in the project library (donald, 2026-12-06).
- **Parity:** app + planner (count, counter line, refusal texts).
