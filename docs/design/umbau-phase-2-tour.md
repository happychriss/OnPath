# The tour between app and recording service

## Idea
A tour has two halves: the app (screens, plan, the user's answers) and the recording service (GPS, the track,
guidance). They talk through files and short commands. Most tour bugs are not a wrong decision but a wrong **order**:
a command before its file, a mode switch before the route, a write after the service already stopped. So the order of
these steps is a requirement of its own, numbered below; tests name these numbers.

The tour's screen logic lives in slices (see `umbau-phase-2.md`); what is bound to Android (the service, GPS, the
database) is reached through small ports.

## Requirements
**Start and start-up**
1. A file handed to the service is written before the command that tells the service to read it (followed route,
   activity switch proposal).
2. Starting: a tour already recording is continued; while an interrupted tour waits for an answer nothing starts; a
   plan with straight legs asks first; then what is followed is set (track, plan or nothing, saved at the start), then
   the recording starts.
3. The app goes to Navigate only once the service reports its first state; if none comes in a short time, the user
   hears that recording did not start (only when no error box shows) and stays in Plan; a newer start cancels the
   older wait.
4. When the app starts, it stays in Plan while the stored plan is routed and the tours are read; with a tour already
   recording it goes straight to Navigate.
5. At start-up the interrupted-tour check blocks new starts until it is done; the question comes only when the service
   reports no state before and after a short wait; the check always ends, also when it fails.
6. A followed line left over with an empty plan is removed at start-up only when no tour is active and nothing records.

**The end of a tour**
7. A finished tour is handled once: the user's delete before "too short" before "saved"; a deleted or short tour's
   result decides which box shows; a saved tour gets its box, then its name and the names of its parts.
8. After the end: the list is read again, the followed line is cleared, the demo ride ends, the app goes to Plan, then
   the plan is cleared the "Neu planen" way.
9. Everything after the end runs as "no tour": no command goes to the stopped service, the camera and the sheet are
   those of a tour's end.
10. The user's delete choice is set before the recording stops, and is used once.
11. The user's ride choice is stored on the tour before the recording stops; a failed write still ends the tour, as
    recorded.
12. "End tour" checks the rides in the background; a result for a tour that no longer records is dropped; a failed
    check asks plainly.
13. When the service stops by itself, its reason shows once, and the app goes back to Plan only from Navigate.
14. Per service state: a new tour clears the follow history; an ended tour ends "recording only"; "track cannot be
    saved" shows once per failure; arrival once per arrival; a new route from the service becomes the followed line.
15. Switching mode: the mode first, then dialogs close and the map follows (Navigate) or shows the plan (Plan); last,
    and only during a tour, the service hears the mode.

**Editing and following during a tour**
16. An edit during a tour: passed and ahead are decided before the route is asked; the tour follows only the newest
    route of the edited plan, and only while the plan is unchanged and the tour still records (the split itself:
    `tour-edit-position.md`).
17. An empty plan, "Neu planen", "No" to "route back" and one point left right here end the guidance, never the
    recording.
18. A new followed line always wins over a late re-route of the old one; files, then state, then the command.
19. Ending the guidance makes pending follow requests stale first, so a slow route result cannot bring it back.
20. Undo / Redo back to a plan followed before in this tour follows that exact route again.
21. The tour keeps a copy of the plan it follows, in the order the plan changed, so "done → plan" brings back that plan.
22. Continue: an edited plan with straight legs asks first; an edited or still routing plan is followed when its
    route is there; then Navigate.
23. The activity check routes nothing before a row is chosen; a new tap, "Keep" and Back stop the running check, and
    its result changes nothing.
24. An activity switch: on the route the service is asked and the app goes to Navigate; following a plan not yet
    reached, the plan is routed again for the new activity and followed; in a free recording the activity changes
    for the app, the tour and the service alike.
25. A switch taken by the service (from the notification) counts as a new start for the route, not as a plan edit.

**Interrupted, short and edited tours**
26. Every answer to "interrupted tour": the notification goes and the question closes first; if the service came back
    meanwhile, the app only goes to Navigate; else Save closes the tour and backs it up, Delete marks it done before it
    goes to the bin.
27. A short recording: the bin result decides the box; Undo restores, backs up and shows the saved box; a failed
    restore says so.
28. A recorded tour gets a name only while it has a date name; the shown box follows the rename.
29. A changed setting is stored before the service is told, and the service is told only during a tour.
30. "No destination ahead" is said only during a tour, together with its question.
31. The answers to the service's questions pass straight through; no app state changes with them.
32. Pause and resume pass straight through; stopping closes "route back" first.
33. The followed line, its route and "is a track" survive a restart, and so does the plan; the passed points, the
    split and the history do not.
34. The phone's rough position is asked for exactly while a tour records, is not paused and has no GPS fix yet.
35. Editing a saved tour's rides closes the sheet, backs up on success, says an error, and shows the tour again.
36. Following a shown track during a tour: the plan leaves the map first (one Undo step, kept under Zuletzt), then the
    track is followed.
