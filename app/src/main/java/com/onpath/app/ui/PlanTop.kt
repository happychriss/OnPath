package com.onpath.app.ui

/**
 * What may stand at the top of Plan's map – one sign at a place (Pixel 7, 2026-11-30: the box before the start half over „Nur
 * Übersichtskarte · Detailkarte laden“). Pure: the screen draws what comes out of here and nothing else there.
 */
object PlanTop {
    class Placed<M : Any, P : Any>(val message: M?, val pill: P?, val strip: Boolean, val overview: Boolean,
                                   /** A box or pill stands there: what comes below moves down, the waiting sign keeps away. */
                                   val boxStands: Boolean)

    /** [startBox]: the box before a tour starts is open. It wins; then a box, the pill, the [strip] (loading sign).
     *  [mapWait]: how the wait for a map shows now ([com.onpath.app.ui.progress.WaitForm]) – then the overview pill offers nothing. */
    fun <M : Any, P : Any> of(startBox: Boolean, message: M?, pill: P?, strip: Boolean = false, overview: Boolean = false,
                                   mapWait: com.onpath.app.ui.progress.WaitForm = com.onpath.app.ui.progress.WaitForm.NOTHING): Placed<M, P> =
        if (startBox) Placed(null, null, strip = false, overview = false, boxStands = true)
        else Placed(message, pill.takeIf { message == null }, strip && message == null && pill == null, overview && mapWait == com.onpath.app.ui.progress.WaitForm.NOTHING, message != null || pill != null)
}
