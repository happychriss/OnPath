package com.onpath.app.ui.setup

import android.app.Activity
import androidx.annotation.DrawableRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.Button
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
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

private class Benefit(@param:DrawableRes val icon: Int, val title: StringResource, val text: StringResource)

private val benefits = listOf(
    Benefit(R.drawable.welcome_route, Res.string.welcome_change_title, Res.string.welcome_change_text),
    Benefit(R.drawable.welcome_round, Res.string.welcome_round_title, Res.string.welcome_round_text),
    Benefit(R.drawable.welcome_computer, Res.string.welcome_computer_title, Res.string.welcome_computer_text),
    Benefit(R.drawable.welcome_safety, Res.string.welcome_safety_title, Res.string.welcome_safety_text),
    Benefit(R.drawable.welcome_voice, Res.string.welcome_voice_title, Res.string.welcome_voice_text),
)

/** The words' width on a tablet or a phone held sideways. */
private val MAX_WIDTH = 600.dp
private val EDGE = 20.dp

/**
 * The very first screen (Chriss, his picture and words): the photo, what OnPath does in five rows, then
 * what it never asks for. The words stand as one block in the middle between the photo and „Los geht’s“ (Chriss
 * 2026-12-27); where they do not fit they start under the photo and everything scrolls, the button stays at the bottom
 * at any font size. The photo is the owner's own (© Christian Neuhaus) and gets the height the words leave over.
 */
@Composable
fun WelcomePage(onGo: () -> Unit) = BoxWithConstraints(Modifier.fillMaxSize().background(OnPathColors.Paper)) {
    val scroll = rememberScrollState()
    val barBelow = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val photo = (maxHeight - barBelow - 690.dp).coerceIn(120.dp, 260.dp)
    val photoPx = with(LocalDensity.current) { (photo - 48.dp).toPx() }
    val overPhoto by remember(photoPx) { derivedStateOf { scroll.value < photoPx } }
    LightStatusIcons(overPhoto)
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val room = (maxHeight - photo).coerceAtLeast(0.dp)
            Column(Modifier.fillMaxWidth().verticalScroll(scroll)) {
                Box(Modifier.fillMaxWidth().height(photo)) {
                    Image(painterResource(R.drawable.welcome_path), null, Modifier.fillMaxSize(), BiasAlignment(0f, 0.4f), ContentScale.Crop)
                    Wave(Modifier.align(Alignment.BottomCenter))
                }
                Box(Modifier.fillMaxWidth().heightIn(min = room), contentAlignment = Alignment.Center) { Words() }
            }
        }
        GoButton(onGo)
    }
}

@Composable
private fun Words() = Column(Modifier.widthIn(max = MAX_WIDTH).padding(horizontal = EDGE)) {
    Head()
    benefits.forEachIndexed { i, b ->
        if (i > 0) HorizontalDivider(color = OnPathColors.Line)
        BenefitRow(b)
    }
    Promises()
}

@Composable
private fun Head() = Row(Modifier.padding(top = 8.dp, bottom = 6.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
    // the launcher icon's own sign on its green, with the launcher's margin around the mountain
    Box(Modifier.size(SIGN).background(OnPathColors.LogoGreen, OnPathShapes.Small), contentAlignment = Alignment.Center) {
        Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.size(SIGN))
    }
    Column {
        Text(str(Res.string.setup_welcome_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
            color = OnPathColors.Ink, modifier = Modifier.semantics { heading() })
        Text(str(Res.string.welcome_sub), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
            color = OnPathColors.Green)
    }
}

private val SIGN = 50.dp

@Composable
private fun BenefitRow(b: Benefit) = Row(Modifier.fillMaxWidth().padding(vertical = 8.dp).semantics(mergeDescendants = true) {},
    Arrangement.spacedBy(19.dp), Alignment.CenterVertically) {
    Icon(painterResource(b.icon), null, Modifier.padding(start = 5.dp).size(40.dp), tint = OnPathColors.Green)
    Column {
        Text(str(b.title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = OnPathColors.Ink)
        Text(str(b.text), style = MaterialTheme.typography.bodyMedium, color = OnPathColors.InkMuted)
    }
}

/** The line that stays in mind, and under it, quiet, what OnPath never asks for. No box (Chriss 2026-12-27). */
@Composable
private fun Promises() = Column(Modifier.padding(top = 24.dp, bottom = 8.dp).fillMaxWidth(),
    Arrangement.spacedBy(2.dp), Alignment.CenterHorizontally) {
    Text(str(Res.string.welcome_yours), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
        color = OnPathColors.Green, textAlign = TextAlign.Center)
    Text(str(Res.string.welcome_free), style = MaterialTheme.typography.bodyLarge, color = OnPathColors.InkMuted, textAlign = TextAlign.Center)
    Text(str(Res.string.welcome_no_account), style = MaterialTheme.typography.bodyLarge, color = OnPathColors.InkMuted, textAlign = TextAlign.Center)
}

@Composable
private fun GoButton(onGo: () -> Unit) = Button(onGo, Modifier.navigationBarsPadding()
    .padding(start = EDGE, end = EDGE, top = 8.dp, bottom = 16.dp).widthIn(max = MAX_WIDTH).fillMaxWidth().heightIn(min = 56.dp)) {
    // the word stands in the middle of the whole button, the arrow at its end
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Text(str(Res.string.plan_bar_go), Modifier.padding(horizontal = 32.dp), style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.align(Alignment.CenterEnd).size(28.dp))
    }
}

/** The photo's lower edge: the paper under a soft wave with the logo's yellow path on it. */
@Composable
private fun Wave(modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(24.dp).drawBehind {
    val x = size.width / 400f
    val y = size.height / 24f
    val line = Path().apply {
        moveTo(0f, 14 * y); cubicTo(70 * x, 2 * y, 120 * x, 4 * y, 190 * x, 12 * y); cubicTo(260 * x, 20 * y, 330 * x, 4 * y, size.width, 4 * y)
    }
    drawPath(Path().apply { addPath(line); lineTo(size.width, size.height + 1f); lineTo(0f, size.height + 1f); close() }, OnPathColors.Paper)
    drawPath(line, OnPathColors.LogoYellow, style = Stroke(3.dp.toPx()))
})

/** White signs in the status bar while the dark photo lies under it. */
@Composable
private fun LightStatusIcons(light: Boolean) {
    val window = (LocalContext.current as? Activity)?.window ?: return
    DisposableEffect(light) {
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        bars.isAppearanceLightStatusBars = !light
        onDispose { bars.isAppearanceLightStatusBars = true }
    }
}
