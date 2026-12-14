package com.onpath.app.navigation

import com.onpath.app.data.AtomicFiles
import com.onpath.app.data.FollowFile
import com.onpath.app.navigation.Trace.line
import com.onpath.app.navigation.Trace.pt
import com.onpath.app.routing.Activity
import com.onpath.app.testkit.ProblemsRule
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Collections

/**
 * Field S10 2026-12-04 (the main thread stood 943 ms in `NavSessionStore.save`, its fsync behind a 750 MB map write; Pixel 7
 * 2026-12-14: up to 3.5 s): the thread that follows, ends or re-routes – the main thread – writes the navigation's files at
 * once but never waits for the storage; the sync follows on another thread. The newest content is what is synced.
 */
class FollowStoreNoWaitTest {
    @get:Rule val tmp = TemporaryFolder()
    @get:Rule val problems = ProblemsRule()

    /** file name → thread that waited for the storage. */
    private val waits = Collections.synchronizedList(ArrayList<Pair<String, Thread>>())

    @Before fun watch() { AtomicFiles.onSync = { f -> if (f.absolutePath.startsWith(tmp.root.absolutePath)) waits += f.name to Thread.currentThread() } }
    @After fun unwatch() { AtomicFiles.onSync = null }

    private fun session(token: Long) = NavSession.start(NavKind.PLAN, "Plan $token", Activity.HIKE, 3, line(0.0 to 0.0, 1000.0 to 0.0),
        listOf(pt(0.0, 0.0), pt(1000.0, 0.0))).copy(token = token, reached = true)

    private fun waitedHere() = synchronized(waits) { waits.filter { it.second === Thread.currentThread() }.map { it.first } }

    @Test fun followingARoute_aReRoute_andTheEnd_neverWaitForTheStorage_theSyncFollows() {
        val store = FollowStore(tmp.root)
        val s = session(1)
        store.appFollows(s, s.name, s.active)
        assertEquals("written at once", 1L, store.load().session!!.token)
        assertTrue(store.serviceSaves(s.copy(current = line(0.0 to 50.0, 400.0 to 50.0), version = 2), lineAs = s.name))
        store.propose(s)
        assertEquals("the calling thread waited for the storage", emptyList<String>(), waitedHere())

        val until = System.nanoTime() + 5_000_000_000L
        while (synchronized(waits) { waits.map { it.first }.toSet() } != setOf(NavSession.FILE, FollowFile.NAME) && System.nanoTime() < until) Thread.sleep(5)
        assertEquals("both files are synced a moment later", setOf(NavSession.FILE, FollowFile.NAME), synchronized(waits) { waits.map { it.first }.toSet() })
        store.appEnds()
        assertEquals("the end does not wait either", emptyList<String>(), waitedHere())
    }

    /** The service asks whether the file is still its session's without reading the whole line again (up to 60 ms on the Pixel 7). */
    @Test fun whoseFileItIsIsKnownWithoutReadingItAgain_andAForeignChangeIsStillSeen() {
        val store = FollowStore(tmp.root)
        store.appFollows(session(2), "Plan 2", session(2).active)
        val f = File(tmp.root, NavSession.FILE)
        // the same size and time, its content no session any more: only someone who reads it would notice
        val at = f.lastModified(); val size = f.length().toInt()
        f.writeText("x".repeat(size)); assertTrue(f.setLastModified(at))
        assertFalse("another session's re-route is dropped – known, not read", FollowStore(tmp.root).serviceSaves(session(1)))
        // changed behind the store's back: read, found unreadable, replaced by the service's whole session as before
        f.writeText("{\"v\":1,\"orig")
        assertTrue(FollowStore(tmp.root).serviceSaves(session(1)))
    }
}
