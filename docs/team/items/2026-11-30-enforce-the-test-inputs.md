# [donald] Enforce the test inputs

- **[donald] Enforce the test inputs** (captain 2026-11-30, PR 28): the helper tests read source text with (testkit `Sources.kt`, plain `File("../…")`) refuses a path that is not in the inputs of `:state:test` / `:core:test`.
