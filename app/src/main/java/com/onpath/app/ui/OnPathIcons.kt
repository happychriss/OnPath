package com.onpath.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Material's "route" turned by 90°; the planner draws the same path (web/app/src/icons.ts `route`). */
private const val ROUTE =
    "M8.82 19H17c2.21 0 4-1.79 4-4s-1.79-4-4-4h-10c-1.1 0-2-.9-2-2s.9-2 2-2H15.18C15.6 8.16 " +
    "16.7 9 18 9c1.66 0 3-1.34 3-3S19.66 3 18 3c-1.3 0-2.4 .84-2.82 2H7c-2.21 0-4 1.79-4 " +
    "4s1.79 4 4 4H17c1.1 0 2 .9 2 2s-.9 2-2 2h-8.18c-.41-1.16-1.51-2-2.82-2-1.66 0-3 1.34-3 " +
    "3s1.34 3 3 3c1.3 0 2.4-.84 2.82-2z"

/** The two ends as rings: cut out of [ROUTE] for the outlined sign. */
private const val ROUTE_HOLES =
    "M17 6c0-.55 .45-1 1-1s1 .45 1 1-.45 1-1 1-1-.45-1-1zm-12 12c0-.55 .45-1 1-1s1 .45 1 " +
    "1-.45 1-1 1-1-.45-1-1z"

/** Signs of our own beside Material's. */
object OnPathIcons {
    /** Plan: a route from the lower left to the upper right (Chriss 2026-12-30). */
    val Route: ImageVector by lazy { sign("route", ROUTE) }

    /** [Route] for the lists of outlined signs (Settings). */
    val RouteOutlined: ImageVector by lazy { sign("route-outlined", ROUTE + ROUTE_HOLES) }

    private fun sign(name: String, path: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(addPathNodes(path), fill = SolidColor(Color.Black)).build()
}
