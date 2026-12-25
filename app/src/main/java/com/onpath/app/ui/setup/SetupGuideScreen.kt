package com.onpath.app.ui.setup

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.BatteryAlert
import androidx.compose.material.icons.outlined.BatterySaver
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LocationOff
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Vibration
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.onpath.app.setup.Brand
import com.onpath.app.setup.CheckId
import com.onpath.app.setup.Felt
import com.onpath.app.setup.PhoneCheck
import com.onpath.app.setup.PhoneState
import com.onpath.app.setup.SetupGuide
import com.onpath.app.setup.Taken
import com.onpath.app.setup.VoiceSetup
import com.onpath.app.setup.VoiceStatus
import com.onpath.app.ui.OnPathColors
import com.onpath.app.ui.OnPathSetupType
import com.onpath.app.ui.OnPathShapes
import com.onpath.strings.*

/** What the guide's buttons do – MainActivity opens the system dialogs and screens. */
data class SetupCallbacks(
    /** The step's main action: the system dialog or the phone's settings screen for [CheckId]. */
    val onContinue: (CheckId) -> Unit = {},
    val onLater: () -> Unit = {},
    val onTestVibration: () -> Unit = {},
    val onVibrationAnswer: (Felt) -> Unit = {},
    /** The voice step: say the test sentence; open the phone's voice download. */
    val onTestVoice: () -> Unit = {},
    val onLoadVoice: () -> Unit = {},
    /** The phone's speech output settings; "Speech Services by Google" in the Play Store. */
    val onTtsSettings: () -> Unit = {},
    val onGoogleSpeech: () -> Unit = {},
    val onSoundSettings: () -> Unit = {},
    /** The brand page's button: the brand's own battery page, else App info ([BrandPage]). */
    val onBrandPage: () -> Unit = {},
    /** The brand page's small „Mehr Infos ›“: the detailed help on onpath.earth (OnPathLinks.phoneSetupHelp). */
    val onMoreHelp: (Brand) -> Unit = {},
    val onBrandDone: () -> Unit = {},
    /** The end page's button, Back. */
    val onClose: () -> Unit = {},
)

/** Brand names as phones show them (not translated). */
fun brandName(b: Brand): String = when (b) {
    Brand.SAMSUNG -> "Samsung"
    Brand.XIAOMI -> "Xiaomi"
    Brand.HUAWEI -> "Huawei / Honor"
    Brand.ONEPLUS -> "OnePlus / Oppo / realme"
}

/** [row]: the neutral name in Settings → Phone setup ("Phone location"), not the step's "Location is off". */
fun checkTitle(id: CheckId, phone: PhoneState, row: Boolean = false): String = when (id) {
    CheckId.LOCATION_ON -> if (row) str0(Res.string.setup_locon_row) else str0(Res.string.setup_locon_title)
    CheckId.BATTERY_SAVER -> if (row) str0(Res.string.setup_saver_row) else str0(Res.string.setup_saver_title)
    CheckId.LOCATION -> str0(Res.string.setup_loc_title)
    CheckId.PRECISE -> str0(Res.string.setup_precise_title)
    CheckId.NOTIFICATIONS -> str0(Res.string.setup_notif_title)
    CheckId.VIBRATION -> str0(Res.string.setup_vib_title)
    CheckId.VOICE -> str0(Res.string.setup_voice_title)
    CheckId.BATTERY -> str0(Res.string.setup_bat_title)
    CheckId.BRAND -> Txt.s(Res.string.setup_brand_title, phone.brand?.let(::brandName) ?: "")
    CheckId.UNUSED_RESET -> str0(Res.string.setup_unused_title)
}

fun checkIcon(id: CheckId): ImageVector = when (id) {
    CheckId.LOCATION -> Icons.Outlined.LocationOn
    CheckId.PRECISE -> Icons.Outlined.MyLocation
    CheckId.LOCATION_ON -> Icons.Outlined.LocationOff
    CheckId.NOTIFICATIONS -> Icons.Outlined.Notifications
    CheckId.VIBRATION -> Icons.Outlined.Vibration
    CheckId.VOICE -> Icons.Outlined.RecordVoiceOver
    CheckId.BATTERY -> Icons.Outlined.BatteryAlert
    CheckId.BRAND -> Icons.Outlined.PhoneAndroid
    CheckId.BATTERY_SAVER -> Icons.Outlined.BatterySaver
    CheckId.UNUSED_RESET -> Icons.Outlined.History
}

private fun str0(r: org.jetbrains.compose.resources.StringResource) = Txt.s(r)

/**
 * The "why" line of a check, also the explanation in Settings → Phone setup ([row]), where it stands next to ✓, ⚠ or ✗ and
 * reads right in every state: a text that leads to the step under it („ändere bitte diese Einstellung:“) stands only on the
 * step's page while there is something to change; battery saver has its own text for ✓.
 */
fun checkWhy(id: CheckId, phone: PhoneState, row: Boolean = false): String = when (id) {
    CheckId.LOCATION -> str0(Res.string.setup_loc_why)
    CheckId.PRECISE -> str0(Res.string.setup_precise_why)
    CheckId.LOCATION_ON -> str0(Res.string.setup_locon_why)
    CheckId.NOTIFICATIONS -> str0(Res.string.setup_notif_why)
    CheckId.VIBRATION -> if (phone.hasVibrator) str0(Res.string.setup_vib_why) else str0(Res.string.setup_vib_none)
    CheckId.VOICE -> if (phone.voice == VoiceStatus.NO_ENGINE) str0(Res.string.setup_voice_none)
        else str0(Res.string.setup_voice_why)
    CheckId.BATTERY -> str0(if (row || PhoneCheck.isOk(id, phone)) Res.string.setup_bat_row_why else Res.string.setup_bat_why)
    // one short sentence (owner, father's feedback); the page shows the steps under it (BrandSteps)
    CheckId.BRAND -> str0(Res.string.setup_brand_why)
    CheckId.BATTERY_SAVER -> if (PhoneCheck.isOk(id, phone)) str0(Res.string.setup_saver_ok_why) else str0(Res.string.setup_saver_why)
    CheckId.UNUSED_RESET -> str0(if (row || PhoneCheck.isOk(id, phone)) Res.string.setup_unused_row_why else Res.string.setup_unused_why)
}

/** What to do – depends on what Android still allows (dialog or settings path) and on an earlier "no". */
fun checkDo(id: CheckId, phone: PhoneState, denied: Boolean): String = when (id) {
    CheckId.LOCATION -> when {
        phone.locationAskBlocked -> str0(Res.string.setup_loc_blocked)
        denied -> str0(Res.string.setup_loc_denied)
        else -> str0(Res.string.setup_loc_do)
    }
    CheckId.PRECISE -> if (phone.locationAskBlocked) str0(Res.string.setup_loc_blocked) else str0(Res.string.setup_precise_do)
    CheckId.LOCATION_ON -> str0(Res.string.setup_locon_do)
    CheckId.NOTIFICATIONS -> if (phone.notificationAskBlocked || phone.sdk < 33 || phone.channelOff) str0(Res.string.setup_notif_blocked)
        else str0(Res.string.setup_notif_do)
    CheckId.VIBRATION -> str0(Res.string.setup_vib_do)
    CheckId.VOICE -> when (phone.voice) {
        VoiceStatus.MISSING -> str0(Res.string.setup_voice_missing)
        VoiceStatus.NO_ENGINE, VoiceStatus.NO_LANGUAGE -> ""
        else -> str0(Res.string.setup_voice_do)
    }
    CheckId.BATTERY -> str0(Res.string.setup_bat_do)
    // the numbered steps, drawn by BrandSteps
    CheckId.BRAND -> ""
    // its why says what to do
    CheckId.BATTERY_SAVER -> ""
    CheckId.UNUSED_RESET -> str0(Res.string.setup_unused_do)
}

/** The app language's name in itself ("Deutsch", "English") – the voice the step talks about. */
fun voiceLanguageName(): String = java.util.Locale.forLanguageTag(Txt.language()).let { it.getDisplayLanguage(it) }

/**
 * What the voice step adds about the phone's engines ([VoiceSetup.advice]: which engine lacks the voice, Google's speech
 * services, a voice that needs the internet); null = nothing (Samsung S10).
 */
fun voiceAdvice(phone: PhoneState): String? {
    val f = phone.voiceFix
    val engine = f?.default ?: f?.engine ?: ""
    return when (VoiceSetup.advice(phone.voice, f)) {
        VoiceSetup.Advice.NONE, VoiceSetup.Advice.DOWNLOAD -> null
        VoiceSetup.Advice.DOWNLOAD_IN_GOOGLE -> Txt.s(Res.string.setup_voice_in_google, engine, voiceLanguageName())
        VoiceSetup.Advice.DOWNLOAD_OR_GOOGLE -> Txt.s(Res.string.setup_voice_or_google, f?.engine ?: "")
        VoiceSetup.Advice.INSTALL_GOOGLE -> Txt.s(Res.string.setup_voice_install_google, engine, voiceLanguageName())
        VoiceSetup.Advice.NO_LANGUAGE_ANYWHERE -> Txt.s(Res.string.setup_voice_no_language, voiceLanguageName())
        VoiceSetup.Advice.ONLINE_ONLY -> Txt.s(Res.string.setup_voice_online, voiceLanguageName())
    }
}

/** The note under the voice step after a tap on Test; null = none (the sentence played: the question follows). */
fun voiceTestNote(t: VoiceSetup.VoiceTest?): String? = when (t?.outcome) {
    null, VoiceSetup.Outcome.SPOKEN -> null
    VoiceSetup.Outcome.CHECKING -> str0(Res.string.setup_voice_checking)
    VoiceSetup.Outcome.MUTED -> str0(Res.string.setup_voice_test_muted)
    VoiceSetup.Outcome.NO_VOICE -> Txt.s(Res.string.setup_voice_test_none, voiceLanguageName())
    VoiceSetup.Outcome.IN_CALL -> str0(Res.string.setup_voice_test_call)
    VoiceSetup.Outcome.FAILED -> Txt.s(Res.string.setup_voice_test_failed, t.code?.toString() ?: "?")
    VoiceSetup.Outcome.SILENT -> str0(Res.string.setup_voice_test_silent)
}

/**
 * The guide: one step per page (the first start begins with the welcome on the first one) – large icon, "Step 2 of 3", title, why, what to do,
 * one main button and "Later" (docs/design/onboarding-phone-check.md). Full screen, scrolls at large font sizes.
 */
@Composable
fun SetupGuideScreen(guide: SetupGuide?, phone: PhoneState, taken: Map<CheckId, Taken>, cb: SetupCallbacks,
                     voiceTest: VoiceSetup.VoiceTest? = null) {
    // at a large font size on a short screen (older users) the buttons scroll with the text, so neither squeezes the
    // other; a usual phone keeps them at the bottom like at any font – a cut „Weiter“ looked broken (owner)
    val large = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f &&
        androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 640
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 24.dp, vertical = 16.dp)
            .then(if (large) Modifier.verticalScroll(rememberScrollState()) else Modifier)) {
            Column(if (large) Modifier else Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                when {
                    guide == null -> Unit
                    guide.finished -> {
                        val end = guide.end(phone)
                        Page(Icons.Filled.CheckCircle, null,
                            str(if (end == SetupGuide.End.ALL_SET) Res.string.setup_all_set_title else Res.string.setup_some_later_title),
                            str(when (end) {
                                SetupGuide.End.ALL_SET -> Res.string.setup_all_set_text
                                SetupGuide.End.SOME_LATER -> Res.string.setup_some_later_text
                                SetupGuide.End.TOUR_NOT_READY -> Res.string.setup_tour_needs
                            }), null, iconTint = if (end == SetupGuide.End.ALL_SET) OnPathColors.Good else MaterialTheme.colorScheme.primary)
                    }
                    else -> {
                        val id = guide.current!!
                        guide.justDone?.let { DoneLine(checkTitle(it, phone)) }
                        taken[id]?.let { NoteBox(str(if (it == Taken.BY_PHONE) Res.string.setup_taken_phone else Res.string.setup_taken_off)) }
                        val counter = if (guide.shownCount > 1) str(Res.string.setup_step_of, guide.shownNumber, guide.shownCount) else null
                        // put off: the same page says once what that means (owner), then OK goes on
                        if (guide.note == id) Page(checkIcon(id), counter, checkTitle(id, phone), str(Res.string.setup_notif_none), null)
                        else if (guide.firstPage) FirstPage(id, counter, phone, guide)
                        else Page(checkIcon(id), counter, checkTitle(id, phone), checkWhy(id, phone),
                            (if (guide.sampleAsked) str(Res.string.setup_voice_loaded) else checkDo(id, phone, id in guide.denied)).takeIf { it.isNotEmpty() && (id != CheckId.VIBRATION || phone.hasVibrator) })
                        if (id == CheckId.VIBRATION && guide.vibrationPlayed && guide.vibrationAnswer == Felt.NO) {
                            NoteBox(str(Res.string.setup_vib_not_felt))
                        }
                        if (id == CheckId.BRAND) phone.brand?.let { BrandSteps(it) { cb.onMoreHelp(it) } }
                        if (id == CheckId.VOICE) {
                            voiceAdvice(phone)?.let {
                                Text(it, style = OnPathSetupType.body, modifier = Modifier.padding(top = 12.dp))
                            }
                        }
                        if (id == CheckId.VOICE && guide.vibrationPlayed && guide.vibrationAnswer == Felt.NO) {
                            NoteBox(str(Res.string.setup_voice_not_heard))
                        }
                    }
                }
            }
            Buttons(guide, phone, cb, voiceTest)
        }
    }
}

@Composable
private fun Page(icon: ImageVector, counter: String?, title: String, why: String, todo: String?,
                 iconTint: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.primary) {
    Spacer(Modifier.heightIn(min = 24.dp).padding(top = 24.dp))
    Box(Modifier.size(88.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(48.dp))
    }
    Spacer(Modifier.padding(top = 20.dp))
    counter?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    Text(title, style = OnPathSetupType.title, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 4.dp).semantics { heading() })
    Text(why, style = OnPathSetupType.body, modifier = Modifier.padding(top = 12.dp))
    todo?.let {
        Text(it, style = OnPathSetupType.body, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp))
    }
}

/**
 * The first page of the first start (owner, picture B): the welcome and its sentence, then the first missing
 * step in bold with its words – the location says what it is for on the map.
 */
@Composable
private fun FirstPage(id: CheckId, counter: String?, phone: PhoneState, guide: SetupGuide) {
    Page(checkIcon(id), counter, str(Res.string.setup_welcome_title), str(Res.string.setup_welcome_text), null)
    Text(checkTitle(id, phone), style = OnPathSetupType.title, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 28.dp).semantics { heading() })
    Text(if (id == CheckId.LOCATION) str(Res.string.setup_first_loc_why) else checkWhy(id, phone), style = OnPathSetupType.body, modifier = Modifier.padding(top = 12.dp))
    checkDo(id, phone, id in guide.denied).takeIf { it.isNotEmpty() }?.let {
        Text(it, style = OnPathSetupType.body, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp)) }
}

/** The brand page's numbered steps, the line that names can differ, and the website's longer help as a small extra. */
@Composable
private fun BrandSteps(brand: Brand, onMoreHelp: () -> Unit) {
    Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        BrandPage.steps(brand).forEachIndexed { i, step ->
            Row {
                Text("${i + 1}.", style = OnPathSetupType.body, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(end = 8.dp).widthIn(min = 20.dp))
                Text(str(step), style = OnPathSetupType.body)
            }
        }
    }
    Text(str(Res.string.setup_brand_names_differ), style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp))
    TextButton(onClick = onMoreHelp, modifier = Modifier.heightIn(min = 48.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 0.dp)) {
        Text(str(Res.string.setup_more_info), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun DoneLine(what: String) {
    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.CheckCircle, null, tint = OnPathColors.Good, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(what, style = MaterialTheme.typography.bodyMedium, color = OnPathColors.Good)
    }
}

@Composable
private fun NoteBox(text: String, top: androidx.compose.ui.unit.Dp = 12.dp) {
    Surface(shape = OnPathShapes.Small, color = OnPathColors.WarnContainer, modifier = Modifier.fillMaxWidth().padding(top = top)) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = OnPathColors.Ink, modifier = Modifier.padding(12.dp))
    }
}

@Composable
private fun Buttons(guide: SetupGuide?, phone: PhoneState, cb: SetupCallbacks, voiceTest: VoiceSetup.VoiceTest?) {
    val big = Modifier.fillMaxWidth().heightIn(min = 56.dp)
    Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            guide == null -> Unit
            guide.finished -> Button(onClick = cb.onClose, modifier = big) { Text(str(Res.string.setup_close)) }
            guide.note != null -> Button(onClick = cb.onLater, modifier = big) { Text(str(Res.string.common_ok)) }
            else -> when (val id = guide.current!!) {
                CheckId.VIBRATION -> when {
                    !phone.hasVibrator -> Button(onClick = cb.onLater, modifier = big) { Text(str(Res.string.setup_continue)) }
                    guide.vibrationPlayed && guide.vibrationAnswer == Felt.UNKNOWN -> {
                        Text(str(Res.string.setup_vib_question), style = OnPathSetupType.body, fontWeight = FontWeight.SemiBold)
                        Button(onClick = { cb.onVibrationAnswer(Felt.YES) }, modifier = big) { Text(str(Res.string.setup_vib_yes)) }
                        OutlinedButton(onClick = { cb.onVibrationAnswer(Felt.NO) }, modifier = big) { Text(str(Res.string.setup_vib_no)) }
                    }
                    guide.vibrationAnswer == Felt.NO -> {
                        Button(onClick = cb.onTestVibration, modifier = big) { Text(str(Res.string.setup_vib_test)) }
                        OutlinedButton(onClick = cb.onSoundSettings, modifier = big) { Text(str(Res.string.setup_vib_sound_settings)) }
                        TextButton(onClick = cb.onLater, modifier = big) { Text(str(Res.string.setup_later)) }
                    }
                    else -> {
                        Button(onClick = cb.onTestVibration, modifier = big) { Text(str(Res.string.setup_vib_test)) }
                        TextButton(onClick = cb.onLater, modifier = big) { Text(str(Res.string.setup_later)) }
                    }
                }
                CheckId.VOICE -> {
                    // one filled button; the ways out of a missing voice (Google's speech services, the speech settings)
                    // as outlined / text buttons
                    val google = VoiceSetup.offerGoogle(VoiceSetup.advice(phone.voice, phone.voiceFix), phone.voiceFix)
                    // what the last tap on Test did, right above the buttons (never scrolled away: no silent test)
                    voiceTestNote(voiceTest)?.let {
                        if (voiceTest?.outcome == VoiceSetup.Outcome.CHECKING) Text(it, style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        else NoteBox(it, top = 0.dp)
                    }
                    when {
                        phone.voice == VoiceStatus.NO_ENGINE ->
                            Button(onClick = cb.onLater, modifier = big) { Text(str(Res.string.setup_continue)) }
                        phone.voice == VoiceStatus.MISSING -> {
                            Button(onClick = cb.onLoadVoice, modifier = big) { Text(str(Res.string.setup_voice_load)) }
                            OutlinedButton(onClick = cb.onTestVoice, modifier = big) { Text(str(Res.string.setup_vib_test)) }
                            if (google) TextButton(onClick = cb.onGoogleSpeech, modifier = big) { Text(str(Res.string.setup_voice_google)) }
                            TextButton(onClick = cb.onLater, modifier = big) { Text(str(Res.string.setup_later)) }
                        }
                        phone.voice == VoiceStatus.NO_LANGUAGE -> {
                            if (google) {
                                Button(onClick = cb.onGoogleSpeech, modifier = big) { Text(str(Res.string.setup_voice_google)) }
                                OutlinedButton(onClick = cb.onTestVoice, modifier = big) { Text(str(Res.string.setup_vib_test)) }
                                TextButton(onClick = cb.onTtsSettings, modifier = big) { Text(str(Res.string.setup_voice_tts_settings)) }
                            } else {
                                Button(onClick = cb.onTtsSettings, modifier = big) { Text(str(Res.string.setup_voice_tts_settings)) }
                                OutlinedButton(onClick = cb.onTestVoice, modifier = big) { Text(str(Res.string.setup_vib_test)) }
                            }
                            TextButton(onClick = cb.onLater, modifier = big) { Text(str(Res.string.setup_later)) }
                        }
                        guide.vibrationPlayed && guide.vibrationAnswer == Felt.UNKNOWN -> {
                            Text(str(Res.string.setup_voice_question), style = OnPathSetupType.body, fontWeight = FontWeight.SemiBold)
                            Button(onClick = { cb.onVibrationAnswer(Felt.YES) }, modifier = big) { Text(str(Res.string.setup_voice_yes)) }
                            OutlinedButton(onClick = { cb.onVibrationAnswer(Felt.NO) }, modifier = big) { Text(str(Res.string.setup_vib_no)) }
                        }
                        else -> {
                            Button(onClick = cb.onTestVoice, modifier = big) { Text(str(Res.string.setup_vib_test)) }
                            if (phone.voice == VoiceStatus.ONLINE) {
                                OutlinedButton(onClick = cb.onLoadVoice, modifier = big) { Text(str(Res.string.setup_voice_load)) }
                                if (google) TextButton(onClick = cb.onGoogleSpeech, modifier = big) { Text(str(Res.string.setup_voice_google)) }
                            }
                            if (voiceTest?.outcome == VoiceSetup.Outcome.FAILED || voiceTest?.outcome == VoiceSetup.Outcome.SILENT)
                                TextButton(onClick = cb.onTtsSettings, modifier = big) { Text(str(Res.string.setup_voice_tts_settings)) }
                            TextButton(onClick = cb.onLater, modifier = big) { Text(str(Res.string.setup_later)) }
                        }
                    }
                }
                CheckId.BRAND -> {
                    Button(onClick = cb.onBrandPage, modifier = big) { Text(str(Res.string.setup_brand_open)) }
                    OutlinedButton(onClick = cb.onBrandDone, modifier = big) { Text(str(Res.string.setup_brand_done)) }
                    TextButton(onClick = cb.onLater, modifier = big) { Text(str(Res.string.setup_later)) }
                }
                else -> {
                    val again = id in guide.denied && !phone.locationAskBlocked && (id == CheckId.LOCATION || id == CheckId.PRECISE)
                    Button(onClick = { cb.onContinue(id) }, modifier = big) {
                        Text(str(if (again) Res.string.setup_try_again else Res.string.setup_continue))
                    }
                    TextButton(onClick = cb.onLater, modifier = big) { Text(str(Res.string.setup_later)) }
                }
            }
        }
    }
}
