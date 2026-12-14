package com.onpath.app.ui

import androidx.compose.foundation.layout.Column
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.ProfileData
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import androidx.compose.ui.unit.dp

/** Owner's Pixel 2026-11-06: on a flat profile the axis wrote "47 m" over "46 m" – one label when they would touch. */
class ProfileAxisTest {
    @get:Rule val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_5)

    @Test fun bothLabelsWhenApart() = assertEquals(listOf(341.0, 954.0), ProfileAxis.labels(341.0, 954.0, 90f, 6f, 16f))
    @Test fun oneLabelWhenTheyWouldTouch() = assertEquals(listOf(47.0), ProfileAxis.labels(46.0, 47.0, 40f, 30f, 16f))
    @Test fun oneLabelWhenTheSameAsWritten() = assertEquals(listOf(46.9), ProfileAxis.labels(46.2, 46.9, 90f, 6f, 16f))

    /** The margins are the normal font's until a label needs more (largest font, 2026-12-13: „341 m“ lay on the line, „6.0 km“ was cut). */
    @Test fun marginsStayAtTheNormalFont() {
        assertEquals(40f, ProfileAxis.left(34f, 4f, 40f), 0f)
        assertEquals(16f, ProfileAxis.bottom(15f, 1f, 16f), 0f)
    }
    @Test fun marginsGrowWithTheLabels() {
        assertEquals(72f, ProfileAxis.left(68f, 4f, 40f), 0f)
        assertEquals(31f, ProfileAxis.bottom(30f, 1f, 16f), 0f)
    }

    /** The badge in the top right corner („Schwer“) never lies on the line (captain 2026-12-14): the line starts lower, only as far as needed. */
    @Test fun aLineBelowTheBadgeStaysWhereItIs() = assertEquals(6f, ProfileAxis.top(0.5f, 104f, 30f, 6f), 0f)
    @Test fun aLineUnderTheBadgeMovesDownJustClearOfIt() {
        val top = ProfileAxis.top(0.9f, 104f, 40f, 6f)
        assertEquals("the line's height there = the badge's lower edge", 40f, 104f - 0.9f * (104f - top), 0.01f)
    }
    /** A sheet that opens is a few pixels high: no room to give, the profile keeps its own top. */
    @Test fun noRoomForTheBadgeChangesNothing() = assertEquals(6f, ProfileAxis.top(0.9f, 30f, 40f, 6f), 0f)
    @Test fun highestUnderTheBadge() {
        val d = ProfileData.of(listOf(0.0, 100.0, 500.0, 200.0, 50.0).mapIndexed { i, e -> GeoPoint(47.0 + i * 0.01, 11.0, e) })!!
        assertEquals("between two points too", 350.0, ProfileAxis.highestFrom(d, d.total * 0.625), 5.0)
        assertEquals(50.0, ProfileAxis.highestFrom(d, d.total), 0.5)
    }

    /** A 700 m town ride: 46–47 m – one height on the axis, nothing on top of each other. */
    @Test fun flatProfile() = paparazzi.snapshot {
        val flat = (0..60).map { i -> GeoPoint(51.17 + i * 0.0001, 6.93 + i * 0.0001, 46.0 + (i % 7) / 6.0) }
        OnPathTheme { androidx.compose.material3.Surface { Column { ElevationProfile(flat, height = 84.dp, gradient = true); ElevationProfile(flat, height = 56.dp, gradient = true) } } }
    }
}
