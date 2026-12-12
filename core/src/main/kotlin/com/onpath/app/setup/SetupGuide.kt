package com.onpath.app.setup

/**
 * The step-by-step guide (docs/design/onboarding-phone-check.md §4.2) as a pure state: which step is shown, what the
 * user put off or said no to, how it ends. The UI (ui/setup/SetupGuideScreen) only draws it; Android's answers come
 * back through [refresh] with a freshly read [PhoneState].
 */
data class SetupGuide(
    val purpose: Purpose,
    val steps: List<CheckId>,
    val index: Int = 0,
    /** Put off with "Later". */
    val later: Set<CheckId> = emptySet(),
    /** The system dialog came back with a no (the step then explains and offers "Try again"). */
    val denied: Set<CheckId> = emptySet(),
    /** The step that was just finished – the next one shows "✓ …" above it. */
    val justDone: CheckId? = null,
    /** The step's test (vibration, or the voice's test sentence): played, and the user's answer. */
    val vibrationPlayed: Boolean = false,
    val vibrationAnswer: Felt = Felt.UNKNOWN,
    /** Put off: its page says once what that means, with one OK ([putOff]); null = none. */
    val note: CheckId? = null,
    /** The first start's voice page said its sentence by itself ([sampleDue]). */
    val sampleSaid: Boolean = false,
) {
    val current: CheckId? get() = steps.getOrNull(index)
    val finished: Boolean get() = index >= steps.size

    fun next(done: CheckId? = current): SetupGuide = copy(index = index + 1, justDone = done, vibrationPlayed = false,
        vibrationAnswer = Felt.UNKNOWN, note = null)

    /** "Later": go on without it – the notifications before a tour say one sentence first ([note], Chriss 2026-11-29). */
    fun putOff(): SetupGuide = current?.let {
        if (purpose == Purpose.BEFORE_TOUR && it == CheckId.NOTIFICATIONS && note == null) copy(later = later + it, note = it)
        else copy(later = later + it).next(done = null)
    } ?: this

    fun denied(id: CheckId): SetupGuide = copy(denied = denied + id)

    /** The test played: the page asks – also again after an earlier „Nein“ (louder, tested once more). */
    fun vibrationPlayed(): SetupGuide = copy(vibrationPlayed = true, vibrationAnswer = Felt.UNKNOWN)
    fun vibrationAnswer(f: Felt): SetupGuide = copy(vibrationAnswer = f)

    /**
     * The first start's voice page (Chriss 2026-12-12): the voice just came onto the phone – the app says the sample sentence
     * by itself, once, and the page asks whether it was heard.
     */
    fun sampleDue(s: PhoneState): Boolean = purpose == Purpose.FIRST_SETUP && current == CheckId.VOICE && s.voice == VoiceStatus.READY &&
        !sampleSaid && !vibrationPlayed
    fun sampleSaid(): SetupGuide = copy(sampleSaid = true)
    /** It was said: the page asks „Hast du den Satz gehört?“. */
    val sampleAsked: Boolean get() = sampleSaid && vibrationPlayed && vibrationAnswer == Felt.UNKNOWN

    /** Fine now – the first start's voice page only once the sentence was heard, too (Chriss 2026-12-12). */
    private fun done(id: CheckId, s: PhoneState): Boolean = PhoneCheck.guideOk(purpose, id, s) &&
        (purpose != Purpose.FIRST_SETUP || id != CheckId.VOICE || vibrationAnswer == Felt.YES)

    /**
     * Coming back from a system dialog or the phone's settings: steps that are fine now are skipped (the current one
     * counts as done), so the user never taps "Done" for something Android already shows us.
     */
    fun refresh(s: PhoneState, vibrationOn: Boolean = true, voiceOn: Boolean = false): SetupGuide {
        var g = this
        while (true) {
            val id = g.current ?: return g.joined(s, voiceOn) // a slow voice check: its page comes after the location, too
            // fine now, or no longer relevant (precise without any location: the location step asks for both)
            val ok = g.done(id, s)
            if (ok || !PhoneCheck.applies(id, s, vibrationOn, voiceOn)) g = g.next(done = id.takeIf { ok }).joined(s, voiceOn)
            else return g
        }
    }

    /**
     * The first start (Chriss 2026-11-30: no welcome page, the first missing step is the first page) opens before the quiet
     * voice check has answered. A missing voice joins when the user goes on from a page – „Schritt 1 von N“ never changes
     * while its page stands.
     */
    fun joined(s: PhoneState, voiceOn: Boolean): SetupGuide =
        if (purpose != Purpose.FIRST_SETUP || CheckId.VOICE in steps || !PhoneCheck.applies(CheckId.VOICE, s, voiceOn = voiceOn) ||
            PhoneCheck.guideOk(purpose, CheckId.VOICE, s)) this
        else copy(steps = steps + CheckId.VOICE)

    /** The very first page of the first start: it carries the welcome. */
    val firstPage: Boolean get() = purpose == Purpose.FIRST_SETUP && index == 0

    enum class End { ALL_SET, SOME_LATER, TOUR_NOT_READY }

    fun end(s: PhoneState): End = when {
        purpose == Purpose.BEFORE_TOUR && !PhoneCheck.tourReady(s) -> End.TOUR_NOT_READY
        later.isNotEmpty() || steps.any { !PhoneCheck.guideOk(purpose, it, s) } -> End.SOME_LATER
        else -> End.ALL_SET
    }

    /** "Step 2 of 3" – counted over the steps the guide started with. */
    val stepNumber: Int get() = (index + 1).coerceAtMost(steps.size)

    /**
     * „Schritt 1 von 2“ as the user sees it: location and precise location after it are ONE ask of Android (the precise
     * page comes only when „ungefähr“ was chosen), so they count as one step – the first start reads as one step
     * (shorter setup, owner 2026-11-27). [shownCount] ≤ 1: no counter.
     */
    private val preciseFollowsLocation: Boolean get() =
        steps.indexOf(CheckId.LOCATION).let { l -> l >= 0 && steps.indexOf(CheckId.PRECISE) == l + 1 }
    val shownCount: Int get() = steps.size - if (preciseFollowsLocation) 1 else 0
    val shownNumber: Int get() =
        (stepNumber - if (preciseFollowsLocation && index >= steps.indexOf(CheckId.PRECISE)) 1 else 0).coerceIn(1, maxOf(1, shownCount))

    companion object {
        /** A guide for [purpose], or null when nothing is missing. */
        fun of(purpose: Purpose, s: PhoneState, vibrationOn: Boolean = true, snoozed: Set<CheckId> = emptySet(),
               voiceOn: Boolean = false): SetupGuide? =
            PhoneCheck.steps(purpose, s, vibrationOn, snoozed, voiceOn).takeIf { it.isNotEmpty() }?.let { SetupGuide(purpose, it) }

        /** One step only (Settings → Phone setup → a row's "Set up"). */
        fun single(id: CheckId): SetupGuide = SetupGuide(Purpose.SETTINGS, listOf(id))
    }
}
