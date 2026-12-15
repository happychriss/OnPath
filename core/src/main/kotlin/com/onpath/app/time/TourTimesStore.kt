package com.onpath.app.time

import com.onpath.app.files.Disk
import com.onpath.app.debug.Problems
import org.json.JSONObject

/**
 * Moving time / breaks / planned vs. needed per recorded tour id (`tour-times.json`, atomic tmp + rename). Written by
 * the recording service when a tour ends; read by the tour summary. Never throws: a broken file = nothing known
 * (the summary then falls back to [BreakDetector.breaksIn] on the stored points).
 */
class TourTimesStore(private val file: String) {
    /** RecordingService's way in (it hands a File; recording moves onto [com.onpath.app.files.Disk] with A7). */
    constructor(file: java.io.File) : this(file.path)


    fun get(tourId: Long): TourTimes? = try {
        read().optJSONObject(tourId.toString())?.let { TourTimes.fromJson(it) }
    } catch (e: Exception) {
        Problems.warn("time", "Tour times file (tour-times.json) entry unreadable; breaks computed from the stored points", e)
        null
    }

    /** Every stored entry by tour id, read once (My routes' list); an unreadable entry is left out (reported). */
    fun all(): Map<Long, TourTimes> {
        val o = read()
        return o.keys().asSequence().mapNotNull { k ->
            val id = k.toLongOrNull() ?: return@mapNotNull null
            try {
                o.optJSONObject(k)?.let { id to TourTimes.fromJson(it) }
            } catch (e: Exception) {
                Problems.warn("time", "Tour times file (tour-times.json) entry $k unreadable; its row shows no average", e)
                null
            }
        }.toMap()
    }

    fun put(tourId: Long, t: TourTimes) {
        try {
            val o = read()
            o.put(tourId.toString(), t.toJson())
            // keep the file small: the newest [MAX] tours
            val keys = o.keys().asSequence().mapNotNull { it.toLongOrNull() }.sorted().toList()
            keys.take((keys.size - MAX).coerceAtLeast(0)).forEach { o.remove(it.toString()) }
            Disk.writeText(file, o.toString())
        } catch (e: Exception) {
            Problems.error("time", "Tour times file (tour-times.json) could not be saved", e)
        }
    }

    private fun read(): JSONObject = try {
        if (Disk.isFile(file)) JSONObject(Disk.readText(file)) else JSONObject()
    } catch (e: Exception) {
        Problems.warn("time", "Tour times file (tour-times.json) unreadable; starting empty", e)
        JSONObject()
    }

    companion object {
        const val FILE = "tour-times.json"
        private const val MAX = 500
    }
}
