package com.onpath.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.onpath.app.data.AppSettings
import com.onpath.app.data.Prefs
import com.onpath.app.debug.Problems

/**
 * Phone setup (docs/design/onboarding-phone-check.md) – out of AppViewModel (review Arch 3, owner 2026-11-01), the same
 * code: the phone as MainActivity reads it, the step-by-step guide and its answers. The ViewModel owns it
 * (created where these members were declared) and forwards every member, so the UI and the emulator tests are
 * unchanged. [settingsNow] = the current settings (vibration / voice in use).
 */
class PhoneSetupState(private val prefs: Prefs, private val settingsNow: () -> AppSettings) {
    private val settings: AppSettings get() = settingsNow()

    /** The phone as last read by MainActivity (every return to the app, every system answer). */
    var phone by mutableStateOf(com.onpath.app.setup.PhoneState(sdk = android.os.Build.VERSION.SDK_INT))
        private set
    /** Android's unused-app reset for OnPath (read off the main thread at start). */
    var unusedReset = com.onpath.app.setup.ResetStatus.UNKNOWN
    /** What the phone or the user removed since the last use (the guide and Settings say so calmly). */
    var phoneTaken by mutableStateOf<Map<com.onpath.app.setup.CheckId, com.onpath.app.setup.Taken>>(emptyMap())
    /** The open step-by-step guide; null = none. */
    var setupGuide by mutableStateOf<com.onpath.app.setup.SetupGuide?>(null)
        private set
    private var setupThen: (() -> Unit)? = null
    val setupOpen: Boolean get() = setupGuide != null

    /** Navigation vibrations in use: the vibration step applies only then. */
    val vibrationUsed: Boolean get() = settings.junctionGuide == com.onpath.app.data.JunctionGuide.VIBRATION ||
        (settings.offRouteWarning && settings.offRouteVibrate)

    fun updatePhone(s: com.onpath.app.setup.PhoneState) {
        phone = s
        val before = setupGuide?.index
        setupGuide = setupGuide?.refresh(s, vibrationUsed, voiceUsed)
        if (setupGuide?.index != before) firstStartSeen()
        finishSetupIfDone()
    }

    /**
     * Opens the guide for [purpose] with what is missing; nothing missing → [then] runs at once. Before a tour and for
     * the locate button [then] runs when the guide ends and what it needs is there.
     */
    fun openSetup(purpose: com.onpath.app.setup.Purpose, then: (() -> Unit)? = null) {
        val quiet = com.onpath.app.setup.PhoneCheck.quietBeforeTour(prefs.snoozed(System.currentTimeMillis()), answeredOnce())
        val g = com.onpath.app.setup.SetupGuide.of(purpose, phone, vibrationUsed, quiet, voiceUsed)
            ?.refresh(phone, vibrationUsed, voiceUsed)
        if (g == null || g.finished && then != null && setupReady(purpose)) { then?.invoke(); return }
        Problems.trace("setup", "Phone setup guide ($purpose): ${g.steps.joinToString()}")
        setupThen = then
        setupGuide = g; voiceTest = null
    }

    /** The once-only steps the user already answered ([com.onpath.app.setup.PhoneCheck.ONCE_BEFORE_TOUR]). */
    private fun answeredOnce(): Set<com.onpath.app.setup.CheckId> =
        setOfNotNull(com.onpath.app.setup.CheckId.BRAND.takeIf { prefs.brandAnswered },
            // asked by Android's own dialog (also by an older version) or put off: once is once (Chriss 2026-11-29)
            com.onpath.app.setup.CheckId.NOTIFICATIONS.takeIf { prefs.notificationsAnswered || prefs.asks("notifications") > 0 })

    /** A once-only step answered with „Erledigt“ or „Später“, in any guide: never again before a tour. */
    private fun answered(id: com.onpath.app.setup.CheckId?) {
        if (id == com.onpath.app.setup.CheckId.BRAND && !prefs.brandAnswered) {
            prefs.brandAnswered = true
            Problems.trace("setup", "Brand page answered – not asked before tours any more")
        }
        if (id == com.onpath.app.setup.CheckId.NOTIFICATIONS && !prefs.notificationsAnswered) {
            prefs.notificationsAnswered = true
            Problems.trace("setup", "Notifications put off – not asked before tours any more")
        }
    }

    /** Settings → Phone setup → a row: that one step. */
    fun openSetupStep(id: com.onpath.app.setup.CheckId) {
        setupThen = null
        setupGuide = com.onpath.app.setup.SetupGuide.single(id); voiceTest = null
    }

    /**
     * The first start (Chriss 2026-11-30): the first missing step is the first page, no welcome page before it; with the
     * location allowed already nothing comes. Asked once ([com.onpath.app.data.Prefs.setupWelcomeSeen]), from the first answer on.
     */
    fun firstStart() {
        if (prefs.setupWelcomeSeen || setupGuide != null) return
        if (phone.location != com.onpath.app.setup.LocationGrant.NONE) prefs.setupWelcomeSeen = true
        else openSetup(com.onpath.app.setup.Purpose.FIRST_SETUP)
    }

    private fun firstStartSeen() {
        if (setupGuide?.purpose == com.onpath.app.setup.Purpose.FIRST_SETUP && !prefs.setupWelcomeSeen) prefs.setupWelcomeSeen = true
    }

    /** "Later": before a tour a recommended step stays quiet for a week. */
    fun setupLater() {
        val g = setupGuide ?: return
        val id = g.current
        if (id != null && g.purpose == com.onpath.app.setup.Purpose.BEFORE_TOUR &&
            com.onpath.app.setup.PhoneCheck.need(id) != com.onpath.app.setup.Need.REQUIRED) prefs.snooze(id, System.currentTimeMillis())
        answered(id)
        setupGuide = g.putOff().joined(phone, voiceUsed).refresh(phone, vibrationUsed, voiceUsed); voiceTest = null
        firstStartSeen()
        finishSetupIfDone()
    }

    /** The system dialog for [id] came back without it. */
    fun setupDenied(id: com.onpath.app.setup.CheckId) {
        val g = setupGuide ?: return
        if (g.current == id && !com.onpath.app.setup.PhoneCheck.isOk(id, phone)) { setupGuide = g.denied(id); firstStartSeen() }
    }

    fun setupVibrationPlayed() { setupGuide = setupGuide?.vibrationPlayed() }

    fun setupVibrationAnswer(f: com.onpath.app.setup.Felt) {
        if (setupGuide?.current == com.onpath.app.setup.CheckId.VOICE) {
            prefs.voiceHeard = f
            Problems.trace("setup", "Voice test: heard = $f")
            setupGuide = setupGuide?.vibrationAnswer(f)
            updatePhone(phone.copy(voiceHeard = f))
            return
        }
        prefs.vibrationFelt = f
        Problems.trace("setup", "Vibration test: felt = $f")
        setupGuide = setupGuide?.vibrationAnswer(f)
        updatePhone(phone.copy(vibrationFelt = f))
    }

    /** Spoken directions switched on for bike or hike: the voice step applies only then. */
    val voiceUsed: Boolean get() = settings.junctionGuide == com.onpath.app.data.JunctionGuide.VOICE

    /** The voice test found the phone's speech output in this [status] (recording/Speaker), [fix] = which engine lacks what. */
    fun setupVoiceStatus(status: com.onpath.app.setup.VoiceStatus, fix: com.onpath.app.setup.VoiceSetup.Fix? = phone.voiceFix) {
        prefs.voiceStatus = status
        prefs.voiceFix = fix
        Problems.trace("setup", "Voice test: speech output $status${fix?.let { " (${it.enginePkg})" } ?: ""}")
        updatePhone(phone.copy(voice = status, voiceFix = fix))
    }

    /** The first start's voice came onto the phone: true once – the caller says the sample sentence (Chriss 2026-12-12). */
    fun voiceSampleDue(): Boolean {
        val g = setupGuide ?: return false
        // a tap on Test that waits for the voice says the sentence itself
        if (!g.sampleDue(phone) || voiceTest?.outcome == com.onpath.app.setup.VoiceSetup.Outcome.CHECKING) return false
        setupGuide = g.sampleSaid()
        Problems.trace("setup", "First start: the voice is there, the sample sentence is said")
        return true
    }

    /** What the last tap on the voice step's Test did (shown under the step: never a silent test); null = not tapped. */
    var voiceTest by mutableStateOf<com.onpath.app.setup.VoiceSetup.VoiceTest?>(null)
        private set

    fun setupVoiceTest(t: com.onpath.app.setup.VoiceSetup.VoiceTest?) {
        voiceTest = t
        if (t != null && t.outcome != com.onpath.app.setup.VoiceSetup.Outcome.CHECKING) Problems.trace("setup", "Voice test: ${t.outcome}${t.code?.let { " ($it)" } ?: ""}")
        if (t?.played == true) setupVibrationPlayed()
    }

    fun setupBrandDone() {
        answered(com.onpath.app.setup.CheckId.BRAND)
        prefs.brandStepsDone = true
        updatePhone(phone.copy(brandDone = true))
    }

    /** Closes the guide (Back, Close). */
    fun closeSetup() {
        firstStartSeen()
        setupGuide = null; voiceTest = null
        setupThen = null
    }

    private fun setupReady(purpose: com.onpath.app.setup.Purpose) = when (purpose) {
        com.onpath.app.setup.Purpose.BEFORE_TOUR -> com.onpath.app.setup.PhoneCheck.tourReady(phone)
        com.onpath.app.setup.Purpose.LOCATE -> com.onpath.app.setup.PhoneCheck.isOk(com.onpath.app.setup.CheckId.LOCATION, phone)
        else -> true
    }

    /** At its end a guide for a tour / the locate button closes by itself and goes on; the others show their end page. */
    private fun finishSetupIfDone() {
        val g = setupGuide ?: return
        if (!g.finished) return
        val goOn = g.purpose == com.onpath.app.setup.Purpose.BEFORE_TOUR || g.purpose == com.onpath.app.setup.Purpose.LOCATE
        val single = g.purpose == com.onpath.app.setup.Purpose.SETTINGS && g.steps.size == 1
        if (goOn && setupReady(g.purpose) || single) {
            val then = setupThen
            setupGuide = null; setupThen = null
            then?.invoke()
        }
    }
}
