# Phone setup: location, notifications, vibration, voice, battery

## Idea
An older hiker or cyclist sets OnPath up once, understands *why* each thing is needed, and can trust that on the
trail it still works – also after months without use, on any brand of phone, in English or German.

The app works without anything: map, planning, search and My routes need no access at all. Only a tour needs the
phone's help – the location for the track, and, recommended, notifications, a felt vibration, a voice and a battery
setting that does not stop the recording. So OnPath asks in context, one thing at a time, explains first in plain
words and then shows Android's own screen. Every step can be skipped and comes back where it is needed.

The phone, the user or Android can take things away again (Android resets apps unused for months). So OnPath checks
again every time the app comes back, and says calmly, without blame, what happened and how to fix it in one step.

There is one set of steps with three ways in: the first start, before a tour, and Settings → Phone setup. Same steps,
same texts everywhere.

## Requirements
**What is checked**
1. Required for a tour: location access while using the app, precise location, and location switched on in the phone.
2. Recommended: notifications on, a vibration the user felt in a test, spoken directions with an offline voice the
   user heard, battery use not restricted, the steps for phone brands known to close apps in the background, and
   battery saver not turning GPS off with the screen.
3. Optional, in Settings only: switching off Android's reset of unused apps – offered with a clear explanation, never
   pushed.
4. Not asked: background location, battery-exemption dialogs, or anything else the app does not need; only public
   Android means, no Google Play services.
5. A check only shows where it matters (vibration only when vibration is on, a brand page only for that brand, battery
   saver only while it is on).

**How it asks**
6. One decision per page: a step counter, a large sign, two short sentences why, what to do next, one primary button
   and "Later". Text one size bigger than the rest of the app; works at the largest font and with TalkBack.
7. Plain words: "access to your location", "phone settings" – never "permission". Android's own button labels are
   not quoted, except the location choice "while using the app", which is the one thing that matters there.
8. Location asks for precise and approximate together; approximate only leads to the precise-location step.
9. After Android stops asking, the step leads to the app's page in the phone settings with exact steps.
10. Coming back from Android's screen re-reads the phone: a fixed step turns green by itself, no "Done" button.
11. Vibration is checked by a test of the real turn cues and the question "Did you feel it?"; no answer is assumed.
12. Voice: every tap on Test answers on the screen (the sentence, or why not); the step names the phone's speech
    engine and offers to load a voice. When a loaded voice arrives, OnPath says the sample sentence once by itself
    and asks whether it was heard. A tour whose voice cannot speak vibrates the turns.
13. Brand steps are numbered paths in the app, with the brand's settings page opened directly where the phone allows
    it; the website's help is only a small link under them.

**Ways in**
14. First start: the guide opens on the first missing step, with the welcome on its first page; nothing missing → no
    page. The step count never changes under a page.
15. Before a tour: a missing required item opens the guide and the tour starts at its end; missing recommended items
    never block, and "Later" keeps them quiet for a while.
16. Tapping locate without location access opens the location steps.
17. Settings → Phone setup lists every check with its state (✓ / ⚠ / ✗), why it is needed and a fix. Something a tour
    needs is missing → the row moves to the top of Settings and ☰ shows a red "Phone setup" item first.
18. Access taken away by Android after months unused is said calmly at the next tour start, not as a box at app
    open.

**Robust**
19. Without notifications, vibration or voice the tour still runs; the screen and lock screen show each turn.
20. The phone's state is part of the diagnostics report, so testers with other phones can send what their phone says.
