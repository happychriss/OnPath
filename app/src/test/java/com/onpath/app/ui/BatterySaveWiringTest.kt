package com.onpath.app.ui

import com.onpath.app.testkit.sourceFile
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** „Akku sparen“ (Chriss 2026-11-28 10:38, „A und die Frage“, R-10): where the switch, the estimate and the question are wired. */
class BatterySaveWiringTest {
    private fun src(p: String) = sourceFile(p).readText()
    private fun core(p: String) = File("../core/src/main/kotlin/com/onpath/app/$p").readText()

    /** Chriss 2026-11-28 12:55: one tour only – the mark is stored on its own (not in AppSettings), bound and ended by the watcher. */
    @Test fun oneTourOnlyStoredAndFollowed() {
        assertTrue(src("data/Prefs.kt").contains("var batterySaveMark: Long?"))
        assertTrue(!core("data/AppSettings.kt").contains("batterySave"))
        val w = src("recording/BatteryWatch.kt")
        assertTrue("the running tour binds / ends it", w.contains("BatterySave.afterTourChange(m, prev, now)") && w.contains("prefs?.batterySaveMark = mark"))
        assertTrue("read back at start (R-07)", w.contains("BatterySave.mark = prefs?.batterySaveMark"))
        val q = src("ui/BatteryQuestion.kt")
        assertTrue("on with the warning, for this tour (Chriss 2026-12-30)", w.contains("step.save?.let { store(if (it) tour else null) }"))
        assertTrue("the bold line", q.contains("Res.string.settings_battery_save_tour") && q.contains("FontWeight.Bold"))
        assertTrue("the switch writes through the watcher", q.contains("BatteryWatch.setSaving(it)"))
        val screen = src("ui/SettingsScreen.kt")
        assertTrue("the group „Akku“ first in Navigation (⚙ on the way)", screen.substringAfter("fun NavigationSection(").substringBefore("\n}\n")
            .contains("BatteryAndAlongRouteGroups(settings, onChange, NavigationExtras(") &&
            screen.substringAfter("fun BatteryAndAlongRouteGroups(").substringBefore("settings_group_along_route").contains("BatterySaveSwitch()"))
    }

    @Test fun gpsSlowerAndLiveSharingSlowerButOn() {
        assertTrue(src("recording/RecordingService.kt").contains("tracker.setInterval(RestWatch.normalMs())"))
        assertTrue(!src("recording/RecordingService.kt").contains("tracker.setInterval(RestWatch.NORMAL_MS)"))
        assertTrue(core("live/LiveUploader.kt").contains("< LOW_BATTERY_PCT || com.onpath.app.domain.tour.BatterySave.on"))
        val svc = src("recording/RecordingService.kt")
        assertTrue("every second near a junction / off the route", svc.contains("BatterySave.fast = com.onpath.app.domain.tour.SaveRate.fast(st.shownAlongM, st.offM,"))
        assertTrue("no route: slow throughout", svc.contains("navigator?.state ?: run { com.onpath.app.domain.tour.BatterySave.fast = false; return }"))
        assertTrue("on foot or by bike", svc.contains("BatterySave.bike = recorded.activity != Activity.HIKE"))
        assertTrue("the slow rate is no gap in the track", svc.contains("nowEl - lastGoodFixElapsed > maxOf(GAP_MS, RestWatch.normalMs() * 2 + 5_000L)"))
    }

    @Test fun theQuestionOnNavigate() {
        fun q() = src("ui/BatteryQuestion.kt")
        val n = src("ui/NavigateScreen.kt")
        assertTrue(n.contains("battery = batteryAsk(rec?.tourId?.takeIf { nav != null })"))
        assertTrue("never over an error; no notifications card on a tour (Chriss 2026-11-29)", n.contains("null else ui.battery?.let { batteryMessage(it, onBattery) }"))
        assertTrue(n.contains("onBattery = { off -> rec?.tourId?.let { answerBattery(activity, it, off) } }"))
        assertTrue("held like the bar's buttons (Chriss 2026-12-30)", q().contains("{ onAnswer(true) }.apply { hold = true }") && q().contains("{ onAnswer(false) }.apply { hold = true }"))
        assertTrue("off only on an unlocked phone (Chriss 2026-12-30)", q().contains("unlockFirst(\"Sparen ausschalten\", evenOnError = false)"))
        assertTrue("the estimate follows a navigated tour", src("OnPathApp.kt").contains("BatteryWatch.attach(this)"))
    }
}
