package com.onpath.app.navigation

import com.onpath.app.data.Format
import com.onpath.strings.*
import kotlin.math.roundToInt

/**
 * A [Phrase] as a sentence in the app's language, for the phone's text-to-speech (`docs/design/voice-guidance.md`).
 * Every word comes from `strings_voice.xml` – whole phrases with placeholders, so a language orders them its own way;
 * this file only rounds numbers and picks phrases. A new language = a new `values-xx/strings_voice.xml` (+ the app's
 * other texts), nothing here.
 */
object VoiceText {
    fun of(p: Phrase): String = when (p) {
        is Phrase.Start -> listOfNotNull(start(p), p.straightM?.let { first(it) }).joinToString(" ")
        is Phrase.Junction -> junction(p)
        is Phrase.OffRoute -> if (p.side == null || p.meters == null) Txt.s(Res.string.voice_off_route)
            else Txt.s(Res.string.voice_off_route_side, routeSide(p.side), offDistance(p.meters))
        is Phrase.BackOnRoute -> listOfNotNull(Txt.s(Res.string.voice_back_on_route), p.straightM?.let { first(it) }).joinToString(" ")
        is Phrase.NewRoute -> listOfNotNull(p.extraM?.let { newRouteBy(it) } ?: Txt.s(Res.string.voice_new_route),
            if (p.turnRound) Txt.s(Res.string.voice_turn_round) else p.next?.let { junction(it) } ?: p.straightM?.let { first(it) })
            .joinToString(" ")
        is Phrase.StopReached -> {
            val reached = p.name?.takeIf { it.isNotBlank() }?.let { Txt.s(Res.string.voice_stop_named, it) }
                ?: Txt.s(Res.string.voice_stop_number, p.number)
            val next = if (p.nextName != null && p.nextM != null) Txt.s(Res.string.voice_next, p.nextName, distance(p.nextM)) else null
            val then = p.then
            val round = when {
                !p.turnRound -> null
                then != null -> Txt.s(Res.string.voice_turn_round_then,
                    onto(action(then.turn, then.exit), then.onto, then.name, then.name?.let { streetName(it) }))
                else -> Txt.s(Res.string.voice_turn_round)
            }
            listOfNotNull(reached, round, next).joinToString(" ")
        }
        is Phrase.StopPassedBy -> p.name?.let { Txt.s(Res.string.voice_stop_passed_named, it) } ?: Txt.s(Res.string.voice_stop_passed_number, p.number)
        Phrase.Arrived -> Txt.s(Res.string.voice_arrived)
        is Phrase.ArrivedSide -> Txt.s(Res.string.voice_arrived_side, sideAt(p.side))
        is Phrase.GoalAhead -> {
            val goal = Txt.s(Res.string.voice_goal_in_m, roundAhead(p.inM).toString())
            Txt.s(Res.string.voice_sentence, p.side?.takeIf { it != GoalSide.AHEAD }?.let { Txt.s(Res.string.voice_goal_side, goal, side(it)) } ?: goal)
        }
        Phrase.NoGps -> Txt.s(Res.string.voice_no_gps)
        Phrase.NoDestination -> Txt.s(Res.string.voice_no_destination)
        is Phrase.Crossing -> Txt.s(Res.string.voice_crossing, if (p.thenM >= 500) straightLength(p.thenM) else distance(p.thenM))
        is Phrase.StraightOn -> Txt.s(Res.string.voice_straight_on)
    }

    /**
     * „Neue Route, 300 Meter länger.“ – a new route taken by itself ([AutoReplan]); the number as on the screen
     * ([AutoReplan.roundedM]: 50 m steps, from 1 km tenths).
     */
    private fun newRouteBy(extraM: Double): String {
        val r = AutoReplan.roundedM(extraM)
        if (r == 0.0) return Txt.s(Res.string.voice_new_route_same)
        val a = kotlin.math.abs(r)
        val d = if (a < 1000) Txt.p(Res.plurals.voice_m, 2, a.roundToInt().toString())
            else km(a / 1000.0).let { (count, text) -> Txt.p(Res.plurals.voice_km, count, text) }
        return Txt.s(if (r > 0) Res.string.voice_new_route_longer else Res.string.voice_new_route_shorter, d)
    }

    /** "Zuerst 4 Kilometer geradeaus." – the long first stretch after the start, a new route, back on the route. */
    private fun first(m: Double): String = Txt.s(Res.string.voice_first_straight, straightLength(m))

    /** A long straight stretch's length (Chriss 2026-12-07): from 2 km whole kilometres, below to 500 m. */
    fun straightLength(m: Double): String {
        val r = if (m >= 1_750) (m / 1000).roundToInt() * 1000 else ((m / 500).roundToInt() * 500).coerceAtLeast(500)
        return distance(r.toDouble())
    }

    private fun start(p: Phrase.Start): String {
            val dist = distance(p.distanceM)
            val time = p.durationS?.let { duration(it) }
            return if (p.carryOn) when {
                p.destination != null && time != null -> Txt.s(Res.string.voice_carry_on_dest_time, dist, p.destination, time)
                p.destination != null -> Txt.s(Res.string.voice_carry_on_dest, dist, p.destination)
                time != null -> Txt.s(Res.string.voice_carry_on_time, dist, time)
                else -> Txt.s(Res.string.voice_carry_on, dist)
            } else when {
                p.destination != null && time != null -> Txt.s(Res.string.voice_start_dest_time, dist, p.destination, time)
                p.destination != null -> Txt.s(Res.string.voice_start_dest, dist, p.destination)
                time != null -> Txt.s(Res.string.voice_start_time, dist, time)
                else -> Txt.s(Res.string.voice_start, dist)
            }
    }

    /** The test sentence of the phone setup. */
    fun test(): String = Txt.s(Res.string.voice_test)

    private fun junction(p: Phrase.Junction): String {
        var action = action(p.turn, p.exit)
        val named = p.name?.let { streetName(it) }
        val thenNamed = p.thenName?.let { streetName(it) }
        action = onto(action, p.onto, p.name, named)
        // two equal turns close together are one sentence (Chriss 2026-11-29): "Gleich zweimal leicht links."
        val twice = p.then == p.turn && worded(p.onto) == null && worded(p.thenOnto) == null && named == null && thenNamed == null &&
            p.turn != Turn.ROUNDABOUT && p.turn != Turn.U_TURN
        if (twice) action = Txt.s(Res.string.voice_twice, action)
        var s = if (p.inM < VoiceGuide.SOON_M) Txt.s(Res.string.voice_soon, action)
            else Txt.s(Res.string.voice_in, inDistance(p.inM), action)
        p.then?.takeUnless { twice }?.let { t ->
            var then = action(t, p.thenExit)
            then = onto(then, p.thenOnto, p.thenName, thenNamed)
            s = Txt.s(Res.string.voice_then, s, then)
        }
        p.straightM?.let { s = Txt.s(Res.string.voice_then_straight, s, distance(it)) }
        return Txt.s(Res.string.voice_sentence, s)
    }

    /**
     * A turn [action] with what it goes onto: a way said with a way word today (Radweg, Feldweg, Weg, Pfad – all but
     * the road) keeps it and the [name] follows without an article ("Links auf den Radweg, Berliner Straße.", captain
     * 2026-12-10: a cycleway beside its road, a path line named like a street); onto a street the [named] form ("in die
     * Laurinstraße"); without a name that can be said the way word as before. [named] = [streetName] of [name].
     */
    private fun onto(action: String, way: WayKind?, name: String?, named: String?): String {
        val w = worded(way)
        return when {
            named != null && w != null && w != WayKind.ROAD -> Txt.s(Res.string.voice_onto, action, wayNamed(w, name!!.trim()))
            named != null -> Txt.s(Res.string.voice_onto, action, named)
            w != null -> Txt.s(Res.string.voice_onto, action, way(w))
            else -> action
        }
    }

    /**
     * The way kind as it is said: the plain „Weg“ (a footway, a path on the bike) says nothing more (Chriss 2026-12-10:
     * „rechts abbiegen in den Weg hat keinen zusätzlichen Nährwert“) – null, the turn alone, a name as a street.
     */
    private fun worded(way: WayKind?): WayKind? = way?.takeIf { it != WayKind.WAY }

    /** „auf den Radweg Berliner Straße“ / „onto the Berliner Straße cycle path“ (Chriss 2026-12-10, variant 2). */
    private fun wayNamed(w: WayKind, name: String): String = when (w) {
        WayKind.PATH -> Txt.s(Res.string.voice_way_path_named, name)
        WayKind.TRACK -> Txt.s(Res.string.voice_way_track_named, name)
        WayKind.CYCLEWAY -> Txt.s(Res.string.voice_way_cycleway_named, name)
        WayKind.ROAD, WayKind.WAY -> way(w)
    }

    private fun action(t: Turn, exit: Int): String = when (t) {
        Turn.LEFT -> Txt.s(Res.string.voice_turn_left)
        Turn.SLIGHT_LEFT -> Txt.s(Res.string.voice_turn_slight_left)
        Turn.SHARP_LEFT -> Txt.s(Res.string.voice_turn_sharp_left)
        Turn.KEEP_LEFT -> Txt.s(Res.string.voice_keep_left)
        Turn.RIGHT -> Txt.s(Res.string.voice_turn_right)
        Turn.SLIGHT_RIGHT -> Txt.s(Res.string.voice_turn_slight_right)
        Turn.SHARP_RIGHT -> Txt.s(Res.string.voice_turn_sharp_right)
        Turn.KEEP_RIGHT -> Txt.s(Res.string.voice_keep_right)
        Turn.U_TURN -> Txt.s(Res.string.voice_u_turn)
        Turn.ROUNDABOUT -> ordinal(exit)?.let { Txt.s(Res.string.voice_roundabout_exit, it) } ?: Txt.s(Res.string.voice_roundabout)
    }

    /** The goal's side, short – after "Ziel in 50 Metern, …" ("schräg rechts" / "half right"). */
    private fun side(s: GoalSide): String = when (s) {
        GoalSide.AHEAD -> Txt.s(Res.string.voice_side_ahead)
        GoalSide.HALF_RIGHT -> Txt.s(Res.string.voice_side_half_right)
        GoalSide.RIGHT -> Txt.s(Res.string.voice_side_right)
        GoalSide.BACK_RIGHT -> Txt.s(Res.string.voice_side_back_right)
        GoalSide.BEHIND -> Txt.s(Res.string.voice_side_behind)
        GoalSide.BACK_LEFT -> Txt.s(Res.string.voice_side_back_left)
        GoalSide.LEFT -> Txt.s(Res.string.voice_side_left)
        GoalSide.HALF_LEFT -> Txt.s(Res.string.voice_side_half_left)
    }

    /** The goal's side, where it is from the rider – after "Das Ziel ist …" ("rechts von dir" / "on your right"). */
    private fun sideAt(s: GoalSide): String = when (s) {
        GoalSide.AHEAD -> Txt.s(Res.string.voice_at_ahead)
        GoalSide.HALF_RIGHT -> Txt.s(Res.string.voice_at_half_right)
        GoalSide.RIGHT -> Txt.s(Res.string.voice_at_right)
        GoalSide.BACK_RIGHT -> Txt.s(Res.string.voice_at_back_right)
        GoalSide.BEHIND -> Txt.s(Res.string.voice_at_behind)
        GoalSide.BACK_LEFT -> Txt.s(Res.string.voice_at_back_left)
        GoalSide.LEFT -> Txt.s(Res.string.voice_at_left)
        GoalSide.HALF_LEFT -> Txt.s(Res.string.voice_at_half_left)
    }

    private fun ordinal(exit: Int): String? = when (exit) {
        1 -> Txt.s(Res.string.voice_exit_1); 2 -> Txt.s(Res.string.voice_exit_2); 3 -> Txt.s(Res.string.voice_exit_3)
        4 -> Txt.s(Res.string.voice_exit_4); 5 -> Txt.s(Res.string.voice_exit_5); 6 -> Txt.s(Res.string.voice_exit_6)
        else -> null
    }

    /**
     * The way word the voice says after a turn ("auf den Radweg" / "onto the cycle path") – also the turn card's
     * second half ([onto], owner idea 2026-11-01: the same word on screen under the arrow).
     */
    fun way(w: WayKind): String = when (w) {
        WayKind.PATH -> Txt.s(Res.string.voice_way_path)
        WayKind.TRACK -> Txt.s(Res.string.voice_way_track)
        WayKind.ROAD -> Txt.s(Res.string.voice_way_road)
        WayKind.CYCLEWAY -> Txt.s(Res.string.voice_way_cycleway)
        WayKind.WAY -> Txt.s(Res.string.voice_way_way)
    }

    /**
     * A street name after a turn ("in die Laurinstraße" / "onto Laurinstraße", captain 2026-12-09) – null when the
     * language's grammar has no form for it: German needs the article, read from the name's ending (`voice_name_ends_f` /
     * `_m`, "|"-separated, "*" = any, "-" = none); a name starting with a word of `voice_name_skip_starts` ("Am Bahndamm")
     * or with an ending of neither list ("Kirchplatz") is not said – the way word is said as before.
     */
    fun streetName(name: String): String? {
        val n = name.trim().takeIf { it.isNotEmpty() } ?: return null
        val low = n.lowercase()
        val first = low.substringBefore(' ')
        if (low.contains(' ') && first in words(Txt.s(Res.string.voice_name_skip_starts))) return null
        fun fits(list: String) = words(list).any { it == "*" || low.endsWith(it) }
        return when {
            fits(Txt.s(Res.string.voice_name_ends_f)) -> Txt.s(Res.string.voice_name_f, n)
            fits(Txt.s(Res.string.voice_name_ends_m)) -> Txt.s(Res.string.voice_name_m, n)
            else -> null
        }
    }

    private fun words(list: String): Set<String> = list.split('|').map { it.trim().lowercase() }.filter { it.isNotEmpty() && it != "-" }.toSet()

    /** "Links auf den Radweg": a turn [label] with the way it goes onto, as the voice joins them (`voice_onto`). */
    fun onto(label: String, w: WayKind): String = worded(w)?.let { Txt.s(Res.string.voice_onto, label, way(it)) } ?: label

    /** "In 150 metres" – a junction's distance, in the steps one can picture (50, 100, 150, 200, 300, 500 m, then km). */
    fun inDistance(m: Double): String {
        val r = roundAhead(m)
        return if (r < 1_000) Txt.s(Res.string.voice_in_m, r.toString())
        else km(r / 1000.0).let { (count, text) -> Txt.p(Res.plurals.voice_in_km, count, text) }
    }

    private fun routeSide(s: RouteSide): String = when (s) {
        RouteSide.AHEAD -> Txt.s(Res.string.voice_route_ahead)
        RouteSide.RIGHT -> Txt.s(Res.string.voice_route_right)
        RouteSide.LEFT -> Txt.s(Res.string.voice_route_left)
        RouteSide.BEHIND -> Txt.s(Res.string.voice_route_behind)
    }

    /** "40 metres" to the route: tens of metres as on the screen ([NavText.round10]), from 950 m kilometres as elsewhere. */
    fun offDistance(m: Double): String =
        if (m < 950) Txt.p(Res.plurals.voice_m, 2, NavText.round10(m).coerceAtLeast(10.0).roundToInt().toString())
        else km(m / 1000.0).let { (count, text) -> Txt.p(Res.plurals.voice_km, count, text) }

    /** "3 kilometres" / "400 metres" – a length (start, quiet stretch, on to the next stop). */
    fun distance(m: Double): String =
        if (m < 950) Txt.p(Res.plurals.voice_m, 2, (((m / 100).roundToInt()).coerceAtLeast(1) * 100).toString())
        else km(m / 1000.0).let { (count, text) -> Txt.p(Res.plurals.voice_km, count, text) }

    /** "about 50 minutes" / "one hour 20 minutes": under an hour to 5 min, above to 10 min. */
    fun duration(s: Double): String {
        val min = (s / 60).roundToInt()
        if (min < 60) {
            val m = maxOf(5, (min / 5.0).roundToInt() * 5)
            return if (m >= 60) Txt.p(Res.plurals.voice_hours, 1, "1") else Txt.p(Res.plurals.voice_minutes, m, m.toString())
        }
        val total = (min / 10.0).roundToInt() * 10
        val h = total / 60; val rest = total % 60
        val hours = Txt.p(Res.plurals.voice_hours, h, h.toString())
        return if (rest == 0) hours else Txt.s(Res.string.voice_hours_minutes, hours, Txt.p(Res.plurals.voice_minutes, rest, rest.toString()))
    }

    /** 50 / 100 / 150 / 200 / 300 / 500 m, then whole hundreds of metres as km. */
    fun roundAhead(m: Double): Int = when {
        m <= 75 -> 50
        m <= 125 -> 100
        m <= 175 -> 150
        m <= 250 -> 200
        m <= 400 -> 300
        m <= 750 -> 500
        else -> ((m / 100).roundToInt() * 100)
    }

    /** km for speech: one decimal under 10 km (none when whole), whole km above; the count for the plural form. */
    private fun km(km: Double): Pair<Int, String> {
        if (km >= 10) { val k = km.roundToInt(); return k to k.toString() }
        val tenth = (km * 10).roundToInt()
        return if (tenth % 10 == 0) (tenth / 10).let { it to it.toString() } else 2 to Format.number(tenth / 10.0, 1)
    }
}
