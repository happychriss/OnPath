# far flight without the overview

- [donald] **far flight without the overview** (cloud 2026-12-26, before any release): on a slow graphics chip the first drawn frame of a far flight came only 1.8–2.2 s after its start; the flight runs by the clock, so the overview part was never drawn. Cause in the emulator: the turning ring of the „Umgebung lädt“ sign, drawn on every frame. On main since 0dde3a40d (own area first): the ring is hidden during a far flight (`WaitMotion.mapFlies`), the join behind the own area runs at background priority. Emulator, 12 turns each (run 51888978489): main 2 flight reds, own area first forced 2, natural 1. Open: measure on the Pixel 7 – first frame of a far flight 5 s after a new area, with the area's neighbours still loading.

## Still red without the ring (2026-12-26, runs 51914242546 and 51916652237)
Nothing was loading any more, so no ring turned; the map arrived, but the detailed layers never stepped back. On a phone that
would look like this: the picture stands, then the goal is there, without the soft arrival.

Fix (captain 2026-12-26, branch `fix/far-flight-clock`; app and planner the same, rule `FlightLook.StepBack`): the layers step back by the flight's own clock as well – at the
time the path passes zoom 10, or at the first drawn frame above it, whichever comes first. Then the soft arrival always works,
also when no frame was drawn on the way. It does not make the first frame come sooner; „lowest zoom“ in the test can still be
red on a slow emulator, because nothing was drawn to look at.
