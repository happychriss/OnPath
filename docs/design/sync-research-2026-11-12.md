# Sync: the rules proven sync systems agree on

## Idea
Syncing plans between phone and browser is a solved problem; OnPath follows what established sync systems agree on
instead of inventing its own. The core of it: the version a device saw decides, never the clock. A device overwrites
only what it saw; anything else is a conflict, and a conflict keeps both versions. Moving, copying or reading data
again is not an edit and never makes it newer.

OnPath keeps its own simple format and mailbox and applies these rules in the shared sync code, the same on phone and
browser. No sync library is used. How the rules show in OnPath's sync: `web-sync.md`, "Conflicts".

## Requirements
1. The version seen decides, not the clock: a device overwrites only the version it saw; otherwise it is a conflict.
2. A conflict keeps both versions; nothing is deleted silently.
3. An edit beats a delete made without seeing it; a delete applies only to the version the deleter saw.
4. A device reads before it sends, so every waiting change is checked against the newest state.
5. Moving, copying or reading data again is not an edit and never makes it newer.
6. Many sequences are tested automatically, including a device that was offline for days.
