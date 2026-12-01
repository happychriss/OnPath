package com.onpath.app.ui.routes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.onpath.app.domain.routes.RouteSort
import com.onpath.app.routing.Activity
import com.onpath.app.ui.OnPathColors
import com.onpath.app.ui.OnPathShapes
import com.onpath.strings.*

/**
 * Meine Touren's search box (Chriss 2026-11-30, his own sketch): one line, a magnifier, ✕ clears; at its end ☆ (only
 * favourites) and the sliders sign with the activity and the sorting. What is set stands under it as chips with ×
 * ([RoutesActiveFilters], F-PLAN-27); another order than the usual one puts a dot on the sliders sign.
 */
@Composable
fun RoutesSearchBox(query: String, onQuery: (String) -> Unit, favOnly: Boolean, onFavOnly: (Boolean) -> Unit,
                    act: Activity?, onAct: (Activity?) -> Unit, sort: RouteSort.Choice, onSort: (RouteSort.Choice) -> Unit,
                    modifier: Modifier = Modifier) {
    OutlinedTextField(value = query, onValueChange = onQuery, singleLine = true, modifier = modifier.fillMaxWidth(),
        placeholder = { Text(str(Res.string.routes_search_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(Icons.Filled.Search, null) },
        trailingIcon = {
            Row(Modifier.padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (query.isNotEmpty()) IconButton(onClick = { onQuery("") }, Modifier.size(48.dp)) { Icon(Icons.Filled.Close, str(Res.string.search_clear_query)) }
                else {
                    val spoken = str(if (favOnly) Res.string.routes_fav_chip_on else Res.string.routes_fav_chip_off)
                    IconToggleButton(favOnly, onFavOnly, Modifier.size(48.dp).semantics { contentDescription = spoken }) {
                        Icon(if (favOnly) Icons.Filled.Star else Icons.Outlined.StarOutline, null,
                            tint = if (favOnly) OnPathColors.Favourite else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    RoutesFilterButton(act, onAct, sort, onSort)
                }
            }
        },
        shape = OnPathShapes.Pill,
        colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = OnPathColors.Paper, unfocusedContainerColor = OnPathColors.Paper),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search))
}

/** The sliders sign and its menu; the dot: something other than the usual is set. */
@Composable
private fun RoutesFilterButton(act: Activity?, onAct: (Activity?) -> Unit, sort: RouteSort.Choice, onSort: (RouteSort.Choice) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val set = RoutesFilterMark.shows(act, sort)
    Box {
        IconButton(onClick = { open = true }, Modifier.size(48.dp)) {
            Box {
                Icon(Icons.Filled.Tune, str(Res.string.routes_filter_open), tint = if (set) OnPathColors.Green else MaterialTheme.colorScheme.onSurfaceVariant)
                if (set) Box(Modifier.align(Alignment.TopEnd).size(8.dp).background(OnPathColors.Green, CircleShape))
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            RoutesFilterItems(act, { open = false; onAct(it) }, sort) { open = false; onSort(it) }
        }
    }
}

/** When the sliders sign carries its dot. */
object RoutesFilterMark {
    fun shows(act: Activity?, sort: RouteSort.Choice) = act != null || sort != RouteSort.DEFAULT
}

/** The menu: the activities (single choice), then the orders – a tap on the chosen length / time / ascent turns it round. */
@Composable
fun RoutesFilterItems(act: Activity?, onAct: (Activity?) -> Unit, sort: RouteSort.Choice, onSort: (RouteSort.Choice) -> Unit) {
    ActivityFilterItems(act, onAct)
    HorizontalDivider()
    for (k in RouteSort.Key.entries) {
        val chosen = k == sort.key
        val label = str(RouteSortTexts.key(k))
        val direction = if (chosen && k.hasDirection) str(RouteSortTexts.direction(k, sort.biggestFirst)) else null
        val spoken = when {
            direction != null -> str(Res.string.routes_sort_chip_flip, label, direction)
            chosen -> str(Res.string.routes_sort_chip_on, label)
            else -> str(Res.string.routes_sort_chip, label)
        }
        DropdownMenuItem(text = { Text(label) }, onClick = { onSort(RouteSort.tap(sort, k)) },
            leadingIcon = { if (direction != null) Icon(if (sort.biggestFirst) Icons.Filled.ArrowDownward else Icons.Filled.ArrowUpward, null) },
            trailingIcon = { RadioButton(selected = chosen, onClick = null) },
            modifier = Modifier.heightIn(min = 48.dp).semantics { role = Role.RadioButton; contentDescription = spoken })
    }
}

/** The set filters as chips with × (F-PLAN-27); nothing set = no row. */
@Composable
fun RoutesActiveFilters(favOnly: Boolean, onFavOnly: (Boolean) -> Unit, act: Activity?, onAct: (Activity?) -> Unit, modifier: Modifier = Modifier) {
    if (!favOnly && act == null) return
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (favOnly) FavouriteChip(true, onFavOnly)
        if (act != null) ActivityFilterChip(act, onAct)
    }
}
