package com.onpath.app.poi

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.util.concurrent.ConcurrentHashMap

/** The pictogram's share of its disc, as on the map (tools/make_sprite.py badge: 12.5 of 17.8). */
private const val SHARE = 0.68f
private val vectors = ConcurrentHashMap<String, ImageVector>()

/** The map's pictogram of [kind], drawn from its path ([KindSigns]): sharp at any size; null = the map has none. */
fun kindVector(kind: String): ImageVector? = KindSigns.path(kind)?.let { d ->
    vectors.getOrPut(kind) {
        val box = KindSigns.SIZE.toFloat()
        ImageVector.Builder("kind-$kind", box.dp, box.dp, box, box)
            .addPath(addPathNodes(d), PathFillType.EvenOdd, fill = SolidColor(Color.White)).build()
    }
}

/**
 * A place's kind as the map draws it (Chriss 2026-12-27: a bus stop was a lorry in the search): the map's pictogram, white on [color];
 * a kind the map has no pictogram for shows its [glyph]. Grows with [size] only, never with the font.
 */
@Composable
fun KindSign(kind: String, glyph: String, color: Color, size: Dp, modifier: Modifier = Modifier) {
    val vector = kindVector(kind)
    Box(modifier.size(size).background(color, CircleShape), contentAlignment = Alignment.Center) {
        if (vector != null) Icon(vector, contentDescription = null, tint = Color.White, modifier = Modifier.size(size * SHARE))
        else Text(glyph, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1,
            fontSize = with(LocalDensity.current) { (size * if (glyph.length > 1) 0.3f else 0.42f).toSp() })
    }
}
