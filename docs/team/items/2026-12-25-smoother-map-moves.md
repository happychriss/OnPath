# Smoother map moves (owner 2026-12-25, low priority)

The owner: zoom and pan are „schon ganz ordentlich“; smoother mainly when the map travels from one place to another
(camera flights after search, locate, plan button – maybe also long pans). „Apple-mäßig“. Low priority, alongside other
work; **structural changes only after his word**.

Measured (his diagnosis, Pixel 8, debug build test-582b68f8a or older, relief on): pan p95 10.5–16.9 ms, about a quarter
of frames over 8.3 ms; sheet drag: four of five measurements on 25.12. with one frame of 40–96 ms. Zoom and camera
flights not measured on their own.

Next: donald measures camera flights and zoom on a release-like build (Pixel 7), then a proposal (flight curve and
duration, frame drops during flights, the sheet's long frame) with numbers. Parity: the planner's flights (MapLibre GL JS
flyTo / easeTo) – same curve and duration where it makes sense.

Far flights (Chriss 2026-12-25: Hilden → Hurghada „ein bisschen schicker“, small, fitted to the phone's power), branch
feat/smoother-map-moves: the arc is MapLibre's own on both sides; new is its time by the length of the way
(`core/…/domain/MapFlight.kt`), one function for search, locate and the whole route, a finger ends it, shorter on a phone
whose map stutters (`ReliefAuto.stutters`, the measure that switches relief off). Not in it: measuring frames.

Soft details (Chriss 2026-12-25: built areas flash up on the way), branch feat/soft-detail-map: `core/…/domain/FlightLook.kt`,
app `map/SoftDetail.kt`, planner `softdetail.ts`: the detailed layers step back during a far flight, then a still picture
of the map fades out over them. Not the layers' own opacity: hill shading has none, 13 layers have data-driven opacity
(no transition), and half-drawn roads show their casing.

Freshly loaded areas, branch feat/soft-fresh-map: the same still picture (app `map/StillPicture.kt`, laid by `MapHost` before
the style reload; planner `softly` around the cells' source reload). At once: a theme, the first map, a stuttering phone,
no animations, a finger.
