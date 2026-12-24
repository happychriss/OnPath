# NewcomerE2ETest red on slow CI emulators

- **NewcomerE2ETest red on slow CI emulators** (nightly 51535697648, also 15./16.12.): the expected „A direction waited 3000 ms for the speech engine“ WARN (Speaker.watchPending, c8f295ac2) fails the no-WARN rule; decide warn vs info, and log the vibration so the E2E sees it. Nothing loosened.
