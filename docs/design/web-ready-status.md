# Screen logic the browser planner can take

## Idea
What a tap does in a screen is written once, in the app's shared screen-logic module, and the browser planner runs
that same code instead of a copy. A file can only be shared when it is plain: no Android, no background threads, no
direct clock or file access. Everything that needs the platform is asked through a small port that each side fills in
its own way – the app with its background work, the planner with its own calls on the page.

Logic that today does a little background work is cut in two: a plain state class with all decisions, which the
planner takes as it is, and a thin app-only class around it that adds the background work and keeps the old name, so
nothing in the app changes.

## Requirements
**What may be shared**
1. One list names every screen-logic file the planner may compile as it is; a rule test checks every listed file on
   every gate.
2. A listed file uses only the app's own code, the shared texts, plain Java / Kotlin and the few state helpers the
   planner's stand-in provides – no coroutines, threads, locks, files or direct clock calls.
3. Everything a listed file needs from the shared modules is itself listed or compiled by the planner; a stand-in
   must declare every member the file uses.

**The cut for logic with background work**
4. Such logic is split into a plain state class (listed) and an app-only class that only adds the background work,
   with the old name and constructor, so the app and its flow tests stay unchanged.
5. Background work reaches the state class through two ports: "do this blocking work, then go on with its result"
   and "propose a place name, at most this late".
6. The app keeps the order and the thread of every write exactly as before the cut.
7. The planner drives the same state classes with its own implementation of the ports.

**Not shared**
8. Tour recording, developer tools and phone-only screens stay out of the list.
