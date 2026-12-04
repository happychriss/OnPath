package com.onpath.app.cells

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.onpath.app.data.Prefs
import com.onpath.app.debug.Problems

/**
 * Developer tools → „Map areas: append (test)“ (owner 2026-12-04, 0.18.19): a map join appends to the map store instead of
 * writing it anew (CellStore, docs/team/items/2026-12-04-map-join-append-spec.md). Off by default; off = today's join.
 * App only: the planner has no map store.
 */
object MapAppendSwitch {
    private var shown by mutableStateOf<Boolean?>(null)

    /** For the next join (the map worker): the switch as kept; false when it cannot be read. Never throws. */
    fun on(ctx: Context): Boolean = try { Prefs(ctx).mapAppend } catch (e: Exception) {
        Problems.warn("cells", "Map append switch not read – the map store is written anew", e); false
    }

    /** For the developer tools' switch row. */
    fun state(ctx: Context): Boolean = shown ?: on(ctx).also { shown = it }

    fun set(ctx: Context, value: Boolean) {
        shown = value
        try { Prefs(ctx).mapAppend = value } catch (e: Exception) { Problems.warn("cells", "Map append switch not kept", e) }
    }
}
