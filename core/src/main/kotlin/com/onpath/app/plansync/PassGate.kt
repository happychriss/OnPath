package com.onpath.app.plansync

/**
 * Which pass a sync run makes ([PlanSync]): no tour → the full pass. During a tour (Chriss 2026-12-06, „Ja, so, vor dem
 * Release“; captain's go on C): a run asked for by the phone's own change ([PlanSync.changed]) or the manual ⟳ / pull
 * ([send]), and by My routes / Browser sync being open (Chriss 2026-12-13: „wenn ich meine Touren öffne, dann checkt das Handy
 * immer“), makes the [HALF][Step.HALF] pass – the phone's changes go up, the browser's tours come in, only the followed
 * route waits for the tour's end; every other trigger (the app back, the network back) does nothing – battery.
 * The pairing handshake right after a scan (field bug 2026-10-31: paired during a tour, the browser waited for the phone's
 * hello forever) wins over a half pass: a scan [arm]s the gate once, the next run takes it – one per scan, never a loop.
 * Thread-safe, pure.
 */
class PassGate {
    enum class Step { FULL, HANDSHAKE, HALF, SKIP }

    @Volatile private var armed = false

    /** A pairing was made / a browser joined: the next run may say hello also during a tour. */
    fun arm() { armed = true }

    /**
     * The next run's pass; takes the armed handshake (also when no tour runs – the full pass says hello too). [send] = the
     * run was asked for by a change on the phone, by hand or by My routes / Browser sync being open.
     */
    @Synchronized fun next(touring: Boolean, send: Boolean = false): Step {
        val handshake = armed
        armed = false
        return when {
            !touring -> Step.FULL
            handshake -> Step.HANDSHAKE
            send -> Step.HALF
            else -> Step.SKIP
        }
    }
}
