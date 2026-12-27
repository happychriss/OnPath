package com.onpath.app.map

import org.junit.Assert.assertEquals
import org.junit.Test

/** The turn arrow belongs to the route: its edge is the route's blue, from the one source (Chriss 2026-12-27: „ich glaube der ist grün“). */
class TurnArrowColorTest {
    @Test fun theEdgeIsTheRoutesBlue() {
        assertEquals("#1E3FAE", TurnArrowLayer.EDGE_COLOR)
        assertEquals(RouteLayers.ROUTE_COLOR, TurnArrowLayer.EDGE_COLOR)
    }
}
