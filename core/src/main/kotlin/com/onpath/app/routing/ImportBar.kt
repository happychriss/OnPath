package com.onpath.app.routing

/**
 * The GPX import's bar ([TrackCorridor.thinned], app and planner): how much of the routing is done, by length. Each pass
 * has a number of metres to route; what is done moves the bar by its part of all that is left, so a pass that turns out
 * longer or shorter (the gaps are only known once the track was routed) changes the pace from there on – the bar never
 * jumps, never waits and never goes back. [say] gets 0..1.
 */
class ImportBar(private val trackM: Double, private val say: (Double) -> Unit) {
    /** The passes; [perM] = its time per metre of track to do (MEND: per metre of the gaps), measured with the real router. */
    enum class Pass(val perM: Double) { FIRST(2.5), CLOSE(1.2), CLEAN(2.0), AGAIN(1.0), MEND(45.0) }

    companion object {
        /** A gap with its good track on either side ([TrackMend.PAD_M]) is about so much longer than the track missed in it. */
        const val GAP_PER_MISSED = 5.0
        /** What a metre of a gap costs [Pass.CLOSE] on top. */
        private const val CLOSE_PER_GAP_M = 12.0
    }

    // before the first look: AGAIN and the gaps as on a usual tour
    private val work = DoubleArray(Pass.entries.size) { val p = Pass.entries[it]; p.perM * trackM * when (p) { Pass.AGAIN -> 0.5; Pass.MEND -> 0.05; else -> 1.0 } }
    private val done = DoubleArray(Pass.entries.size)
    private var at = 0.0

    /** [pass] has [metres] to do from here on (it starts anew). */
    fun work(pass: Pass, metres: Double) { work[pass.ordinal] = pass.perM * metres; done[pass.ordinal] = 0.0 }

    /** The first pass is over: about [metres] of gaps, which the passes after it route more closely. */
    fun gaps(metres: Double) {
        val m = metres.coerceAtMost(trackM)
        work(Pass.CLOSE, trackM + CLOSE_PER_GAP_M * m)
        work(Pass.MEND, m)
    }

    /** [pass] is done up to [share] (0..1). */
    fun at(pass: Pass, share: Double) {
        val i = pass.ordinal
        if (share <= done[i]) return
        val left = work.indices.sumOf { work[it] * (1 - done[it]) }
        val now = work[i] * (share.coerceAtMost(1.0) - done[i])
        done[i] = share.coerceAtMost(1.0)
        if (left <= 0 || now <= 0) return
        at = if (now >= left) 1.0 else at + (1 - at) * now / left
        say(at)
    }
}
