# offline address search may miss „Calle X“

- **offline address search may miss „Calle X“** (simulation 2026-12-24, seen in code only): AddressSearch reads at most 5,000 rows per word (WORD_ROWS); areas with more streets for one word can come up empty. First a test that shows it, then the fix. Report ortssuche-ergebnis-2026-12-24.md (simulation thread).
