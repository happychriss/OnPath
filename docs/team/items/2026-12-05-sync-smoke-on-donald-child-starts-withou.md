# sync-smoke on donald: child starts without `--experimental-wasm-exnref`

- **sync-smoke on donald: child starts without `--experimental-wasm-exnref`** (donald 05.12.): pairlink-engine.mjs:8 starts the child with `--liftoff-only --stack-size=492` only; Node 22.14 then fails („Invalid opcode 0x1f“). Same on main and on feat/day-keys = environment, not the branch. Open: pass the switch (HP).
