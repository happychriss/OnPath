# Flows between Plan and Navigate

## Idea
The app is built for a hiker or rider who is not technical: someone who does not know "mode", "sheet", "track" or
"GPX", does not like reading, holds the phone with a glove or one hand in the sun, and presses Back under stress.
Every state must therefore have a visible way on and a visible way back, every button must say what it does, and
nothing may change silently – the user always notices that an action worked.

There are two screens: **Plan** (make or change the plan) and **Navigate** (follow it and record). The tour and the
plan are two things: the tour is what was walked and recorded, the plan is what is followed. Ending, saving or
deleting a tour never takes the plan away, and replacing the plan never stops the recording. What Plan shows is what
Navigate follows.

Saving rules (what is kept, drafts, the recycle bin) live in `save-paths.md`; editing the plan during a tour lives in
`tour-edit-position.md`; the colour of a button by what it does lives in `ui-style.md`.

## Requirements
**Ways in and out**
1. Every state has a visible way back; nothing important hides behind a gesture without a visible word saying it is
   there (the Navigate slide shows what is behind it).
2. Plan and go takes three inputs with a GPS fix: hold the map, choose "go here", start.
3. A recording without a plan starts from ☰ and only while no tour runs.
4. Pause, continue and end the tour are in Navigate only; Plan during a tour has no tour buttons, only one way back to
   the guidance at the bottom, which also resumes a pause.
5. Android Back in Navigate while a tour records never leaves the app: it closes what is open first, then does
   nothing.
6. During a tour, following another route or a done tour replaces the plan at once; the tour then follows only that
   line, and Undo brings the old plan back.

**Plan and tour stay apart**
7. Ending a tour (save or delete) leaves the plan on the map.
8. Nothing asks to save; a plan that leaves the map unsaved is kept as described in `save-paths.md`.
9. While the user changes the plan during a tour, the guidance is quiet (no voice, turn vibration or off-route
   question); the recording goes on.

**Camera**
10. With a plan, Plan shows the whole plan – at the app start, back in the app after a while, when coming from
    Navigate and at the end of a tour; without a plan it shows the own position. A finger on the map or a shown track
    keeps the map where it is.
11. Taking the phone out of the pocket in Navigate shows the own position again.

**Words**
12. No technical words in the app's texts for the user; a tap where a hold is needed says "hold"; a button that cannot
    be used says why.
