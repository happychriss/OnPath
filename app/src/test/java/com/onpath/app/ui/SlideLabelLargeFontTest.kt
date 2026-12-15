package com.onpath.app.ui

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Locale

/**
 * The Navigate slider "» Entsperren" and what it unlocks (owner 2026-11-05, Navigate C) at the phone's largest font (2.0) on a
 * normal phone: the small line does not fit and is left out – the main line stays whole, nothing is cut. Same
 * pictures as the [ScreenshotTest] tests of the same name, drawn with this class's Paparazzi.
 */
abstract class SlideLabelLargeFontTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_5.copy(fontScale = 2.0f), showSystemUi = false)

    /** [ScreenshotTest] drawing into this class's Paparazzi (its own rule is not running). */
    private val shots get() = ScreenshotTest().also {
        it.javaClass.getDeclaredField("paparazzi").apply { isAccessible = true }.set(it, paparazzi)
    }

    @Test fun navigate() = shots.navigate()
    /** The activity sheet with Hike's T1–T5 at a large font (K1): five chips in one row, nothing cut. */
    fun navigateActivitySheetHikeLevels() = shots.navigateActivitySheetHikeLevels()
    @Test fun navigateActivitySheet() = shots.navigateActivitySheet()
    /** Without a recording: only "Plan ändern" behind it. */
    fun navigateNotRecording() = shots.navigateNotRecording()
    fun navigateLockOff() = shots.navigateLockOff()
    fun navigateLockOffPaused() = shots.navigateLockOffPaused()
    @Test fun planEmpty() = shots.planEmpty()
    fun planEmptyFull() = shots.planEmptyFull()
    @Test fun navigateActionsOpen() = shots.navigateActionsOpen()
    fun navigatePausedOpen() = shots.navigatePausedOpen()
    fun navigatePausedLocked() = shots.navigatePausedLocked()
    fun navigateNotRecordingOpen() = shots.navigateNotRecordingOpen()
    /** The end sheet (owner 2026-11-05, V2): it scrolls, Save stays reachable. */
    @Test fun endTourConfirm() = shots.endTourConfirm()
    /** The arrival box (owner 2026-11-07): "Tour beenden" over "Weiter aufzeichnen", full width, nothing cut. */
    @Test fun arrival() = shots.arrival()
    /** The next stops at a large font: numbers never cut, a long name ends with an ellipsis. */
    @Test fun navigateProfileStops() = shots.navigateProfileStops()
    @Test fun navigateBatteryQuestion() = shots.navigateBatteryQuestion()
    /** Save plan? at a large font: the stacked full-width buttons. */
    /** My routes with Zuletzt: the draft's Planen · Speichern · Löschen stay whole with a large font. */
    @Test fun toursRecentDraft() = shots.toursRecentDraft()
    @Test fun routesOverview() = shots.routesOverview()
    fun routesItemMenuPlanned() = shots.routesItemMenuPlanned()
    /** Gemacht: a recorded tour's followed plan (owner 2026-11-07) – the overview's foot and the ⋮ at a large font. */
    fun routesOverviewDoneWithPlan() = shots.routesOverviewDoneWithPlan()
    /** A done tour's „Mehr ›“ at a large font (owner 2026-11-19): each bar's label over it, nothing cut. */
    fun routesOverviewDoneMore() = shots.routesOverviewDoneMore()
    fun routesItemMenuDoneWithPlan() = shots.routesItemMenuDoneWithPlan()
    /** The green "Navigation ›" at a large font: the numbers go, the word stays whole (owner 2026-11-06, C). */
    fun planTourRunningCollapsed() = shots.planTourRunningCollapsed()
    /** The empty plan during a tour (Planen from a tour without a route; no „Tour läuft noch“ since owner 2026-11-27) – nothing cut. */
    fun planEmptyDuringTour() = shots.planEmptyDuringTour()
    /** "Neuer Plan – deine Aufnahme läuft weiter" · Rückgängig (owner 2026-11-06) and the slim "Tour gespeichert" box at a large font. */
    @Test fun navigateNewPlan() = shots.navigateNewPlan()
    @Test fun savedTourBox() = shots.savedTourBox()
}

/** German only ("Tour beenden" is the longest button word; owner 2026-11-20: the largest font is checked in German, the base class draws nothing). */
class SlideLabelLargeFontGermanTest : SlideLabelLargeFontTest() {
    private val before = Locale.getDefault()
    @Before fun german() = Locale.setDefault(Locale.GERMANY)
    @After fun back() = Locale.setDefault(before)
}


