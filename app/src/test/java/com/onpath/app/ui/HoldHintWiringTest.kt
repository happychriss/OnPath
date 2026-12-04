package com.onpath.app.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Chriss 2026-11-28 (F-PLAN-24 / F-PLAN-25): the map asks [com.onpath.app.domain.HoldHint] at a tap and counts the holds that
 * did something (all three run paths); the place info's list is the hold menu's rows, built by the one [PlaceMenuFor].
 */
class HoldHintWiringTest {
    private fun src(p: String) = File("src/main/java/com/onpath/app/$p").readText()

    @Test fun theMapShowsThePillAtATapAndCountsHolds() {
        val h = src("ui/MapHost.kt")
        assertTrue(h.contains("HoldHint.pillOnTap(edit, press, a, poi != null, marker, pts.isEmpty(),"))
        assertTrue("the pill sits at the tapped spot", h.contains("holdPill.show(Offset(screen.x, screen.y))"))
        assertTrue("gone at the next finger-down", h.contains("vm.map.onMapTouch(); holdPill.hide()"))
        // Chriss 2026-12-04: over everything on the map – never behind the compass, the eye, ⛶, locate or undo
        assertTrue("not inside the map host (under the controls)", !h.contains("HoldPill(holdPill)"))
        val s = src("ui/MapScreen.kt")
        val pill = s.indexOf("HoldPill(holdPill)")
        assertTrue("drawn by the screen", pill > 0)
        for (later in listOf("ModeSwitch(vm.tourSession.mode,", "MapCreditTop(cam,", "MapOverlayHost(vm, controller", "WaitPillHost(vm, controller"))
            assertTrue("after $later", s.indexOf(later) in 1 until pill)
        assertTrue("counted where a press runs", h.contains("run(a, poi).also { count(a);") && h.contains("count(a); run(a, found)"))
    }

    /** Chriss 2026-12-04: on an empty plan a hold opens the first menu with „Hierhin“ – the pill says what it is for. */
    @Test fun thePillsWords() {
        val de = File("../strings/src/commonMain/composeResources/values-de/strings_plan.xml").readText()
        val en = File("../strings/src/commonMain/composeResources/values/strings_plan.xml").readText()
        assertTrue(de.contains("<string name=\"plan_hold_pill\">Länger drücken, um ein Ziel zu setzen.</string>"))
        assertTrue(en.contains("<string name=\"plan_hold_pill\">Long-press to set a destination.</string>"))
        assertTrue("only on an empty plan (its hold opens the first menu)", File("../core/src/main/kotlin/com/onpath/app/domain/HoldHint.kt").readText()
            .contains("planEmpty && !loadAsked && holds < LEARNED_HOLDS"))
    }

    @Test fun thePlaceInfoListIsTheHoldMenusRows() {
        assertTrue(src("ui/MapScreen.kt").contains("actions = placeInfoActions(vm, poi, gps)"))
        assertTrue("the map's hold menu uses the same builder", src("ui/MapOverlays.kt").contains("menu(card: Boolean) = PlaceMenuFor(vm, poi, gps, startHere, card = card,"))
        val g = src("ui/PlaceMenuFor.kt")
        assertTrue("Plan only", g.contains("vm.tourSession.mode != AppMode.PLAN || !vm.canEditMap"))
        assertTrue("the info's list: rows only, first tinted", g.contains("rowsOnly = rowsOnly, tintFirst = rowsOnly") && g.contains("rowsOnly = true"))
    }
}
