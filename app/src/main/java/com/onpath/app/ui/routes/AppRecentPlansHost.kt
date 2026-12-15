package com.onpath.app.ui.routes

import com.onpath.app.backup.Backups
import com.onpath.app.data.TourKind
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlannedRoute
import com.onpath.app.ui.AppViewModel

/** The app's [RecentPlansHost]: each member hands the call to the view model member the slice's old body called. */
class AppRecentPlansHost(private val vm: AppViewModel) : RecentPlansHost {
    override fun insertDraft(row: DraftRow) =
        vm.db.insertTour(TourKind.PLANNED, row.name, row.activity, row.sac, row.distanceM, row.ascentM, row.descentM, row.durationS,
            row.segments, row.waypoints, pinned = row.pinned, draft = true, difficulty = row.difficulty, days = row.days, anchors = row.anchors, trails = row.trails, draftOf = row.draftOf)
    override fun updateDraft(id: Long, row: DraftRow) =
        vm.db.replacePlanned(id, row.activity, row.sac, row.distanceM, row.ascentM, row.descentM, row.durationS, row.segments, row.waypoints,
            row.pinned, row.difficulty, row.days, clearDays = row.days == null, anchors = row.anchors, trails = row.trails)
    override fun storeTimes(id: Long, route: PlannedRoute?, activity: Activity) = vm.planRoute.storePlanTimes(id, route, activity)
    override suspend fun proposeName(points: List<GeoPoint>, route: PlannedRoute?) = vm.proposeName(points, route)
    override fun tourChanged(id: Long) = Backups.tourChanged(vm.getApplication(), id)
    override fun purged(uuid: String) = Backups.purge(vm.getApplication(), listOf(uuid))
    override fun syncChanged(why: String) = vm.sync.changed(why)
    override fun refreshTours() = vm.routesFlow.refreshTours()
    override fun problem(text: String) { vm.save.problem = text }
    override var trimmed: Boolean
        get() = vm.prefs.zuletztTrimmed
        set(v) { vm.prefs.zuletztTrimmed = v }
}
