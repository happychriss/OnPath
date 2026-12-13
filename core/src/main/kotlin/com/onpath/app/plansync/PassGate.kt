package com.onpath.app.plansync

/**
 * Which pass a sync run makes ([PlanSync]): no tour → the full pass. During a tour (Chriss 2026-12-06, „Ja, so, vor dem
 * Release“; captain's go on C): a run asked for by the phone's own change ([PlanSync.changed]) or the manual ⟳ / pull
 * ([send]) makes the [HALF][Step.HALF] pass – the phone's changes go up, the browser's are fetched, nothing comes into the
 * tours until the tour has ended; every other trigger (the 15 s poll, the app back, the network back) does nothing – battery.
 * The pairing handshake right after a scan (field bug 2026-10-31: paired during a tour, the browser waited for the phone's
 * hello forever) wins over a half pass: a scan [arm]s the gate once, the next run takes it – one per scan, never a loop.
 * A tour's start (Chriss 2026-12-13) asks for one run that says so ([tourStarted]): the handshake's – hello + one pull, no
 * tours – unless a change of the phone waits, whose half pass says it too.
 * Thread-safe, pure.
 */
class PassGate {
    enum class Step { FULL, HANDSHAKE, HALF, SKIP }

    @Volatile private var armed = false
    @Volatile private var tourSaid = true

    /** A pairing was made / a browser joined: the next run may say hello also during a tour. */
    fun arm() { armed = true }

    /** A tour started: the next run says it to the browser – once, not again if it fails (battery). */
    fun tourStarted() { tourSaid = false }

    /**
     * The next run's pass; takes the armed handshake (also when no tour runs – the full pass says hello too). [send] = the
     * run was asked for by a change on the phone or by hand.
     */
    @Synchronized fun next(touring: Boolean, send: Boolean = false): Step {
        val handshake = armed
        armed = false
        val say = !tourSaid
        tourSaid = true
        return when {
            !touring -> Step.FULL
            handshake -> Step.HANDSHAKE
            send -> Step.HALF
            say -> Step.HANDSHAKE
            else -> Step.SKIP
        }
    }
}
