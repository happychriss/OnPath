package com.onpath.app.ui.setup

import android.app.Activity
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Autorenew
import androidx.compose.material.icons.outlined.Laptop
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.onpath.app.R
import com.onpath.app.ui.OnPathColors
import com.onpath.app.ui.OnPathShapes
import com.onpath.app.ui.PageMotion
import com.onpath.strings.*
import org.jetbrains.compose.resources.StringResource

/** The first start: the [WelcomePage] while [welcome], then the [guide] – one fades into the other. */
@Composable
fun FirstStart(welcome: Boolean, onGo: () -> Unit, guide: @Composable () -> Unit) {
    Crossfade(welcome, animationSpec = tween(PageMotion.ENTER_MS), label = "welcome") { if (it) WelcomePage(onGo) else guide() }
}

private class Benefit(val icon: ImageVector, val title: StringResource, val text: StringResource)

private val benefits = listOf(
    Benefit(Icons.Outlined.Route, Res.string.welcome_change_title, Res.string.welcome_change_text),
    Benefit(Icons.Outlined.Autorenew, Res.string.welcome_round_title, Res.string.welcome_round_text),
    Benefit(Icons.Outlined.Laptop, Res.string.welcome_computer_title, Res.string.welcome_computer_text),
    Benefit(Icons.Outlined.Shield, Res.string.welcome_safety_title, Res.string.welcome_safety_text),
    Benefit(Icons.AutoMirrored.Outlined.VolumeUp, Res.string.welcome_voice_title, Res.string.welcome_voice_text),
)

private val promises = listOf(Res.string.welcome_free, Res.string.welcome_no_ads, Res.string.welcome_no_tracking,
    Res.string.welcome_open_source, Res.string.welcome_no_account)

/** The words' width on a tablet or a phone held sideways. */
private val MAX_WIDTH = 600.dp
private val WAVE = 24.dp

/**
 * The very first screen (Chriss 2026-12-25, his picture and words): the photo, what OnPath does in five lines, the green
 * foot with what it never asks for. Everything scrolls; „Los geht's“ stays at the bottom at any font size. The photo is
 * the owner's own (© Christian Neuhaus) and gets the height the words leave over.
 */
@Composable
fun WelcomePage(onGo: () -> Unit) {
    val scroll = rememberScrollState()
    val photo = (LocalConfiguration.current.screenHeightDp.dp - 680.dp).coerceIn(120.dp, 260.dp)
    val photoPx = with(LocalDensity.current) { (photo - 48.dp).toPx() }
    val overPhoto by remember(photoPx) { derivedStateOf { scroll.value < photoPx } }
    LightBarIcons(status = overPhoto)
    Column(Modifier.fillMaxSize().background(OnPathColors.Green)) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().background(OnPathColors.Paper)) {
            Column(Modifier.fillMaxWidth().verticalScroll(scroll).heightIn(min = maxHeight), Arrangement.SpaceBetween, Alignment.CenterHorizontally) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height(photo)) {
                        Image(painterResource(R.drawable.welcome_path), null, Modifier.fillMaxSize(), BiasAlignment(0f, 0.4f), ContentScale.Crop)
                        Wave(OnPathColors.Paper, Modifier.align(Alignment.BottomCenter))
                    }
                    Column(Modifier.widthIn(max = MAX_WIDTH).padding(horizontal = 20.dp)) {
                        Head()
                        benefits.forEachIndexed { i, b ->
                            if (i > 0) HorizontalDivider(color = OnPathColors.Line)
                            BenefitRow(b)
                        }
                    }
                }
                Foot()
            }
        }
        Button(onGo, Modifier.align(Alignment.CenterHorizontally).navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 16.dp)
            .widthIn(max = MAX_WIDTH).fillMaxWidth().heightIn(min = 56.dp),
            colors = ButtonDefaults.buttonColors(containerColor = OnPathColors.Paper, contentColor = OnPathColors.Green)) {
            Text(str(Res.string.plan_bar_go), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun Head() = Row(Modifier.padding(top = 8.dp, bottom = 6.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
    // the launcher icon's own sign on its green; the drawable keeps a launcher's margin, so it is drawn larger than the tile
    Box(Modifier.size(54.dp).background(OnPathColors.LogoGreen, OnPathShapes.Small), contentAlignment = Alignment.Center) {
        Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.size(54.dp), contentScale = ContentScale.Crop)
    }
    Column {
        Text(str(Res.string.setup_welcome_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
            color = OnPathColors.Green, modifier = Modifier.semantics { heading() })
        Text(str(Res.string.welcome_sub), style = MaterialTheme.typography.bodyLarge, color = OnPathColors.Ink)
    }
}

@Composable
private fun BenefitRow(b: Benefit) = Row(Modifier.fillMaxWidth().padding(vertical = 7.dp).semantics(mergeDescendants = true) {}) {
    Icon(b.icon, null, Modifier.padding(start = 4.dp, end = 20.dp, top = 2.dp).size(28.dp), tint = OnPathColors.Green)
    Column {
        Text(str(b.title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = OnPathColors.Green)
        Text(str(b.text), style = MaterialTheme.typography.bodyMedium, color = OnPathColors.Ink)
    }
}

/** The green foot: the big line, the five promises with a tick; the button's ground goes on under it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Foot() = Column(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Wave(OnPathColors.Green)
    Column(Modifier.fillMaxWidth().background(OnPathColors.Green).padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(str(Res.string.welcome_yours), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Color.White,
            textAlign = TextAlign.Center, modifier = Modifier.padding(bottom = 8.dp).semantics { heading() })
        FlowRow(Modifier.widthIn(max = MAX_WIDTH), Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally), Arrangement.spacedBy(6.dp)) {
            promises.forEach {
                Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Check, null, Modifier.padding(end = 4.dp).size(20.dp), tint = OnPathColors.LogoYellow)
                    Text(str(it), style = MaterialTheme.typography.titleMedium, color = Color.White)
                }
            }
        }
    }
}

/** The edge between two grounds: [below] under a soft wave with the logo's yellow path on it. */
@Composable
private fun Wave(below: Color, modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(WAVE).drawBehind {
    val x = size.width / 400f
    val y = size.height / 24f
    val line = Path().apply {
        moveTo(0f, 14 * y); cubicTo(70 * x, 2 * y, 120 * x, 4 * y, 190 * x, 12 * y); cubicTo(260 * x, 20 * y, 330 * x, 22 * y, size.width, 8 * y)
    }
    drawPath(Path().apply { addPath(line); lineTo(size.width, size.height + 1f); lineTo(0f, size.height + 1f); close() }, below)
    drawPath(line, OnPathColors.LogoYellow, style = Stroke(3.dp.toPx()))
})

/** White signs in the system bars while the page's dark grounds lie under them ([status] = the photo, always the green foot). */
@Composable
private fun LightBarIcons(status: Boolean) {
    val window = (LocalContext.current as? Activity)?.window ?: return
    DisposableEffect(status) {
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        bars.isAppearanceLightStatusBars = !status
        bars.isAppearanceLightNavigationBars = false
        onDispose { bars.isAppearanceLightStatusBars = true; bars.isAppearanceLightNavigationBars = true }
    }
}
