package com.onpath.app.data

/**
 * How the turns are told during a tour (owner 2026-11-01: "entweder, oder – Einstellung Aus, Vibration, Stimme; default
 * Stimme"): [VOICE] = spoken directions, no junction vibration (it vibrates instead while the voice is not set up);
 * [VIBRATION] = the junction vibration, no voice; [OFF] = neither. The off-route vibration is its own setting.
 */
enum class JunctionGuide {
    OFF, VIBRATION, VOICE;

    companion object {
        /** Stored name → value; before it existed: voice on → VOICE, else the junction vibration on → VIBRATION, else OFF. */
        fun of(stored: String?, voiceOn: Boolean, vibrationOn: Boolean): JunctionGuide =
            entries.firstOrNull { it.name == stored } ?: when { voiceOn -> VOICE; vibrationOn -> VIBRATION; else -> OFF }
    }
}

/** When to vibrate before a junction (owner): off, always, or only with the screen locked / off. */
enum class JunctionVibration {
    OFF, ALWAYS, LOCKED;

    /** Whether a junction cue vibrates now; [locked] = screen off or the lock screen showing. */
    fun plays(locked: Boolean): Boolean = this == ALWAYS || (this == LOCKED && locked)

    companion object {
        /** Stored name → value; older installs stored a boolean "junctionVibrate" (false = off, else always). */
        fun of(stored: String?, oldOn: Boolean): JunctionVibration =
            entries.firstOrNull { it.name == stored } ?: if (oldOn) ALWAYS else OFF
    }
}

/**
 * Screen while cycling (owner 2026-10-30, Settings → Navigation; Bike, Gravel, E-bike, MTB, E-MTB – a hike keeps
 * [AppSettings.keepScreenOn] with the pocket logic): [ALWAYS] = the map stays on while following a route; [SMART] (default)
 * = far from the next turn a dim rest view on black instead of the map (ui/RestView.kt), the map comes back before each
 * turn and on a tap; [PHONE] = no keep-screen-on, the phone's own timeout.
 */
enum class BikeScreen {
    ALWAYS, SMART, PHONE;

    /** The screen is kept on while following a route. */
    val keepsOn: Boolean get() = this != PHONE

    companion object {
        /** Stored name → value; before this setting existed the one switch "keep screen on" decided – off stays off. */
        fun of(stored: String?, keepScreenOn: Boolean): BikeScreen =
            entries.firstOrNull { it.name == stored } ?: if (keepScreenOn) SMART else PHONE
    }
}

/** User settings (Settings page). Persisted by [Prefs]; immutable so Compose can diff it. */
data class AppSettings(
    /** POI kinds the user switched off (keys of poi/PoiKinds). Empty = show all. */
    val hiddenPoiKinds: Set<String> = emptySet(),
    val contours: Boolean = true,
    val hillshade: Boolean = true,
    val offRouteWarning: Boolean = true,
    /** Vibrate with the off-route warning (owner: on by default – the phone is in the pocket). */
    val offRouteVibrate: Boolean = true,
    val offRouteM: Int = 40,
    /**
     * Off the route, a found way back is taken without the question (owner + captain 2026-12-10, default off):
     * „Neue Route · 300 m länger“ + the same sentence; a stop in question and no way found still ask ([com.onpath.app.navigation.AutoReplan]).
     */
    val autoReplan: Boolean = false,
    /** Navigate: vibrate before a junction of the followed route – 1× left, 2× right (owner). */
    val junctionVibration: JunctionVibration = JunctionVibration.ALWAYS,
    /**
     * Vibrate when planning: 1× a point set, 2× a point deleted, 1× a reorder, a light tick for a menu (owner: on by
     * default, independent of the system "Touch feedback" setting).
     */
    val planVibrate: Boolean = true,
    /** Keep the screen on while following a route – hiking (bike activities: [bikeScreen]). */
    val keepScreenOn: Boolean = true,
    /** Screen while cycling: always on / smart rest view (default) / like the phone. */
    val bikeScreen: BikeScreen = BikeScreen.SMART,
    /**
     * How the turns are told ([JunctionGuide], default the voice). The voice speaks as soon as it is ready (Chriss 2026-11-29;
     * recording/VoiceReady); trouble with it or the media volume at 0 → it vibrates.
     */
    val junctionGuide: JunctionGuide = JunctionGuide.VOICE,
    /** Navigate: the dot sits on the followed route while within ~25 m of it (owner, like Komoot; default on). */
    val positionOnRoute: Boolean = true,
    /**
     * Navigate: how long a button of the tour's bottom bar must be held until it fires (owner 2026-11-06 22:50, the
     * slider 0–2 s in 0,5 s steps, [HoldSetting]; replaces the lock on/off switch): 0 = off, a plain tap; default 1 s.
     */
    val navHoldMs: Int = HoldSetting.DEFAULT_MS,
    /** Map theme key, see map/StyleLoader. Only "classic" is bundled; others = adb overrides. */
    val mapTheme: String = "classic",
    /** „Kartenausrichtung“: Navigate starts with the walking direction up (true, default) or north up (false) – each time
     *  it is entered; the compass changes only the shown orientation, never this (MapOrientation, Chriss 2026-12-12). */
    val navHeadingUp: Boolean = true,
    // --- time estimate (docs/plan-time-estimate.md): pace factor on time only, never on the route ---
    val hikePace: com.onpath.app.time.Pace = com.onpath.app.time.Pace.DEFAULT,
    val bikePace: com.onpath.app.time.Pace = com.onpath.app.time.Pace.DEFAULT,
    /** Settings → Offline maps: map areas download only on Wi-Fi, not even the own area on mobile data (F-OFF-03). */
    val mapsWifiOnly: Boolean = false,
    /**
     * Settings → Plan → "Marked trails" (owner 2026-11-27): how strongly routes follow marked hiking and cycling trails –
     * [MARKED_TRAILS_LESS], [MARKED_TRAILS_STANDARD] (default) or [MARKED_TRAILS_MORE]; every engine routes with it
     * ([com.onpath.app.routing.MarkedTrails], the BRouter profile parameters) and it is part of the routing fingerprint.
     */
    val markedTrails: Int = MARKED_TRAILS_STANDARD,
) {
    /** The hold lock is on ([navHoldMs] above 0): the tour's buttons fire only when held. */
    val navLock: Boolean get() = HoldSetting.locked(navHoldMs)

    companion object {
        val OFF_ROUTE_CHOICES = listOf(25, 40, 75)
        const val MARKED_TRAILS_LESS = com.onpath.app.routing.MarkedTrails.LESS
        const val MARKED_TRAILS_STANDARD = com.onpath.app.routing.MarkedTrails.STANDARD
        const val MARKED_TRAILS_MORE = com.onpath.app.routing.MarkedTrails.MORE
        /** A stored value outside 0..2 (a newer or broken store) reads as the default. */
        fun markedTrailsOf(stored: Int): Int = com.onpath.app.routing.MarkedTrails.of(stored)
    }
}
