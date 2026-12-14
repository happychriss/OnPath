package com.onpath.web

import org.junit.Assert.assertEquals
import org.junit.Test

/** The Points list's drag on the page (WebRules.pointsDrag = the app's PlanPoints.dropIndex / shift, sortable.ts). */
class WebPointsDragTest {
    @Test fun dropRowAndTheRowsThatMoveAside() {
        // row 1 dragged 2 rows down (rows 40 px): lands on 3, rows 2 and 3 move up
        assertEquals("{\"to\":3,\"shift\":[0,0,-1,-1,0]}", WebRules.pointsDrag(1, 80.0, 40.0, 5))
        // up past the top: row 0, rows 0..2 move down
        assertEquals("{\"to\":0,\"shift\":[1,1,1,0]}", WebRules.pointsDrag(3, -500.0, 40.0, 4))
        // under half a row: stays
        assertEquals("{\"to\":2,\"shift\":[0,0,0]}", WebRules.pointsDrag(2, 19.0, 40.0, 3))
        // not measured: stays
        assertEquals("{\"to\":1,\"shift\":[0,0]}", WebRules.pointsDrag(1, 300.0, 0.0, 2))
    }

    /** A drag on the map moves the points PlanPoints.movesWith names (captain 2026-12-14: a loop behind a stop too). */
    @Test fun aRoundTripsStartAndEndMoveTogetherAlsoBehindAStop() {
        val a = "46.6550,11.1450"; val b = "46.6700,11.1600"; val c = "46.6850,11.1900"; val d = "46.6700,11.2150"
        // a stop on the way, then the loop B → C → D → B: B and the closing point are one spot
        assertEquals("[[0],[1,4],[2],[3],[1,4]]", Engine.planMovesWith("$a;$b;$c;$d;$b"))
        // a loop from the first point: as before
        assertEquals("[[0,3],[1],[2],[0,3]]", Engine.planMovesWith("$b;$c;$d;$b"))
        // no loop: each point alone; nothing planned: nothing
        assertEquals("[[0],[1],[2]]", Engine.planMovesWith("$a;$b;$c"))
        assertEquals("[]", Engine.planMovesWith(""))
    }
}
