# Planner ↔ phone: one simple sync model (owner 2026-12-04)

Decided by the owner on 2026-12-04 (17:16–17:18 UTC), replacing the per-phone folder model of A-017 / web-sync.md §14
where they differ. Planner only; no app release needed.

## The rule
Browser and phone hold the same planned tours (and favourites / home). While paired they sync. **Unpair only stops the
sync – nothing is deleted, nothing is hidden, both sides keep everything visible.**

## Cases (each one a smoke test)
1. Plan without a phone: the tours live in the browser (as today).
2. Pair: everything in the browser goes to the phone (as today, sync.ts adoptNone).
3. Unpair in the browser: sync stops; the browser keeps showing all tours and favourites; planning goes on.
   The message "… bleiben in diesem Browser" is then true.
4. The phone ends the pairing: same as 3, the browser keeps everything.
5. Pair the same phone again after separate work on both sides: the ledgers merge per tour. Must be proven: a tour
   deleted on one side while unpaired does not come back from the other.
6. Pair a different (or reinstalled) phone: a warning first – "In diesem Browser sind N geplante Touren. Sie gehen auch
   auf das neue Handy." [Koppeln] [Abbrechen]. No hidden per-phone folders any more.
7. Shared computer: one explicit way to delete the browser's data (place and wording: owner's choice pending). It
   deletes planned tours, imported tracks, favourites, home and recent searches from this browser only; the phone keeps
   everything. If paired, it unpairs first. If something was not sent yet (offline), it says how many and asks.
8. Offline: changes wait and go with the next sync (as today).

## Migration
Hidden folders of earlier phones in existing browsers are never deleted silently; HP proposes how they surface
(e.g. joined into the browser's list once) before building it.

## Parity
App: unpair already keeps everything on the phone (sync_unpaired_plan). The delete-browser-data action is planner only
(the phone is the home of the data).
