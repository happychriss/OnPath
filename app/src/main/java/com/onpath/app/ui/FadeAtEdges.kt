package com.onpath.app.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** How deep the fade at a scrolling text's edge is: clearly more than a line. */
private val FADE = 40.dp

/**
 * A fade to the card's [paper] at the lower edge while more text is below, and ([above]) at the upper edge while some is above;
 * gone at the end. Stands before `verticalScroll` in the chain, so that it stays at the edge while the text moves.
 */
fun Modifier.fadeAtEdges(scroll: ScrollState, paper: Color, above: Boolean = true) = drawWithContent {
    drawContent()
    val h = FADE.toPx().coerceAtMost(size.height / 2)
    if (scroll.value < scroll.maxValue)
        drawRect(Brush.verticalGradient(listOf(paper.copy(alpha = 0f), paper), startY = size.height - h, endY = size.height),
            topLeft = Offset(0f, size.height - h), size = Size(size.width, h))
    if (above && scroll.value > 0)
        drawRect(Brush.verticalGradient(listOf(paper, paper.copy(alpha = 0f)), startY = 0f, endY = h), size = Size(size.width, h))
}
