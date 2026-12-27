package com.onpath.app.ui

import com.onpath.strings.*

/** One credit line; [link] = the page its licence asks to link to (the line is tapped to open it), null = text only. */
data class MapCredit(val text: String, val link: String? = null)

const val OSM_COPYRIGHT_URL = "https://www.openstreetmap.org/copyright"
const val DATA_LICENSE_URL = "https://github.com/happychriss/OnPath/blob/main/DATA-LICENSE.md"
const val OPENMAPTILES_URL = "https://openmaptiles.org/"

/** Full credits (Settings → About); the map shows only "© OpenStreetMap" and opens these on a tap. */
val MAP_CREDITS: List<MapCredit> get() = listOf(
    Res.string.settings_credit_osm to OSM_COPYRIGHT_URL, Res.string.settings_credit_osm_how to DATA_LICENSE_URL,
    Res.string.settings_credit_omt to OPENMAPTILES_URL,
    Res.string.settings_credit_terrain to null, Res.string.settings_credit_terrain_sources to null,
    Res.string.settings_credit_ne to null, Res.string.settings_credit_brouter to null, Res.string.settings_credit_icons to null,
    Res.string.settings_credit_maplibre to null,
).map { (key, link) -> MapCredit(Txt.s(key), link) }
