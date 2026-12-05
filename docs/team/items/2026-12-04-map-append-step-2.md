# [after 0.18.19] Map append (step 2)

- **[after 0.18.19] Map append (step 2)** – branch `claude/project-thread-r9t82f` (+ `wip/map-append-redo`), not merged (owner 2026-12-04 21:05). Before it comes back: faster than today's writer on the S10 (measured 23–27 s vs 13–18 s; POI list not on the fast path, 4 s for base), delta read without findings, an answer to „a build without layout-2 code meets a layout-2 store“ (spec §9.12), every cut / delete decision counts all generations on disk (§9.11). Plan and numbers: `docs/team/items/2026-12-04-map-join-plan.md`, spec beside it.
