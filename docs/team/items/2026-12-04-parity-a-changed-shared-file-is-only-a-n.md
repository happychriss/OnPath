# [laptop] Parity: a changed shared file is only a note

- **[laptop] Parity: a changed shared file is only a note** (donald 2026-12-04): `web/parity/check.mjs:120–131` reports a stale blob of a shared file as a note, `gate.sh:75` stays green (Rd5Parts.kt changed without its line on `fix/main-thread-free`). Intended (shared code is compiled into the web as it is), or should the gate ask for the blob update?
