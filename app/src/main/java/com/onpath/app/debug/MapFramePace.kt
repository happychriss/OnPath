package com.onpath.app.debug

/**
 * The map's own frames during one gesture, for the diagnosis of OnPath Test only (MapHost makes none in a release). The map draws on
 * its own surface, which the window's FrameMetrics ([FrameJankMeter]) do not see. Two parts: while the finger drags, and the glide
 * after it. Pure, main thread only; unit tested (DiagnosticsSmallTest).
 */
class MapFramePace(private val hz: () -> Float) {
    private class Part { val gaps = ArrayList<Double>(); val work = ArrayList<Double>() }

    private var drag = Part()
    private var glide = Part()
    private var fingerDown = true
    private var lastNs = -1L

    /** The finger came down or left: the time between the two parts belongs to neither. */
    fun finger(down: Boolean) { fingerDown = down; lastNs = -1L }

    /** A frame is drawn; [workMs] = the map's own CPU time for it. */
    fun frame(nowNs: Long, workMs: Double) {
        val gap = if (lastNs < 0) null else (nowNs - lastNs) / 1_000_000.0
        lastNs = nowNs
        // a finger that rests on the map draws nothing: no gap of the map's
        if (gap == null || (fingerDown && gap > REST_MS)) return
        (if (fingerDown) drag else glide).run { gaps.add(gap); work.add(workMs) }
    }

    /** The map rests: the gesture's line (null without frames); the next gesture starts empty. */
    fun end(what: String): String? {
        val parts = listOf("drag" to drag, "glide" to glide).filter { it.second.gaps.isNotEmpty() }
        drag = Part(); glide = Part(); lastNs = -1L
        if (parts.isEmpty()) return null
        val rate = hz().coerceIn(30f, 240f)
        return "$what drawn at ${Math.round(rate)} Hz – " + parts.joinToString("; ") { (name, p) ->
            val late = p.gaps.count { it > LATE * 1000.0 / rate }
            "$name: ${p.gaps.size} frames, ${Math.round(1000.0 * p.gaps.size / p.gaps.sum())} per s, $late late, " +
                "gap p95 ${fmt(p95(p.gaps))} ms, longest ${fmt(p.gaps.max())} ms, work p95 ${fmt(p95(p.work))} ms"
        }
    }

    private fun p95(v: List<Double>) = v.sorted()[(Math.ceil(0.95 * v.size).toInt() - 1).coerceIn(0, v.lastIndex)]
    private fun fmt(v: Double) = String.format(java.util.Locale.ROOT, "%.1f", v)

    private companion object {
        const val REST_MS = 200.0
        /** A frame later than this many display frames missed at least one. */
        const val LATE = 1.5
    }
}
