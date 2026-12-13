# One shared Kotlin core for Android, the browser and later iPhone

## Idea
OnPath's rules – planning, routing, navigation, time, rides, GPX, sync – live in one pure Kotlin core with no Android
in it. The Android app, the browser planner and a later iPhone app are shells around that core: they draw the screens
and fill in the platform parts (files, location, clock, notifications). So a rule is written once, behaves the same
everywhere, and the work done now never has to be redone for another platform.

What a screen does when tapped belongs to the shared side too, not only the pure rules: written once, it need not be
mirrored in the planner or a later iPhone app.

iPhone is a later goal, not now. The one big piece for it is routing, because the routing engine is Java: the way is
to port its core to Kotlin (`routing-kmp-spike.md` showed it gives identical routes). Running the browser engine
inside an iPhone app or routing on a server are rejected – fragile, or against "offline" and "everything on the phone".

## Requirements
**The core**
1. Planner, navigation, time, rides, GPX and sync stay free of Android, the map library, the routing engine and
   platform JSON; a rule test guards it, and its list of known exceptions may only shrink.
2. The core talks to the outside only through small ports: files, clock, network, routing engine, log.
3. Screen logic lives in its own shared module without Android or Compose UI, one implementation for the app and the
   planner (what the planner may take: `web-ready-status.md`).
4. Module boundaries are kept by the build, not by text tests.

**Texts**
5. All user texts are Compose Multiplatform string resources, never Android resources (`docs/i18n.md`).

**iPhone, later**
6. Map style, map files, sprites, fonts and the data pipeline stay as they are; the iPhone app uses the same map files.
7. Routing on iPhone runs on the phone, offline, from the same routing core as Android (not built yet).
8. Phone-specific parts are written per platform against the same ports: background location, voice, notifications,
   sharing; on iPhone updates come only through the store.
