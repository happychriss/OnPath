package com.onpath.app.map

import com.onpath.app.data.Tour
import com.onpath.app.data.TourKind
import com.onpath.app.routing.GeoPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.CopyOnWriteArrayList

/**
 * E2E run 52127944089 (OverviewSwipeE2ETest): a pass over the tours of the app's start still ran when a new tour was saved and its
 * overview opened. Its clean-up at the end took the new tour for a deleted one and removed the picture just stored.
 */
class OverviewMakerTidyTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun tour(id: Long) = Tour(id, TourKind.PLANNED, "T$id", id * 1000, "HIKING", 2, 1000.0, 10.0, 10.0, 600.0, "done", emptyList(), uuid = "u$id")

    @Test fun aTourSavedDuringAPassKeepsItsPicture() {
        val pics = OverviewPictures(tmp.newFolder("overviews")).apply { setSize(1080, 1400, 48) }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        lateinit var maker: OverviewMaker
        val old = tour(1); val new = tour(2)
        val drawn = CopyOnWriteArrayList<Long>()
        maker = OverviewMaker(pics, scope, binned = { emptySet() }, lineKey = { "L${it.id}" }, under = { emptyList() },
            line = { listOf(listOf(GeoPoint(46.0, 11.0), GeoPoint(46.1, 11.1))) }, theme = { "classic" },
            snap = { _, t, _, _, _, _ ->
                drawn += t.id
                if (t.id == 1L) {
                    // meanwhile: the new tour is saved (My routes reads its list again) and its opened overview stores the picture
                    pics.write("gone", OverviewPictures.Meta("k", 1f, 2f, 3f, 4f), byteArrayOf(1))
                    pics.write(new.uuid, OverviewPictures.Meta(OverviewRules.key("L2", emptyList(), 1080, 1400, "classic"), 1f, 2f, 3f, 4f), byteArrayOf(7))
                    maker.kick(listOf(new, old))
                }
                null
            }, busy = { false }, pauseMs = 0)
        try {
            maker.kick(listOf(old))
            runBlocking { withTimeout(10_000) { scope.coroutineContext.job.children.forEach { it.join() } } }
            assertEquals("the new tour's picture stays, a deleted tour's goes", setOf(new.uuid), pics.usage().keys)
            assertEquals("the new tour is not drawn again", listOf(1L), drawn.toList())
        } finally { scope.cancel() }
    }
}
