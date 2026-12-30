@file:JvmName("WebApiKt") // one facade with WebApi.kt: the page's exports stay top-level names of the module
@file:JvmMultifileClass
package com.onpath.web

import com.onpath.app.debug.Problems
import com.onpath.app.poi.KindSigns
import com.onpath.app.poi.PoiFilter
import com.onpath.app.poi.PoiGroup
import com.onpath.app.poi.PoiKinds
import com.onpath.strings.*
import com.onpath.app.routing.GeoPoint
import com.onpath.app.search.RouteNamer
import org.teavm.jso.JSExport
import com.onpath.app.routing.Activity

/**
 * Small UI rules of the web page (docs/design/web-planner.md) – the app's own code: the route name proposed when a
 * plan is saved (search/RouteNamer, as the app's AppViewModel.suggestName) and the POI kind filters of Map content
 * (poi/PoiKinds + poi/PoiFilter, as the app's map/LayerSettings).
 */
object WebUi {
    /** [line] "lat,lon;…" (the route, thinned), [names] "start\tend\tvia1\tvia2…" (place names of stops, "" = none). */
    fun routeName(line: String, names: String): String {
        val pts = line.split(';').filter { it.isNotBlank() }.map { p -> p.split(',').let { GeoPoint(it[0].toDouble(), it[1].toDouble()) } }
        val n = names.split('\t')
        return try {
            RouteNamer.name(pts, WebSearch.places(), n.getOrNull(0)?.ifBlank { null }, n.getOrNull(1)?.ifBlank { null },
                n.drop(2).filter { it.isNotBlank() }) ?: ""
        } catch (e: Exception) {
            Problems.warn("search", "No route name proposed (naming failed)", e); ""
        }
    }

    /**
     * The app's POI kinds: [{key, group, en, glyph, sign, color}] in the app's order, the groups [{key, label}] (the names of
     * the app's Settings → POIs page, ui/SettingsScreen PoiGroup.label – same string resources) and the kinds hidden
     * by default.
     */
    fun poiKinds(): String = "{\"kinds\":" + PoiKinds.all.joinToString(",", "[", "]") {
        "{\"key\":" + q(it.key) + ",\"group\":" + q(it.group.name) + ",\"en\":" + q(it.label) + ",\"glyph\":" + q(it.glyph) + (KindSigns.path(it.key)?.let { d -> ",\"sign\":" + q(d) } ?: "") +
            ",\"color\":" + q("#" + (it.group.argb and 0xFFFFFFL).toString(16).padStart(6, '0')) + "}"
    } + ",\"groups\":" + PoiGroup.entries.joinToString(",", "[", "]") { "{\"key\":" + q(it.name) + ",\"label\":" + q(groupLabel(it)) + "}" } +
        ",\"defaultHidden\":" + PoiKinds.defaultHidden.joinToString(",", "[", "]") { q(it) } + "}"

    private fun groupLabel(g: PoiGroup): String = Txt.s(when (g) {
        PoiGroup.FOOD -> Res.string.settings_poi_group_food
        PoiGroup.HUT -> Res.string.settings_poi_group_hut
        PoiGroup.WATER -> Res.string.settings_poi_group_water
        PoiGroup.SIGHT -> Res.string.settings_poi_group_sight
        PoiGroup.TRANSPORT -> Res.string.settings_poi_group_transport
        PoiGroup.FACILITY -> Res.string.settings_poi_group_facility
        PoiGroup.OTHER -> Res.string.settings_poi_group_other
    })

    /** Filter JSON for one poi- layer with [hidden] ("k1,k2,…") kinds off; "" = no filter (PoiFilter.layerFilter). */
    fun poiFilter(original: String, hidden: String): String =
        PoiFilter.layerFilter(original.ifBlank { null }, PoiKinds.all.map { it.key },
            keySet(hidden)) ?: ""

    /** The hidden kinds after an update (PoiKinds.hiddenNow), all "k1,k2,…"; [known] "" = stored without the known kinds. */
    fun poiHidden(stored: String, known: String): String =
        PoiKinds.hiddenNow(keySet(stored), keySet(known).ifEmpty { null }).joinToString(",")

    private fun keySet(keys: String): Set<String> = keys.split(',').filter { it.isNotBlank() }.toSet()

    private fun q(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}

// ---- exports for the page (TeaVM; the module's names, see WebApi.kt) ----
// names of saved routes and when a route is fitted (the app's routing/PlanNames.kt – was mirrored in plans.ts / main.ts);
// [taken] = names, one per line
@JSExport fun planNewRouteName(proposed: String, dated: String, taken: String): String =
    com.onpath.app.routing.PlanNames.newRouteName(proposed, dated, taken.split('\n').filter { it.isNotEmpty() })
@JSExport fun planCopyName(name: String, taken: String): String =
    com.onpath.app.routing.PlanNames.copyName(name, taken.split('\n').filter { it.isNotEmpty() })
@JSExport fun routeFirst(before: Int, after: Int): Boolean = com.onpath.app.routing.RouteFit.firstRoute(before, after)
@JSExport fun routeFitAfterPlace(before: String, after: String): Boolean =
    com.onpath.app.routing.RouteFit.fitAfterPlace(Engine.parsePoints(before), Engine.parsePoints(after))
// ---- web UI rules (WebUi.kt): route name proposal, POI kind filters ----
@JSExport fun routeName(line: String, names: String): String = WebUi.routeName(line, names)
@JSExport fun poiKinds(): String = WebUi.poiKinds()
@JSExport fun poiFilter(original: String, hidden: String): String = WebUi.poiFilter(original, hidden)
@JSExport fun poiHidden(stored: String, known: String): String = WebUi.poiHidden(stored, known)
/**
 * The map look for the activity (the app's map/ActivityLayers, as MapController.setOverlay / setSacLimit apply it):
 * `{"visibility":{"<layer id>":true|false,…},"filters":{"routes-hike":[…],"routes-hike-over":[…]}}` for the style's
 * layer ids [layerIds] (comma-separated, style order).
 */
@JSExport fun activityLayers(activity: String, sac: Int, layerIds: String): String =
    com.onpath.app.map.ActivityLayers.toJson(Activity.valueOf(activity), sac, layerIds.split(',').filter { it.isNotEmpty() })
