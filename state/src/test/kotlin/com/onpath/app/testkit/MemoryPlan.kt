package com.onpath.app.testkit

import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.ui.plan.PlanRoutePrefs
import com.onpath.app.ui.plan.PlanStore

/** The stored plan in memory; what it does not keep (detour points, a cut link) a test that needs it adds in a subclass. */
open class MemoryPlanStore(override var points: List<GeoPoint> = emptyList()) : PlanStore {
    override var pinned: Set<GeoPoint> = emptySet()
    override var savedName: String? = null
    override var savedId: Long = -1L
    override var savedPoints: List<GeoPoint>? = null
}

/** The device's activity and T level in memory. */
class MemoryPrefs(override var activity: Activity = Activity.HIKE, override var sac: Int = 3) : PlanRoutePrefs
