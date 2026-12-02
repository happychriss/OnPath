# [laptop] Smokes run silently without routing data

- **[laptop] Smokes run silently without routing data** (2026-11-30): a segments folder that does not exist (`serve.mjs` serves 404) gave 6 false reds in multiday-smoke on HP (↑ 0 m, no profile borders) – all green with the real rd5. Proposal: `serve.mjs` refuses a missing / empty folder.
