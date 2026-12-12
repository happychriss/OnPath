package com.onpath.app.e2e.suite

import android.os.Bundle
import androidx.test.platform.app.InstrumentationRegistry
import com.onpath.app.data.TourDb
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Not a check of the app: the suite's tidy-up after a red flow (captain 2026-12-12; run 20261211: the red day of flow 2 left
 * its tour open, flow 4 met „Unterbrochene Tour“ and went red for it). `tools/test/full-suite.sh` runs it on its own after a
 * red flow. The start of an instrumentation ends the app's process, whatever state it was in (a red step, a crash, the
 * watchdog); the recording is in the database point by point, so here the open tour is closed as saved – no taps, the
 * screen may be what is broken. Says `openTour=<what>` to the runner; nothing open = nothing done.
 */
class EndOpenTour {
    @Test fun endAndSave() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val db = TourDb.get(inst.targetContext)
        val open = db.findActiveRecording() ?: return
        db.finishOtherActive(exceptId = -1)
        assertNull("the open tour is closed", db.findActiveRecording())
        inst.sendStatus(0, Bundle().apply { putString("openTour", "${open.name} (${open.distanceM.toInt()} m)") })
    }
}
