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
 * [com.onpath.app.navigation.StreetNames]). The switch is read again with every new line; when on, the tiles under the
 * line's turns are read ahead on a thread of its own, so the voice finds them decoded.
 */
internal class StreetNamesFeed(private val ctx: Context) {
    private var version = Int.MIN_VALUE
    private var on = false
    private val exec by lazy { Executors.newSingleThreadExecutor { r -> Thread(r, "street-names").apply { isDaemon = true } } }
    private val names by lazy { TileStreetNames({ baseMap() }, { Txt.language() }) }

    /** The source for this line's turns, null while the switch is off. */
    fun forLine(st: NavState): StreetNameSource? {
        if (st.version != version) {
            version = st.version
            on = try { Prefs(ctx).announceStreetNames } catch (e: Exception) {
                Problems.warn("voice", "Street names switch not read – turns without names", e); false
            }
            if (on) {
                val turns = st.line.filter { it.turn != null }.map { it.lat to it.lon }
                try {
                    exec.execute {
                        try { names.warm(turns) } catch (e: Exception) { Problems.warn("voice", "Street names of the route not read ahead", e) }
                    }
                } catch (e: Exception) {
                    Problems.warn("voice", "Street names of the route not read ahead", e)
                }
            }
        }
        return if (on) names else null
    }

    /**
     * Developer tools → „Kreuzungen ansagen“ (on by default, Chriss 2026-12-10; [com.onpath.app.navigation.CrossingCues]):
     * read again with every new line, like the street names.
     */
    fun crossings(st: NavState): Boolean {
        if (st.version != crossingsVersion) {
            crossingsVersion = st.version
            crossingsOn = try { Prefs(ctx).announceCrossings } catch (e: Exception) {
                Problems.warn("voice", "Crossings switch not read – none said", e); false
            }
        }
        return crossingsOn
    }
    private var crossingsVersion = Int.MIN_VALUE
    private var crossingsOn = false

    /** The base map with the z14 names: the map store's generation, else the region package in the data folder. */
    private fun baseMap(): File? =
        AppCells.get(ctx).mapDir()?.let { File(it, "base.pmtiles") }?.takeIf { it.isFile }
            ?: File(DataFiles(ctx).dir, "base.pmtiles").takeIf { it.isFile }
}
