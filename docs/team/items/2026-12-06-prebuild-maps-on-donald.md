# Pre-build the map areas on donald (to-do, waits for more RAM)

**Owner 2026-12-06 20:13–20:17 CET:** the wait for a map that is built on demand „rüttelt an der User Experience“. Idea:
build Europe and North America once on donald, so nobody waits there. „Vielleicht gibt es bald 64 Gigabyte Speicher. Dann
warten wir so lange. Aber wir können das schon mal uns merken als To-Do.“ – nothing is ordered, nothing runs.

## Why once is enough
An area older than 35 days is delivered at once as it is and rebuilt in the background only when somebody asks for it
(`REFRESH_DAYS`, owner 05.12.: stays so). So a pre-built stock needs no regular rebuild; what is used refreshes itself.

## Numbers (donald, from the log of the Germany builds – measured, not estimated)
- 17./18.11.: 616 areas in 4 h 42 min, 3 containers of 5 areas (~130 areas/h, ~50 s per area).
- 27./28.11. (schema 10), other load beside it: 724 areas in 15 h 22 min, 2 containers (~47 areas/h).
- The limit is RAM, not CPU: 29 GB, a container wants 10 GB free → 2–3 containers; the 32 cores mostly idle. Disk is no limit.
- `tools/cells` builds area by area (the source is loaded once per pack, the steps run per area). One area fails
  every time (source over the 2.5 GB limit) – large extracts need regional extracts or another limit.
- Contours ~26 s per area, not the bottleneck.

## Estimates (captain, NOT measured)
- Europe without Russia ~15–20 thousand areas → 120–400 h on donald as it is; North America clearly more.
- Storage on R2: Europe ~150–250 GB (a few dollars a month); delivery costs nothing there.
- For comparison the cloud job: ~0.018 $ per area at 2 vCPU.

## Levers
1. More RAM in donald (64 GB or more → 8–12 containers, roughly 3–4 times the pace). The owner's purchase, his decision.
2. Steps that take several areas at once (development; also helps the cloud server).
3. Several machines.

## Proposal when it starts
After the release, at night only (donald is the release machine; at most two heavy runs). First the Alps and the
neighbouring countries of Germany as a measurement, then decide about all of Europe and North America with real numbers.
The test bucket first; production only on the owner's word.
