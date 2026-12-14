package com.onpath.app.ui.routes

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalFocusManager

/**
 * For what is drawn in place over My routes' list (the overview, the day sheet): the search box under it keeps the focus and
 * its keyboard, which lay over „Los geht's“ until Back closed it (emulator round 0.18.18, 2026-12-04). When it opens, the
 * focus goes and the keyboard with it; the words typed stay in the list.
 */
@Composable
internal fun KeyboardAway() {
    val focus = LocalFocusManager.current
    LaunchedEffect(Unit) { focus.clearFocus(force = true) }
}
