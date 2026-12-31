package com.onpath.app.data

import com.onpath.app.debug.Problems
import com.onpath.app.poi.PoiKinds
import com.onpath.app.routing.Activity
import com.onpath.app.routing.MarkedTrails
import com.onpath.app.routing.WayChoice
import com.onpath.app.time.Pace

/**
 * The stored names of the settings (users' stored values – a name never changes; an update reads what the last version
 * wrote). The old-install keys ([JUNCTION_VIBRATE], [VOICE_BIKE], [VOICE_HIKE], [NAV_LOCK], [HIKE_PACE], [BIKE_PACE],
 * `defaultActivity`, `defaultSac`, `activity`, `sac`) stay: older stores are read through them.
 */
object SettingKeys {
    const val POI_HIDDEN = "poiHidden"
    const val POI_KNOWN = "poiKnown"
    const val POI_DEFAULTS_VER = "poiDefaultsVer"
    const val CONTOURS = "contours"
    const val HILLSHADE = "hillshade"
    const val OFF_ROUTE_ON = "offRouteOn"
    const val OFF_ROUTE_VIBRATE = "offRouteVibrate"
    const val AUTO_REPLAN = "autoReplan"
    const val JUNCTION_VIBRATION = "junctionVibration"
    const val JUNCTION_VIBRATE = "junctionVibrate"
    const val OFF_ROUTE_M = "offRouteM"
    const val PLAN_VIBRATE = "planVibrate"
    const val KEEP_SCREEN_ON = "keepScreenOn"
    const val BIKE_SCREEN = "bikeScreen"
    const val JUNCTION_GUIDE = "junctionGuide"
    const val VOICE_BIKE = "voiceBike"
    const val VOICE_HIKE = "voiceHike"
    const val POSITION_ON_ROUTE = "positionOnRoute"
    const val NAV_HOLD_MS = "navHoldMs"
    const val NAV_HOLD_VER = "navHoldVer"
    const val NAV_LOCK = "navLock"
    const val MAP_THEME = "mapTheme"
    const val NAV_HEADING_UP = "navHeadingUp"
    const val HIKE_PACE_LEVEL = "hikePaceLevel"
    const val BIKE_PACE_LEVEL = "bikePaceLevel"
    const val HIKE_PACE = "hikePace"
    const val BIKE_PACE = "bikePace"
    const val MAPS_WIFI_ONLY = "mapsWifiOnly"
    const val MAPS_KEEP_FRESH = "mapsKeepFresh"
    const val MARKED_TRAILS = "markedTrails"
    const val LAST_ACTIVITY = "lastActivity"
    const val DEFAULT_ACTIVITY = "defaultActivity"
    const val ACTIVITY = "activity"
    const val LAST_SAC = "lastSac"
    const val DEFAULT_SAC = "defaultSac"
    const val SAC = "sac"
    const val PLAN_TRAILS = "planTrails"
    /** The open plan's „Wegwahl“ beside [PLAN_TRAILS] ([WayChoice.code]); missing = none. */
    const val PLAN_WAYS = "planWays"
    const val PLAN_SAC = "planSac"
}

/** Reads and writes [AppSettings] (and the last activity / difficulty) in a [KeyValueStore]; no Android in it. */
object StoredSettings {
    /** „Karten im WLAN aktuell halten“ alone: the map worker asks it while it loads. */
    fun mapsKeepFresh(sp: KeyValueStore): Boolean = sp.getBoolean(SettingKeys.MAPS_KEEP_FRESH, true)

    /** „Markierten Wegen folgen“ alone: a value of the wrong type never crashes – Standard, reported. */
    fun markedTrails(sp: KeyValueStore): Int =
        try { AppSettings.markedTrailsOf(sp.getInt(SettingKeys.MARKED_TRAILS, AppSettings.MARKED_TRAILS_STANDARD)) } catch (e: ClassCastException) {
            Problems.warn("settings", "Setting markedTrails unreadable, routing with Standard", e); AppSettings.MARKED_TRAILS_STANDARD
        }

    /** Stored activity [key]; not set → null (expected), unknown value → Hike with a warning. */
    private fun activityPref(sp: KeyValueStore, key: String): Activity? {
        val v = try { sp.getString(key, null) } catch (e: Exception) {
            Problems.warn("settings", "Setting $key unreadable, using Hike", e); return Activity.HIKE
        } ?: return null
        return try { Activity.valueOf(v) } catch (e: Exception) {
            Problems.warn("settings", "Setting $key has unknown activity '$v', using Hike", e); Activity.HIKE
        }
    }

    fun activity(sp: KeyValueStore): Activity = LastActivity.activity(
        activityPref(sp, SettingKeys.LAST_ACTIVITY), activityPref(sp, SettingKeys.DEFAULT_ACTIVITY), activityPref(sp, SettingKeys.ACTIVITY))

    fun setActivity(sp: KeyValueStore, v: Activity) = sp.edit().putString(SettingKeys.LAST_ACTIVITY, v.name).apply()

    fun sac(sp: KeyValueStore): Int =
        LastActivity.sac(intPref(sp, SettingKeys.LAST_SAC), intPref(sp, SettingKeys.DEFAULT_SAC), intPref(sp, SettingKeys.SAC))

    fun setSac(sp: KeyValueStore, v: Int) = sp.edit().putInt(SettingKeys.LAST_SAC, v.coerceIn(1, 5)).apply()

    fun planTrails(sp: KeyValueStore): Int? = WayChoice.join(intPref(sp, SettingKeys.PLAN_TRAILS), intPref(sp, SettingKeys.PLAN_WAYS))

    fun setPlanTrails(sp: KeyValueStore, v: Int?) =
        sp.edit().apply {
            if (v == null) remove(SettingKeys.PLAN_TRAILS) else putInt(SettingKeys.PLAN_TRAILS, MarkedTrails.plain(v))
            if (WayChoice.code(v) == 0) remove(SettingKeys.PLAN_WAYS) else putInt(SettingKeys.PLAN_WAYS, WayChoice.code(v))
        }.apply()

    fun planSac(sp: KeyValueStore): Int? = intPref(sp, SettingKeys.PLAN_SAC)?.takeIf { it in 1..5 }

    fun setPlanSac(sp: KeyValueStore, v: Int?) =
        sp.edit().apply { if (v == null) remove(SettingKeys.PLAN_SAC) else putInt(SettingKeys.PLAN_SAC, v) }.apply()

    private fun intPref(sp: KeyValueStore, key: String): Int? = try { if (sp.contains(key)) sp.getInt(key, 0) else null } catch (e: Exception) {
        Problems.warn("settings", "Setting $key unreadable, using the default", e); null
    }

    /**
     * Pace level (five levels) under [key]; not set yet → the old three-level value under [oldKey] mapped onto the
     * five ([Pace.fromOld]), so existing users keep their pace. Separate keys because the old "FIT" (×0.8) maps to
     * "Very fit", not to "Fit".
     */
    private fun pace(sp: KeyValueStore, key: String, oldKey: String): Pace = try {
        if (sp.contains(key)) Pace.of(sp.getString(key, null))
        else Pace.fromOld(sp.getString(oldKey, null))
    } catch (e: Exception) {
        Problems.warn("settings", "Setting $key unreadable, using Average pace", e); Pace.DEFAULT
    }

    /**
     * Hidden POI kinds; after an update once: a set stored under older defaults is upgraded ([PoiKinds.upgradeHidden]) and
     * a group the user hid stays hidden with its new kinds ([PoiKinds.hiddenNow]).
     */
    private fun hiddenPoiKinds(sp: KeyValueStore): Set<String> {
        val kinds = PoiKinds
        val stored = sp.getStringSet(SettingKeys.POI_HIDDEN, null)?.toSet() ?: return kinds.defaultHidden
        val known = sp.getStringSet(SettingKeys.POI_KNOWN, null)?.toSet()
        val current = sp.getInt(SettingKeys.POI_DEFAULTS_VER, 0) >= kinds.DEFAULTS_VERSION
        if (current && known != null && known.containsAll(kinds.keys)) return stored
        val now = kinds.hiddenNow(if (current) stored else kinds.upgradeHidden(stored), known)
        sp.edit().putStringSet(SettingKeys.POI_HIDDEN, HashSet(now)).putStringSet(SettingKeys.POI_KNOWN, HashSet(kinds.keys))
            .putInt(SettingKeys.POI_DEFAULTS_VER, kinds.DEFAULTS_VERSION).apply()
        return now
    }

    /**
     * The hold time of the tour's bar ([HoldSetting]); without the new key the old lock switch decides (off → 0, on → the default).
     * A value of the wrong type never crashes: the default, reported.
     */
    private fun navHoldMs(sp: KeyValueStore): Int = try {
        HoldSetting.fromPrefs(
            storedMs = if (sp.contains(SettingKeys.NAV_HOLD_MS)) sp.getInt(SettingKeys.NAV_HOLD_MS, HoldSetting.DEFAULT_MS) else null,
            oldLock = if (sp.contains(SettingKeys.NAV_LOCK)) sp.getBoolean(SettingKeys.NAV_LOCK, true) else null,
            storedVersion = sp.getInt(SettingKeys.NAV_HOLD_VER, 1))
    } catch (e: ClassCastException) {
        Problems.warn("settings", "Setting navHoldMs / navLock unreadable, using ${HoldSetting.DEFAULT_MS} ms", e)
        HoldSetting.DEFAULT_MS
    }

    fun read(sp: KeyValueStore): AppSettings = AppSettings(
        hiddenPoiKinds = hiddenPoiKinds(sp),
        contours = sp.getBoolean(SettingKeys.CONTOURS, true),
        hillshade = sp.getBoolean(SettingKeys.HILLSHADE, true),
        offRouteWarning = sp.getBoolean(SettingKeys.OFF_ROUTE_ON, true),
        // „Vibrieren abseits der Route“ and „Warnen nach“ are no settings (owner, „Hinweise entlang der
        // Route“): the defaults – an old value switched off before must not stay hidden
        offRouteVibrate = true,
        autoReplan = sp.getBoolean(SettingKeys.AUTO_REPLAN, false),
        junctionVibration = JunctionVibration.of(sp.getString(SettingKeys.JUNCTION_VIBRATION, null), sp.getBoolean(SettingKeys.JUNCTION_VIBRATE, true)),
        offRouteM = 40,
        planVibrate = sp.getBoolean(SettingKeys.PLAN_VIBRATE, true),
        keepScreenOn = sp.getBoolean(SettingKeys.KEEP_SCREEN_ON, true),
        bikeScreen = BikeScreen.of(sp.getString(SettingKeys.BIKE_SCREEN, null), sp.getBoolean(SettingKeys.KEEP_SCREEN_ON, true)),
        junctionGuide = JunctionGuide.of(sp.getString(SettingKeys.JUNCTION_GUIDE, null),
            voiceOn = sp.getBoolean(SettingKeys.VOICE_BIKE, true) || sp.getBoolean(SettingKeys.VOICE_HIKE, true),
            vibrationOn = JunctionVibration.of(sp.getString(SettingKeys.JUNCTION_VIBRATION, null), sp.getBoolean(SettingKeys.JUNCTION_VIBRATE, true)) != JunctionVibration.OFF),
        positionOnRoute = sp.getBoolean(SettingKeys.POSITION_ON_ROUTE, true),
        navHoldMs = navHoldMs(sp),
        mapTheme = sp.getString(SettingKeys.MAP_THEME, "classic") ?: "classic",
        navHeadingUp = sp.getBoolean(SettingKeys.NAV_HEADING_UP, true),
        hikePace = pace(sp, SettingKeys.HIKE_PACE_LEVEL, SettingKeys.HIKE_PACE),
        bikePace = pace(sp, SettingKeys.BIKE_PACE_LEVEL, SettingKeys.BIKE_PACE),
        mapsWifiOnly = sp.getBoolean(SettingKeys.MAPS_WIFI_ONLY, false),
        mapsKeepFresh = mapsKeepFresh(sp),
        markedTrails = AppSettings.markedTrailsOf(sp.getInt(SettingKeys.MARKED_TRAILS, AppSettings.MARKED_TRAILS_STANDARD)),
    )

    fun write(sp: KeyValueStore, v: AppSettings) = sp.edit()
        .putStringSet(SettingKeys.POI_HIDDEN, HashSet(v.hiddenPoiKinds))
        .putStringSet(SettingKeys.POI_KNOWN, HashSet(PoiKinds.keys))
        .putInt(SettingKeys.POI_DEFAULTS_VER, PoiKinds.DEFAULTS_VERSION)
        .putBoolean(SettingKeys.CONTOURS, v.contours)
        .putBoolean(SettingKeys.HILLSHADE, v.hillshade)
        .putBoolean(SettingKeys.OFF_ROUTE_ON, v.offRouteWarning)
        .putBoolean(SettingKeys.OFF_ROUTE_VIBRATE, v.offRouteVibrate)
        .putBoolean(SettingKeys.AUTO_REPLAN, v.autoReplan)
        .putString(SettingKeys.JUNCTION_VIBRATION, v.junctionVibration.name).remove(SettingKeys.JUNCTION_VIBRATE)
        .putInt(SettingKeys.OFF_ROUTE_M, v.offRouteM)
        .putBoolean(SettingKeys.PLAN_VIBRATE, v.planVibrate)
        .putBoolean(SettingKeys.KEEP_SCREEN_ON, v.keepScreenOn)
        .putString(SettingKeys.BIKE_SCREEN, v.bikeScreen.name)
        .putString(SettingKeys.JUNCTION_GUIDE, v.junctionGuide.name)
        .putBoolean(SettingKeys.POSITION_ON_ROUTE, v.positionOnRoute)
        .putInt(SettingKeys.NAV_HOLD_MS, v.navHoldMs).remove(SettingKeys.NAV_LOCK) // the old on/off switch, migrated by [navHoldMs]
        .putInt(SettingKeys.NAV_HOLD_VER, HoldSetting.DEFAULT_VERSION)
        .putString(SettingKeys.MAP_THEME, v.mapTheme)
        .putBoolean(SettingKeys.NAV_HEADING_UP, v.navHeadingUp)
        .putString(SettingKeys.HIKE_PACE_LEVEL, v.hikePace.name)
        .putString(SettingKeys.BIKE_PACE_LEVEL, v.bikePace.name)
        .remove(SettingKeys.HIKE_PACE).remove(SettingKeys.BIKE_PACE) // the old three-level keys, migrated by [pace]
        .putBoolean(SettingKeys.MAPS_WIFI_ONLY, v.mapsWifiOnly)
        .putBoolean(SettingKeys.MAPS_KEEP_FRESH, v.mapsKeepFresh)
        .putInt(SettingKeys.MARKED_TRAILS, v.markedTrails)
        .apply()
}
