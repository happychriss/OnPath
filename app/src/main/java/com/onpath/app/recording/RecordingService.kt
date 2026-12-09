package com.onpath.app.recording

import com.onpath.strings.*

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.onpath.app.MainActivity
import com.onpath.app.R
import com.onpath.app.data.Format
import com.onpath.app.data.Geo
import com.onpath.app.data.Prefs
import com.onpath.app.data.TourDb
import com.onpath.app.data.TourKind
import com.onpath.app.gpx.TrackPoint
import com.onpath.app.data.DataFiles
import com.onpath.app.debug.Problems
import com.onpath.app.navigation.NavKind
import com.onpath.app.navigation.NavPrompt
import com.onpath.app.navigation.NavSession
import com.onpath.app.navigation.FollowStore
import com.onpath.app.navigation.NavState
import com.onpath.app.navigation.NavText
import com.onpath.app.navigation.Navigator
import com.onpath.app.navigation.offRoute
import com.onpath.app.navigation.OffRouteDetector
import com.onpath.app.navigation.Rerouter
import com.onpath.app.routing.EngineProvider
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.RouteCancel
import com.onpath.app.routing.RoutingEngine
import com.onpath.app.routing.StraightLineEngine
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import com.onpath.app.routing.JunctionCue
import com.onpath.app.navigation.JunctionCues
import org.json.JSONObject
import android.location.altitude.AltitudeConverter
import com.onpath.app.time.RouteTimes
import android.content.BroadcastReceiver
import com.onpath.app.time.TourTimesStore
import com.onpath.app.data.RoutingTiles
import com.onpath.app.setup.LocationSaverMode
import kotlinx.coroutines.CancellationException
import java.io.FileNotFoundException
import com.onpath.app.backup.Backups
import com.onpath.app.time.TourTimes
import com.onpath.app.data.JunctionGuide
import com.onpath.app.navigation.VoiceGuide
import com.onpath.app.data.LastActivity
import com.onpath.app.routing.Activity
import com.onpath.app.time.TripTime
import com.onpath.app.time.TripPace
import com.onpath.app.rides.TourDbRides
import com.onpath.app.routing.ArrivalGate
import com.onpath.app.navigation.SpeedWindow
import com.onpath.app.rides.TourStats
import com.onpath.app.time.PauseReason
import com.onpath.app.navigation.NavNotification
import android.content.IntentFilter
import com.onpath.app.cells.CellTriggers
import com.onpath.app.time.TimeEstimate
import com.onpath.app.cells.AppCells
import com.onpath.app.time.EstimateState
import com.onpath.app.rides.RideApply
import com.onpath.app.data.AppSettings
import com.onpath.app.navigation.Phrase
import com.onpath.app.time.Factors
import com.onpath.app.navigation.OffRouteSteps
import com.onpath.app.data.TerrainHeights
import com.onpath.app.navigation.JogRule
import com.onpath.app.navigation.VoiceText
import com.onpath.app.data.AppRouting

/**
 * The fixes a tour records and navigates on: GPS only (owner, robust first – a clean track, and no "off route" from a
 * ±100 m Wi-Fi fix). Network and fused fixes – the app's provisional indoor position included – never become a point.
 * Pure.
 */
internal fun tracksFix(provider: String?): Boolean = provider == LocationManager.GPS_PROVIDER

/**
 * Foreground service that records the track. Every accepted point goes straight into
 * SQLite, so nothing is lost if the process dies (R-07). Also owns navigation: off-route detection and the
 * re-routing question ([Navigator]), so it works with the screen off and the phone in the pocket (F-NAV-04).
 * Routing runs on its own single thread; a newer request cancels the older one. Never blocks recording.
 */
class RecordingService : Service() {

    /**
     * Main-thread work of the tour. An uncaught exception here used to kill the process and START_STICKY brought the
     * service back mid-tour (field 2026-11-01: "Los geht's" 3–4×): it is reported, the tour goes on. Recreated for a
     * tour started on an instance whose previous tour just ended ([finish] cancels it).
     */
    private var scope = newScope()

    private fun newScope() = CoroutineScope(SupervisorJob() + Dispatchers.Main + CoroutineExceptionHandler { _, e ->
        Problems.error("recording", "Unexpected error in the recording service; the tour goes on", e)
    })
    private lateinit var db: TourDb
    private lateinit var tracker: LocationTracker
    private var wakeLock: PowerManager.WakeLock? = null

    private var tourId = -1L
    /**
     * This tour's track, totals and per-tour memories ([TourRun]): a new one at every tour start, so nothing of the
     * tour before carries over when Android hands the next start to this instance. The properties below only
     * forward to it.
     */
    private var tourRun = TourRun()
    private var seq: Int
        get() = tourRun.seq
        set(v) { tourRun.seq = v }
    private var seg: Int
        get() = tourRun.seg
        set(v) { tourRun.seg = v }
    @set:JvmName("putPaused") // setPaused() is the service's pause action
    private var paused: Boolean
        get() = tourRun.paused
        set(v) { tourRun.paused = v }
    private var pausedSinceMs: Long?
        get() = tourRun.pausedSinceMs
        set(v) { tourRun.pausedSinceMs = v }
    private var distance: Double
        get() = tourRun.distance
        set(v) { tourRun.distance = v }
    private var ascent: Double
        get() = tourRun.ascent
        set(v) { tourRun.ascent = v }
    private var descent: Double
        get() = tourRun.descent
        set(v) { tourRun.descent = v }
    private var elapsedS: Long
        get() = tourRun.elapsedS
        set(v) { tourRun.elapsedS = v }
    private var tickRestMs: Long
        get() = tourRun.tickRestMs
        set(v) { tourRun.tickRestMs = v }
    private var last: TrackPoint?
        get() = tourRun.last
        set(v) { tourRun.last = v }
    private var lastGoodFixElapsed: Long
        get() = tourRun.lastGoodFixElapsed
        set(v) { tourRun.lastGoodFixElapsed = v }
    private var trackSeg: Int
        get() = tourRun.trackSeg
        set(v) { tourRun.trackSeg = v }
    private var saveFailed: Boolean
        get() = tourRun.saveFailed
        set(v) { tourRun.saveFailed = v }
    private var firstFixElapsed: Long
        get() = tourRun.firstFixElapsed
        set(v) { tourRun.firstFixElapsed = v }
    private var lastFixDemo: Boolean
        get() = tourRun.lastFixDemo
        set(v) { tourRun.lastFixDemo = v }
    private var saverWarned: Boolean
        get() = tourRun.saverWarned
        set(v) { tourRun.saverWarned = v }
    private var arrived: Boolean
        get() = tourRun.arrived
        set(v) { tourRun.arrived = v }
    private var arrivedToken: Long?
        get() = tourRun.arrivedToken
        set(v) { tourRun.arrivedToken = v }
    private var lineLength: Pair<Int, Double>?
        get() = tourRun.lineLength
        set(v) { tourRun.lineLength = v }
    private var junctionsTracedVersion: Int
        get() = tourRun.junctionsTracedVersion
        set(v) { tourRun.junctionsTracedVersion = v }
    private var t5LastAt: GeoPoint?
        get() = tourRun.t5LastAt
        set(v) { tourRun.t5LastAt = v }
    private var estimatePaused: PauseReason?
        get() = tourRun.estimatePaused
        set(v) { tourRun.estimatePaused = v }
    private var navigating: Boolean
        get() = tourRun.navigating
        set(v) { tourRun.navigating = v }
    private var navigatingApplied: Boolean
        get() = tourRun.navigatingApplied
        set(v) { tourRun.navigatingApplied = v }
    private var offRouteShown: Boolean
        get() = tourRun.offRouteShown
        set(v) { tourRun.offRouteShown = v }
    private var tracedStep: String?
        get() = tourRun.tracedStep
        set(v) { tourRun.tracedStep = v }
    private val track: GrowingTrack get() = tourRun.track
    private val climb: AscentCounter get() = tourRun.climb
    private val gapWatch: PointFilter.GapWatch get() = tourRun.gapWatch
    private val moveWatch: MoveWatch get() = tourRun.moveWatch
    private val pauseWatch: PauseWatch get() = tourRun.pauseWatch
    private val arrivalGate: ArrivalGate get() = tourRun.arrivalGate
    private val junctions: JunctionCues get() = tourRun.junctions
    private val junctionSpeeds: SpeedWindow get() = tourRun.junctionSpeeds
    private val stopQuiet: StopQuiet get() = tourRun.stopQuiet
    private var terrain: TerrainHeights? = null

    private var follow: Pair<String, List<GeoPoint>>? = null
    /** Navigation session + off-route flow; null for free recording. */
    private var navigator: Navigator? = null
    /** Spoken directions (docs/design/voice-guidance.md): what to say ([voice]), the phone's speech output ([speaker]). */
    private val voice = VoiceGuide()
    /** The voice memory last written to [TRIP_FILE] (written again when it changes). */
    private var voiceSaved: VoiceGuide.Memory? = null
    private var speaker: Speaker? = null
    /** The last GPS fix for the voice: its age, place, heading, and the off-route numbers ([VoiceFix]). */
    private val voiceFix = VoiceFix()
    /** `nav-session.json` + `follow.json`: every write of the service goes through it ([FollowStore]). */
    private val followStore by lazy { FollowStore(filesDir) }
    private val routeExec = Executors.newSingleThreadExecutor()
    private val routeDispatcher = routeExec.asCoroutineDispatcher()
    private var engine: RoutingEngine? = null
    private var rerouteJob: Job? = null
    private var rerouteCancel: RouteCancel? = null
    /** What the off-route notification shows now (null = none), to update it only on changes. */
    private var alertKey: String? = null
    private var alertPosted = 0L
    /** Off-route settings, re-read when the app sends ACTION_SETTINGS / ACTION_FOLLOW_CHANGED. */
    private var settings: AppSettings? = null

    /** The app is in Plan during the tour: silent ([ModeQuiet]). */
    private fun planQuiet(): Boolean = tourId >= 0 && stopQuiet.quiet

    /** Guidance on in Navigate only; re-applied every second. */
    private fun applyNavigating() {
        val now = navigating
        if (now == navigatingApplied) return
        navigatingApplied = now
        if (now) voice.dropWaiting() // nothing from the time in Plan is said late (owner 2026-11-03)
        updateAlert()
        Problems.trace("navigation", if (now) "Guidance on (Navigate, or walked off from Navigation Stopp)" else
            "Navigation Stopp: quiet – no voice, no junction vibration, no off-route question")
        navigator?.let { handle(it.setNavigating(now)) }
    }
    private var lastNotify = 0L
    /** Moving time, breaks and pace learning of this tour (persisted in [TRIP_FILE], survives a restart). */
    private var trip = TripPace()
    /** Activity of the recording (the navigated session's activity wins for the time model). */
    private val recorded = RecordedActivity()
    private var tripSaved = 0L
    /** This tour carries the "Demo · " name (Developer tools → Demo fed it simulated fixes). */
    private var demoMarked = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        db = TourDb.get(this)
        tracker = LocationTracker(this, 1000L, useNetwork = false) // the track is GPS only; no network fixes (battery)
        createChannels(this)
        routeChannelOk = Build.VERSION.SDK_INT < 26 || try {
            nm().getNotificationChannel(TourChannels.NAVIGATION) != null
        } catch (e: Exception) { Problems.warn("recording", "Navigation notification channel not readable; tour uses the recording channel", e); false }
        if (!routeChannelOk) Problems.warn("recording", "Navigation notification channel missing; the route notification stays off the lock screen")
    }

    /**
     * Review M3: an exception in an action (Navigator answers, a bad session file) killed the process – and with a sticky
     * restart the tour. Reported; a running tour stays in the foreground and goes on.
     */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = try {
        startCommand(intent, startId)
    } catch (e: Exception) {
        Problems.error("recording", "Recording service action ${intent?.action ?: "restart"} failed; the tour goes on", e)
        if (tourId >= 0) { goForeground(); START_STICKY } else { stopSelf(startId); START_NOT_STICKY }
    }

    private fun startCommand(intent: Intent?, startId: Int): Int {
        val control = intent?.action in setOf(ACTION_PAUSE, ACTION_RESUME, ACTION_STOP, ACTION_FOLLOW_CHANGED, ACTION_NAVIGATING,
            ACTION_SETTINGS, ACTION_TAKE_ROUTE, ACTION_TAKE_VIA, ACTION_KEEP_ROUTE, ACTION_CHECK_NOW, ACTION_PROPOSE_SWITCH,
            ACTION_LEAD_THERE, ACTION_JUST_RECORD, ACTION_CANCEL_LEAD, ACTION_LEAD_FAILED_OK, ACTION_JOIN_HERE, ACTION_SAY,
            ACTION_ACTIVITY_CHANGED)
        // (a SAY sent just before End reaches a service that finish() now keeps for a newer start: it must stop too)
        if (control && tourId < 0) { stopSelf(startId); return START_NOT_STICKY } // nothing is recording
        when (intent?.action) {
            ACTION_PAUSE -> { setPaused(true); return START_STICKY }
            ACTION_RESUME -> { setPaused(false); return START_STICKY }
            ACTION_STOP -> { finish(startId); return START_NOT_STICKY }
            ACTION_NAVIGATING -> {
                // Plan mode: no new questions; a pending one stays (owner: nothing disappears by itself)
                navigating = intent.getBooleanExtra(EXTRA_ON, true)
                stopQuiet.set(stopped = !navigating)
                planWalk.reset(); if (navigating) nm().cancel(WalkReminders.PLAN_WALK_ID) // Plan entered again / back: a new anchor
                navigatingApplied = navigating
                // back in Navigate: sentences that waited are dropped – the state is checked afresh (owner 2026-11-03)
                if (navigating) voice.dropWaiting()
                navigator?.let { handle(it.setNavigating(navigatingApplied)) } ?: run { updateAlert(); publish() }
                publish(force = true) // the notification says at once whether the guidance is on (RecNotifText)
                return START_STICKY
            }
            ACTION_FOLLOW_CHANGED -> {
                settings = null
                loadFollow()
                if (intent.getBooleanExtra(EXTRA_CHECK_NOW, false)) navigator?.checkNow()
                publish(); return START_STICKY
            }
            ACTION_CHECK_NOW -> { navigator?.checkNow(); return START_STICKY }
            ACTION_SAY -> {
                // an app event (arrival, nothing ahead after an edit): said at once when spoken directions are on
                val phrase = when (intent.getStringExtra(EXTRA_SAY)) {
                    SAY_ARRIVED -> Phrase.Arrived
                    SAY_NO_DESTINATION -> Phrase.NoDestination
                    else -> null
                }
                // Plan is silent (owner 2026-11-03): "kein Ziel mehr" after an edit in Plan is not said
                if (phrase != null && GuidanceGate.appEventVoice(hasPhrase = true, voiceOn(), planQuiet())) {
                    voice.event(phrase, SystemClock.elapsedRealtime())?.let { say(it) }
                    saveVoice()
                }
                return START_STICKY
            }
            ACTION_ACTIVITY_CHANGED -> {
                // the activity was switched in the app without a followed route (check sheet, free recording): the end's
                // ride detection, the time prior and a rescued row use it from now on (the tour's row is the app's write)
                val level = intent.getIntExtra(EXTRA_SAC, 0)
                if (recorded.switchTo(intent.getStringExtra(EXTRA_ACTIVITY), level)) {
                    trip.setPrior(priorFor(timeActivity()))
                    Problems.trace("recording", "The tour is recorded as ${recorded.activity.name} from now on (switched in the app)")
                    publish()
                } else Problems.warn("recording", "Activity switch ignored: no known activity in the command (\"${intent.getStringExtra(EXTRA_ACTIVITY)}\")")
                return START_STICKY
            }
            ACTION_SETTINGS -> {
                settings = null; applySettings(); trip.setPrior(priorFor(timeActivity())); updateAlert(); publish(); return START_STICKY
            }
            ACTION_TAKE_ROUTE -> {
                Problems.trace("navigation", "Off-route question ${intent.getIntExtra(EXTRA_QUESTION, -1)} answered: new route")
                navigator?.let { handle(it.take(intent.getIntExtra(EXTRA_QUESTION, -1))) }
                return START_STICKY
            }
            ACTION_TAKE_VIA -> {
                // "Off route – re-plan?" – Yes: the new route via the stop in question
                Problems.trace("navigation", "Off-route question ${intent.getIntExtra(EXTRA_QUESTION, -1)} answered: new route via the stop")
                navigator?.let { handle(it.takeVia(intent.getIntExtra(EXTRA_QUESTION, -1))) }
                return START_STICKY
            }
            ACTION_KEEP_ROUTE -> {
                Problems.trace("navigation", "Off-route question ${intent.getIntExtra(EXTRA_QUESTION, -1)} answered: keep original")
                navigator?.let { handle(it.keep(intent.getIntExtra(EXTRA_QUESTION, -1))) }
                return START_STICKY
            }
            // the answers to the far-start / mid-route questions: each one step of the navigator, id-checked there
            ACTION_LEAD_THERE, ACTION_JUST_RECORD, ACTION_CANCEL_LEAD, ACTION_LEAD_FAILED_OK, ACTION_JOIN_HERE -> {
                val id = intent.getIntExtra(EXTRA_QUESTION, -1)
                navigator?.let { nav ->
                    handle(when (intent.action) {
                        ACTION_LEAD_THERE -> nav.leadThere(id)
                        ACTION_JUST_RECORD -> nav.justRecord(id)
                        ACTION_CANCEL_LEAD -> nav.cancelLead(id)
                        ACTION_LEAD_FAILED_OK -> nav.leadFailedOk(id)
                        else -> nav.joinHere(id)
                    })
                }
                return START_STICKY
            }
            ACTION_PROPOSE_SWITCH -> {
                // activity check sheet: the app routed the rest for another activity and wrote it to a file
                val proposed = followStore.takeProposal()
                if (proposed != null) navigator?.let { handle(it.proposeSwitch(proposed, intent.getDoubleExtra(EXTRA_TIME_S, 0.0))) }
                return START_STICKY
            }
        }
        // Already recording: every startForegroundService() must be answered with startForeground(), or the
        // system kills the process ("did not call startForeground") – a double tap on Start must not do that.
        if (tourId >= 0) { goForeground(); return START_STICKY }
        if (!scope.isActive) scope = newScope() // a tour ended on this instance a moment ago (finish cancelled it)

        // ACTION_START, or a sticky restart by the system (null intent): continue an active recording.
        val continueId = intent?.getLongExtra(EXTRA_CONTINUE_ID, -1L) ?: -1L
        val existing = try {
            if (continueId >= 0) db.getTour(continueId) else if (intent == null) db.findActiveRecording() else null
        } catch (e: Exception) {
            failLoud(Txt.s(Res.string.nav_rec_fail_read), "Recording could not start: your saved tracks cannot be read.", e)
            return START_NOT_STICKY
        }
        if (intent == null && existing == null) { stopSelf(); return START_NOT_STICKY }

        // Nothing silent (R-01): without precise location or GPS the user is told, not left "Searching GPS…" for hours.
        if (!tracker.hasFinePermission()) {
            failLoud(Txt.s(Res.string.nav_rec_fail_permission), "Recording stopped: OnPath needs precise location. Allow it in Settings → Apps → OnPath → Permissions.")
            return START_NOT_STICKY
        }
        if (!tracker.hasGps()) { failLoud(Txt.s(Res.string.nav_rec_fail_no_gps), "Recording stopped: this device has no GPS."); return START_NOT_STICKY }
        if (!goForeground()) {
            failLoud(Txt.s(Res.string.nav_rec_fail_blocked), "Recording could not start – Android blocked it. Open OnPath and try again.")
            return START_NOT_STICKY
        }

        try {
            if (existing != null) {
                // its totals and points from the database, everything else fresh – also on an instance whose tour
                // ended a moment ago (TourRun); the next point goes into a new piece, no straight jump
                val (nextSeq, lastSeg) = db.recordingCursor(existing.id)
                val segs = db.loadSegments(existing.id).map { s -> s.map { it.toGeo() } }
                tourRun = TourRun.resumed(existing.distanceM, existing.ascentM, existing.descentM,
                    existing.durationS.toLong(), nextSeq, lastSeg, segs)
                tourId = existing.id
                tourMeta = Triple(existing.name, existing.createdMs, existing.sac)
                recorded.activity = activityOf(existing.activity); recorded.sac = existing.sac
                demoMarked = existing.name.startsWith(DemoLocation.TOUR_PREFIX)
                voice.newTour()
                loadTrip() // also the tour's voice memory: a sticky restart never says "Los geht's" again
                // the tour goes on (Continue, or the system restarted the service): "Tour interrupted" is over
                try { TourInterruptedReceiver.cancelNote(this) } catch (e: Exception) {
                    Problems.warn("recording", "The 'Tour interrupted' notification could not be removed", e)
                }
            } else {
                // a tour started during a demo is marked as such (easy to find and delete)
                demoMarked = DemoLocation.active
                val name = (if (demoMarked) DemoLocation.TOUR_PREFIX else "") +
                    RideApply.dateName(System.currentTimeMillis())
                // the tour keeps the T level it was recorded at: reopening it sets the user's level, and its GPX type
                // follows it
                val sac = newTourSac(intent?.getIntExtra(EXTRA_SAC, 0) ?: 0, Prefs(this).sac)
                val created = System.currentTimeMillis()
                val id = db.insertTour(TourKind.RECORDED, name, intent?.getStringExtra(EXTRA_ACTIVITY), sac,
                    0.0, 0.0, 0.0, 0.0, emptyList(), state = "active", createdMs = created)
                // a new tour starts from zero: track, distance, time, point numbers, pause, arrival, junction memory
                // (TourRun) – before its first stats write below, also on an instance whose tour ended a moment ago
                tourRun = TourRun()
                tourId = id
                tourMeta = Triple(name, created, sac)
                recorded.activity = activityOf(intent?.getStringExtra(EXTRA_ACTIVITY)); recorded.sac = sac
                trip = TripPace(priorFor(recorded.activity))
                voice.newTour(); voiceSaved = null
                saveTrip()
            }
        } catch (e: Exception) {
            tourId = -1
            failLoud(Txt.s(Res.string.nav_rec_fail_storage), "Recording could not start: the track cannot be saved (phone storage full or damaged).", e)
            return START_NOT_STICKY
        }
        safeDb("stats") { db.updateStats(tourId, distance, ascent, descent, elapsedS.toDouble(), "active") }
        safeDb("close older") { db.finishOtherActive(tourId) }
        loadFollow()
        // terrain for the ascent: opened on its own thread now, so the first points already have ground heights
        try {
            val t = terrain ?: TerrainHeights({ DataFiles(this).mapDir() }).also { terrain = it }
            t.prepare()
        } catch (e: Exception) { Problems.warn("elevation", "Terrain for the ascent not prepared; ascent from GPS altitude", e) }
        // T5 in the background (owner): map areas ahead load also with the screen off; joined after the tour
        try { AppCells.get(this).apply { tourInBackground = true; holdUpdates = true } } catch (e: Exception) {
            Problems.warn("cells", "Map loading during the tour not prepared; the map ahead loads when the app is open", e)
        }
        acquireWakeLock()
        restGps.reset(); tracker.setInterval(RestWatch.normalMs()) // never start a tour at the standing-still rate
        moveWatch.start(SystemClock.elapsedRealtime())
        if (!saverRegistered) try {
            ContextCompat.registerReceiver(this, saverReceiver,
                IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
            saverRegistered = true
        } catch (e: Exception) { Problems.warn("recording", "Battery saver changes not watched during the tour", e) }
        // came back by itself (sticky restart): say so if no GPS comes (review H3)
        if (intent == null) gpsWatchdog.arm(SystemClock.elapsedRealtime()) else gpsWatchdog.disarm()
        tracker.onFix = { onFix(it) }
        tracker.start()
        startTicker()
        publish()
        return START_STICKY
    }

    private fun goForeground(): Boolean = try {
        ServiceCompat.startForeground(
            this, tourPost().id, buildNotification(),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0,
        )
        true
    } catch (e: Exception) {
        Problems.error("recording", "Foreground service could not start (startForeground refused)", e)
        false
    }

    private fun acquireWakeLock() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OnPath:recording").apply {
                setReferenceCounted(false); acquire(12 * 60 * 60 * 1000L)
            }
        } catch (e: Exception) {
            Problems.warn("recording", "Wake lock could not be taken; recording may pause while the screen is off", e)
        }
    }

    private fun startTicker() {
        scope.launch {
            lastTick = SystemClock.elapsedRealtime()
            lastStats = lastTick
            pausedBefore = paused
            while (isActive) {
                delay(1000)
                try { tick() } catch (e: CancellationException) { throw e } catch (e: Exception) {
                    Problems.error("recording", "Recording tick failed; the tour goes on", e)
                }
            }
        }
    }

    private var lastTick = 0L
    private var lastStats = 0L
    private var pausedBefore = false

    /** One second of the tour: time, wake lock, GPS lost, stats, trip pace, state for the app. */
    private fun tick() {
        val now = SystemClock.elapsedRealtime()
        applyNavigating()
        // real time since the last tick: a tick delayed by Doze or a busy phone must not lose minutes.
        // Not across a pause: without the wake lock a paused tick can come late (resume counts from here).
        // milliseconds, not whole seconds per tick (review M6: a 1.9 s tick counted 1 s – minutes lost over a day)
        if (!paused && !pausedBefore) {
            tickRestMs += (now - lastTick).coerceIn(1_000L, 600_000L)
            elapsedS += tickRestMs / 1000; tickRestMs %= 1000
        }
        pausedBefore = paused
        lastTick = now
        // the lock times out after 12 h: long days go on; paused = slow GPS (10 s), no lock (battery)
        if (!paused && wakeLock?.isHeld != true) acquireWakeLock()
        // the motion sensor while recording (owner 2026-11-24: it decides the standing-still rate and GPS off – an accelerometer
        // costs far less than GPS); without a fix "still" = nothing about GPS (owner 2026-11-02)
        motion.listen(tourId >= 0 && !paused)
        if (tourId >= 0 && !paused) { com.onpath.app.domain.tour.BatterySave.bike = recorded.activity != Activity.HIKE; restGps.onTick(now) }
        if (gpsLost()) navigator?.onGpsLost() // no alarms without GPS (R-04)
        if (gpsLost()) navigator?.state?.let { voiceStep(it, now) } // "No GPS signal" comes without fixes
        arrivalVoiceTick(now)
        if (gpsWatchdog.due(now, paused)) notifyNoGpsAfterRestart()
        if (now - lastStats >= 10_000) {
            lastStats = now
            if (pointQueue.size > 0) writePoints() // storage back while standing still: the waiting points go in
            saveStats("active")
        }
        try { trip.tick(elapsedS.toDouble(), System.currentTimeMillis()) } catch (e: Exception) {
            Problems.error("time", "Trip pace tick failed; times shown may be wrong", e)
        }
        if (now - tripSaved > 30_000) saveTrip()
        publish()
    }

    private fun gpsLost() = SystemClock.elapsedRealtime() - lastGoodFixElapsed > RestWatch.lostAfterMs(restGps.resting)

    /** The phone's motion sensor while there is no fix (owner 2026-11-02): lying still = nothing about GPS. */
    private val motion by lazy { MotionSense(this) }

    /**
     * The sensor's word for the no-GPS rules ([NoGpsShow]): only while GPS is lost – with fixes the rules stay [MoveWatch]'s,
     * as before the sensor ran the whole tour (2026-11-24).
     */
    private fun stillWithoutGps(): Boolean? = if (gpsLost()) motion.still(SystemClock.elapsedRealtime()) else null

    /** What the card says about a missing fix ([NoGpsShow]): nothing (still), a quiet grey line, or the amber warning. */
    private fun noGpsLine(): NoGpsShow.Line = NoGpsShow.line(stillWithoutGps(), moveWatchMoving(),
        SystemClock.elapsedRealtime() - lastGoodFixElapsed < VoiceGuide.GPS_LOST_MS)

    /** "No GPS" not worth a warning (yet): standing still, or a short gap (owner 2026-11-01). */
    private fun gpsQuiet(): Boolean = noGpsLine() != NoGpsShow.Line.WARN

    /** Standing still now: the motion sensor's word while it has one, else [MoveWatch]. */
    private fun standingStill(): Boolean = NoGpsShow.standingStill(stillWithoutGps(), moveWatchMoving())

    /** [MoveWatch] – after a GPS loss: moved already before it (a loss while walking is said, one at a table not). */
    private fun moveWatchMoving(): Boolean =
        moveWatch.moving(if (gpsLost() && lastGoodFixElapsed > 0) lastGoodFixElapsed else SystemClock.elapsedRealtime())

    /** Slower GPS while standing still, off after an hour lying still (owner, battery); the paused rate is [PauseWatch]'s. */
    private val restGps by lazy { RestGps(tracker) { motion.still(it) } }

    private fun onFix(loc: Location) {
        if (tourId >= 0 && paused) {
            if (pauseWatch.onFix(loc.latitude, loc.longitude, if (loc.hasAccuracy()) loc.accuracy.toDouble() else Double.NaN))
                WalkReminders.pausedWalkOff(this, nm(), openAppIntent(), actionIntent(RecordingCommand.resume, 2))
            return
        }
        if (tourId < 0) return
        // the track, off-route and the time model take GPS only: a Wi-Fi / fused fix (±100 m) never gets here
        if (!tracksFix(loc.provider)) return
        val demoFix = DemoLocation.isDemo(loc)
        if (!demoMarked && demoFix) markDemoTour()
        if (!PointFilter.accuracyOk(loc.hasAccuracy(), loc.accuracy)) { gapWatch.onDropped(loc.hasAccuracy(), loc.accuracy); return }
        if (planQuiet() && ModeQuiet.allows(true, ModeQuiet.Event.PLAN_WALK_REMINDER) && planWalk.onFix(loc.latitude, loc.longitude,
                loc.accuracy.toDouble(), WalkReminders.screenOff(this))) WalkReminders.planWalk(this, nm())
        if (demoFix != lastFixDemo) {
            // the simulated place is far from the real one: without a new piece every later fix would be a "GPS jump"
            lastFixDemo = demoFix
            if (last != null) { last = null; seg++; climb.restart() }
            Problems.trace("gps", "Demo location ${if (demoFix) "started" else "ended"} during the tour: new track piece")
        }
        // before any filtering below: the first moving fix after a rest switches back to every second (and is stored)
        restGps.onFix(loc)

        val nowEl = SystemClock.elapsedRealtime()
        gpsWatchdog.disarm()
        val wasLost = lastGoodFixElapsed > 0 && nowEl - lastGoodFixElapsed > maxOf(GAP_MS, RestWatch.normalMs() * 2 + 5_000L) // Akku sparen: its slow rate is no gap
        val lostSinceElapsed = lastGoodFixElapsed; lastGoodFixElapsed = nowEl
        val gapWhy = gapWatch.why(); gapWatch.reset()
        val p = TrackPoint(loc.latitude, loc.longitude, seaLevelHeight(loc, nowEl), loc.time)
        val prev = last
        // a short GPS gap is bridged (one line, distance counts); a long / fast one splits at the first kept fix (GapSplit)
        val bridged = wasLost && prev != null && PointFilter.bridgesGap(prev, p)
        val split = gapSplit.split(wasLost, bridged, prev != null)
        if (wasLost && prev != null) Problems.trace("gps", "No usable GPS fix for ${(nowEl - lostSinceElapsed) / 1000} s ($gapWhy); " +
            "${Geo.distance(prev.lat, prev.lon, p.lat, p.lon).toInt()} m since the last point – " + if (bridged) "line kept connected" else "new track piece (unless drift)")
        val (verdict, moved) = PointFilter.judge(prev, p, loc.accuracy.toDouble(), continuous = !split, still = motion.still(nowEl) == true)
        gapSplit.judged(split, verdict == PointFilter.Verdict.ACCEPT)
        // a GPS jump is no position: not for the track, nor the navigation / arrival / trip pace (JumpFixFlowTest)
        if (verdict == PointFilter.Verdict.JUMP) return
        // navigation must never cost the track: a failure here is reported, the point below is still stored (R-07).
        // Standing still (owner 2026-11-01): no new off-route state, no reminder – the detector waits as without GPS
        val routeChecked = GuidanceGate.offRouteCheck(moveWatch.moving(nowEl), arrived)
        try { if (routeChecked) checkOffRoute(p, loc.accuracy.toDouble(), nowEl) else navigator?.onGpsLost() } catch (e: Exception) {
            Problems.error("navigation", "Off-route check failed on a GPS fix; the track is still recorded", e)
        }
        try { voiceFix.onFix(loc, p.toGeo(), track.snapshot().lastOrNull().orEmpty()) } catch (e: Exception) {
            voiceFix.clear()
            Problems.warn("voice", "Fix age / heading for the voice not read; turns timed without them this time", e)
        }
        try { checkArrived(p.toGeo(), loc.accuracy.toDouble()) } catch (e: Exception) {
            Problems.warn("navigation", "Arrival check failed on a GPS fix; asked again with the next one", e)
        }
        if (GuidanceGate.junctionCue(arrived)) try { junctionCue(loc, nowEl) } catch (e: Exception) {
            Problems.warn("navigation", "Junction check failed on a GPS fix; no junction vibration this time", e)
        } else if (voice.arrivalPending()) try {
            // arrived (the question is up), "Ziel erreicht." waits until the rider is there – turns before it still said
            junctionSpeeds.note(if (loc.hasSpeed()) loc.speed.toDouble() else null, nowEl)
            navigator?.state?.let { voiceStep(it, nowEl) }
        } catch (e: Exception) {
            Problems.warn("voice", "Arrival sentence not checked on a GPS fix; checked again with the next one", e)
        }
        try { mapsAhead(p.toGeo()) } catch (e: Exception) {
            Problems.warn("cells", "Map ahead not requested on a GPS fix; asked again further on", e)
        }
        try {
            // position on the line (null = not on the route), whether it may be learned (forwards, on the line) and
            // whether the detector matched it to this fix (not after the arrival / standing still: its last progress)
            val det = navigator?.detector
            trip.onFix(elapsedS.toDouble(), System.currentTimeMillis(), p.lat, p.lon, det?.shownAlongM, det?.learnable == true,
                fresh = routeChecked)
        } catch (e: Exception) { Problems.error("time", "Trip pace update on a GPS fix failed; times shown may be wrong", e) }

        if (verdict != PointFilter.Verdict.ACCEPT) return             // standing still (a jump never got here)
        moveWatch.moved(nowEl)
        tourRun.count(moved, newPiece = split) // a long GPS gap: new segment
        // ascent from the terrain under the point (the point keeps its GPS altitude); never costs the track
        try {
            val ground = terrain?.heightAt(p.lat, p.lon)
            val (up, down) = climb.add(ground, p.ele, moved)
            ascent += up; descent += down
        } catch (e: Exception) { Problems.warn("recording", "Ascent not updated on a GPS fix; the track is still recorded", e) }
        // The point goes to SQLite first (R-07). A point that cannot be written now waits in order and is written with
        // the next one that can (review M2) – never dropped while the service runs.
        pointQueue.add(PointQueue.Pending(tourId, seq++, seg, p, loc.accuracy))
        writePoints(withNewPoint = true)
        tourRun.show(p)
        publish()
    }

    private val gpsWatchdog = GpsWatchdog()
    private val gapSplit = GapSplit()

    /** Battery saver that stops GPS with the screen off, said once per tour (review M5; [saverWarned]). */
    private var saverRegistered = false
    private val saverReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { checkBatterySaver() }
    }

    private fun checkBatterySaver() {
        if (tourId < 0) return
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            val mode = if (Build.VERSION.SDK_INT >= 28) pm.locationPowerSaveMode else null
            if (!LocationSaverMode.warnDuringTour(pm.isPowerSaveMode, mode, saverWarned)) return
            saverWarned = true
            Problems.warn("recording", "Battery saver came on during the tour and stops GPS with the screen off – user told")
            val text = Txt.s(Res.string.nav_saver_text)
            nm().notify(SAVE_FAIL_ID, NotificationCompat.Builder(this, CHANNEL_NAV)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(Txt.s(Res.string.nav_saver_title))
                .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(openAppIntent())
                .build())
            vibrate()
        } catch (e: Exception) { Problems.warn("recording", "Battery saver state not checked during the tour", e) }
    }

    /** Arrival at the end of the followed line ([com.onpath.app.routing.ArrivalGate], review H2). */
    private fun checkArrived(pos: GeoPoint, accuracyM: Double) {
        val nav = navigator ?: return
        // Plan is silent (owner 2026-11-03): not checked there – the next fix after "Navigation fortsetzen" checks again
        if (!GuidanceGate.arrivalCheck(arrived, paused, planQuiet())) return
        val st = nav.state
        if (st.line.size < 2) return
        val len = lineLength?.takeIf { it.first == st.version }?.second
            ?: Geo.length(st.line).also { lineLength = st.version to it }
        // the progress, not just a match: off the line the furthest progress on it counts (never "near the goal" alone)
        val remaining = (len - (st.shownAlongM ?: st.progressM)).coerceAtLeast(0.0)
        if (!arrivalGate.onFix(pos, st.line.last(), remaining, accuracyM, openStops = nav.session.openStops)) return
        arrived = true
        arrivedToken = nav.session.token
        saveTrip()
        Problems.trace("navigation", "Arrived at the end of \"${nav.session.name}\": guidance quiet, recording goes on")
        // on the bike "Ziel erreicht." waits until the rider is really there (field 2026-11-07, tour 217: said 31 m before
        // the goal, before its last turn); with the goal's side when it is not straight ahead
        if (voiceOn()) voice.arrive(voiceInput(st, SystemClock.elapsedRealtime()))
            ?.let { voiceSpeaker()?.say(VoiceText.of(it)) }
        publish(force = true)
    }

    /**
     * "Ziel erreicht." waiting on the bike ([com.onpath.app.navigation.VoiceGuide.arrivalTick]) is said by the clock when
     * no fix comes (a GPS gap at the goal, a demo ride's end) – never only by the next fix (field S10 2026-11-07).
     */
    private fun arrivalVoiceTick(now: Long) {
        if (!voice.arrivalPending() || paused || !GuidanceGate.voiceSpeaks(planQuiet()) || !voiceOn()) return
        try {
            voice.arrivalTick(now, lastGoodFixElapsed.takeIf { it > 0 })?.let { say(it); saveVoice() }
        } catch (e: Exception) {
            Problems.warn("voice", "Arrival sentence not checked on the clock; checked again with the next fix or tick", e)
        }
    }

    private fun notifyNoGpsAfterRestart() {
        Problems.error("recording", "Service restarted by itself and got no GPS fix for 5 min – user told")
        try {
            val text = Txt.s(Res.string.nav_watchdog_text)
            nm().notify(SAVE_FAIL_ID, NotificationCompat.Builder(this, CHANNEL_NAV)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(Txt.s(Res.string.nav_watchdog_title))
                .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_ERROR)
                .setAutoCancel(true)
                .setContentIntent(openAppIntent())
                .build())
        } catch (e: Exception) {
            Problems.warn("recording", "\"No GPS after restart\" notification could not be shown", e)
        }
        vibrate()
    }

    /** Name, created time and T level of the running tour – to put its row back after a corrupt database (M7). */
    private var tourMeta: Triple<String, Long, Int>? = null

    /**
     * Stats of the running tour; its row gone (review M7: a corrupt database was replaced by an empty one mid-tour) →
     * the tour is put back under its id with every point the service holds, and the user is told it was rescued.
     */
    private fun saveStats(state: String) {
        var gone = false
        safeDb("stats") { gone = db.updateStats(tourId, distance, ascent, descent, elapsedS.toDouble(), state) == 0 }
        if (!gone || tourId < 0) return
        val (name, created, _) = tourMeta ?: Triple(RideApply.dateName(System.currentTimeMillis()),
            System.currentTimeMillis(), Prefs(this).sac)
        val sac = recorded.sac // one source with the activity (a switch in the app or on the route moves both)
        val segments = track.snapshot().map { seg -> seg.map { TrackPoint(it.lat, it.lon, it.ele, null) } }
        if (safeDb("rescue") {
                seq = db.rescueRecording(tourId, name, recorded.activity.name, sac, created, segments, distance, ascent, descent,
                    elapsedS.toDouble())
                seg = segments.size; last = null
                pointQueue.clear() // the waiting points are in the track just written
                db.updateStats(tourId, distance, ascent, descent, elapsedS.toDouble(), state)
            }) {
            Problems.error("db", "Tour row missing after a database problem – tour rescued with ${segments.sumOf { it.size }} points")
            notifyRescued()
        }
    }

    private fun notifyRescued() {
        try {
            val text = Txt.s(Res.string.nav_rec_rescued)
            nm().notify(SAVE_FAIL_ID, NotificationCompat.Builder(this, CHANNEL_NAV)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(Txt.s(Res.string.nav_rec_rescued_title))
                .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(openAppIntent())
                .build())
        } catch (e: Exception) { Problems.warn("recording", "\"Tour rescued\" notification could not be shown", e) }
        vibrate()
    }

    /** Track points not yet written ([PointQueue]). */
    private val pointQueue = PointQueue()

    /** Writes the waiting points in order; false = some still wait ([safeDb]). All in = the warning goes; [withNewPoint]: newest not late. */
    private fun writePoints(withNewPoint: Boolean = false): Boolean {
        val waited = pointQueue.size
        val ok = safeDb("point") { pointQueue.flush { db.appendPoint(it.tourId, it.seq, it.seg, it.point, it.accuracyM) }?.let { throw it } }
        val late = if (withNewPoint) waited - 1 else waited
        if (ok) pointQueue.lateLine(late)?.let { Problems.info("recording", it) }
        if (ok && saveFailed) { saveFailed = false; nm().cancel(SAVE_FAIL_ID) }
        if (pointQueue.dropped > 0 && pointQueue.dropped % 1000 == 1) {
            Problems.error("recording", "Storage failed for hours: ${pointQueue.dropped} oldest unwritten point(s) given up")
        }
        return ok
    }

    /** A demo started during this tour: its name gets the "Demo · " prefix (once). */
    private fun markDemoTour() {
        demoMarked = true
        safeDb("demo name") {
            val name = db.getTour(tourId)?.name ?: return@safeDb
            if (!name.startsWith(DemoLocation.TOUR_PREFIX)) db.rename(tourId, DemoLocation.TOUR_PREFIX + name)
        }
    }

    /**
     * Runs a database write; a failure (storage full, corrupt file) is logged, shown as a loud notification once
     * and reported in [RecState.saveFailed] – never a crash, never silent (R-01, R-07). Returns true on success.
     */
    private inline fun safeDb(what: String, block: () -> Unit): Boolean = try {
        block(); true
    } catch (e: Exception) {
        Problems.error("db", "Recording: database write failed ($what)", e)
        if (!saveFailed) { saveFailed = true; notifySaveFailed(); vibrate() }
        false
    }

    private fun notifySaveFailed() {
        try {
            val text = Txt.s(Res.string.nav_rec_save_failed)
            nm().notify(SAVE_FAIL_ID, NotificationCompat.Builder(this, CHANNEL_NAV)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(Txt.s(Res.string.nav_rec_save_failed_title))
                .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_ERROR)
                .setOngoing(true)
                .setContentIntent(openAppIntent())
                .build())
        } catch (e: Exception) {
            Problems.warn("recording", "\"Recording cannot be saved\" notification could not be shown", e)
        }
    }

    /**
     * The service cannot (or can no longer) record: say so in a notification that stays, then stop. The tour keeps
     * its "active" state, so the app offers Continue / Save next time. Never a silent stopSelf().
     * [text] = what the user reads (app language), [log] = the English line for the problem log.
     */
    private fun failLoud(text: String, log: String, cause: Throwable? = null) {
        Problems.error("recording", log, cause)
        try {
            nm().notify(SAVE_FAIL_ID, NotificationCompat.Builder(this, CHANNEL_NAV)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(Txt.s(Res.string.nav_rec_stopped_title))
                .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_ERROR)
                .setAutoCancel(true)
                .setContentIntent(openAppIntent())
                .build())
        } catch (e: Exception) {
            Problems.warn("recording", "\"Recording stopped\" notification could not be shown", e)
        }
        vibrate()
        _startFailed.value = text
        stopSelf()
    }

    /**
     * (Re)loads what is navigated: `nav-session.json` written by the app (or by a re-route), else an older plain
     * `follow.json` (followed as a track without stops). A running re-route is cancelled.
     */
    /** [loadFollowUnguarded]; a broken session file means recording without guidance, never a crash on every restart. */
    private fun loadFollow() {
        try { loadFollowUnguarded() } catch (e: Exception) {
            Problems.error("navigation", "The followed route could not be loaded; recording goes on without guidance", e)
            navigator = null
            alertKey = null; nm().cancel(ALERT_ID)
        }
    }

    private fun loadFollowUnguarded() {
        cancelReroute()
        // the line and the session in one look (FollowStore): never the line of one session with the stops of another
        val onDisk = followStore.load()
        follow = onDisk.follow
        val line = follow?.second?.takeIf { it.size >= 2 }
        val stored = onDisk.session
        val old = navigator
        var session = when {
            line == null -> null
            stored != null && stored.active.size == line.size -> stored
            else -> {
                val prefs = Prefs(this)
                // the file's token: this session replaces it (never "an older session" for mayOverwrite)
                NavSession(NavKind.TRACK, follow?.first ?: Txt.s(Res.string.nav_route_fallback), prefs.activity, prefs.sac, line,
                    token = stored?.token ?: 0L)
            }
        }
        // the plan edited mid-tour ("Continue navigation"): the rider has been on the route already – off the edited
        // line is off route as before, never "the route starts 3 km away" (a newly followed track starts afresh);
        // never reached but led there ("Guide me", Bug 02): the edited plan is led to again at once
        if (session != null) {
            val carried = NavSession.afterPlanEdit(old?.session, session)
            // its token is the file's (read just above): written unless the app wrote a newer session meanwhile (a guard)
            if (carried != session) { session = carried; followStore.serviceSaves(carried) }
        }
        // the walking direction carries over to the new line (plan edited mid-walk: the way back of a round trip)
        navigator = session?.let { Navigator(it).apply { setNavigating(navigatingApplied); old?.let { o -> detector.adoptHeading(o.detector) } } }
        applySettings()
        timeLine()
        // arrived belongs to one followed line: a re-route keeps the token, the app's new line clears it ("been away" stays)
        tourRun.followLoaded(navigator?.session?.token)
        voice.lineFromApp() // a plan edited while off route: no false "back on the route" (review recording L1)
        alertKey = null; nm().cancel(ALERT_ID)
        navigator?.let { n ->
            if (n.session.needsLead) {
                Problems.trace("navigation", "Plan edited on the way there (\"Guide me\"): leading to the edited plan again")
                handle(n.leadAgain(old?.lastPosition))
            }
        }
    }

    private fun applySettings() {
        val cfg = settings ?: Prefs(this).settings.also { settings = it }
        navigator?.let {
            it.offRouteM = OffRouteDetector.offRouteFor(cfg.offRouteM.toDouble(),
                hike = it.session.activity == Activity.HIKE)
            it.enabled = cfg.offRouteWarning
        }
    }

    private fun checkOffRoute(p: TrackPoint, accuracyM: Double, nowEl: Long) {
        val nav = navigator ?: return
        handle(nav.onFix(OffRouteDetector.Fix(p.lat, p.lon, accuracyM, nowEl)), publishNow = false)
    }

    /** Carries out what the navigator asks for. */
    private fun handle(step: Navigator.Step, publishNow: Boolean = true) {
        val nav = navigator ?: return
        // turn hints are either / or for every activity (owner 2026-11-01): with the voice on, the off-route warning is
        // spoken, not vibrated too (the vibration stays while the voice was never heard – the phone setup check)
        // a re-route that finishes while in Plan does not vibrate (owner 2026-11-03: Plan is silent)
        // without a voice (none on the phone, or the voice off) leaving the route is vibrated – never silent (GuidanceGate)
        val cue = if (!step.vibrate) GuidanceGate.OffRouteCue.NONE // most fixes: nothing to tell, no settings read
            else GuidanceGate.offRouteCue(true, planQuiet(), voiceOn(), (settings ?: Prefs(this).settings).offRouteVibrate)
        when (cue) {
            // the question asks again (reminder, a way found after none, after Keep): said instead (owner 2026-11-07)
            GuidanceGate.OffRouteCue.SAY -> voiceQuestionAgain()
            GuidanceGate.OffRouteCue.VIBRATE -> {
                val ok = vibrate()
                Problems.trace("navigation", "${GuidanceGate.OFF_ROUTE_VIBRATED}: vibrated=$ok (voice ${speaker?.state ?: "not started"})")
            }
            GuidanceGate.OffRouteCue.NONE -> Unit
        }
        if (step.cancelJob) cancelReroute()
        step.job?.let { startReroute(it) }
        // the session is written before the new line is shown (crash recovery R-07) – unless the app chose a new line
        // meanwhile (its FOLLOW_CHANGED is on the way): then this result belongs to the old session. Look and write
        // are one step, and with a changed line its follow.json too (FollowStore.serviceSaves – a guard: today both
        // writers run on this main thread anyway).
        val lineName = follow?.first ?: nav.session.name
        if ((step.lineChanged || step.sessionChanged) &&
            !followStore.serviceSaves(nav.session, lineAs = if (step.lineChanged) lineName else null)) {
            Problems.trace("navigation", "Re-route result of an older line dropped: the app follows a new line")
            loadFollow()
            publish(force = true)
            return
        }
        if (step.lineChanged) {
            follow = lineName to nav.session.active
            timeLine()
        }
        if (step.activityChanged && tourId >= 0) {
            // the tour is now recorded as the new activity; the app follows via RecState.nav.session
            recorded.switchTo(nav.session.activity.name, nav.session.sac) // kept for after the follow ends (timeActivity)
            try { db.updateActivity(tourId, nav.session.activity.name, nav.session.sac) } catch (e: Exception) {
                Problems.error("db", "Activity switch could not be saved to the recorded tour", e)
            }
            // the copy of the followed plan (TourPlan, owner 2026-11-07) is for the new activity now
            safeDb("plan activity") { db.setTourPlanActivity(tourId, nav.session.activity.name, nav.session.sac) }
            Prefs(this).activity = nav.session.activity
        }
        updateAlert()
        // step 1 of leaving the route (owner 2026-11-07): the lock screen's status line "Abseits der Route" comes and goes
        // at once, not with the next 10 s notification update
        val offNow = nav.prompt?.offRoute == true
        val offChanged = offNow != offRouteShown
        offRouteShown = offNow
        traceStep(nav.prompt)
        if (publishNow || step.lineChanged || offChanged) publish(force = step.lineChanged || offChanged)
    }

    /**
     * What Navigate shows about the route now goes to the event log when it changes (field log owner 2026-11-07, tour 221:
     * the voice said "Abseits der Route", the log could not say what the screen showed): step 1 "off route" + step 2 the
     * question, no way, kept, back on the route; the far start / mid start / activity switch boxes.
     */
    private fun traceStep(p: NavPrompt?) {
        val key = when (p) {
            null -> null
            is NavPrompt.Question -> "q${p.id}"
            is NavPrompt.FarStart -> "f${p.id}${p.searching}${p.tooFar}"
            is NavPrompt.MidStart -> "m${p.id}${p.searching}"
            is NavPrompt.LeadFailed -> "e${p.id}"
            NavPrompt.Searching -> "searching"
            NavPrompt.Kept -> "kept"
            is NavPrompt.NoWay -> "noway${p.reason}"
        }
        if (key == tracedStep) return
        val was = tracedStep
        tracedStep = key
        try {
            Problems.trace("navigation", when {
                p == null -> if (was != null) "Navigate: no navigation box any more (back on the route or answered)" else return
                OffRouteSteps.question(p) ->
                    "Navigate: off the route (step 1) + question \"${NavText.title(p)}\" (step 2)" + ((p as? NavPrompt.Question)?.let { " q${it.id}" } ?: "")
                OffRouteSteps.card(p) -> "Navigate: off the route (step 1), ${NavText.state(p)}"
                else -> "Navigate: \"${NavText.title(p)}\""
            })
        } catch (e: Exception) {
            Problems.warn("navigation", "Navigation box not traced", e)
        }
    }

    /** [com.onpath.app.navigation.VoiceGuide.questionAgain]: the open off-route question asks again – said, not vibrated. */
    private fun voiceQuestionAgain() {
        if (!GuidanceGate.voiceSteps(voiceOn(), arrived) || paused) return
        try {
            val now = SystemClock.elapsedRealtime()
            val off = navigator?.state?.let { voiceFix.off.numbers(it, now, gpsLost()) }
            voice.questionAgain(now, standingStill(), headingDeg = off?.headingDeg, routeM = off?.routeM,
                routeBearingDeg = off?.bearingDeg)?.let { say(it) }
            saveVoice()
        } catch (e: Exception) {
            Problems.warn("voice", "Off-route question not said again", e)
        }
    }

    /** Says [phrase] (traced: the problem log shows what the voice was asked to say, also without an offline voice). */
    private fun say(phrase: Phrase) {
        val text = VoiceText.of(phrase)
        Problems.trace("voice", "To say: $text")
        voiceSpeaker()?.say(text)
    }

    private fun startReroute(job: Navigator.Job) {
        cancelReroute()
        val cancel = RouteCancel()
        rerouteCancel = cancel
        rerouteJob = scope.launch {
            val out = withContext(routeDispatcher) {
                try {
                    val eng = engine ?: EngineProvider.create(this@RecordingService, DataFiles(this@RecordingService).segmentsDir)
                        .also { if (it !is StraightLineEngine) engine = it } // retry later if it failed
                    Rerouter.of(eng, job.request).reroute(job.request, cancel)
                } catch (t: Throwable) {
                    Problems.error("navigation", "Re-route threw unexpectedly; reported as unavailable", t)
                    Rerouter.Failed(Rerouter.Reason.UNAVAILABLE, "Re-route failed unexpectedly (details in the problem log)", 0)
                }
            }
            Log.i("OnPath", "reroute #${job.id}: " + when (out) {
                is Rerouter.Found -> "found in ${out.tookMs} ms (${out.tried} tried), leg ${out.legM.toInt()} m, extra ${out.extraM.toInt()} m"
                is Rerouter.Failed -> "failed in ${out.tookMs} ms: ${out.reason} ${out.detail}"
            })
            if (rerouteCancel === cancel) { rerouteCancel = null; rerouteJob = null }
            // field 2026-11-01: an exception here (right after the start: far start / "Guide me" re-route) killed the
            // process mid-tour; reported, the tour goes on with the line it has
            try { navigator?.let { handle(it.onResult(job.id, out)) } } catch (e: Exception) {
                Problems.error("navigation", "Re-route result could not be applied; the tour goes on", e)
            }
        }
    }

    private fun cancelReroute() {
        rerouteCancel?.cancel(); rerouteCancel = null
        rerouteJob?.cancel(); rerouteJob = null
    }

    private val tourCells by lazy { CellTriggers(AppCells.get(this)) }

    /**
     * T5 in the background: every [T5_STEP_M] on a tour, the map areas within ~5 km of the edge of the detailed map
     * and the routing data around the position (re-routing past the edge). Quiet; map areas are joined after the tour.
     */
    private fun mapsAhead(g: GeoPoint) {
        val last = t5LastAt
        if (last != null && Geo.distance(last, g) < T5_STEP_M) return
        t5LastAt = g
        val asked = tourCells.onTour(g)
        if (asked.isNotEmpty()) Problems.info("cells", "Tour near the edge of the map: asked for ${asked.joinToString()}")
        AppRouting.get(this).ensure(RoutingTiles.forPoints(listOf(g), T5_ROUTING_MARGIN_M))
    }

    /**
     * Before a junction of the followed line: 1 pulse = left, 2 = right ([JunctionCues]), per the 3-way setting. Only
     * where one could go wrong, timed by the speed of [loc] ([com.onpath.app.navigation.SpeedWindow]; bike and on foot).
     */
    private fun junctionCue(loc: Location, nowEl: Long) {
        val st = navigator?.state ?: run { com.onpath.app.domain.tour.BatterySave.fast = false; return } // no route: the slow rate holds
        junctionSpeeds.note(if (loc.hasSpeed()) loc.speed.toDouble() else null, nowEl)
        junctions.bike = navigator?.session?.activity != Activity.HIKE
        // Plan is silent (owner 2026-11-03), also with the screen off: the voice follows without a word (stops passed,
        // off route, no GPS) so nothing is said late after "Navigation fortsetzen"; no junction vibration
        if (GuidanceGate.junction(planQuiet()) == GuidanceGate.Junction.FOLLOW_SILENTLY) { voiceStep(st, nowEl, speak = false); return }
        voiceStep(st, nowEl)
        if (st.version != junctionsTracedVersion) {
            junctionsTracedVersion = st.version
            val n = JunctionCues.count(st.line)
            val rb = st.line.count { it.turn == JunctionCue.ROUNDABOUT }
            val worth = JogRule.needed(st.line, hike = !junctions.bike).count { it }
            Problems.trace("navigation", "Followed line v${st.version}: $n junctions, $rb roundabouts, $worth worth a " +
                (if (junctions.bike) "bike" else "hike") + " cue" +
                (if (n == 0) " (GPX track or straight line: no junction cues)" else ""))
        }
        val onRoute = st.prompt?.offRoute != true && st.shownAlongM != null; com.onpath.app.domain.tour.BatterySave.fast = com.onpath.app.domain.tour.SaveRate.fast(st.shownAlongM, st.offM, com.onpath.app.domain.tour.SaveRate.junctionsAlong(st.line), junctionSpeeds.speedOrNull(nowEl), junctions.bike) // a switch question is no reason to be quiet; Akku sparen: every second near a junction / off it
        val cue = junctions.update(st.line, st.version, st.shownAlongM, onRoute, junctionSpeeds.speedOrNull(nowEl)) ?: return
        // either – or (owner 2026-11-01): the voice tells the turn, else the vibration (also while the voice is not set up)
        val guide = (settings ?: Prefs(this).settings).junctionGuide
        val vib = guide == JunctionGuide.VIBRATION || (guide == JunctionGuide.VOICE && !voiceOn())
        if (vib) {
            val ok = vibrate(JunctionCues.pattern(cue.side), "junction")
            Problems.trace("navigation", "Junction cue: ${cue.name} – vibrated=$ok (turn hints $guide)")
        } else { if (guide == JunctionGuide.VOICE) voiceOutage.turn(JunctionCues.pattern(cue.side), nowEl)
            Problems.trace("navigation", "Junction cue: ${cue.name} – not vibrated (turn hints $guide)") }
    }

    /** The voice speaks now ([VoiceReady], Chriss 2026-11-29: as soon as it is ready) – else the turns are vibrated: never a silent tour. */
    private fun voiceOn(): Boolean = voiceOutage.speaks(settings ?: Prefs(this).settings, speaker)
    private val voiceOutage by lazy { VoiceOutage(this) { vibrate(it, "junction, voice failed") } }

    /** The speaker, started on first use (then the first sentence comes without delay); what it finds goes to the phone check. */
    private fun voiceSpeaker(): Speaker? = speaker ?: Speaker(this).also { s ->
        speaker = s
        s.onState = { st ->
            Speaker.remember(Prefs(this), s)
            if (st != Speaker.State.READY) { Problems.warn("voice", "No voice for this tour ($st): turns are vibrated instead"); voiceOutage.failed(SystemClock.elapsedRealtime()) }
        }
        s.onFailed = { voiceOutage.failed(SystemClock.elapsedRealtime()) }
        s.start()
    }

    /** One step of the spoken directions ([com.onpath.app.navigation.VoiceGuide]) for this fix / tick. */
    private fun voiceStep(st: NavState, nowEl: Long, speak: Boolean = GuidanceGate.voiceSpeaks(planQuiet())) {
        if (!GuidanceGate.voiceSteps(voiceOn(), arrived && !voice.arrivalPending())) return
        try {
            val phrase = voice.update(voiceInput(st, nowEl))
            saveVoice()
            if (phrase != null && speak) say(phrase)
        } catch (e: Exception) {
            Problems.warn("voice", "Spoken direction skipped", e)
        }
    }

    /** What the voice gets for this fix / tick ([com.onpath.app.navigation.VoiceGuide.Input]). */
    private fun voiceInput(st: NavState, nowEl: Long): VoiceGuide.Input {
        val s = navigator?.session
        val off = voiceFix.off.numbers(st, nowEl, gpsLost())
        return VoiceGuide.Input(
            nowMs = nowEl, line = st.line, version = st.version, alongM = st.shownAlongM,
            onRoute = st.prompt?.offRoute != true && st.shownAlongM != null, speedMps = junctionSpeeds.speedOrNull(nowEl),
            bike = s?.activity != Activity.HIKE, offRoute = st.prompt?.offRoute == true,
            rerouted = s?.rerouted == true, paused = paused, gpsLost = gpsLost(),
            stops = s?.stops.orEmpty(), visited = s?.visited.orEmpty(), firstNumber = s?.firstNumber ?: 1,
            skipped = s?.skipped.orEmpty(), passedBy = s?.passedBy.orEmpty(),
            toGoS = tripTime().toGoS, quiet = standingStill(),
            turnRound = st.uTurnAt != null,
            fixAgeMs = voiceFix.ageMs,
            speechStartMs = speaker?.startMs ?: VoiceGuide.SPEECH_START_MS,
            here = voiceFix.here, headingDeg = voiceFix.heading,
            routeHeadingDeg = off?.headingDeg, routeM = off?.routeM, routeBearingDeg = off?.bearingDeg,
            names = streetNamesFor(st),
        )
    }

    /**
     * The street names for the turns (Developer tools → „Straßennamen ansagen“, default off – captain 2026-12-09): the
     * switch is read again with every new line; when on, the tiles under the line's turns are read in the background
     * then, so the voice finds them decoded.
     */
    private fun streetNamesFor(st: NavState): com.onpath.app.navigation.StreetNameSource? {
        if (st.version != streetNamesVersion) {
            streetNamesVersion = st.version
            streetNamesOn = try { Prefs(this).announceStreetNames } catch (e: Exception) {
                Problems.warn("voice", "Street names switch not read – turns without names", e); false
            }
            if (streetNamesOn) {
                val turns = st.line.filter { it.turn != null }.map { it.lat to it.lon }
                scope.launch(Dispatchers.IO) {
                    try { streetNames.warm(turns) } catch (e: Exception) {
                        Problems.warn("voice", "Street names of the route not read ahead", e)
                    }
                }
            }
        }
        return if (streetNamesOn) streetNames else null
    }
    private var streetNamesVersion = Int.MIN_VALUE
    private var streetNamesOn = false
    private val streetNames by lazy {
        com.onpath.app.navigation.TileStreetNames({ baseMapFile() }, { com.onpath.strings.Txt.language() })
    }

    /** The base map with the z14 names: the map store's generation, else the region package in the data folder. */
    private fun baseMapFile(): File? =
        AppCells.get(this).mapDir()?.let { File(it, "base.pmtiles") }?.takeIf { it.isFile }
            ?: File(DataFiles(this).dir, "base.pmtiles").takeIf { it.isFile }

    /** What the voice said this tour goes with the tour ([TRIP_FILE]): written when it changed ("Los geht's" once). */
    private fun saveVoice() { if (voice.memory() != voiceSaved) saveTrip() }

    // ---- heights above sea level ([SeaLevel]) ----
    @Volatile private var geoid: SeaLevel.Offset? = null
    @Volatile private var geoidJob = false
    private val geoidExec by lazy { Executors.newSingleThreadExecutor() }

    private fun seaLevelHeight(loc: Location, nowEl: Long): Double? {
        if (firstFixElapsed == 0L) firstFixElapsed = nowEl
        val ell = if (loc.hasAltitude()) loc.altitude else null
        val msl = if (Build.VERSION.SDK_INT >= 34 && loc.hasMslAltitude()) loc.mslAltitudeMeters else null
        if (ell != null && msl == null && Build.VERSION.SDK_INT >= 34 && !geoidJob && SeaLevel.needsOffset(geoid, loc.latitude, loc.longitude)) {
            geoidJob = true
            val copy = Location(loc)
            // the converter reads its geoid data from disk: never on the main thread
            geoidExec.execute {
                try {
                    AltitudeConverter().addMslAltitudeToLocation(applicationContext, copy)
                    if (copy.hasMslAltitude()) {
                        geoid = SeaLevel.Offset(copy.latitude, copy.longitude, copy.altitude - copy.mslAltitudeMeters)
                        Problems.trace("gps", "Geoid offset here: ${"%.1f".format(geoid!!.metres)} m (heights now above sea level)")
                    }
                } catch (e: Exception) {
                    Problems.warn("gps", "Sea-level height not available; heights stay as the GPS gives them", e)
                } finally { geoidJob = false }
            }
        }
        return SeaLevel.height(ell, msl, geoid, loc.latitude, loc.longitude, nowEl - firstFixElapsed)
    }


    /** Plays [pattern] through [Cues]; false when the phone has no vibrator or it failed (reported). */
    private fun vibrate(pattern: LongArray = OFF_ROUTE_VIBRATION, what: String = "alert"): Boolean = Cues.vibrate(this, pattern, what)

    /**
     * The off-route notification carries the same question as the screen ("Take new route" / "Keep original").
     * Ongoing: it stays until answered or until the user is back on the route. Posted with sound once per
     * off-route event (our own vibration comes with it), then updated silently. No double question (owner 2026-10-31):
     * while the app is on screen its box asks – the notification then goes on the quiet navigation channel (lock
     * screen, no heads-up); a heads-up only when the app is not on screen ([TourChannels.forQuestion]). A change of
     * visibility re-posts it on the other channel (still only alerting once).
     */
    private fun updateAlert() {
        val nav = navigator
        // Plan is silent (owner 2026-11-03): an open question has no notification there; Navigate asks again
        val pr = nav?.prompt?.takeIf { GuidanceGate.offRouteNotification(planQuiet(), paused) }
        if (pr == null) {
            if (alertKey != null) { alertKey = null; nm().cancel(ALERT_ID) }
            return
        }
        val hint = NavText.toRoute((nav ?: return).toRoute)
        // never on the route yet (owner 2026-10-31): the far start is calm – always the quiet navigation channel
        val channel = if (pr.offRoute) TourChannels.forQuestion(AppVisibility.visible) else TourChannels.NAVIGATION
        val key = when (pr) {
            is NavPrompt.Question -> "q${pr.id}"
            is NavPrompt.FarStart -> "f${pr.id}${if (pr.searching) "s" else ""}${if (pr.tooFar) "x" else ""}"
            is NavPrompt.LeadFailed -> "e${pr.id}"
            is NavPrompt.MidStart -> "m${pr.id}${if (pr.searching) "s" else ""}"
            else -> pr.javaClass.simpleName
        } + "@" + channel
        val now = SystemClock.elapsedRealtime()
        if (key == alertKey && now - alertPosted < 15_000) return
        alertKey = key; alertPosted = now
        try {
            val text = when (pr) {
                is NavPrompt.Question -> NavText.question(pr)
                is NavPrompt.FarStart, is NavPrompt.LeadFailed, is NavPrompt.MidStart -> NavText.state(pr)
                else -> hint ?: follow?.first?.let { Txt.s(Res.string.nav_back_to, it) } ?: Txt.s(Res.string.nav_back_to_route)
            }
            val b = NotificationCompat.Builder(this, channel)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(NavText.title(pr))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setPriority(if (channel == TourChannels.QUESTION) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
                .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC) // answerable on the lock screen
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(openAppIntent())
            // an activity switch was asked for on the screen: no sound (the user is looking), the question stays
            if (pr is NavPrompt.Question && pr.switch != null) b.setSilent(true)
            // never on the route yet (owner 2026-10-31): a calm question – no sound, no vibration, no popup
            if (!pr.offRoute) b.setSilent(true).setPriority(NotificationCompat.PRIORITY_DEFAULT)
            if (pr is NavPrompt.FarStart && !pr.searching) {
                if (!pr.tooFar) b.addAction(0, NavText.LEAD, actionIntent(RecordingCommand.leadThere(pr.id), 13))
                b.addAction(0, NavText.JUST_RECORD, actionIntent(RecordingCommand.justRecord(pr.id), 14))
            } else if (pr is NavPrompt.MidStart && !pr.searching) {
                // "Zu ① führen" / "Hier einsteigen" (owner 2026-11-03), answerable on the lock screen like the far start
                b.addAction(0, NavText.MID_LEAD, actionIntent(RecordingCommand.leadThere(pr.id), 16))
                b.addAction(0, NavText.MID_JOIN, actionIntent(RecordingCommand.joinHere(pr.id), 17))
            } else if (pr is NavPrompt.LeadFailed) {
                b.addAction(0, Txt.s(Res.string.common_ok), actionIntent(RecordingCommand.leadFailedOk(pr.id), 15))
            } else if (pr is NavPrompt.Question && pr.via != null) {
                // New route (via the stop) · Without stop · Keep original (one question shape, owner 2026-11-01). Three actions
                // share one row and Android cuts long labels: the short skip label, the text names the stop.
                b.addAction(0, NavText.TAKE, actionIntent(RecordingCommand.takeVia(pr.id), 12))
                b.addAction(0, NavText.SKIP_SHORT, actionIntent(RecordingCommand.takeRoute(pr.id), 10))
                b.addAction(0, NavText.KEEP, actionIntent(RecordingCommand.keepRoute(pr.id), 11))
            } else if (pr is NavPrompt.Question) {
                b.addAction(0, NavText.TAKE, actionIntent(RecordingCommand.takeRoute(pr.id), 10))
                b.addAction(0, NavText.KEEP, actionIntent(RecordingCommand.keepRoute(pr.id), 11))
            }
            nm().notify(ALERT_ID, b.build())
        } catch (e: SecurityException) {
            Problems.warn("navigation", "Off-route notification refused (notification permission?); question only shown in the app", e)
        }
    }


    /** In Plan with the screen off and walking on (Chriss 2026-12-03): one reminder, never back to Navigate by itself ([PlanWalkWatch]). */
    private val planWalk = PlanWalkWatch()

    private fun setPaused(p: Boolean) {
        if (tourId < 0) return
        if (paused == p) return
        paused = p
        pausedSinceMs = if (p) System.currentTimeMillis() else null
        if (!p) { seg++; last = null; moveWatch.start(SystemClock.elapsedRealtime()); gpsWatchdog.resumed(SystemClock.elapsedRealtime()) } // resume = new segment, distance not bridged
        // Battery: a pause records nothing – GPS runs slowly (never off (owner): walking on with the pause still on
        // is noticed by PauseWatch), the wake lock rests until Resume.
        pauseWatch.reset()
        restGps.reset() // the pause has its own rate; after Resume the standing-still minute starts anew
        nm().cancel(PAUSE_ALERT_ID)
        if (p) {
            tracker.setInterval(PauseWatch.GPS_MS)
            try { wakeLock?.let { if (it.isHeld) it.release() } } catch (e: Exception) { Problems.warn("recording", "Wake lock not released on pause", e) }
        } else {
            tracker.setInterval(RestWatch.normalMs())
            acquireWakeLock()
        }
        tracker.start() // GPS was off after an hour lying still ([RestWatch.OFF]): a pause or resume runs it again (no-op while running)
        trip.onPause() // a pause is not a break (its time is not in elapsedS anyway)
        saveTrip()
        navigator?.onGpsLost() // no fixes while paused: timers start from zero again
        updateAlert() // "Pause heißt Ruhe": an open navigation question's notification goes now and comes back after Weiter
        safeDb("stats") { db.updateStats(tourId, distance, ascent, descent, elapsedS.toDouble(), "active") }
        publish(force = true)
    }

    /**
     * Ends the tour. [startId] = the STOP command's: the service stops only when no newer start came since – End and
     * Los geht's within milliseconds queue the new START before this runs, and a plain stopSelf() then ended the
     * service that had just begun the new tour (its GPS off until Continue; CoreFieldE2ETest.endAndANewStart…).
     */
    private fun finish(startId: Int) {
        try { AppCells.get(this).apply { tourInBackground = false; holdUpdates = false } } catch (e: Exception) {
            Problems.warn("cells", "Map areas loaded during the tour not released; they join at the next app start", e)
        }
        if (tourId >= 0) {
            if (pointQueue.size > 0) writePoints() // the last waiting points, if the storage is back
            climb.flush().let { (up, down) -> ascent += up; descent += down }
            saveStats("done")
            // bus / car / lift (docs/design/vehicle-detection.md): the choice made at End tour is applied now – or the
            // rides are only marked. The points stay as recorded; never throws (failures reported, tour as recorded).
            val parts = RideApply.finish(TourDbRides(db), tourId,
                TourStats(distance, ascent, descent, elapsedS.toDouble()), System.currentTimeMillis(),
                timeActivity())
            _finishedParts = parts
            // GPX copy in Documents/OnPath (backup/Backups): on its own thread, never holds up the end of the tour
            Backups.tourChanged(this, tourId)
            parts.forEach { Backups.tourChanged(this, it) }
            try {
                TourTimesStore(File(filesDir, TourTimesStore.FILE))
                    .put(tourId, tourTimes().copy(startMs = tourMeta?.second, endMs = System.currentTimeMillis()))
                // learning per tour only (owner): this tour's pace ends with it (after the writes still waiting)
                tripWriter.delete()
            } catch (e: Exception) { Problems.error("time", "Tour times could not be saved at tour end", e) }
            _finished.value = tourId
        }
        tourId = -1
        tracker.stop()
        restGps.reset()
        tracker.setInterval(RestWatch.normalMs()) // a tour ended while paused / resting must not start the next one slowly
        cancelReroute()
        scope.cancel()
        nm().cancel(ALERT_ID)
        nm().cancel(PAUSE_ALERT_ID); nm().cancel(WalkReminders.PLAN_WALK_ID)
        _state.value = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        wakeLock?.let { if (it.isHeld) it.release() }
        stopSelf(startId)
    }

    override fun onDestroy() {
        if (saverRegistered) try { unregisterReceiver(saverReceiver); saverRegistered = false } catch (e: Exception) {
            Problems.warn("recording", "Battery saver watch not removed", e)
        }
        // Process stays consistent: points are already in the DB; state stays "active"
        // unless finish() ran, so the app offers Continue / Save next time.
        cancelReroute()
        scope.cancel()
        routeExec.shutdown()
        speaker?.stop(); speaker = null
        try { terrain?.close() } catch (e: Exception) { Problems.warn("elevation", "Terrain file not closed", e) }
        terrain = null
        tracker.stop()
        motion.listen(false)
        wakeLock?.let { if (it.isHeld) it.release() }
        if (tourId >= 0) {
            if (pointQueue.size > 0) writePoints()
            safeDb("stats") { db.updateStats(tourId, distance, ascent, descent, elapsedS.toDouble(), "active") }
            saveTrip(wait = true)
        }
        tripExec.shutdown() // the waiting writes still run
        _state.value = null
        super.onDestroy()
    }

    private fun publish(force: Boolean = false) {
        if (tourId < 0) return
        _state.value = RecState(
            tourId, paused, distance, ascent, descent, elapsedS, gpsLost(),
            navigator?.state?.offM, navigator?.prompt != null, follow?.first, track.snapshot(),
            navigator?.state, tripTime(), saveFailed, hadGpsFix = lastGoodFixElapsed > 0, gpsQuiet = gpsQuiet(),
            gpsStill = gpsLost() && noGpsLine() == NoGpsShow.Line.NONE,
            arrived = arrived, pausedSinceMs = pausedSinceMs, sensorStill = motion.still(SystemClock.elapsedRealtime()) == true,
        )
        // Battery: the clock runs by itself in the notification (chronometer); re-post only when what it says
        // changes (status, shown distance), at most every 5 s, and once a minute to keep the clock in step.
        val now = SystemClock.elapsedRealtime()
        navText = if (RecNotifText.showRouteLines(planQuiet())) navNotification() else null
        val key = notifStatus() + Format.distance(distance) + (follow?.first ?: "") + (navText?.let { it.title + it.text } ?: "") +
            tourPost().channel + planQuiet()
        // following: what the lock screen shows (next junction, time to go) changes often – at most every 10 s
        val minGap = if (navText != null) 10_000 else 5000
        if (force || (now - lastNotify > minGap && key != lastNotifyKey) || now - lastNotify > 60_000) {
            lastNotify = now
            lastNotifyKey = key
            try { nm().notify(tourPost().id, buildNotification()) } catch (e: SecurityException) {
                Problems.warn("recording", "Recording notification update refused (notification permission?)", e)
            }
        }
    }

    // ---- time estimate (docs/plan-time-estimate.md) ----

    private fun tripTime(): TripTime = try {
        trip.snapshot().also { reportEstimate(it) }
    } catch (e: Exception) {
        Problems.error("time", "Trip time snapshot failed; showing elapsed time only", e)
        TripTime(elapsedS.toDouble(), 0.0)
    }

    /** "Estimate paused" is never silent (owner): reported once per pause in Settings → Diagnostics. */
    private fun reportEstimate(t: TripTime) {
        val why = t.pausedBecause.takeIf { t.state == EstimateState.PAUSED }
        if (why == estimatePaused) return
        estimatePaused = why
        when (why) {
            null -> Unit
            PauseReason.NO_GPS ->
                Problems.info("time", "Arrival estimate paused: no GPS fix for 2 min while recording")
            PauseReason.NO_PROGRESS ->
                Problems.warn("time", "Arrival estimate paused: moving for 2 min but the progress along the route did not change")
        }
    }

    private fun tourTimes(): TourTimes = trip.tourTimes(elapsedS.toDouble())

    /** The tour's stored activity; nothing stored → Hike, an unknown name → Hike with a warning (audit 2026-11-07). */
    private fun activityOf(name: String?) =
        com.onpath.app.debug.enumOr(name, Activity.HIKE, "recording")

    /** Activity the times are computed for: the navigated session's, else the recording's. */
    private fun timeActivity() = recorded.timeActivity(navigator?.session?.activity)

    /** The pace setting for [a] (same as the plan sheet; learning per tour only, nothing stored across tours). */
    private fun priorFor(a: Activity): Factors = try {
        TimeEstimate.planFactors(a, settings ?: Prefs(this).settings)
    } catch (e: Exception) {
        Problems.warn("time", "Pace factors could not be computed; using neutral pace", e)
        Factors.ONE
    }

    /** The navigated line changed (start, re-route, back on the original): new times, learned factors stay. */
    private fun timeLine() {
        try {
            val nav = navigator
            trip.setPrior(priorFor(timeActivity()))
            // a new line: "not on route" until the position is matched on it (never "the whole line from its start")
            trip.setLine(nav?.session?.active?.let { RouteTimes.of(it, nav.session.activity) },
                nav?.detector?.shownAlongM)
        } catch (e: Exception) { Problems.error("time", "Trip times could not be set for the navigated line", e) }
    }

    /** The trip file's disk work (an fsync) on its own thread, not in the main-thread tick (field 2026-11-07, 695 ms). */
    private val tripExec by lazy { Executors.newSingleThreadExecutor { r -> Thread(r, "onpath-trip-file") } }
    private val tripWriter by lazy {
        LatestFileWriter(File(filesDir, TRIP_FILE), tripExec) { e ->
            Problems.error("time", "Trip pace file could not be saved (break time may be lost on restart)", e)
        }
    }

    /**
     * Trip state of the running tour, written atomically (crash / restart keeps the break time). Built here, written on
     * [tripExec] ([LatestFileWriter]); [wait] = the service is going away: on disk before this returns.
     */
    private fun saveTrip(wait: Boolean = false) {
        if (tourId < 0) return
        tripSaved = SystemClock.elapsedRealtime()
        try {
            val m = voice.memory()
            val o = JSONObject().put("tour", tourId).put("trip", trip.toJson()).putOpt("arrivedToken", arrivedToken)
                .put("arrivalAway", arrivalGate.away)
                .put("voice", JSONObject()
                .put("started", m.started).putOpt("offRoute", m.offRouteSaidMs).putOpt("noGps", m.noGpsSaidMs)
                .putOpt("arrived", m.arrivedSaidMs))
            if (wait) tripWriter.writeAndWait(o.toString()) else tripWriter.write(o.toString())
            voiceSaved = m
        } catch (e: Exception) { Problems.error("time", "Trip pace file could not be saved (break time may be lost on restart)", e) }
    }

    private fun loadTrip() {
        val prior = priorFor(recorded.activity)
        trip = try {
            val o = JSONObject(File(filesDir, TRIP_FILE).readText())
            if (o.optLong("tour", -1) == tourId) {
                arrivedToken = if (o.has("arrivedToken")) o.optLong("arrivedToken") else null
                arrivalGate.restoreAway(o.optBoolean("arrivalAway"))
                o.optJSONObject("voice")?.let { v ->
                    fun ms(k: String) = if (v.has(k)) v.optLong(k) else null
                    val m = VoiceGuide.Memory(v.optBoolean("started"), ms("offRoute"), ms("noGps"), ms("arrived"))
                    voice.continueTour(m); voiceSaved = m
                    if (m.started) Problems.trace("voice", "Tour continued after a restart: the start sentence was said already")
                }
                TripPace.fromJson(o.optJSONObject("trip"), prior)
            } else TripPace(prior)
        } catch (_: FileNotFoundException) {
            TripPace(prior) // expected: no trip file yet (first start or older tour)
        } catch (e: Exception) {
            Problems.warn("time", "Trip pace file unreadable; trip times start fresh", e)
            TripPace(prior)
        }
        trip.onPause() // the service was gone for a while: start a new stop / piece
    }

    private fun nm() = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun actionIntent(command: RecordingCommand, code: Int): PendingIntent = PendingIntent.getService(
        this, code, command.intent(this),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private var lastNotifyKey = ""
    /** Lock-screen text while a route is followed; null = plain recording notification. */
    private var navText: NavNotification.Text? = null

    private fun navNotification(): NavNotification.Text? = try {
        val st = navigator?.state
        if (arrived && st != null) NavNotification.arrived()
        else if (st == null || st.line.size < 2) null else {
            val along = st.shownAlongM
            val toGo = along?.let { (Geo.length(st.line) - it).coerceAtLeast(0.0) }
            val t = _state.value?.time
            val ok = t?.state == EstimateState.OK
            NavNotification.of(notifStatus(),
                junctions.nextAheadText(st.line, st.version, along), toGo,
                t?.toGoS?.takeIf { ok }, t?.arrivalMs?.takeIf { ok },
                distance = { Format.distance(it) }, duration = { Format.duration(it) })
        }
    } catch (e: Exception) {
        Problems.warn("recording", "Lock-screen route info not built; plain recording notification", e)
        null
    }

    /** The status word (app language); NavNotification compares it with nav_status_recording. */
    private fun notifStatus() = when {
        paused -> Txt.s(Res.string.nav_status_paused)
        // lying still by the motion sensor: nothing about GPS here either (owner 2026-11-02: "wenn das Handy still liegt
        // … sollte es auch nicht anzeigen") – the notification says "Recording" as usual
        // in Plan nothing about GPS either (owner 2026-11-06 23:35) – Navigate says it again
        tourId >= 0 && NoGpsShow.notifSearching(gpsLost(), noGpsLine(), planQuiet()) -> Txt.s(Res.string.nav_status_searching_gps)
        navigator?.prompt?.offRoute == true -> Txt.s(Res.string.nav_off_route)
        else -> Txt.s(Res.string.nav_status_recording)
    }

    /**
     * Following a route: the "navigation" channel (shown on the lock screen, still silent); a plain recording: the
     * quiet "recording" channel. Same id either way – a switch is an update, the service keeps running.
     */
    private fun tourPost() = TourChannels.forTour(followingRoute = navigator != null && routeChannelOk)
    /** The "navigation" channel exists (a missing channel would make startForeground throw). */
    private var routeChannelOk = false

    private fun buildNotification(): Notification {
        val status = notifStatus()
        val b = NotificationCompat.Builder(this, tourPost().channel)
            .setSmallIcon(R.drawable.ic_notification)
            // running: distance + a system-run clock (no re-post every second); paused: the clock stands still
            .setContentTitle(if (paused) "${Format.distance(distance)} · ${Format.clock(elapsedS)}" else Format.distance(distance))
            .setShowWhen(!paused)
            .setUsesChronometer(!paused)
            .setWhen(System.currentTimeMillis() - elapsedS * 1000)
            .setContentText(RecNotifText.line(status, follow?.first, planQuiet(),
                { s, name -> Txt.s(Res.string.nav_notif_following, s, name) }, Txt.s(Res.string.nav_notif_paused_in_plan)))
            // readable on the lock screen (owner); no button here ends a tour
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openAppIntent())
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        navText?.let { n ->
            // following a route: next junction / distance to go as the title, time to go · arrival · distance below
            b.setContentTitle(n.title).setContentText(n.text).setUsesChronometer(false).setShowWhen(false)
                .setStyle(NotificationCompat.BigTextStyle().bigText(n.text + "\n" +
                    Txt.s(Res.string.nav_notif_recorded, Format.distance(distance), Format.clock(elapsedS))))
        }
        if (paused) b.addAction(0, Txt.s(Res.string.common_resume), actionIntent(RecordingCommand.resume, 2))
        else b.addAction(0, Txt.s(Res.string.nav_pause), actionIntent(RecordingCommand.pause, 1))
        // No "Stop & save" here (owner: ending a tour must be deliberate) – one tap on the lock screen or
        // in the pocket would end the recording. Ending is in the app, with a question first.
        return b.build()
    }

    companion object {
        /** T5 in the background: checked every this many metres on a tour; routing data within this margin. */
        const val T5_STEP_M = 300.0
        const val T5_ROUTING_MARGIN_M = 5_000.0
        const val ACTION_START = RecordingWire.ACTION_START
        const val ACTION_PAUSE = RecordingWire.ACTION_PAUSE
        const val ACTION_RESUME = RecordingWire.ACTION_RESUME
        const val ACTION_STOP = RecordingWire.ACTION_STOP
        const val ACTION_FOLLOW_CHANGED = RecordingWire.ACTION_FOLLOW_CHANGED
        /** App switched mode: [EXTRA_ON] true = Navigate (off-route checks on), false = Plan. */
        const val ACTION_NAVIGATING = RecordingWire.ACTION_NAVIGATING
        const val EXTRA_ON = RecordingWire.EXTRA_ON
        /** Off-route / re-routing settings changed (no new session). */
        const val ACTION_SETTINGS = RecordingWire.ACTION_SETTINGS
        /** Answer to the off-route question [EXTRA_QUESTION] (app button or notification action). */
        const val ACTION_TAKE_ROUTE = RecordingWire.ACTION_TAKE_ROUTE
        const val ACTION_KEEP_ROUTE = RecordingWire.ACTION_KEEP_ROUTE
        const val ACTION_TAKE_VIA = RecordingWire.ACTION_TAKE_VIA
        /** Never on the route yet (owner 2026-10-31): "Route starts 31 km away" – Guide me / Just record; OK on "no way". */
        const val ACTION_LEAD_THERE = RecordingWire.ACTION_LEAD_THERE
        const val ACTION_JUST_RECORD = RecordingWire.ACTION_JUST_RECORD
        const val ACTION_CANCEL_LEAD = RecordingWire.ACTION_CANCEL_LEAD
        const val ACTION_LEAD_FAILED_OK = RecordingWire.ACTION_LEAD_FAILED_OK
        const val ACTION_JOIN_HERE = RecordingWire.ACTION_JOIN_HERE
        const val EXTRA_QUESTION = RecordingWire.EXTRA_QUESTION
        /** Activity check: a proposed session for another activity is in ActivityCheck.PROPOSAL_FILE ([EXTRA_TIME_S] = its time). */
        const val ACTION_PROPOSE_SWITCH = RecordingWire.ACTION_PROPOSE_SWITCH
        const val EXTRA_TIME_S = RecordingWire.EXTRA_TIME_S
        /** With ACTION_FOLLOW_CHANGED ("Continue navigation"): check the next fix at once and ask when off route. */
        const val EXTRA_CHECK_NOW = RecordingWire.EXTRA_CHECK_NOW
        /** Speak an app event ([EXTRA_SAY] = [SAY_ARRIVED] / [SAY_NO_DESTINATION]) when spoken directions are on. */
        const val ACTION_SAY = RecordingWire.ACTION_SAY
        const val EXTRA_SAY = RecordingWire.EXTRA_SAY
        const val SAY_ARRIVED = RecordingWire.SAY_ARRIVED
        const val SAY_NO_DESTINATION = RecordingWire.SAY_NO_DESTINATION
        /** "Continue navigation" with the same session: check the next fix at once. */
        const val ACTION_CHECK_NOW = RecordingWire.ACTION_CHECK_NOW
        const val EXTRA_CONTINUE_ID = RecordingWire.EXTRA_CONTINUE_ID
        const val EXTRA_ACTIVITY = RecordingWire.EXTRA_ACTIVITY
        /** T level (SAC 1..5) the tour is recorded at; missing = the stored one ([Prefs.sac]). */
        const val EXTRA_SAC = RecordingWire.EXTRA_SAC
        /** The tour's activity was switched in the app (free recording): [EXTRA_ACTIVITY] + [EXTRA_SAC] (L5). */
        const val ACTION_ACTIVITY_CHANGED = RecordingWire.ACTION_ACTIVITY_CHANGED

        /** T level of a new recorded tour: the one sent with the start ([extra] 1..5), else the [stored] one. */
        fun newTourSac(extra: Int, stored: Int): Int =
            LastActivity.sac(extra.takeIf { it in 1..5 }, stored)

        const val CHANNEL_REC = TourChannels.RECORDING
        /** Old off-route channel (vibrated by itself); deleted, see [CHANNEL_NAV]. */
        private const val CHANNEL_ALERT_OLD = "offroute"
        /** Off-route question: high importance with sound, no channel vibration (the service vibrates once itself). */
        const val CHANNEL_NAV = TourChannels.QUESTION
        val OFF_ROUTE_VIBRATION = longArrayOf(0, 400, 200, 400, 200, 600)
        internal const val ALERT_ID = 43
        internal const val PAUSE_ALERT_ID = 44
        /**
         * "Recording cannot be saved" / "Recording stopped" (one slot: the newer problem wins). Its own id (review M1: it
         * shared 44 with the pause reminder, so Pause / Resume cancelled the save warning for good).
         */
        internal const val SAVE_FAIL_ID = 46

        const val GAP_MS = 30_000L          // no fix for 30 s -> new segment
        /** Trip state (breaks, pace learning) of the running tour. */
        const val TRIP_FILE = "trip-pace.json"

        private val _state = MutableStateFlow<RecState?>(null)
        val state: StateFlow<RecState?> = _state
        private val _finished = MutableStateFlow<Long?>(null)
        /** Id of the last tour stopped (the app shows a summary, then says [finishedSeen]). */
        val finished: StateFlow<Long?> = _finished
        /** Tours split off the last stopped tour ("Split into two tours"); set before [finished]. */
        @Volatile private var _finishedParts: List<Long> = emptyList()
        private val _startFailed = MutableStateFlow<String?>(null)
        /** Why the service stopped by itself (plain text; the app shows it and says [startFailedSeen]). */
        val startFailed: StateFlow<String?> = _startFailed

        // The app's side of the three values above goes through RecordingClient; they are written only in this file.
        internal fun finishedSeen() { _finished.value = null }
        internal fun startFailedSeen() { _startFailed.value = null }
        /** The split-off tours of the last stopped tour, handed out once. */
        internal fun takeFinishedParts(): List<Long> = _finishedParts.also { _finishedParts = emptyList() }

        fun createChannels(context: Context) {
            if (Build.VERSION.SDK_INT < 26) return
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_REC, Txt.s(Res.string.nav_channel_recording), TourChannels.recordingSpec.importance).apply {
                    description = Txt.s(Res.string.nav_channel_recording_desc)
                }
            )
            // following a route: on the lock screen (importance DEFAULT, Android 14+ hides silent ones there) but
            // never a sound, buzz, light or heads-up popup – TourChannels.navigationSpec
            val nav = TourChannels.navigationSpec
            nm.createNotificationChannel(
                NotificationChannel(nav.id, Txt.s(Res.string.nav_channel_navigation), nav.importance).apply {
                    description = Txt.s(Res.string.nav_channel_navigation_desc)
                    if (!nav.sound) setSound(null, null)
                    enableVibration(nav.vibration)
                    if (!nav.vibration) vibrationPattern = null
                    enableLights(nav.lights)
                    if (nav.lockScreenPublic) lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
            )
            runCatching { nm.deleteNotificationChannel(CHANNEL_ALERT_OLD) } // expected to be harmless: old channel may not exist
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_NAV, Txt.s(Res.string.nav_channel_off_route), NotificationManager.IMPORTANCE_HIGH).apply {
                    description = Txt.s(Res.string.nav_channel_off_route_desc)
                    enableVibration(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
            )
        }

        /** The app sends through [RecordingClient] (typed commands); this plain form is for the E2E tests. */
        fun send(context: Context, action: String, configure: Intent.() -> Unit = {}) =
            deliver(context, action, Intent(context, RecordingService::class.java).setAction(action).apply(configure))

        internal fun send(context: Context, command: RecordingCommand) = deliver(context, command.action, command.intent(context))

        private fun deliver(context: Context, action: String, i: Intent) {
            try {
                if (action == ACTION_START) ContextCompat.startForegroundService(context, i)
                else context.startService(i)
            } catch (e: Exception) {
                Problems.error("recording", "Recording service command could not be delivered ($action)", e)
            }
        }
    }
}
