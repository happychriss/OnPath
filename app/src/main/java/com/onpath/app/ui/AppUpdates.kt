package com.onpath.app.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.onpath.app.data.Prefs
import com.onpath.app.debug.Problems
import com.onpath.app.ui.AppViewModel.UpdateState
import com.onpath.strings.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * App updates from GitHub Releases (F-OFF-06) – out of AppViewModel (review Arch 3, owner 2026-11-01), the same code:
 * the automatic / manual check, the download and the hand-over to the Android installer. The ViewModel owns it and
 * forwards its members (the UI and the emulator tests use them there); [UpdateState] stays in the ViewModel.
 * [recording] = a tour records (installing closes OnPath), [say] = a line where the user acted (updatePlace()),
 * [unsay] = takes a line back that is no longer true, [canInstall] = Android lets OnPath install apps ([com.onpath.app.update.AppUpdater.canInstall]).
 */
class AppUpdates(
    private val app: Application,
    private val scope: CoroutineScope,
    private val prefs: Prefs,
    private val recording: () -> Boolean,
    private val say: (String, NoticeKind) -> Unit,
    private val unsay: (String) -> Unit = {},
    private val canInstall: () -> Boolean = { com.onpath.app.update.AppUpdater.canInstall(app) },
) {
    var update by mutableStateOf<UpdateState>(UpdateState.Idle)
        internal set

    /**
     * The user tapped Install and was sent to Android's install-permission screen: when OnPath comes back with the
     * permission granted, the download starts once by itself ([backFromPermission]). Memory only – gone after a restart.
     */
    private var installAsked: Boolean? = null // the request's duringTourOk
    /** The version handed to Android's installer: OnPath back on screen with it still set = not installed (events.log). */
    private var installerOpenedFor: String? = null
    /** Release the user dismissed on the home screen (no nagging; still visible in Settings). */
    var updateDismissed by mutableStateOf<String?>(null)

    /**
     * Off in the Google Play build (BuildConfig.SELF_UPDATE, A-003) and hidden when Google Play installed the app –
     * Play handles updates then: no check, no download, no Settings → Updates.
     */
    val updatesEnabled: Boolean by lazy {
        com.onpath.app.BuildConfig.SELF_UPDATE && !com.onpath.app.update.AppUpdater.installedFromPlay(app)
    }

    fun check(manual: Boolean) {
        if (!updatesEnabled || update is UpdateState.Checking || update is UpdateState.Downloading) return
        val now = System.currentTimeMillis()
        if (!manual && !com.onpath.app.update.AppUpdater.dueForAutoCheck(prefs.updateCheckMs, now)) return
        if (manual) update = UpdateState.Checking
        scope.launch(Dispatchers.IO) {
            val result = try {
                val repo = com.onpath.app.BuildConfig.UPDATE_REPO
                val internal = prefs.internalUpdates
                val r = com.onpath.app.update.UpdateChoice.choose(
                    internal, running(internal),
                    fetchLatest = { com.onpath.app.update.AppUpdater.fetchLatest(repo) },
                    fetchList = { com.onpath.app.update.AppUpdater.fetchList(repo) },
                )
                prefs.updateCheckMs = now
                Problems.trace("update", "check (${if (manual) "manual" else "auto"}, internal=$internal, running " +
                    "${com.onpath.app.BuildConfig.VERSION_NAME}): ${r?.let { "offers v${it.version}" } ?: "up to date"}")
                if (r != null) UpdateState.Available(r) else UpdateState.UpToDate
            } catch (e: Exception) {
                Problems.trace("update", "check (${if (manual) "manual" else "auto"}) failed: ${e.javaClass.simpleName}")
                // Offline or GitHub unreachable: no user message for the automatic check, only the problem log.
                Problems.info("update", "Update check failed (offline or GitHub unreachable)", e)
                if (manual) UpdateState.Failed(Txt.s(Res.string.msg_update_check_failed)) else UpdateState.Idle
            }
            withContext(Dispatchers.Main) { update = result }
        }
    }

    /** The running app for [com.onpath.app.update.UpdateChoice]; the install time only matters with internal updates on. */
    private fun running(internal: Boolean) = com.onpath.app.update.UpdateChoice.Running(
        versionName = com.onpath.app.BuildConfig.VERSION_NAME,
        versionCode = com.onpath.app.BuildConfig.VERSION_CODE,
        installedAtMs = if (!internal) null else try {
            app.packageManager.getPackageInfo(app.packageName, 0).lastUpdateTime
        } catch (e: Exception) {
            Problems.warn("update", "Install time of the app unknown; no test build offered", e); null
        },
    )

    /** A tour is recording and the user tapped Install: ask first (installing closes OnPath, recording stops). */
    var askUpdateDuringTour by mutableStateOf(false)

    /** The tour question answered "after the tour" (or dismissed): nothing installs now – a line in events.log. */
    fun putOffUntilAfterTour() {
        if (!askUpdateDuringTour) return
        askUpdateDuringTour = false
        val v = (update as? UpdateState.Available)?.release?.version
        Problems.trace("update", "install${v?.let { " v$it" } ?: ""}: put off until after the tour")
    }

    /**
     * Downloads the update and opens the Android installer (the user confirms there). [from] = the Activity the tap came
     * from: the install-permission screen opens in OnPath's task, so Back returns to OnPath ([AppUpdater.permissionIntent]).
     */
    fun install(from: android.content.Context? = null, duringTourOk: Boolean = false) {
        if (!duringTourOk && recording()) {
            askUpdateDuringTour = true
            Problems.trace("update", "install tapped during a tour: asked first")
            return
        }
        askUpdateDuringTour = false
        val rel = (update as? UpdateState.Available)?.release ?: return
        installAsked = null
        if (!canInstall()) {
            say(Txt.s(Res.string.msg_update_allow_install), NoticeKind.INFO)
            val ctx = from ?: app
            try {
                ctx.startActivity(com.onpath.app.update.AppUpdater.permissionIntent(ctx))
                installAsked = duringTourOk
                Problems.trace("update", "install v${rel.version}: permission missing, Android's screen opened " +
                    "(${if (ctx is android.app.Activity) "in OnPath's task" else "own task"})")
            } catch (e: Exception) {
                Problems.warn("update", "Install-permission settings screen could not be opened", e)
            }
            return
        }
        Problems.trace("update", "install v${rel.version}: download started (${rel.apkSize} bytes, " +
            "sha256 ${rel.apkSha256?.take(12) ?: "unknown"})")
        update = UpdateState.Downloading(rel, 0)
        scope.launch(Dispatchers.IO) {
            try {
                val apk = com.onpath.app.update.AppUpdater.download(app, rel) { p ->
                    scope.launch(Dispatchers.Main) { if (update is UpdateState.Downloading) update = UpdateState.Downloading(rel, p) }
                }
                withContext(Dispatchers.Main) {
                    update = UpdateState.Available(rel)
                    Problems.trace("update", "install v${rel.version}: download done (${apk.length()} bytes, " +
                        "${rel.apkSha256?.let { "sha256 ${it.take(12)} matches" } ?: "no sha256 to check"})")
                    app.startActivity(com.onpath.app.update.AppUpdater.installIntent(app, apk))
                    installerOpenedFor = rel.version
                    Problems.trace("update", "install v${rel.version}: Android installer opened")
                }
            } catch (e: Exception) {
                Problems.trace("update", "install v${rel.version}: stopped (${e.javaClass.simpleName}), current version kept")
                Problems.warn("update", "Update download or installer start failed; current version kept", e)
                withContext(Dispatchers.Main) {
                    update = UpdateState.Available(rel)
                    say(Txt.s(Res.string.msg_update_download_failed), NoticeKind.ERROR)
                }
            }
        }
    }

    /**
     * OnPath is on screen again (Activity.onResume). After the install-permission screen: with the permission now
     * granted the requested update goes on by itself, once; without it nothing happens (no second hint). Either way the
     * request is used up.
     */
    fun backFromPermission(from: android.content.Context) {
        // an installed update restarts OnPath: back here with the installer's version still set = cancelled or failed there
        installerOpenedFor?.let { v ->
            installerOpenedFor = null
            Problems.trace("update", "back from Android's installer: v$v not installed (cancelled there or failed), current version kept")
        }
        val duringTourOk = installAsked ?: return
        installAsked = null
        val allowed = canInstall()
        Problems.trace("update", "back from the permission screen: ${if (allowed) "allowed, update goes on" else "not allowed, nothing done"}")
        if (!allowed) return
        unsay(Txt.s(Res.string.msg_update_allow_install)) // it goes on now: the progress shows instead
        install(from, duringTourOk)
    }
}
