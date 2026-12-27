# Plan sync phone ⇄ browser

## Idea
Phone and browser are paired once, like a messenger's web version: the browser shows a QR code, the app scans it.
From then on the saved tours, the favourite places and Zuhause sync both ways by themselves – no account, no login,
no e-mail. The pairing code holds a secret that never reaches a server; every item is encrypted on the device and
passes through a small mailbox on the planner's host. The server stores locked data only: it cannot read a plan, a
name or a place, and cannot change one unnoticed.

The format of a synced plan is the plan link's own format, so a link, a QR code and the sync share one plan format.
The shared sync code is the same Kotlin on phone and browser, so both sides decide everything the same way.

Nothing the user kept is ever lost by sync. Conflicts follow the rules proven sync systems agree on,
instead of rules of our own: the version a device saw decides, never the clock; a device overwrites only what it saw,
and a conflict keeps both versions. OnPath keeps its own simple format and mailbox and applies these rules in the
shared sync code, the same on phone and browser; no sync library is used.
A phone that was offline for days syncs when it is back.

## Requirements
**Pairing**
1. Pairing is one QR code from the browser, scanned by the app (or the pairing link opened on the phone); both screens
   show the same short check number so the user sees the phone scanned this browser.
2. The secret in the pairing code never goes to a server; the browser takes it out of the address at once and says to
   keep the code to oneself.
3. A second browser pairs by itself and is led by the phone into the phone's one mailbox; every holder of the code
   shares the same tours.
4. Pairing a different (or reinstalled) phone first says how many tours this browser holds and that they go to the
   new phone too.
5. Unpair, on either side, only stops the sync: nothing is deleted, both sides keep everything visible.
6. Unpair in the browser offers one checkbox, off by default, to also delete the tours, tracks and kept places from
   this browser (for a shared computer); things not sent yet are named first.
7. Too many new pairings from one network on one day are refused with a plain sentence.

**What syncs**
8. Saved plans, imported GPX tracks, the star on a tour, favourite places and Zuhause sync; recorded tours stay on the
   phone.
9. Multi-day plans sync with their days (`multi-day-tours.md`).
10. A plan synced from another device carries who routed it with which routing (`routing-fingerprint.md`); these
    fields are never content.

**Privacy and safety**
11. The server sees only a random mailbox id, a hash of its token, encrypted items, their sizes, revisions and times
    of use – no points, names, device names or places.
12. An item cannot be read, changed or moved to another item or mailbox without the key.
13. The secret, the plans and the sync state live only in the device's own storage.
14. A mailbox is deleted at once on unpairing and after a year without use.

**Conflicts**
15. A change made without seeing a newer version from the other side is a conflict: the version already in the
    mailbox keeps the tour, the other stays as "… (copy)"; every device makes the same copy, never twice.
16. A delete applies only to the version it saw; an edit the deleter never saw stays.
17. Moving tours or reading the mailbox again never makes them newer; a device's clock never wins anything.
    A tour that is new on one side gets the other side's date, never the moment it arrived: the phone dates it by its last
    change in the browser, the browser by its date on the phone. So a first pairing, which brings many tours at once, keeps
    the order of Meine Touren on both sides. A date in the future becomes now.
    Tours that came before 2026-12-27 were dated by their arrival; the phone corrects them once, only where its ledger
    surely knows the browser's date, and nothing is sent.
18. A star never makes a copy: a star meets a newer edit and both are kept.
19. The same place kept on two devices is one place; when two devices set a new Zuhause at once, the first stays
    Zuhause and the other stays as a favourite.
20. A tour deleted from outside goes to the phone's or the browser's recycle bin, never gone for good. The phone reports as
    deleted only what its user deleted; a tour that is merely missing there comes back from the browser.
    Every way a synced tour (saved route, imported track) leaves the phone goes through the recycle bin: Delete in My routes, the
    overview and the day list → bin; the bin's "Delete now" and its 30 days → the row goes with its delete note
    (`TourSchema.NOTE_DELETED`). Rows removed without the bin are never synced ones: a draft replaced by its saved route, a
    start dropped while it waited for maps. A new way to delete a synced tour takes the bin too.
21. A reinstalled phone that brings back its own tours never gets them twice.
    The conflict rules are tested automatically over many sequences, including a device that was offline for days.

**A sync round**
22. A round always reads before it sends.
23. Phone → browser comes by itself: the browser reads at load, when the tab comes back, when it goes online, and
    regularly while it is open.
24. Browser → phone goes with Save – and once right after pairing, everything waiting goes up without a click.
    Kept places go with the next round, not only with Save.
25. Right after pairing both sides sync quickly for a short while, until the tours have arrived.
26. The phone syncs while the app is open, never in the background. During a tour it syncs only while
    Meine Touren or Browser sync is open (at once, then every 15 s), on ⟳ / pull and after a change on the phone: the
    browser's tours come in, only a change of the tour being followed (and kept places) waits for the tour's end; the
    recording is never touched (owner 2026-12-13).
27. Both sides pace their writes so that a household on one internet address never hits the server's limit; a busy
    server is retried quietly, later and later, with no red line.
28. Offline, changes wait and go with the next round; nothing is lost.
29. A blocked or unreadable store of kept places is never sent (it would delete the other side's places).

**Limits**
30. At most 500 tours (saved plans and imported tracks) for phone and browser together; a new tour beyond is refused
    before anything is stored, changes and deletes always work. A warning comes before the limit.
31. The pairing is refused when the browser's and the phone's tours together are over the limit.
32. A full mailbox keeps everything unsaved and says so in amber.

**What the browser shows**
33. Save is the one button: not paired it saves in this browser, paired it saves and sends. It shows whether
    anything is waiting, all saved, or a problem (amber).
34. Save asks nothing: the open saved tour is overwritten under its name, else a new tour under the app's name
    proposal; "Save as" makes a new tour.
35. The phone button shows the phone's state – its name, a dot, when it last synced – and says whether the waiting
    tours reach the phone in about a minute, next time OnPath opens, or are all there.
36. My routes is one plain list; each row says whether the tour lies in this browser, on the phone or both, and
    shows bold what is changed and not yet saved.
37. Tours planned before any phone was paired belong to the next phone paired.
38. Closing the tab or reloading never loses anything unsaved.
