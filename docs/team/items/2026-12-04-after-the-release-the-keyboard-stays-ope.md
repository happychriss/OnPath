# [donald] After the release: the keyboard stays open over the tour overview after a search

- **[donald] After the release: the keyboard stays open over the tour overview after a search** (captain 2026-12-04, emulator round 0.18.18): „Let's go“ only reacts after Back closes the keyboard. Test first, then close the keyboard when the overview opens.

**Built 2026-12-14** (fix/keyboard-over-overview). The search meant is the box in „Meine Touren“: the overview is drawn in place
over the list, so the box under it kept the focus and the keyboard lay over the foot. `KeyboardAway` takes the focus when the
overview or a trip's day sheet opens; the words typed stay. Test first: `OverviewSwipeE2ETest.theSearchKeyboardGoesWhenARowOpens`
(red before, green after; the overview only – the day sheet has the same call, no test of its own). Parity: app only, a browser
page has no keyboard of its own over it.
