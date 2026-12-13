# Save paths – where a plan or a tour is stored

## Idea
Nothing asks to save, and nothing is lost. My routes has three places, and each has one clear meaning:

- **Planned** changes only when the user saves – never by starting, editing on the way or ending a tour.
- **Done** holds what the user walked or rode: the GPS track and the plan they really followed, with every change on
  the way.
- **Draft** holds only what the user dropped: a plan that left the map unsaved – never the plan of a tour that just
  ended, never a saved route.

The recycle bin is the safety net for everything deleted; Undo brings back the last step. The plan on the map
survives the app being killed.

## Requirements
**Plan leaves the map**
1. Clearing the plan, opening another route or plan link, or following a track replaces the plan at once, without a
   question – also during a tour.
2. A plan that leaves the map unsaved (at least two points) is kept as the draft; the same points never make a second
   entry.
3. There is exactly one draft – the plan worked on last; a new draft sends the one before to the recycle bin. A saved
   route worked on last is shown as that saved route instead.
4. A draft opened and changed updates that same draft: name and date stay, nothing goes to the bin. A changed saved
   route is never overwritten this way – its change becomes the draft.
5. Undo brings the plan back after clearing it or replacing it with a track; after a route or plan link it is in the
   draft.

**Starting a tour**
6. The first start saves a plan never saved under its proposed name, and turns a draft into a saved route; a saved
   route stays exactly as it was saved, also when it was changed before the start.
7. Replanning during a tour never changes the saved route; only the tour's copy of the plan follows. Overwriting the
   route is the user's own step (save plan).
8. During a tour, opening a planned route or a done tour from My routes follows it at once; the recording goes on.

**Done**
9. A recorded tour keeps its track and a copy of the plan it followed, written at the start, after every change on the
   way, and once more at the end. Just recording, or following a GPX track, stores no plan.
10. From a done tour the user can plan or start again with that plan (the saved route when still the same, else the
    copy); a plan made from the track is offered only for a tour without a stored plan.

**Ending a tour**
11. The end and arrival ask about the tour only (save, go on, delete), never about the plan.
12. After the end the app is back at the start as after clearing the plan, but the tour's plan does not become a
    draft – it is with the tour. A deleted tour takes it into the recycle bin. A plan changed after it was followed
    becomes the draft as usual.

**Saving and deleting**
13. A draft can be saved (it becomes a saved route) or deleted (to the bin, no question).
14. Save plan asks for a name; saving over a changed saved route asks first; a draft saved this way replaces the draft.
15. Deleting in My routes goes straight to the recycle bin, no question; the bin keeps items for 30 days.

**Safety and transfer**
16. The plan on the map is stored on every edit and comes back after the app was killed; drafts are stored like tours.
17. Only saved items go to the backup folder, export all and browser sync – never drafts.
18. GPX export: a planned item exports the plan, a recorded tour its track. A GPX import is a track until the user makes
    it a plan.
