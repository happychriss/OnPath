package com.onpath.web

import com.onpath.app.routing.Activity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The page's own activity names (web/app/src/activity.ts OWN – shown when the engine does not load, never a raw key)
 * list every [Activity] in the engine's order with the app's string keys: a new activity cannot be missing there quietly.
 */
class WebActivityNamesTest {
    @Test fun theOwnNamesListEveryActivityInOrder() {
        val ts = listOf(File("../app/src/activity.ts"), File("web/app/src/activity.ts")).first { it.exists() }.readText()
        val own = Regex("""\['([A-Z_]+)', '(activity_[a-z_]+)', '(activity_[a-z_]+)', '(activity_[a-z_]+)'\]""").findAll(ts)
            .map { it.groupValues.drop(1) }.toList()
        assertEquals("activity.ts OWN: every activity, in Activity.entries' order", Activity.entries.map { it.name }, own.map { it[0] })
        for ((name, label, line, chip) in own) {
            val key = "activity_" + name.lowercase()
            assertEquals(name, listOf(key, key + "_line", key + "_chip"), listOf(label, line, chip))
        }
        // the keys are the app's strings (RoutingContract.kt names the same resources)
        val contract = listOf(File("../../core/src/main/kotlin/com/onpath/app/routing/RoutingContract.kt"),
            File("core/src/main/kotlin/com/onpath/app/routing/RoutingContract.kt")).first { it.exists() }.readText()
        for (o in own) for (k in o.drop(1)) assertTrue("$k is the app's string for ${o[0]}", contract.contains("Res.string.$k"))
    }
}
