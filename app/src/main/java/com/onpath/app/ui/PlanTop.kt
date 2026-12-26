package com.onpath.app.ui

import com.onpath.app.ui.progress.WaitForm

/**
 * What may stand at the top of Plan's map – one sign at a place (Pixel 7: the box before the start half over „Nur
 * Übersichtskarte · Detailkarte laden“). Pure: the screen draws what comes out of here and nothing else there.
 */
object PlanTop {
    /**
     * A large route's question „Karten für die Tour laden?“ ([ask]) as the top of the map may show it now. It is only held
     * back, never dropped: its state stays in MapDataFlow. The box before the start ([startBox]) asks it itself.
     * [waits]: the user waits for a map or route ([com.onpath.app.ui.progress.OneWait.Shown.chipSilent]); [window]: the
     * loading sign's window is open.
     */
    fun <T : Any> routeAsk(ask: T?, startBox: Boolean, waits: Boolean, window: Boolean): T? = ask.takeIf { !startBox && !waits && !window }

    class Placed<M : Any, P : Any>(val message: M?, val pill: P?, val strip: Boolean, val overview: Boolean,
                                   /** A box or pill stands there: what comes below moves down, the waiting sign keeps away. */
                                   val boxStands: Boolean)

    /** [startBox]: the box before a tour starts is open. It wins; then a box, the pill, the [strip] (loading sign).
     *  [mapWait]: how the wait for a map shows now ([com.onpath.app.ui.progress.WaitForm]) – then the overview pill offers nothing. */
    fun <M : Any, P : Any> of(startBox: Boolean, message: M?, pill: P?, strip: Boolean = false, overview: Boolean = false,
                                   mapWait: WaitForm = WaitForm.NOTHING): Placed<M, P> =
        if (startBox) Placed(null, null, strip = false, overview = false, boxStands = true)
        else Placed(message, pill.takeIf { message == null }, strip && message == null && pill == null, overview && mapWait == WaitForm.NOTHING, message != null || pill != null)
}
