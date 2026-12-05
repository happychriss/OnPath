# [laptop] cancel-smoke: "the wait window shows alone" red once under CPU load

- **[laptop] cancel-smoke: "the wait window shows alone" red once under CPU load** (HP 2026-12-05, `fix/planner-kept-straight`
  0c6c1e09b, while `gate.sh --full` ran beside it: `{"win":false,…,"others":[".wpspin in waitpill"]}`, alone 2× 10/0 after).
  Guess, not proven: under load the pill still stands when the test looks (window only after BOX_MS). Find the cause (does
  the test wait for a time instead of the state "window open"?), fix at the root, never loosen. `web/app/test/cancel-smoke.mjs`.
