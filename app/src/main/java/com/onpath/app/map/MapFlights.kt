package com.onpath.app.map

import android.animation.ValueAnimator
import com.onpath.app.debug.MapJank
import com.onpath.app.debug.Problems
import com.onpath.app.domain.FarView
import com.onpath.app.domain.FlightLook
import com.onpath.app.domain.MapFlight
import com.onpath.app.routing.GeoPoint
import com.onpath.app.ui.progress.WaitMotion
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdate
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style

/**
 * The one way the app moves the map to another place (found place, locate, whole route): MapLibre's arc – animateCamera
 * flies –, its time by the way ([MapFlight]); at once when animations are off in the system.
 */
internal class MapFlights(private val map: MapLibreMap, private val density: Float, private val followMoves: FollowMoves, style: Style) {
    /** The detailed map on a far flight: away on the way, in softly at the end. */
    val detail = SoftDetail(map, style)

    /** Counts the flights and the starts of following: a callback of an older one does nothing. */
    private var no = 0
    var flying = false
        private set(v) { field = v; if (!v) WaitMotion.mapFlies = false }
    init { flying = false } // a flight of the style before this one never keeps the signs still
    /** The flight goes to my position, to follow it there ([toFollow]); a camera mode set on the way ends that plan. */
    private var followsThen = false

    /** [baseMs] = a short way; [stopped] / [arrived]: how it ended, not when a newer move replaced it. */
    fun fly(update: CameraUpdate, baseMs: Int, stopped: () -> Unit = {}, arrived: () -> Unit = {}) {
        val mine = ++no
        val goal = update.getCameraPosition(map)
        val ms = goal?.target?.let { ms(it, goal.zoom, baseMs) } ?: baseMs
        val end = object : MapLibreMap.CancelableCallback {
            override fun onCancel() { if (mine == no) { flying = false; detail.now(); stopped() } }
            override fun onFinish() { if (mine == no) { flying = false; detail.arrive(soft = !stutters()); arrived() } }
        }
        flying = ms > 0
        if (flying && far(goal?.target)) { WaitMotion.mapFlies = true; detail.flightStarts(aboveMs(goal!!.target!!, goal.zoom, ms)) } else { WaitMotion.mapFlies = false; detail.now() }
        if (ms > 0) map.animateCamera(update, ms, end) else map.moveCamera(update, end)
    }

    private fun ms(to: LatLng, zoom: Double, base: Int): Int {
        val now = map.cameraPosition
        val from = now.target ?: return base
        return MapFlight.ms(GeoPoint(from.latitude, from.longitude), now.zoom, GeoPoint(to.latitude, to.longitude), zoom,
            view = (maxOf(map.width, map.height) / density).toDouble(), base = base,
            slow = stutters(), animate = ValueAnimator.areAnimatorsEnabled())
    }

    /** When the flight is above the zoom at which the detailed map goes, by its clock. */
    private fun aboveMs(to: LatLng, zoom: Double, ms: Int): Int? {
        val now = map.cameraPosition
        val from = now.target ?: return null
        return MapFlight.aboveMs(GeoPoint(from.latitude, from.longitude), now.zoom, GeoPoint(to.latitude, to.longitude), zoom,
            view = (maxOf(map.width, map.height) / density).toDouble(), ms = ms, zoom = FlightLook.HIDE_BELOW_ZOOM)
    }

    private fun stutters() = ReliefAuto.stutters(MapJank.tally.recent())

    private fun far(to: LatLng?): Boolean {
        val from = map.cameraPosition.target
        return from != null && to != null && FlightLook.overviewOnly(GeoPoint(from.latitude, from.longitude), GeoPoint(to.latitude, to.longitude))
    }

    /** A finger on the map ends the flight where it is, and the detailed map is there at once; true when one ran. Never throws. */
    fun stop(): Boolean {
        if (!flying) { detail.now(); return false }
        runCatching { map.cancelTransitions() }.onFailure { Problems.warn("map", "Map flight not stopped by the finger", it) }
        return true
    }

    /**
     * The camera mode is being set. [follow] = following in Plan starts: with my position far away MapLibre would jump there
     * (more than 50 000 px, its Utils.immediateAnimation), so the map flies there first and [startFollowing] at that zoom
     * comes on arrival; a finger on the way ends both ([onDismissed]). False = nothing to fly, MapLibre's own transition does.
     */
    fun toFollow(follow: Boolean, startZoom: Double?, onDismissed: () -> Unit, startFollowing: (Double) -> Unit): Boolean {
        followsThen = false
        if (!follow) return false
        no++ // MapLibre's transition replaces a flight
        if (flying) { flying = false; detail.now() }
        try {
            val lc = map.locationComponent
            val me = lc.lastKnownLocation?.let { LatLng(it.latitude, it.longitude) } ?: return false
            val now = map.cameraPosition
            val from = now.target ?: return false
            if (lc.cameraMode != CameraMode.NONE) return false
            if (from.distanceTo(me) / map.projection.getMetersPerPixelAtLatitude((from.latitude + me.latitude) / 2) < JUMP_PX) return false
            val zoom = startZoom ?: FarView.positionZoom(now.zoom)
            followMoves.end()
            followsThen = true
            fly(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder(now).target(me).zoom(zoom).padding(0.0, 0.0, 0.0, 0.0).build()), 750,
                stopped = { if (followsThen) onDismissed() }) { if (followsThen) startFollowing(zoom) }
            return true
        } catch (e: Exception) {
            Problems.warn("map", "Flight to the position not started, following at once", e)
            followsThen = false
            return false
        }
    }

    private companion object { const val JUMP_PX = 50_000.0 }
}
