package com.onpath.app.ui.progress

import com.onpath.app.ui.MapWait
import org.junit.rules.ExternalResource

/**
 * The map wait at its start speeds: [MapWait] remembers the last measured download and join speed for the whole process, so
 * a test that loaded before (another order of the classes) moved the minutes in a picture – „12 Min.“ for „11 Min.“
 * (2026-12-12). For every test that shows a time left.
 */
class StartSpeeds : ExternalResource() {
    private var join = 0.0
    private var rate = 0.0
    override fun before() {
        join = MapWait.joinBytesPerS; rate = MapWait.lastRate
        MapWait.joinBytesPerS = 20.0 * 1_048_576; MapWait.lastRate = 1.0 * 1_048_576
    }
    override fun after() { MapWait.joinBytesPerS = join; MapWait.lastRate = rate }
}
