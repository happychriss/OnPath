package com.onpath.app.plansync

import android.content.Context
import com.onpath.app.backup.Backups
import com.onpath.app.data.Geo
import com.onpath.app.data.Tour
import com.onpath.app.data.TourDb
import com.onpath.app.data.TourKind
import com.onpath.app.gpx.TrackPoint
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.time.Factors
import com.onpath.app.time.TimeEstimate

/**
 * [TourStore] on the tour database. Every change also goes to the GPX backup (Backups.tourChanged, C11). A planned
 * route from the browser is stored with its points as the line (like Save while the route is still calculating) and
 * routed afterwards by the view model; [factors] gives the pace for an imported track's time.
 */
class DbTourStore(
    private val context: Context,
    private val db: TourDb,
    private val factors: (Activity) -> Factors,
) : TourStore {
    override fun tours(): List<Tour> =
        // plans under "Zuletzt" stay on the phone (owner: the browser shows only what is saved)
        (db.listTours() + db.listDeleted()).filter { (it.kind == TourKind.PLANNED || it.kind == TourKind.IMPORTED) && !it.draft }

    override fun segments(id: Long): List<List<TrackPoint>> = db.loadSegments(id)

    override fun count(): Int = db.countSynced()

    override fun deletedForGood(): Set<String> = db.deletedForGood()

    /** The id a tour that was lost here comes back under; a new one when a row has it already. */
    private fun idFor(uuid: String?): String = uuid?.takeIf { it !in db.allUuids() } ?: TourDb.newUuid()

    override fun addPlan(name: String, plan: PlanContent, createdMs: Long, uuid: String?): Tour {
        val n = numbers(plan)
        val id = db.insertTour(TourKind.PLANNED, name, plan.activity.name, plan.sac, n[0], n[1], n[2], n[3],
            lineOf(plan), plan.stops, pinned = plan.pinned, days = plan.multiDay, anchors = plan.anchors, trails = plan.trails,
            uuid = idFor(uuid), createdMs = createdMs)
        Backups.tourChanged(context, id)
        return db.getTour(id) ?: error("planned route $id not found after saving")
    }

    override fun replacePlan(t: Tour, plan: PlanContent): Boolean {
        val n = numbers(plan)
        return db.replacePlanned(t.id, plan.activity.name, plan.sac, n[0], n[1], n[2], n[3],
            lineOf(plan), plan.stops, plan.pinned, days = plan.multiDay, clearDays = plan.days == null, anchors = plan.anchors, trails = plan.trails)
            .also { if (it) Backups.tourChanged(context, t.id) }
    }

    /**
     * The line kept: a trip the planner worked out keeps its overview line (segments, marked in its days – night decision:
     * the phone routes only the opened day), anything else its points until it is routed.
     */
    private fun lineOf(plan: PlanContent): List<List<TrackPoint>> = plan.line.map { s -> s.map { TrackPoint(it.lat, it.lon) } }

    /** Distance, ascent, descent, time: the planner's day numbers summed when every day has them, else the points' length only. */
    private fun numbers(plan: PlanContent): DoubleArray = plan.numbers

    override fun addTrack(name: String, track: TrackContent, createdMs: Long, uuid: String?): Tour {
        val (dist, up, down, dur) = stats(track)
        val id = db.insertTour(TourKind.IMPORTED, name, track.activity.name, track.sac, dist, up, down, dur, track.segments, track.waypoints,
            uuid = idFor(uuid), createdMs = createdMs)
        Backups.tourChanged(context, id)
        return db.getTour(id) ?: error("imported track $id not found after saving")
    }

    override fun replaceTrack(t: Tour, track: TrackContent): Boolean {
        val (dist, up, down, dur) = stats(track)
        return db.replaceImported(t.id, track.activity.name, track.sac, dist, up, down, dur, track.segments, track.waypoints)
            .also { if (it) Backups.tourChanged(context, t.id) }
    }

    override fun rename(t: Tour, name: String) { db.rename(t.id, name); Backups.tourChanged(context, t.id) }

    override fun setCreated(t: Tour, createdMs: Long) { db.setCreated(t.id, createdMs); Backups.tourChanged(context, t.id) }

    override fun setFavourite(t: Tour, favourite: Boolean) { if (db.setFavourite(t.id, favourite)) Backups.tourChanged(context, t.id) }

    override fun toBin(t: Tour) { if (db.setDeleted(t.id, System.currentTimeMillis())) Backups.tourChanged(context, t.id) }

    override fun fromBin(t: Tour) { if (db.setDeleted(t.id, null)) Backups.tourChanged(context, t.id) }

    /** Distance, ascent, descent and time like a GPX import (AppViewModel.importGpx). */
    private fun stats(track: TrackContent): List<Double> =
        TimeEstimate.trackStats(track.segments, track.activity, factors(track.activity))
            .let { listOf(it.distanceM, it.ascentM, it.descentM, it.durationS) }
}
