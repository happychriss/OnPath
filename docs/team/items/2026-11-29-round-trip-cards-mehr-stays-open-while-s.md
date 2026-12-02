# Round-trip cards: „⌄ mehr“ stays open while swiping

- **Round-trip cards: „⌄ mehr“ stays open while swiping** (owner 2026-11-29 11:15, low priority, „kann man einfach irgendwann mitbauen“): once a card is opened with „⌄ mehr“, the next cards show opened too, until „⌃ weniger“ or the list closes. App: `ui/suggest/SuggestSheet.kt` (donald), test first. Parity: the planner does the same (`web/app/src/sgexpand.ts`, `suggest.ts`, HP) – same situation in both.
