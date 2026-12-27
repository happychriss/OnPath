package com.onpath.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.onpath.app.map.MapController
import com.onpath.app.navigation.NavPrompt
import com.onpath.app.navigation.NavState
import com.onpath.app.navigation.RouteDifference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * While „Neue Route nehmen?“ ([question]) is on screen: only the pieces of the new way that differ are dashed, and the map shows
 * them with the old way beside them, one zoom step further out ([RouteDifference], Chriss 2026-12-27). The camera's part – not
 * over the user's hand, back to the position after the answer or before the next turn – is [MapViewSlice.showQuestion].
 */
@Composable
internal fun QuestionView(map: MapViewSlice, c: MapController, question: NavPrompt.Question?, nav: NavState?) {
    LaunchedEffect(c, question?.id) {
        if (question == null || nav == null) { c.setNavProposal(emptyList()); map.questionGone(); return@LaunchedEffect }
        val old = nav.line; val progressM = nav.progressM
        val d = withContext(Dispatchers.Default) { RouteDifference.of(old, progressM, question.line) }
        // nothing really differs (or only the old way is longer): the whole new way, dashed as before
        c.setNavProposal(d.fresh.ifEmpty { listOf(question.line) })
        delay(WholeRoute.SETTLE_MS) // the box stands: the free room between it and the bottom bar is known
        map.showQuestion(d.view(map.positionNow()))
    }
}
