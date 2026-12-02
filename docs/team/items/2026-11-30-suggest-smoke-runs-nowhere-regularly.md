# [laptop] suggest-smoke runs nowhere regularly

- **[laptop] suggest-smoke runs nowhere regularly** (captain 2026-11-30): broken 27.–30.11. unnoticed (not in CI, no round-trip data on HP). Proposal: web.yml fetches Hilden's suggest.bin from the live cells (as it fetches the rd5) and runs the smoke (PR); fallback: copy cells-c2 to HP for check-web.sh.
