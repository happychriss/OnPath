package com.onpath.app.routing

/**
 * Helpers split off PlanCode.kt (file size rule); Base64url is the shared [com.onpath.app.wire.Base64Url]. The varint writer and reader are the
 * shared [com.onpath.app.wire.Wire] (D1, 2026-12-15). Shared with the web planner as it is (compiled into the engine).
 */
internal object PlanWire {
    /** A plan code (or one of its tags) that does not read: reported once (the exception as detail, mostly BrokenBytes), then null. */
    fun <T> damaged(what: String, e: Exception): T? {
        com.onpath.app.debug.Problems.warn("plan", what, e)
        return null
    }
}
