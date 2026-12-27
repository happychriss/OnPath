package com.onpath.app.ui

import com.onpath.strings.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsBike
import androidx.compose.material.icons.filled.ElectricBike
import androidx.compose.material.icons.filled.Hiking
import androidx.compose.material.icons.filled.PedalBike
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.onpath.app.routing.Activity

object OnPathColors {
    /**
     * Primary: the muted forest green of onpath.earth (white on it 7.5:1). The launcher icon keeps its brighter
     * `#1F6E43` (res/values/colors.xml) – the logo is separate from the UI palette.
     */
    val Green = Color(0xFF245F46)
    /** The logo's green (res/values/colors.xml) and its yellow path – the sign on the welcome page and its wave. */
    val LogoGreen = Color(0xFF1F6E43)
    val LogoYellow = Color(0xFFFFC94D)
    /** The welcome page's box (Chriss, from his picture): a light tint of [Green]; [Green] on it 6.4:1. */
    val GreenBox = Color(0xFFE8F0E5)
    /**
     * Navigate's one green (owner: "ist das Grün etwas zu dunkel?") – every go button ([ActionGo]),
     * Anhalten, the map-button icons and the question edge in Navigate. Today the brand [Green]; to tune Navigate's green
     * alone, give it its own value here.
     */
    val NavGreen = Green

    /**
     * Light olive container: the selection – selected chips / segments / picker rows, the activity chip (the theme's
     * secondary + primary container, owner palette D "wie die Webseite"; was walnut) and the "easy" badge.
     * Two shades stronger than the website's `#EDF1E3`, so it still stands out in sunlight; [Ink] on it 9.6:1.
     */
    val GreenLight = Color(0xFFE1EAD5)
    /** Text on light surfaces: the website's dark green-grey (11.4:1 on [Paper], 10.3:1 on the sage page [PaperDim]). */
    val Ink = Color(0xFF243C31)
    /** Secondary text: detail lines, explanations (Material `onSurfaceVariant`); ≥ 6.7:1 on every ground. */
    val InkMuted = Color(0xFF4A4F4A)
    /** White: fields one types into, rings around point signs and text / icons on a coloured button – no surfaces. */
    val CardWhite = Color(0xFFFFFFFF)

    // ---- Grounds: the website's palette (owner, palette D "wie die Webseite" – app and onpath.earth "aus
    // einem Guss"): a sage page, the site's paper for everything that lies on it or floats over the map ----
    /**
     * The paper of every surface – menus, dialogs, sheets, what floats over the map (search pill, message boxes,
     * Navigate's cards): the website's `#FAFAF6`.
     */
    val Paper = Color(0xFFFAFAF6)
    /**
     * Cards in lists (Settings, Meine Touren): the same paper as [Paper] – they lift off the sage page ([PaperDim], 1.1:1)
     * with the warm low shadow.
     */
    val CardPaper = Color(0xFFFAFAF6)
    /**
     * A deeper sage for groups inside a paper surface: the plan sheet's pill row, filled fields, a lifted row (the theme's
     * surfaceContainerHighest), 1.2:1 against [Paper]; plan blue on it 5.7:1.
     */
    val PaperDeep = Color(0xFFE4E8DD)
    /**
     * The page: the website's soft sage `#EEF0E8` (its `--site-soft`) behind paper cards (Settings, My routes) and the
     * boxes inside a paper surface (the facts box, preview tiles) – the cards stand out without any white. Also the
     * theme's surfaceVariant.
     */
    val PaperDim = Color(0xFFEEF0E8)
    /**
     * The ground of what floats over the map in Plan and Navigate (owner on the Pixel: "nimm das leichte Grün
     * auch für die Planseite"): Plan's top band, search pill and ☰, the map control column + undo, the plan sheet (all its
     * steps), the activity chip, Navigate's status card – the website's light sage, the same tone as the page [PaperDim].
     * Inside it the pill row and filled fields stay one step deeper ([PaperDeep]), cards stay [Paper] so they lift; menus,
     * dialogs and message boxes stay [Paper]. Ink 10.3:1, plan blue 6.2:1, amber 4.7:1 on it.
     */
    // owner (Daumen-Karte, variant B): one surface for everything that floats over the map – the paper
    // of the menus and boxes, like Komoot / Google / Apple Maps
    val MapGround = Paper
    val Route = Color(0xFF1E3FAE)
    /**
     * The plan's numbered points, on the map and in the Points list (owner, like Komoot): the start in the
     * app's dark green, stops near black, the goal dark red – no white ring; they stand apart from the blue route by hue.
     * Keep in step with MapController.POINT_*.
     */
    val PointStart = Color(0xFF245F46)
    val PointStop = Color(0xFF262A2E)
    val PointGoal = Color(0xFFA32020)
    val Gpx = Color(0xFF8E24AA)
    val Rec = Color(0xFFEF6C00)
    val Good = Color(0xFF2E7D32)
    /**
     * A favourite's star (owner, My routes favourites C): a dark gold, 3.5:1 on paper – a sign, never a word.
     * Only the filled star of a starred route and the ★ in the "Favoriten" pill when it is on.
     */
    val Favourite = Color(0xFFB07D00)
    /** GPS "weak" dot only (map furniture): bright, never for text. */
    val Weak = Color(0xFFF9A825)
    /** Grey info / a paused sign: ≥ 4.5:1 on paper and on the sage over the map ([MapGround], 4.7:1; owner). */
    val Grey = Color(0xFF676B66)
    /** Own position / "where I face" arrow on the map (map furniture, like the location puck). */
    val Position = Color(0xFF1A73E8)
    /**
     * The "where I face" arrow while the compass is unsure (map/CompassTrust, owner: grey, never hidden). Same as
     * res/drawable/onpath_bearing_unsure.xml.
     */
    val PositionUnsure = Color(0xFF8A8F94)

    // ---- Rest view while cycling (ui/RestView.kt): black = OLED pixels off; light grey, not white, so it does not dazzle ----
    val RestBackground = Color(0xFF000000)
    /** Arrow and the numbers: 17:1 on black – readable at a glance in the sun (Chriss 2026-12-26: larger, brighter). */
    val RestInk = Color(0xFFE6E6E6)
    /** Direction: 10:1 on black. */
    val RestDim = Color(0xFFB3B3B3)
    /** The words under the numbers and the tap hint: 6:1 on black (above the 4.5:1 text minimum). */
    val RestHint = Color(0xFF8A8A8A)

    // ---- Actions: one colour = one kind of action (owner, docs/design/ui-style.md "Colour rule") ----
    /**
     * Navigation: start / continue / pause / end, back to the guidance – everything that goes to the navigation is this
     * one green (owner: "alles blau, und was zur Navigation geht, grün"; white 7.5:1). It is [Green]; the theme's
     * primary is [Walnut].
     */
    val ActionGo = NavGreen
    /**
     * Edit / plan: change the route – ink blue (owner, variant C of the blue page: "das Blau sieht
     * verspielt aus"; like the trail marks on a printed map), a tick lighter (owner: #2B4C6F "sieht
     * auf dem Handy fast aus wie schwarz" → #335A85; white on it 7.1:1, it on paper 6.8:1), told apart from [ActionGo]'s
     * forest green by hue. Calmer than the route line's [Route].
     */
    val ActionEdit = Color(0xFF335A85)
    /** The light ink blue of a plan button that is not the main one (Planen while locked, Speichern of a draft): ink 9.8:1. */
    val EditTonal = Color(0xFFDDE5EE)
    /** The card under Zuletzt (owner): a lighter [EditTonal], so its tonal buttons and tags stay seen. */
    val RecentCard = Color(0xFFEEF3F9)
    val OnEditTonal = Color(0xFF1E3550)
    /**
     * Neutral, the theme's primary (owner, onpath.private#36 "Wir nehmen erstmal Walnuss"): every button
     * without a meaning of its own – Cancel, OK, Close, settings – a dark earth tone, so green means only "to the
     * navigation" and blue only "plan" (white 10.2:1; told apart from green also with red-green weakness).
     */
    val Walnut = Color(0xFF4A3F37)
    /**
     * The map compass's needle (owner: "die rote Nadel ist unstylisch – ein blauer Kompass"): north half ink
     * blue ([ActionEdit], 6.8:1 on paper), south half a walnut-tinted grey (3.6:1 on paper, ≥ 3:1 for a graphic) – no red
     * (red only deletes). The "N" above it in [Walnut], the calmer of the two.
     */
    val CompassNorth = ActionEdit
    val CompassSouth = Color(0xFF8C827A)
    /** Fine lines on paper and sage (dividers, a card's edge – the theme's outlineVariant): the website's line tone. */
    val Line = Color(0xFFD2DACD)

    // ---- Plan mode (owner, variant C): recognised by signs, not by tinted surfaces – the PLANEN pill,
    // the sheet's blue top edge and handle, blue icons and blue buttons; no light blue surfaces, no blue glow round the
    // screen (they made the warm paper app look cool and playful) ----
    /** Plan's accent: search glass, ☰, map-button icons, the sheet's handle + top edge, the mode label – [ActionEdit]. */
    val PlanAccent = ActionEdit
    /**
     * Plan's surfaces (sheet, search pill, ☰, map buttons): no blue tint (variant C); the light sage of
     * everything over the map ([MapGround]).
     */
    val PlanTint = MapGround
    /**
     * Every big go / start button shown in Plan ("▶ Los geht's", "▲ Weiter geht's" back to Navigate, "Tour nachfahren",
     * the route overview's "Los geht's" / "Folgen"): the plan ink blue, white words 7.1:1 – owner ("Der ist
     * dann auch blau"; one rule: in Plan every go button blue, in Navigate everything green). [ActionButtons.planGo].
     */
    val PlanGo = ActionEdit

    // ---- Message kinds (docs/design/ui-style.md): one colour = one meaning ----
    /** FRAGE: the blue left edge of a question box (MessageCard) – the ink blue ([ActionEdit], variant C), never a status. */
    val InfoBlue = ActionEdit
    /**
     * Tags (ui-style.md "Tags"): the light blue pill after a name that says the item's state in one word ("New",
     * "Changed" in My routes) – the ink blue family ([EditTonal] / [OnEditTonal]), ink ≥ 7:1 on the container.
     */
    val TagContainer = EditTonal
    val TagInk = OnEditTonal
    /** Attention: amber text / icons on white (route spots, off route, no GPS, a download that failed, HINWEIS_WARN edge). */
    val Warn = Color(0xFF9A5B00)
    /** The trip's label while other days' maps are missing (owner, orange A; ink on it, 6.7 : 1). */
    val TripLoading = Color(0xFFFF9800)
    /** A button that goes on although something is missing („Los geht’s“ without all maps, owner): yellow, [OnWarnContainer] on it. */
    val WarnGo = Color(0xFFFFD54F)
    val WarnContainer = Color(0xFFFFF0D2)
    val OnWarnContainer = Color(0xFF2C1A00)
    /** ERROR: something the user asked for did not work (HINWEIS_ERROR edge, red lines, delete buttons). */
    val Error = Color(0xFFC62828)
    val ErrorContainer = Color(0xFFFDE0DC)
    val OnErrorContainer = Color(0xFF5F1410)

    // ---- Daumen-Karte (owner, docs/team/items/2026-11-26-daumen-karte.md): every new colour a named token, so
    // the owner can turn them later ("bei den Farbtönen flexibel sein") – never a hex in a screen ----
    /** The floating card at the bottom (Plan's search / plan sheet, Navigate's Anhalten · Planen): the paper over the map. */
    val ThumbCard = MapGround
    /** Inside the thumb card: the search field, the ☰ / 🔍 squares – one step deeper than the card. */
    val ThumbField = PaperDeep
    /** Navigate's accent (owner: "in der Navigation sind alle Meldungen und alle Zeichen grün"): map-button icons, signs. */
    val NavAccent get() = NavGreen
    /** Navigate: the left edge of a question box (FRAGE) – green there, an exception to "blue edge = question". */
    val NavQuestionEdge get() = NavGreen
    /**
     * Navigate: Anhalten's strong (a tap) and pale (a hold) tone – green like every tour action, Planen stays blue (owner,
     * on the Pixel: "Anhalten grün und Planen bläulich"; first both blue).
     */
    val NavPauseStrong get() = NavGreen
    val NavPauseTonal = Color(0xFFD5EADF)
    val OnNavPauseTonal = Color(0xFF0D3A27)

    /**
     * The elevation profile's fill by steepness (Chriss 2026-12-26, "Kräftiges Grün", no red): < 5 %, 5–10 %, 10–15 %,
     * > 15 %. The line above it is [ProfileLine] everywhere, so the light steps keep a clear edge on the paper.
     */
    val ProfileFlat = Color(0xFFD3E5D5)
    val ProfileModerate = Color(0xFFA3CBAD)
    val ProfileSteep = Color(0xFF5A9C74)
    val ProfileVerySteep = Color(0xFF17492F)
    val ProfileLine = ProfileVerySteep

    /** The recording dot on Plan's tab while a tour records (owner): a clear red, a sign only. */
    val RecDot = Color(0xFFFF453A)

    /** Aliases where the colour's name reads better at the call site. */
    val Amber = Warn
    val Bad = Error
}

/**
 * The colour of a button by what it does (owner, docs/design/flow-map.md "Colour rule audit"): to the
 * navigation green ([OnPathColors.ActionGo]), plan blue ([OnPathColors.ActionEdit]); without either the theme's walnut.
 */
object ActionButtons {
    @Composable fun go() = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = OnPathColors.ActionGo, contentColor = Color.White)
    /** A big go / start button shown in Plan: plan blue ([OnPathColors.PlanGo], owner) – Navigate keeps [go]. */
    @Composable fun planGo() = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = OnPathColors.PlanGo, contentColor = Color.White)
    @Composable fun edit() = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = OnPathColors.ActionEdit, contentColor = Color.White)
    /** The way out and the smaller choices beside a main button: grey (owner 2026-12-26). */
    @Composable fun wayOut() = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = OnPathColors.PaperDeep, contentColor = OnPathColors.Ink)
    @Composable fun goText() = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = OnPathColors.ActionGo)
    @Composable fun editText() = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = OnPathColors.ActionEdit)
    @Composable fun editOutlined() = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(contentColor = OnPathColors.ActionEdit)
}

private val scheme = lightColorScheme(
    // one green for everything (owner, colour rule 1: „ein Grün für alles“) – buttons, switches, sliders,
    // selections, spinners; plan blue is set where a button means plan ([ActionButtons]), red only deletes / errors.
    primary = OnPathColors.Green,
    onPrimary = Color.White,
    // the selection (a selected row, a pressed map button, the setup's icon circle): the website's light green, Ink words
    // (owner, palette D "wie die Webseite"; was light walnut)
    primaryContainer = OnPathColors.GreenLight,
    onPrimaryContainer = OnPathColors.Ink,
    secondary = OnPathColors.Route,
    onSecondary = Color.White,
    // selected chips / segments (FilterChip, SegmentedButton, the activity chip): light green with Ink, like the website
    // (owner, palette D; before walnut – never light blue, that would make every choice look like "plan")
    secondaryContainer = OnPathColors.GreenLight,
    onSecondaryContainer = OnPathColors.Ink,
    // paper is the ground of every surface (owner), also what floats over the map (search pill, pin card,
    // message boxes, Navigate's cards – the shadow lifts them off the map); white only for fields one types into.
    // The website's palette (palette D): paper #FAFAF6 on a sage page #EEF0E8
    surface = OnPathColors.Paper,
    onSurface = OnPathColors.Ink,
    surfaceVariant = OnPathColors.PaperDim,
    onSurfaceVariant = OnPathColors.InkMuted,
    background = OnPathColors.PaperDim,
    onBackground = OnPathColors.Ink,
    tertiary = OnPathColors.Warn,
    onTertiary = Color.White,
    tertiaryContainer = OnPathColors.WarnContainer,
    onTertiaryContainer = OnPathColors.OnWarnContainer,
    error = OnPathColors.Error,
    errorContainer = OnPathColors.ErrorContainer,
    onErrorContainer = OnPathColors.OnErrorContainer,
    inversePrimary = Color(0xFFA9CDB8),
    outline = Color(0xFF737970),
    outlineVariant = OnPathColors.Line,
    // Neutral (slightly green) containers instead of Material's default purple tint:
    // menus, sheets, cards and chips all take these.
    surfaceTint = OnPathColors.Green,
    surfaceBright = OnPathColors.Paper,
    surfaceDim = Color(0xFFDADDD7),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = OnPathColors.Paper,
    surfaceContainer = OnPathColors.Paper,       // menus
    surfaceContainerHigh = OnPathColors.Paper,   // dialogs
    surfaceContainerHighest = OnPathColors.PaperDeep, // filled fields, a lifted row – the deeper sage
)

/**
 * One type scale, five steps (all sp, so the phone's font size applies):
 * - Caption 12 (`labelSmall`): map furniture only – scale bar, ©, profile axes / legend.
 * - Small 14 (`bodySmall`, `bodyMedium`, `labelMedium`): detail lines, subtitles, settings explanations, chips.
 * - Body 16 (`bodyLarge`, `titleSmall`, `titleMedium`, `labelLarge`): notice titles, dialogs, list titles, buttons.
 * - Title 22 (`titleLarge`): plan sheet time, screen titles, Navigate time · distance, "Off route".
 * - Display 30 bold (`headlineMedium`): Navigate turn distance, arrival clock.
 * Nothing a hiker must read is below 14; `fontSize =` literals in ui/ are kept out by FontSizeRuleTest.
 */
val OnPathType: Typography = Typography().let { t ->
    t.copy(
        headlineMedium = t.headlineMedium.copy(fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold),
        titleLarge = t.titleLarge.copy(fontSize = 22.sp, lineHeight = 28.sp),
        titleMedium = t.titleMedium.copy(fontSize = 16.sp, lineHeight = 22.sp),
        titleSmall = t.titleSmall.copy(fontSize = 16.sp, lineHeight = 22.sp),
        bodyLarge = t.bodyLarge.copy(fontSize = 16.sp, lineHeight = 22.sp),
        bodyMedium = t.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp),
        bodySmall = t.bodySmall.copy(fontSize = 14.sp, lineHeight = 19.sp),
        labelLarge = t.labelLarge.copy(fontSize = 16.sp, lineHeight = 22.sp),
        labelMedium = t.labelMedium.copy(fontSize = 14.sp, lineHeight = 18.sp),
        labelSmall = t.labelSmall.copy(fontSize = 12.sp, lineHeight = 15.sp),
    )
}

/** The rest view while cycling (`ui/RestView`): read from the handlebar in one glance, so far above [OnPathType]. */
object OnPathRestType {
    val distance: androidx.compose.ui.text.TextStyle = OnPathType.headlineMedium.copy(fontSize = 56.sp, lineHeight = 64.sp)
    val word: androidx.compose.ui.text.TextStyle = OnPathType.titleLarge.copy(fontSize = 28.sp, lineHeight = 34.sp)
    val value: androidx.compose.ui.text.TextStyle = OnPathType.titleLarge.copy(fontSize = 26.sp, lineHeight = 32.sp)

    /** The big numbers grow with the phone's font setting up to 1.3 times; beyond that they would not fit in one line. */
    fun capped(t: androidx.compose.ui.text.TextStyle, fontScale: Float): androidx.compose.ui.text.TextStyle {
        val k = minOf(1f, 1.3f / fontScale)
        return t.copy(fontSize = t.fontSize * k, lineHeight = t.lineHeight * k)
    }
}

/**
 * The phone setup's reading size (owner on his Pixel: "kann ruhig eine Nummer größer sein"): the welcome
 * page and the guide steps are read once, calmly, on a page of their own – their text sits one step above the app's
 * body ([body] 16 → 18 sp) and the step title follows so it still stands out ([title] 22 → 24 sp). Only
 * `ui/setup/SetupGuideScreen` uses it; everything else keeps [OnPathType] (Settings → Phone setup included).
 */
object OnPathSetupType {
    val body: androidx.compose.ui.text.TextStyle = OnPathType.bodyLarge.copy(fontSize = 18.sp, lineHeight = 26.sp)
    val title: androidx.compose.ui.text.TextStyle = OnPathType.titleLarge.copy(fontSize = 24.sp, lineHeight = 30.sp)
}

/**
 * Numbers like an instrument (owner, polish 3): in a value the digits are big and semi-bold, the unit one
 * step of the type scale smaller ([unitSize]), every digit the same width ("tnum") – so Navigate's time and distance
 * never jiggle while they count, and **2,9** km · **↑ 82** m · **50** min reads at a glance. The text itself is not
 * changed (screen readers, tests and copy read the same words); only spans are laid over it. Pure, unit-tested.
 */
object Instrument {
    /** One run of a value text: [number] = digits (with their, . : inside) and a leading ↑ / ↓ / + / −. */
    data class Run(val start: Int, val end: Int, val number: Boolean)

    private fun digit(c: Char) = c in '0'..'9'

    /** The text cut into number and unit runs, covering it whole and in order. */
    fun runs(text: String): List<Run> {
        if (text.isEmpty()) return emptyList()
        fun isNum(i: Int): Boolean {
            val c = text[i]
            if (digit(c)) return true
            // a separator inside a number: 2,9 · 2.9 · 2:50
            if ((c == ',' || c == '.' || c == ':') && i > 0 && i + 1 < text.length && digit(text[i - 1]) && digit(text[i + 1])) return true
            // a sign right before the number ("↑ 82", "↑82", "+1,2"): belongs to it
            if (c == '↑' || c == '↓' || c == '+' || c == '−') {
                var j = i + 1
                while (j < text.length && (text[j] == ' ' || text[j] == '\u00A0')) j++
                return j < text.length && digit(text[j])
            }
            // the space between a sign and its digits
            if ((c == ' ' || c == '\u00A0') && i > 0 && text[i - 1] in "↑↓" && i + 1 < text.length && digit(text[i + 1])) return true
            return false
        }
        val out = mutableListOf<Run>()
        var start = 0
        var num = isNum(0)
        for (i in 1 until text.length) {
            val n = isNum(i)
            if (n != num) { out += Run(start, i, num); start = i; num = n }
        }
        out += Run(start, text.length, num)
        return out
    }

    /** The unit's size: one step down the scale (30 → 22, 22 → 16, 16 → 14); 14 and 12 stay (nothing below 14 to read). */
    fun unitSize(base: androidx.compose.ui.unit.TextUnit): androidx.compose.ui.unit.TextUnit = when {
        base == androidx.compose.ui.unit.TextUnit.Unspecified -> base
        base.value > 30f -> base * 0.72f // the rest view's large distance
        base.value >= 30f -> 22.sp
        base.value >= 22f -> 16.sp
        base.value >= 16f -> 14.sp
        else -> base
    }

    /**
     * [text] (a formatted value or a line of them: "4 h 36 min", "12,5 km · ↑ 842 m") with big digits and small units
     * for a Text whose style is [base]. [unitColor] dims the units (Unspecified = the text's colour).
     */
    fun styled(text: String, base: androidx.compose.ui.text.TextStyle, unitColor: Color = Color.Unspecified,
               numberWeight: FontWeight = FontWeight.SemiBold): androidx.compose.ui.text.AnnotatedString =
        androidx.compose.ui.text.buildAnnotatedString {
            append(text)
            // a bold style (the display step) keeps its weight; lighter ones get [numberWeight]
            val w = base.fontWeight?.takeIf { it.weight > numberWeight.weight } ?: numberWeight
            val num = androidx.compose.ui.text.SpanStyle(fontWeight = w, fontFeatureSettings = "tnum")
            val unit = androidx.compose.ui.text.SpanStyle(fontSize = unitSize(base.fontSize), fontWeight = FontWeight.Normal,
                color = unitColor)
            for (r in runs(text)) addStyle(if (r.number) num else unit, r.start, r.end)
        }
}

/** [Instrument.styled] with the current theme's type scale – for `Text(instrument(…, style), style = style)`. */
fun instrument(text: String, base: androidx.compose.ui.text.TextStyle, unitColor: Color = Color.Unspecified) =
    Instrument.styled(text, base, unitColor)

@Composable
fun OnPathTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = OnPathType, shapes = OnPathShapes.material, content = content)
}

/** The theme's values outside composition (tests). */
object OnPathThemeValues {
    val colors get() = scheme
}

val Activity.icon: ImageVector
    get() = when (this) {
        Activity.BIKE_TOURING -> Icons.Filled.DirectionsBike
        Activity.BIKE_TREKKING -> Icons.Filled.PedalBike
        Activity.EBIKE -> Icons.Filled.ElectricBike
        Activity.MTB -> Icons.Filled.Terrain
        Activity.EMTB -> Icons.Filled.ElectricBike
        Activity.HIKE -> Icons.Filled.Hiking
    }

/**
 * One corner family (owner, polish 6 "Ecken aus einem Guss"): pills and buttons fully round, cards and boxes
 * 20 dp, small elements (a row's highlight, a bar, a badge area, a field) 12 dp; sheets and dialogs keep Material's 28 dp.
 * The Material shapes follow, so chips, cards, menus and fields take the family without a value of their own.
 */
object OnPathShapes {
    const val PILL_PERCENT = 50
    const val CARD_DP = 20
    const val SMALL_DP = 12
    const val SHEET_DP = 28
    /** The floating thumb card at the bottom (Daumen-Karte, owner): 22 dp corners, 12 dp from the edges. */
    const val THUMB_DP = 22
    const val THUMB_EDGE_DP = 12
    val Thumb = androidx.compose.foundation.shape.RoundedCornerShape(THUMB_DP.dp)
    val Pill = androidx.compose.foundation.shape.RoundedCornerShape(percent = PILL_PERCENT)
    val Card = androidx.compose.foundation.shape.RoundedCornerShape(CARD_DP.dp)
    val Small = androidx.compose.foundation.shape.RoundedCornerShape(SMALL_DP.dp)
    val material = androidx.compose.material3.Shapes(
        extraSmall = Small, small = Small, medium = Card, large = Card,
        extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(SHEET_DP.dp),
    )
}

/**
 * Two shadow heights in a warm walnut tone instead of Material's grey-black (owner, polish 6): [LOW] for what
 * sits on a page or the map's edge (settings cards, map buttons, the search pill, small pills), [HIGH] for what floats
 * over the map and asks for attention (message boxes, sheets, the pin and place cards, a lifted row). Use [warmShadow]
 * on the Surface's modifier instead of its shadowElevation.
 */
object OnPathShadow {
    val LOW = 2.dp
    val HIGH = 6.dp
    /** The shadow's tone: dark walnut (Android draws it with the system's shadow alphas, so it stays soft). */
    val Tone = Color(0xFF3B2A1E)

    /** The old free elevations mapped to the two heights: up to 3 dp = [LOW], above = [HIGH], none = none. */
    fun level(elevation: androidx.compose.ui.unit.Dp): androidx.compose.ui.unit.Dp = when {
        elevation <= 0.dp -> 0.dp
        elevation <= 3.dp -> LOW
        else -> HIGH
    }
}

/** A warm shadow ([OnPathShadow]) under [shape]; put it last on a Surface's modifier and leave its shadowElevation at 0. */
fun androidx.compose.ui.Modifier.warmShadow(elevation: androidx.compose.ui.unit.Dp, shape: androidx.compose.ui.graphics.Shape): androidx.compose.ui.Modifier =
    if (elevation <= 0.dp) this
    else this.then(androidx.compose.ui.Modifier.shadow(elevation, shape, clip = false,
        ambientColor = OnPathShadow.Tone, spotColor = OnPathShadow.Tone))

/**
 * The light shadow of everything that floats over the map (owner: „leicht" – „ein leichter Schatten im Plan,
 * oben und unten, so wie im Menü"; the same family as the ☰ menu's 3 dp): the top band casting down, the sheet casting
 * up, the map columns, the activity chip, the search pill and ☰, Navigate's status card and its bottom bar buttons.
 * One level for all of them – change it here, nowhere else.
 */
object FloatShadow {
    /** The warm elevation shadow ([warmShadow]) of the floating pieces – the ☰ menu's Material 3 dp. */
    val ELEVATION = 3.dp
    /** How far the band's / sheet's edge shadow ([edgeShadow]) reaches (its "blur"). */
    val EDGE = 10.dp
    /** The edge shadow's walnut alpha right at the edge, fading to 0 over [EDGE] (quadratic, a soft tail). */
    const val EDGE_ALPHA = 0.16f
}

/** [warmShadow] at the one floating level, [FloatShadow.ELEVATION]. */
fun androidx.compose.ui.Modifier.floatShadow(shape: androidx.compose.ui.graphics.Shape): androidx.compose.ui.Modifier =
    warmShadow(FloatShadow.ELEVATION, shape)

/**
 * The edge shadow ([FloatShadow]) of a full-width surface, drawn behind it: the [shape]'s outline shifted outwards
 * ([up] = above the top edge, else below the bottom edge) in walnut, fading off over [FloatShadow.EDGE].
 */
fun androidx.compose.ui.Modifier.edgeShadow(shape: androidx.compose.ui.graphics.Shape, up: Boolean): androidx.compose.ui.Modifier =
    this.then(androidx.compose.ui.Modifier.drawBehind {
        val path = androidx.compose.ui.graphics.Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawBehind)) }
        val steps = FloatShadow.EDGE.toPx().toInt().coerceAtLeast(1)
        // copy k (shifted k px) weighs (steps − k + 1): a pixel d px out is covered by the copies k ≥ d → ∝ (steps − d)²
        val total = (1..steps).sumOf { (steps - it + 1).toDouble() }.toFloat()
        for (k in 1..steps) {
            translate(top = if (up) -k.toFloat() else k.toFloat()) {
                drawPath(path, OnPathShadow.Tone.copy(alpha = FloatShadow.EDGE_ALPHA * (steps - k + 1) / total))
            }
        }
    })
