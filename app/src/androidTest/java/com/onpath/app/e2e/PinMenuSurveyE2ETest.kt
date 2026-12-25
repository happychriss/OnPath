package com.onpath.app.e2e

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.onpath.app.search.Place
import org.junit.Test
import org.junit.runner.RunWith

/** SURVEY ONLY, never for main: the flight to a found place filmed, before and after. */
@RunWith(AndroidJUnit4::class)
class PinMenuSurveyE2ETest : E2EBase() {
    private fun sh(c: String) = device.executeShellCommand(c)
    private fun read(f: (com.onpath.app.ui.AppViewModel) -> String): String { var v = ""; scenario.onActivity { v = f(vm(it)) }; return v }
    @Test fun film() {
        for (s in listOf("animator_duration_scale", "transition_animation_scale", "window_animation_scale")) sh("settings put global $s 1")
        launch()
        pause(4_000, "map rests")
        sh("mkdir -p /sdcard/e2e")
        val far = Place("s:1", "Bozen", "city", 46.4983, 11.3548); val near = Place("s:2", "Meraner Hütte", "alpine_hut", MERAN_LAT + 0.004, MERAN_LON)
        for ((name, p) in listOf("before" to far, "after" to near, "slow" to far, "slowcard" to near)) {
            com.onpath.app.ui.SurveyOld.on = name == "before"
            if (name.startsWith("slow")) sh("settings put global animator_duration_scale 10")
            if (name == "slowcard") { sh("wm density 640"); pause(4_000, "the new density") }
            scenario.onActivity { vm(it).placeMenus.closeMapOverlays("survey") }
            val t = Thread { InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(
                "screenrecord --size 540x1200 --bit-rate 1500000 --time-limit 9 /sdcard/e2e/$name.mp4").use { java.io.FileInputStream(it.fileDescriptor).readBytes() } }
            t.start(); pause(1_500, "the film runs")
            scenario.onActivity { vm(it).searchFlow.pickSearchResult(p) }
            val t0 = System.currentTimeMillis(); val seen = ArrayList<String>(); var last = ""
            while (System.currentTimeMillis() - t0 < 6_500) {
                val s = read { v -> "held=${v.searchFlow.pinNameHeld} waiting=${v.searchFlow.sharedMenuWaiting} menu=${v.placeMenus.poiMenu != null}" }
                if (s != last) { seen += "${System.currentTimeMillis() - t0}:$s"; last = s }
                Thread.sleep(20)
            }
            android.util.Log.i("SURVEY", "$name $seen")
            t.join(20_000); shot("$name-end")
        }
        sh("wm density reset")
    }
}
