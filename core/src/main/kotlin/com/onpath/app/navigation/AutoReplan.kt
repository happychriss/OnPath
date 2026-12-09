package com.onpath.app.navigation

/** RED stub. */
object AutoReplan {
    data class Taken(val version: Int, val extraM: Double)
    fun takes(on: Boolean, navigating: Boolean, before: NavPrompt?, q: NavPrompt.Question): Boolean = false
    fun roundedM(m: Double): Double = m
    fun line(extraM: Double): String = ""
}
