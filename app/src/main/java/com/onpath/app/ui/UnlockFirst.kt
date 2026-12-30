package com.onpath.app.ui

import android.app.Activity
import android.app.KeyguardManager
import android.os.Build
import com.onpath.app.debug.Problems

/**
 * Navigate → Plan while the phone is locked: unlock first (Plan shows routes and settings); unlocked → Plan at once.
 * Without the unlock (cancelled) the navigation stays.
 */
fun Activity.leaveNavigate(toPlan: () -> Unit) = unlockFirst("Plan", evenOnError = true, toPlan)

/** [act] only on an unlocked phone: Navigate shows over the lock screen, and a press in the pocket must not do it (R-10). [evenOnError]: also when the unlock cannot be asked for. */
fun Activity.unlockFirst(what: String, evenOnError: Boolean, act: () -> Unit) {
    val km = getSystemService(KeyguardManager::class.java)
    if (km == null || !km.isKeyguardLocked || Build.VERSION.SDK_INT < 26) { act(); return }
    try {
        km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() { act() }
            override fun onDismissCancelled() { Problems.trace("app", "Unlock for $what cancelled – Navigate stays") }
            override fun onDismissError() { Problems.info("app", "Unlock for $what failed – Navigate stays") }
        })
    } catch (e: Exception) {
        Problems.warn("app", "Unlock request failed ($what)${if (evenOnError) "; done anyway" else ""}", e)
        if (evenOnError) act()
    }
}
