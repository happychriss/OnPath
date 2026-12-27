package com.onpath.app.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AltRoute
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.runtime.Composable
import com.onpath.app.navigation.NavPrompt
import com.onpath.app.navigation.NavText
import com.onpath.strings.*

// The calm questions before the route is reached (far start, mid-route), the way back being searched and the
// notifications question – split out of NavigateScreen.kt.

/**
 * Never on the route yet and away from it (owner): "Guide you to the start?" · "south-west (direct)" ·
 * Just record / Guide me (FRAGE), too far: "Too far to guide you there" – how far it is stands in the card above, not twice
 * (Chriss 2026-12-27; the lock screen has [NavText.title]). Calm: no vibration, no sound; stays until answered or the route is
 * reached. No "the search can take long" line (owner). After "Guide me" the same box stays while the way
 * there is computed – only "Guide me" spins, no waiting sentence (owner); "Cancel" in place of "Just record"
 * stops the search and asks the same question again.
 */
internal fun farStartMessage(p: NavPrompt.FarStart, onLead: () -> Unit, onJustRecord: () -> Unit, onCancel: () -> Unit = {}): Message {
    val buttons = if (p.searching) listOf(MessageButton(Txt.s(Res.string.common_cancel), onCancel),
            MessageButton(NavText.LEAD) {}.apply { busy = true })
        else listOfNotNull(MessageButton(NavText.JUST_RECORD, onJustRecord), MessageButton(NavText.LEAD, onLead).takeUnless { p.tooFar })
    return Message(MessageKind.FRAGE, Txt.s(if (p.tooFar) Res.string.nav_far_too_far else Res.string.nav_far_ask),
        if (p.tooFar) null else Txt.s(Res.string.nav_far_direction, NavText.compass(p.bearingDeg)), buttons, icon = Icons.Outlined.Flag, navigate = true)
}

/**
 * The route reached beside a later part of it, not at point 1 (owner: "every tour starts at point 1 and skips
 * nothing"): "Du stehst mitten auf der Route." · "Die Tour beginnt bei ①." · Hier einsteigen / **Zu ① führen** (the
 * primary). Calm (no vibration); stays until answered or the user is at the start. "Hier einsteigen" = the points before
 * count as passed (grey, not deleted). While the way to ① is computed „Zu ① führen“ spins, no waiting sentence (owner);
 * "Hier einsteigen" still works.
 */
internal fun midStartMessage(p: NavPrompt.MidStart, onLead: () -> Unit, onJoin: () -> Unit): Message {
    val buttons = if (p.searching) listOf(MessageButton(NavText.MID_JOIN, onJoin), MessageButton(NavText.MID_LEAD) {}.apply { busy = true })
        else listOf(MessageButton(NavText.MID_JOIN, onJoin), MessageButton(NavText.MID_LEAD, onLead))
    return Message(MessageKind.FRAGE, NavText.title(p), NavText.state(p.copy(searching = false)), buttons, icon = Icons.Outlined.Flag,
        navigate = true)
}

/**
 * Off the route, the way back still being computed (owner: "erst piep, piep, anbieten, dann gemeinsam
 * suchen"): the question comes at once – "Rückweg wird gesucht…"; "Abseits der Route", how far and where the route is stand
 * in the amber card above it, not twice (Chriss 2026-12-27); "Keep original" works
 * at once, "New route" shows a spinner until the way is found (then the normal question, [rerouteMessage]).
 */
internal fun searchingMessage(onKeep: () -> Unit): Message =
    Message(MessageKind.FRAGE, NavText.state(NavPrompt.Searching), null,
        listOf(MessageButton(NavText.KEEP, onKeep), MessageButton(NavText.TAKE) {}.apply { busy = true }),
        icon = Icons.Outlined.AltRoute, navigate = true)
