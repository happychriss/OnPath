package com.onpath.app.cells

import com.onpath.app.debug.Problems
import com.onpath.app.files.Disk
import org.json.JSONObject

/**
 * „Karten im WLAN aktuell halten“ (F-OFF-04, map-cells.md 24): once a day, on Wi-Fi, the installed areas are compared with what
 * lies FINISHED on the map server, and only the newer ones are loaded ([CellReason.NEWER]). It never asks the doorman for an area,
 * so it never starts a build: it reads the public `current.json` of each area ([CellApi.published]), then manifest and files.
 *
 * It runs in the rounds of [MapCells]' worker (one small step per round) and steps back for everything else: nothing during a tour, on
 * metered networks, while another area is on its way, or when the phone says no ([wanted]: the setting, battery). Stopped halfway,
 * the part files stay and it goes on later. The installed map stays until the newer one is complete ([CellStore.apply]).
 */
class NewerMaps internal constructor(
    private val cells: MapCells,
    private val api: CellApi?,
    /** The setting is on and the battery allows it; null = this [MapCells] never looks for newer maps (tests). */
    private val wanted: (() -> Boolean)?,
    private val now: () -> Long,
    /** After the app start the map on screen comes first. */
    private val startDelayMs: Long,
    private val load: (MapCells.Pending) -> Unit,
) {
    private val began = now()
    private val file get() = Disk.child(cells.store.root.path, "newer.json")
    private var lastCheck: Long? = null
    /** Today's check: the areas still to compare (null = no check runs) and the newer ones found. */
    private var left: ArrayDeque<CellId>? = null
    private val found = ArrayList<CellId>()
    private var retryAt = 0L

    private fun next(): MapCells.Pending? = synchronized(cells.queue) { cells.queue.values.firstOrNull { it.reason == CellReason.NEWER } }

    /** Another request is on its way: the newer maps wait. */
    private fun othersComing(): Boolean = synchronized(cells.queue) { cells.queue.values.filter { it.confirmed && it.reason != CellReason.NEWER } }
        .any { it.id in cells.updatingOnServer || CellLoadOrder.onWay(cells.state(it.id)) }

    /** Asked before every step, every file and every 256 KB of one. */
    fun mayLoad(): Boolean = wanted != null && api != null && !cells.holdUpdates && !cells.tourInBackground &&
        cells.connected() && cells.unmetered() && !othersComing() && wanted.invoke()

    /** More newer areas load right now: those downloaded wait for them, each join rewrites the whole store. */
    fun coming(): Boolean = next() != null && now() >= retryAt && mayLoad()

    /** One step: compare a few areas or load one. Null / a time = nothing to do now; a changed network, setting or tour wakes the worker. */
    fun step(): Long? {
        if (wanted == null || api == null) return null
        val t = now()
        val may = t >= retryAt && mayLoad()
        cells.showNewer(may)
        if (!may) return (retryAt - t).takeIf { it > 0 }
        val p = next()
        try {
            if (left == null && p != null) { load(p); return 0L }
            return check(t, api)
        } catch (e: CellApi.ApiException) {
            // an answer that will not change by itself: this area is left out, tomorrow's check finds it again; the others go on
            if (e.failure !in PASSING) {
                val c = left?.removeFirstOrNull() ?: p?.id
                Problems.info("cells", "Newer maps on Wi-Fi: map area $c left out today (${e.failure}); the map on the phone stays", e)
                if (left == null && p != null) cells.cancel(listOf(p.id))
                return 0L
            }
            retryAt = t + RETRY_MS
            Problems.info("cells", "Newer maps on Wi-Fi: stopped (${e.failure}); goes on later, the maps on the phone stay", e)
            ask() // what was found before it stopped
            return 0L
        }
    }

    private fun check(t: Long, api: CellApi): Long? {
        val todo = left ?: run {
            if (t - began < startDelayMs) return startDelayMs - (t - began)
            if (!due(lastCheck ?: read(), t)) return null
            ArrayDeque(cells.installed.value.map { it.id }).also { left = it }
        }
        val have = cells.installed.value.associate { it.id to it.version }
        repeat(PER_STEP) {
            val c = todo.firstOrNull() ?: return@repeat
            if (!mayLoad()) return 0L // goes on with the same area
            have[c]?.let { if (isNewer(api.published(c), it)) found += c }
            todo.removeFirst()
        }
        if (todo.isNotEmpty()) return 0L
        left = null; lastCheck = t
        writeCellsFile(file, JSONObject().put("at", t).toString())
        Problems.trace("cells", "Newer maps on Wi-Fi: ${have.size} area(s) compared, ${found.size} newer on the server")
        ask()
        return 0L
    }

    private fun ask() { if (found.isNotEmpty()) cells.request(found.toList(), CellReason.NEWER, ownPoint = false); found.clear() }

    private fun read(): Long = (try { if (Disk.isFile(file)) JSONObject(Disk.readText(file)).optLong("at") else 0L } catch (e: Exception) {
        Problems.warn("cells", "Day of the last map check unreadable; checked again", e); 0L
    }).also { lastCheck = it }

    companion object {
        const val START_DELAY_MS = 60_000L
        const val DAY_MS = 24L * 3600 * 1000
        const val RETRY_MS = 15 * 60_000L
        /** Areas compared in one round of the worker: a request of the user waits for no more than these. */
        const val PER_STEP = 5
        /** At most this many newer areas wait on disk for one join. */
        const val BATCH = 20
        /** Below this battery level nothing is loaded by itself. */
        const val MIN_BATTERY = 30
        private val PASSING = setOf(CellApi.Failure.OFFLINE, CellApi.Failure.UNREACHABLE, CellApi.Failure.SERVER, CellApi.Failure.BUSY)

        /** Once a day; a clock set back does not stop it. */
        fun due(last: Long, now: Long): Boolean = now - last >= DAY_MS || now < last

        /** The phone's side: the setting, the battery saver and the level in percent (null = not known). */
        fun phoneAllows(on: Boolean, saver: Boolean, level: Int?): Boolean = on && !saver && (level == null || level >= MIN_BATTERY)

        private val VERSION = Regex("""(\d{4}-\d{2}-\d{2})(?:\.(\d+))?(?:-s(\d+))?""")

        /**
         * [server] is a newer build than [phone] (names: tools/cells/cells.py version_name, "<osm date>[.<n>][-s<schema>]") that this
         * app can draw. Anything else – an older one, a developer build, an unknown name – is no.
         */
        fun isNewer(server: String?, phone: String): Boolean {
            val a = VERSION.matchEntire(server ?: return false)?.groupValues ?: return false
            val b = VERSION.matchEntire(phone)?.groupValues ?: return false
            if (CellApi.schemaOf(server) < CellApi.CELL_SCHEMA) return false
            return compareValuesBy(a, b, { it[1] }, { it[3].toIntOrNull() ?: 1 }, { it[2].toIntOrNull() ?: 1 }) > 0
        }
    }
}

/** No more newer maps by themselves now; the next day's check finds them again. Their begun downloads go, the installed maps stay. */
internal fun MapCells.dropNewer() {
    val ids = synchronized(queue) { // one lock: an area the user asks for meanwhile is not dropped with them
        showNewer(false)
        queue.values.filter { it.reason == CellReason.NEWER }.map { it.id }.also(::cancel)
    }
    ids.forEach { store.deleteDownloads(it) }
}

/** The newer maps do not fit beside the ones on the phone. */
internal fun MapCells.noRoomForNewer() {
    Problems.info("cells", "Newer maps on Wi-Fi: not enough free space to load and join them; the maps on the phone stay, checked again tomorrow")
    dropNewer()
}

/**
 * Replaces the file [path] so that a reader always finds the old or the new file, never none. Not `File.renameTo`: newer desktop
 * JDKs (25; not 21, not Android) delete the target first on Linux – the unit tests found requests.json missing for a
 * moment – and a fallback (delete, rename again) loses the saved requests when the second rename fails.
 */
internal fun writeCellsFile(path: String, text: String) {
    try { Disk.writeText(path, text) } catch (e: Exception) { Problems.warn("cells", "${Disk.nameOf(path)} not saved; map requests may be asked again", e) }
}
