package com.onpath.app.ui.plan

import com.onpath.app.data.Prefs
import com.onpath.app.routing.Activity

/** [PlanRoutePrefs] over the app's [Prefs]: the last activity, T level and the open plan's marked-trails level. */
class PrefsPlanRoute(private val prefs: Prefs) : PlanRoutePrefs {
    override var activity: Activity
        get() = prefs.activity
        set(v) { prefs.activity = v }
    override var sac: Int
        get() = prefs.sac
        set(v) { prefs.sac = v }
    override var planTrails: Int?
        get() = prefs.planTrails
        set(v) { prefs.planTrails = v }
}
