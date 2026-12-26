package com.onpath.app.map

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.floor
import kotlin.math.pow

/** A small evaluator for the map style's expressions, for a feature with the tags [f] at [zoom]; an unknown one fails loudly. */
internal class StyleExpr(val f: Map<String, Any>, val zoom: Double) {
    fun eval(e: Any?): Any? {
        if (e !is JSONArray) return if (e == JSONObject.NULL) null else e
        if (e.length() == 0) return e
        val op = e.get(0) as? String ?: error("not an expression: $e")
        fun a(i: Int) = eval(e.get(i))
        return when (op) {
            "literal" -> e.get(1)
            "zoom" -> zoom
            "get" -> f[e.getString(1)]
            "has" -> f.containsKey(e.getString(1))
            "!" -> !truthy(a(1))
            "all" -> (1 until e.length()).all { truthy(a(it)) }
            "any" -> (1 until e.length()).any { truthy(a(it)) }
            "==" -> eq(a(1), a(2))
            "!=" -> !eq(a(1), a(2))
            ">=" -> num(a(1)) >= num(a(2))
            ">" -> num(a(1)) > num(a(2))
            "<=" -> num(a(1)) <= num(a(2))
            "<" -> num(a(1)) < num(a(2))
            "in" -> when (val list = a(2)) { is String -> str(a(1)) in list; is JSONArray -> { val x = a(1); (0 until list.length()).any { eq(list.get(it), x) } }; else -> false }
            "coalesce" -> (1 until e.length()).firstNotNullOfOrNull { a(it) }
            "concat" -> (1 until e.length()).joinToString("") { str(a(it)) }
            // the text as drawn; the sections' looks (scale, colour) are left out
            "format" -> (1 until e.length()).filter { e.get(it) !is JSONObject }.joinToString("") { str(a(it)) }
            "to-string" -> str(a(1))
            "to-number" -> (1 until e.length()).firstNotNullOfOrNull { i -> a(i)?.let { v -> num(v).takeIf { v is Number || (v as? String)?.toDoubleOrNull() != null } } } ?: 0.0
            "+" -> (1 until e.length()).sumOf { num(a(it)) }
            "*" -> (1 until e.length()).fold(1.0) { p, i -> p * num(a(i)) }
            "-" -> if (e.length() == 2) -num(a(1)) else num(a(1)) - num(a(2))
            "max" -> (1 until e.length()).maxOf { num(a(it)) }
            "min" -> (1 until e.length()).minOf { num(a(it)) }
            "case" -> { var i = 1; while (i + 1 < e.length()) { if (truthy(a(i))) return a(i + 1); i += 2 }; a(e.length() - 1) }
            "match" -> {
                val x = a(1); var i = 2
                while (i + 1 < e.length()) {
                    val label = e.get(i)
                    val hit = if (label is JSONArray) (0 until label.length()).any { eq(label.get(it), x) } else eq(label, x)
                    if (hit) return a(i + 1); i += 2
                }
                a(e.length() - 1)
            }
            "step" -> { val x = num(a(1)); var out = a(2); var i = 3; while (i + 1 < e.length() && x >= num(e.get(i))) { out = a(i + 1); i += 2 }; out }
            "interpolate" -> {
                val type = e.getJSONArray(1); val x = num(a(2))
                val stops = (3 until e.length() step 2).map { num(e.get(it)) to num(a(it + 1)) }
                if (x <= stops.first().first) return stops.first().second
                if (x >= stops.last().first) return stops.last().second
                val k = stops.indexOfLast { it.first <= x }
                val (x0, y0) = stops[k]; val (x1, y1) = stops[k + 1]
                val base = if (type.getString(0) == "exponential") type.getDouble(1) else 1.0
                val t = if (base == 1.0) (x - x0) / (x1 - x0) else (base.pow(x - x0) - 1) / (base.pow(x1 - x0) - 1)
                y0 + (y1 - y0) * t
            }
            else -> error("expression \"$op\" not known to the style checks – teach it: $e")
        }
    }

    private fun str(v: Any?) = when (v) { null -> ""; is Double -> if (v == floor(v)) v.toLong().toString() else v.toString(); else -> v.toString() }
    private fun eq(x: Any?, y: Any?) = if (x is Number && y is Number) x.toDouble() == y.toDouble() else x == y

    companion object {
        fun truthy(v: Any?) = v == true
        fun num(v: Any?): Double = when (v) { is Number -> v.toDouble(); is String -> v.toDoubleOrNull() ?: 0.0; else -> 0.0 }
    }
}
