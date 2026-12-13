# Share location – my tour as a link for the family

## Idea
The user sends a link by Signal or WhatsApp; whoever opens it sees on a web page whether they are still on their way,
on the route, how things are going – or at least their last place, in case something happens. No app, no account, no
login on either side.

It is end-to-end locked, like plan sync (`web-sync.md`): the key lives only in the link, after the "#", so it never
reaches a server. The server keeps a small mailbox of locked data it cannot read; one side only writes, the other only
reads, and the box lives for one tour.

Robust first: sharing only reads the recording and never writes anything the recording uses. The track the phone
records anyway is the queue – no second buffer to fill or lose. A failed upload is retried later; it never asks, never
shows an error box, and never slows the recording.

The viewer page is friendly and calm, like the location apps people know – not a navigation app. It states facts, never
a guess why: a dead zone in the mountains is normal and must not frighten.

## Requirements
**Sharing (app)**
1. While a tour records, sharing the location is the first entry of the settings opened from Navigate; it opens
   Android's share sheet at once with one text and the link.
2. Before the first share the app asks once for a name to show (it may stay empty); it can be changed in Settings.
3. The link works at once, also without network; the page says there is no data yet until the phone gets through.
4. While sharing, a small sign in the turn card shows it (a small pill on a tour without a route): full when the last
   upload went through, hollow and paler while waiting for network. A tap offers to share the link again or to stop.
5. Stopping deletes everything on the server at once; the link then says the tour is no longer shared.
6. Ending the tour ends the sharing; the viewer sees the whole way for 12 hours, then it is deleted. A new tour gets a
   new link.
7. A share the server ended (expired) shows as a grey line in the settings until seen – never a window during a tour.
8. Upload trouble shows only as the waiting sign and a line in the problems log.

**Uploads**
9. The phone uploads every couple of minutes while moving, less often while paused, standing or low on battery; start,
   pause, resume, off route, arrival and end go at once.
10. One request carries all new points and the current state together.
11. Without network nothing is lost: retries back off and start again at once when the network returns; after a gap the
    whole way goes up, not a jump.
12. A busy server is waited for as it asks.

**Robust**
13. Sharing only reads the recorded points and never writes what the recording uses; the recording never waits for it.
14. It runs on its own lane, never on the main thread; every failure is caught and reported.
15. It survives a process death: continuing the tour continues the sharing with the same link.
16. No new permission, no wake lock, no Play Services; it runs only while the recording runs.

**The viewer page**
17. A page for the phone screen (works on a desktop too), German or English by the browser: the map with the planned
    route, the way so far and the last place, the name, one status sentence, arrival and distance to go (only when
    following a plan), the phone's battery, and when last heard.
18. The status sentence in order of priority: arrived or tour ended; no report for a while; battery low; somewhat off
    the route; taking a break; later than planned; all okay, on the way; no longer shared; link broken.
19. The last place is always shown with its coordinates as text, can be copied and opened in a maps app.
20. Ages count from the server's clock, so a wrong phone clock does not matter; a place clearly older than the last
    report says its own time.
21. A fixed line says it is no emergency service and gives the emergency number.
22. The page asks the server only when something new can be there – just after the phone's next upload is due, slower
    and slower while there is no contact, nothing while hidden, never after the end.

**Privacy**
23. The server sees only a random box number, locked data, their size and when they came – never where, who or the
    route; it stores no IP and no name.
24. The link can only read; writing needs a token that never leaves the phone, so a viewer cannot fake a position.
25. Link previews never see the key; the page takes it out of the address bar after reading.
26. A box is deleted 12 hours after the tour ended, and in any case 48 hours after the last upload.
