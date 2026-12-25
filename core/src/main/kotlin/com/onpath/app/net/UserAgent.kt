package com.onpath.app.net

/**
 * Who asks, on every request the app sends out (our servers, Photon, Nominatim, a shared link's redirects, GitHub, the map
 * server): the app, its version and our site, so an operator can reach us when OnPath's traffic is a problem.
 */
object UserAgent {
    /** `OnPath/<version> (+https://onpath.earth)`. */
    fun of(version: String): String = "OnPath/$version (+https://onpath.earth)"
}
