# Screen state in slices (`:state`)

## Idea
What the screens show and what the user's taps do lives in small plain-Kotlin **slices**, one per area (plan editing,
saving, My routes, search, settings, the tour …), in a module of its own between the rules and the Android app. The
compiler guards the border: the rules cannot see screen state, and a slice cannot see Android or screen drawing. So
screen logic is tested on the computer in seconds, and the view model only wires slices together.

The browser planner takes the slices that wait for nothing as they are. Then the app and the planner decide the same
way from the same code, instead of two hand-kept copies.

Which module may import which, and where the slices live: `.claude/rules/ui.md` (`:state` module). This doc does not
repeat it.

## Requirements
**A slice**
1. A slice holds one area's screen state and the user's actions on it; the state is plain readable values, written on
   the main thread only.
2. The slices a slice works on are passed in; anything else it asks of the app through a small port that the app
   implements. A slice never names a neighbour that is not a slice.
3. Ports that several slices use (messages, camera, clock, the tour service) are defined once, for all slices.
4. A slice does no work while it is built; its start-up work runs when the app starts it.
5. A slice launches work only on the app's scope and only the safe way that reports problems; data calls run off the
   main thread, so the main thread is never blocked (one named exception: a recent plan is kept before it leaves the
   map).
6. A slice restores its state from its store when it is built and writes a change at once; a killed app comes back
   to the same state.

**Ready for the planner**
7. A slice file the planner takes as it is waits for nothing: its decisions are plain functions on plain ports; what
   waits (database, router, name lookup) is a second class beside it that drives it.
8. Such a file uses only the rules, the texts and the few basic state holders of the Compose runtime; the planner
   brings a stand-in for those holders.
9. The files the planner may take are named in one list, and a rule test checks every listed file.
10. After each action the planner reads the slice's state itself; an action returns nothing or a small result.
