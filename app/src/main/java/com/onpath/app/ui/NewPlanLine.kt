package com.onpath.app.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.onpath.strings.*

/** How long [NewPlanLine] stays (ms): long enough to read it and reach "Rückgängig" with gloves. */
internal const val NEW_PLAN_LINE_MS = 8_000L

/** [NewPlanLine]'s right edge: clear of the map controls' column (16 dp margin + one [MAP_FAB] + 8 dp air). */
internal val NEW_PLAN_LINE_END = 16.dp + MAP_FAB + 8.dp

/**
 * A plan or a done tour tapped in My routes during a tour is followed at once, without a question (owner 2026-11-06
 * 22:05): this light card above the bottom bar says "Neuer Plan – deine Aufnahme läuft weiter" for [NEW_PLAN_LINE_MS]
 * (no dark message bar – owner; paper like every floating card, owner 2026-11-06) and, when a plan was replaced, "Rückgängig" (blue: it
 * plans) brings that plan back ([AppViewModel.undoNewPlan]; it is also under My routes → Zuletzt).
 */
@Composable
internal fun NewPlanLine(onUndo: (() -> Unit)?, modifier: Modifier = Modifier, text: String = str(Res.string.plan_new_during_tour)) {
    Surface(shape = MaterialTheme.shapes.large, color = OnPathColors.Paper, modifier = modifier.fillMaxWidth().warmShadow(OnPathShadow.LOW, MaterialTheme.shapes.large)) {
        Row(Modifier.heightIn(min = 56.dp).padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f).padding(vertical = 8.dp))
            onUndo?.let {
                androidx.compose.material3.TextButton(onClick = it, modifier = Modifier.heightIn(min = 48.dp),
                    colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = OnPathColors.NavAccent)) {
                    Text(str(Res.string.plan_undo), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

/**
 * Settings → Navigation „Abseits der Route automatisch neu planen“ on (owner + captain 2026-12-10, picture B2): the found
 * way back was taken without the question – „Neue Route · 300 m länger“ in [NewPlanLine]'s card above the bottom bar for
 * [NEW_PLAN_LINE_MS] ([com.onpath.app.navigation.AutoReplan.line]). [line] = the taken line's version and the text; a
 * line once gone stays gone (also after turning the phone).
 */
@Composable
internal fun AutoReplanLine(line: Pair<Int, String>, modifier: Modifier = Modifier) {
    var gone by rememberSaveable { mutableIntStateOf(Int.MIN_VALUE) }
    if (line.first == gone) return
    LaunchedEffect(line.first) { kotlinx.coroutines.delay(NEW_PLAN_LINE_MS); gone = line.first }
    NewPlanLine(null, modifier, text = line.second)
}
