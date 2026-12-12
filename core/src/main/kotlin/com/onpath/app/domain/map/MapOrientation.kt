package com.onpath.app.domain.map

/**
 * The map's orientation (Chriss 2026-12-12): Navigate always starts in the setting `AppSettings.navHeadingUp`
 * („Kartenausrichtung“, default walking direction) – each time it is entered (the tour's start, back from Plan during a
 * tour, the app started again in a running tour) – and follows the position. Plan opens north up, as its map does; it
 * changes with Plan's compass, and on leaving Navigate it takes the orientation Navigate showed last, so the map stays as
 * it looked. No compass tap writes the setting – only the settings page does. `MapViewSlice.headingUp` holds the shown one.
 *
 * - [Orientation.NORTH]: every camera move ends north up – following tracks north up in both modes, fits / flies /
 *   "plan shown whole" set the bearing to 0; a two-finger rotation stays until the compass tap snaps it back.
 * - [Orientation.TRAVEL]: following turns the map with the walking direction in both modes (Navigate: the route ahead);
 *   fits / flies / "plan shown whole" keep the CURRENT bearing; leaving Navigate keeps it; when following stops (an edit,
 *   a touch) the map just stays.
 *
 * Within a mode nothing but the compass tap changes it: no fit, load, search, return to the app or rest view. Pure;
 * MapController / MapViewSlice ask it.
 */
enum class Orientation { TRAVEL, NORTH }

object MapOrientation {
    fun of(headingUp: Boolean): Orientation = if (headingUp) Orientation.TRAVEL else Orientation.NORTH

    /** How the camera follows the position, the same in Plan and Navigate. */
    enum class Follow {
        /** The map turns with the walking direction (MapLibre TRACKING_COMPASS fed by HeadingEngine). */
        TRAVEL,
        /** North up (MapLibre TRACKING_GPS_NORTH, bearing 0). */
        NORTH,
    }

    fun follow(o: Orientation): Follow = if (o == Orientation.TRAVEL) Follow.TRAVEL else Follow.NORTH

    /** An app camera move (fit, fly to a place, centre, plan shown whole): north up and flat, or keep the bearing. */
    fun moveNorthUp(o: Orientation): Boolean = o == Orientation.NORTH

    /** Leaving Navigate without following: turn the map north (only with [Orientation.NORTH] – TRAVEL keeps it). */
    fun northOnLeavingNavigate(o: Orientation, following: Boolean): Boolean = o == Orientation.NORTH && !following

    /**
     * What a compass tap does. [following]: the camera follows the position now; [mapTurned]: the bearing is not north.
     * NORTH, map turned by hand → back to north (stays NORTH). NORTH, north up → TRAVEL and follow (needs a fix, else
     * a neutral note). TRAVEL → NORTH, once animated: while following the north-up tracking turns it (no extra camera move
     * – MapLibre would drop the tracking), else the map is turned north. TRAVEL, not following and north up already: follow
     * the walking direction again. Every tap shows something.
     */
    data class Tap(
        val orientation: Orientation,
        /** true = follow the position (again); null = leave following as it is. */
        val follow: Boolean? = null,
        /** Turn the map north by an app camera move (only when not following). */
        val turnNorth: Boolean = false,
        /** No position for the walking direction: say so (neutral in Plan). */
        val noFix: Boolean = false,
    )

    fun tap(o: Orientation, mapTurned: Boolean, following: Boolean, hasFix: Boolean): Tap = when (o) {
        Orientation.NORTH -> when {
            mapTurned && following -> Tap(Orientation.NORTH, follow = true)
            mapTurned -> Tap(Orientation.NORTH, turnNorth = true)
            hasFix -> Tap(Orientation.TRAVEL, follow = true)
            else -> Tap(Orientation.NORTH, noFix = true)
        }
        Orientation.TRAVEL -> when {
            following -> Tap(Orientation.NORTH, follow = true)
            mapTurned -> Tap(Orientation.NORTH, turnNorth = true)
            hasFix -> Tap(Orientation.TRAVEL, follow = true)
            else -> Tap(Orientation.TRAVEL, noFix = true)
        }
    }
}
