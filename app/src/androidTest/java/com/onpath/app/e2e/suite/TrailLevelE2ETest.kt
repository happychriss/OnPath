package com.onpath.app.e2e.suite

/**
 * Scenario H6 alone (Chriss 2026-12-11): T1 vs a T2 path, then T2 ([TrailLevelSteps]). Places from suite-config
 * (`-e cfg_flow1.t1_start …`); real routing data (E10_N45.rd5, pushed by tools/dev/emu_app.sh).
 */
class TrailLevelE2ETest : SuiteFlow() {
    override val flow = "h6"
    private val trail by lazy { TrailLevelSteps(hands) }

    override fun steps() = listOf(
        step("t1", "Hike · T1 chosen in the activity sheet") { if (!launched) launch(); trail.setT1() },
        step("t2-point-not-reached", "the T1 route goes around, ② stays put, the red line says ② only from T2") { trail.pointOnT2PathIsNotReached() },
        step("t2-takes-the-path", "at T2 the path to ② is taken, no red line, the tour counts as changed") { trail.setT2TakesThePath() },
        step("save-reopen", "saved and opened again from My tours: the same points, T2, the same line") { trail.saveAndReopenSame() },
    )
}
