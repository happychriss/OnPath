package com.onpath.app.recording

import android.content.Context
import com.onpath.app.cells.AppCells
import com.onpath.app.data.DataFiles
import com.onpath.app.data.Prefs
import com.onpath.app.debug.Problems
import com.onpath.app.navigation.NavState
import com.onpath.app.navigation.StreetNameSource
import com.onpath.app.navigation.TileStreetNames
import com.onpath.strings.Txt
import java.io.File
import java.util.concurrent.Executors

/**
 * The street names for the voice's turns (Developer tools → „Straßennamen ansagen“, on by default – Chriss 2026-12-10;
 * [com.onpath.app.navigation.StreetNames]). Both switches are read with every voice input (each position), so they work at once,
 * also in a running navigation (Chriss 2026-12-10: switched on, nothing heard until a new route came). When names are
 * on, the tiles under the line's turns are read ahead on a thread of its own – for each new line, and when the switch
 * goes on – so the voice finds them decoded.
 */
internal class StreetNamesFeed internal constructor(
    private val streetNamesOn: () -> Boolean,
    private val crossingsOn: () -> Boolean,
    /** Reads the tiles under these turns ahead (on its own thread). */
    private val warm: (List<Pair<Double, Double>>) -> Unit,
    private val names: StreetNameSource,
) {
    constructor(ctx: Context) : this(Prefs(ctx), TileStreetNames({ baseMap(ctx) }, { Txt.language() }))

    private constructor(prefs: Prefs, tiles: TileStreetNames) : this(
        { prefs.announceStreetNames }, { prefs.announceCrossings }, warmer(tiles), tiles)

    private var warmedVersion = Int.MIN_VALUE

    /** The source for this line's turns, null while the switch is off. */
    fun forLine(st: NavState): StreetNameSource? {
        val on = try { streetNamesOn() } catch (e: Exception) {
            Problems.warn("voice", "Street names switch not read – turns without names", e); false
        }
        if (!on) {
            warmedVersion = Int.MIN_VALUE // switched on again later: read ahead again
            return null
        }
        if (st.version != warmedVersion) {
            warmedVersion = st.version
            val turns = st.line.filter { it.turn != null }.map { it.lat to it.lon }
            try { warm(turns) } catch (e: Exception) { Problems.warn("voice", "Street names of the route not read ahead", e) }
        }
        return names
    }

    /**
     * Developer tools → „Kreuzungen ansagen“ (on by default, Chriss 2026-12-10; [com.onpath.app.navigation.CrossingCues]):
     * read every time, like the street names – it works at once.
     */
    fun crossings(@Suppress("UNUSED_PARAMETER") st: NavState): Boolean =
        try { crossingsOn() } catch (e: Exception) {
            Problems.warn("voice", "Crossings switch not read – none said", e); false
        }

    private companion object {
        /** The tiles under the turns read ahead on a thread of its own, so the voice finds them decoded. */
        fun warmer(tiles: TileStreetNames): (List<Pair<Double, Double>>) -> Unit {
            val exec by lazy { Executors.newSingleThreadExecutor { r -> Thread(r, "street-names").apply { isDaemon = true } } }
            return { turns ->
                exec.execute {
                    try { tiles.warm(turns) } catch (e: Exception) { Problems.warn("voice", "Street names of the route not read ahead", e) }
                }
            }
        }

        /** The base map with the z14 names: the map store's generation, else the region package in the data folder. */
        fun baseMap(ctx: Context): File? =
            AppCells.get(ctx).mapDir()?.let { File(it, "base.pmtiles") }?.takeIf { it.isFile }
                ?: File(DataFiles(ctx).dir, "base.pmtiles").takeIf { it.isFile }
    }
}
