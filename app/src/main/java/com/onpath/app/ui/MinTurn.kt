package com.onpath.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/**
 * The ⟳ ring of the browser row turns at least [minMs] (one full turn) from the start of a pass, even when the pass ends
 * sooner – a sync round often takes less than a frame, and the user must see that the tap arrived. Pure; [MinTurnTest].
 */
class MinTurn(private val minMs: Long = MIN_MS) {
    private var since: Long? = null

    /** Whether the ring shows at [nowMs] while the pass is [busy]. */
    fun shows(busy: Boolean, nowMs: Long): Boolean {
        if (busy) { if (since == null) since = nowMs; return true }
        val s = since ?: return false
        if (nowMs - s < minMs) return true
        since = null
        return false
    }

    /** Milliseconds the ring still turns after its pass ended; 0 = none. */
    fun leftMs(nowMs: Long): Long = since?.let { (it + minMs - nowMs).coerceAtLeast(0) } ?: 0

    companion object {
        /** One full turn of the ring. */
        const val MIN_MS = 600L
    }
}

/** [busy], held true until the ring turned at least once ([MinTurn]). */
@Composable
fun heldForOneTurn(busy: Boolean): Boolean {
    val turn = remember { MinTurn() }
    var tick by remember { mutableIntStateOf(0) }
    check(tick >= 0) // read: a tick recomposes once the turn is done
    val shown = turn.shows(busy, android.os.SystemClock.uptimeMillis())
    LaunchedEffect(busy, shown) {
        if (!busy && shown) { kotlinx.coroutines.delay(turn.leftMs(android.os.SystemClock.uptimeMillis())); tick++ }
    }
    return shown
}
