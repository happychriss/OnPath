package com.onpath.app.ui.search

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.onpath.app.debug.Problems
import com.onpath.app.poi.PoiIntents
import com.onpath.app.poi.PoiLinks
import com.onpath.app.routing.GeoPoint
import com.onpath.app.search.GoogleSearchLink
import com.onpath.app.search.Place
import com.onpath.app.ui.AppViewModel
import com.onpath.app.ui.PageFade

/** Full-screen search view while [AppViewModel.searchOpen] (Plan mode). Back closes it. */
@Composable
fun SearchHost(vm: AppViewModel) {
    if (vm.searchFlow.searchOpen) BackHandler { vm.searchFlow.closeSearch() }
    // fades in and out like the other full pages (PageFade, owner)
    PageFade(vm.searchFlow.searchOpen) {
        val ctx = LocalContext.current
        val s = vm.search
        SearchScreen(
            s.ui,
            SearchActions(
                // a plan link pasted into the box opens the plan (A-005); any other pasted text is a submitted search
                onQuery = { q -> if (!vm.pastedPlanLink(q)) { if (SearchState.pasted(s.ui.query, q)) s.onPaste(q) else s.onQuery(q) } }, onCategory = s::onCategory, onClear = s::clear,
                onBack = vm.searchFlow::closeSearch, onPick = vm.searchFlow::pickSearchResult,
                onGoogle = { q -> openGoogle(ctx, GoogleSearchLink.url(q)) },
                onClearRecent = s::clearRecent,
                onAllFavourites = s::showAllFavourites,
                // the ★ of a favourite row: stored at once (sync tombstone, backup), the row stays until the search is left
                onFavourite = { p, on -> vm.keptPlaces.setFavourite(p, on); s.favouriteTapped(p, on) },
                onSubmit = s::submit, onNoteOk = s::onlineNoteOk,
            ),
        )
    }
}

/** The place card for the POI / search result in [AppViewModel.planPoi] (Plan mode). */
@Composable
fun PlaceCardHost(vm: AppViewModel) {
    val place = vm.placeMenus.cardPlace ?: return
    val ctx = LocalContext.current
    // Marker for the place while its card is open (search results may have no map symbol).
    DisposableEffect(place.id) {
        val p = GeoPoint(place.lat, place.lon)
        if (place.source != Place.Source.POI) vm.highlight = p
        onDispose { if (vm.highlight == p) vm.highlight = null }
    }
    PlaceCard(
        vm.placeMenus.placeCardUi(place),
        PlaceCardActions(
            onAdd = { vm.addPlace(place, AppViewModel.PlaceRole.SMART) },
            onRemove = { vm.removePlace(place) },
            onStart = { vm.addPlace(place, AppViewModel.PlaceRole.START) },
            onDestination = { vm.addPlace(place, AppViewModel.PlaceRole.DESTINATION) },
            onGoogle = { PoiIntents.openGoogleMaps(ctx, place.poi?.let(PoiLinks::googleMaps)
                ?: PoiLinks.googleMaps(place.name, place.lat, place.lon, label = place.title())) },
            onClose = vm.placeMenus::closePlaceCard,
        ),
    )
}

/** Google Maps app if installed, else the browser. Link-out only. */
fun openGoogle(context: Context, url: String) {
    val uri = Uri.parse(url)
    fun start(i: Intent) = try {
        if (context !is android.app.Activity) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(i); true
    } catch (_: ActivityNotFoundException) { false // expected: Google Maps app not installed → try the browser
    } catch (e: Exception) { Problems.warn("search", "Google Maps link could not be opened", e); false }
    if (!(start(Intent(Intent.ACTION_VIEW, uri).setPackage(PoiLinks.GOOGLE_MAPS_PACKAGE)) || start(Intent(Intent.ACTION_VIEW, uri))))
        Problems.warn("search", "No app (Google Maps or browser) could open the Google Maps link")
}
