# Planner: "straight line for now" under a finished route while online (HP 05.12.)

- **Planner: "straight line for now" under a finished route while online (HP 05.12.)** – reproduced live (notice NOT_YET). Likely, not proven: empty routing parts (sea) are never marked as present (`worker.ts:353` without putPart, missing in `have`, `WebApi.kt:211`), so partsNeeded reports them for ever. Proof needs an engine call (not released; ask the owner). Fix if confirmed: take empty parts into `have`. Open, HP.
