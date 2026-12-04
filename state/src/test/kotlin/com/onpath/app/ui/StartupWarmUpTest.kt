package com.onpath.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * S10 2026-12-04: `SettingsPage.<clinit>` held the main thread 1.7 s at the first Plan frame – the first touch of the
 * generated string tables. [StartupWarmUp] loads them at app start on its own thread (wired in `OnPathApp`, see
 * `app/…/OnPathAppWarmUpWiringTest`).
 */
class StartupWarmUpTest {

    @Test fun warmLoadsSettingsPageAndEveryTextTable() {
        val n = StartupWarmUp.warm()
        assertTrue("every text table is touched ($n texts)", n > 1000)
        assertTrue(SettingsPage.entries.isNotEmpty())
    }

    @Test fun startRunsOnItsOwnNormalPriorityDaemonThreadAndEnds() {
        val t = StartupWarmUp.start()
        assertNotSame(Thread.currentThread(), t)
        assertTrue("never keeps the process alive", t.isDaemon)
        assertTrue("normal priority: main may wait on its class init (no priority inversion)", t.priority == Thread.NORM_PRIORITY)
        t.join(TimeUnit.SECONDS.toMillis(30))
        assertFalse("done", t.isAlive)
    }
}
