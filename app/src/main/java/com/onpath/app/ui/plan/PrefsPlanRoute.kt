package com.onpath.app.ui.plan

import com.onpath.app.data.Prefs
import com.onpath.app.routing.Activity

/** [PlanRoutePrefs] over the app's [Prefs]: the last activity and T level, the open plan's own T level and marked-trails level. */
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
    override var planSac: Int?
        get() = prefs.planSac
        set(v) { prefs.planSac = v }
    override val hasPlan: Boolean get() = prefs.planWaypoints.isNotEmpty()
}
