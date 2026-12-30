# Voice guidance – few, clear sentences

## Idea
Many testers first ask whether the app talks. The voice is smart and short: it speaks only where one could go wrong,
says the direction first, and names what one turns onto when that changes. A little repetition gives comfort – a
calm "then 3 kilometres straight on" tells the user they need not look for a while.

Timing matters more than wording: the turn word must be heard a few seconds before the turn, never too late and never
swallowed by another sentence. The voice never asks; questions stay on the screen.

It uses the phone's own offline speech voices, in the app's language, with the same names the app shows. A new
language is new texts only – whole phrases with placeholders, so each language orders them its own way; nothing in the
logic knows a language.

When the voice is quiet (Plan, stopped navigation, off route) is described in `navigation-v2.md`; the vibration and
which junctions count in `navigation-cues.md`.

## Requirements
**When it speaks**
1. The voice speaks only at the junctions that would vibrate; it never adds junctions and never says "continue" where
   the route simply follows the way.
2. On the bike a turn is said twice: early with a distance, then a short "now" sentence whose turn word is heard a few
   seconds before the turn, counting the speed, the fix's age and the speech engine's start. On foot one "now" sentence
   shortly before the junction.
3. Two close turns go in one sentence ("left, then right"); two equal turns as "twice". The second still gets its own
   "now" once the first is passed.
4. A sideways step (two opposite turns very close) is straight on: nothing said; else only the turn of the step's way.
   A hook (over to the path beside it and doubling back there, within 6 m) is the one turn it ends in.
   Where a short way in and back to a plan point beside the route is cut out, the turn is the one met on the way there.
5. After a turn, when the next one is far, one clause says how far it is straight on. The start, a new route and back on
   the route say the first stretch the same way. No reminders on the way.
6. Sentences are short: at most about eight words, one idea, the direction first, rounded distances.

**Order**
7. Two sentences never follow each other at once; a more important one replaces a waiting one; a sentence whose
   junction is passed is dropped.
8. A turn's "now" never waits and is never swallowed: it cuts what is being said; it is said however late while its
   turn word can still be heard before the turn; a "now" said long before is said again when due.
   Where the route turns back (a stop at the end of a spur) the stop's "please turn round, then right" comes first; a turn
   too close behind it to be said after it gets its "now" at the turning back. Only who has clearly turned back already no longer hears "turn round".
9. Each state sentence (start, no GPS, off route, arrived) has its own minimum interval and survives a restart of the
   recording: the start is never said twice on one tour.

**What it says**
10. The start with distance and time to the goal; turns (slight, sharp, keep, roundabout exits, turn round); the kind
    of way one turns onto (track, cycle path, footpath, path, street – plain "way" when unknown, no guessed
    landmarks); a stop reached with the way on; the destination.
11. Off the route: where the route lies and how far, only when sure (fresh good fix, moving, a clear heading, the route
    close behind where it was left); every doubt says "please look at your phone". A wrong side is worse than none.
12. Back on the route; a new route with its first turn; no point ahead after an edit; no GPS for a while (once).
13. Arrival: together with the question on the screen, on foot and on the bike, when really at the goal
    (`navigation-v2.md` rule 5); the turns before it are said first. When the goal is not straight ahead the voice says on which side it lies, from the heading ridden.
14. Never said: time or distance updates, pace, POIs, steepness, the activity check.

**Quiet**
15. Quiet while paused, during a phone call, and while an off-route question is open (said once, again only where the
    phone would vibrate, or when a new question follows an answered one).
16. Without an offline voice, the phone vibrates instead.

**Voice and sound**
17. The voice is the best offline voice of the phone's speech engine for the app's language; any engine works.
18. It speaks as navigation guidance: music ducks for the sentence and comes back; Bluetooth headsets work.
19. Speech errors are reported, never a crash, never silent. The engine loads beside the app: a slow or hanging one never
    holds the screen; an engine that does not answer its start within 3 s (an answer that waits only because the app is
    busy counts) is started again and the turn vibrated, until it is ready after all: then the voice speaks. A slow one
    that answered is waited for (20 s). The engine starts at the tap on "Los geht's". What is due before it is ready is felt at once (a turn its own pattern, everything else one short pulse)
    and its sentence waits: at most 8 s, a turn's 3 s – never said behind the rider.
20. Phone setup plays a test sentence and asks whether it was heard; without an offline voice it offers to load one.
    The check runs again on every return.

**Developer switches** (off by default)
21. Street names: the name of the street turned onto replaces or follows the way word – never a route's name or a road
    number, not at roundabouts or U-turns, only in the app's language.
22. Crossings: on the bike, going straight across a road at least as important as one's own is said; on foot a lone
    side branch says "straight on" after a long quiet stretch. Voice only.
