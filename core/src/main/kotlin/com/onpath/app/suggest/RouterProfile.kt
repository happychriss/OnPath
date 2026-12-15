package com.onpath.app.suggest

import com.onpath.app.routing.Activity
import com.onpath.app.routing.MarkedTrails
import com.onpath.app.routing.RouterRules
import java.io.File

/**
 * The routing profile of an activity exactly as the app routes with it: the same .brf ([RouterRules.profileFile]) and
 * the same parameters (SAC limit, e-bike power …), so the network's "allowed" is the router's verdict (a suggestion must
 * never use a way navigation refuses). Kept apart from [NetReader] so the reader compiles without the app's routing code
 * (bench tools).
 */
object RouterProfile {
    /** [profileDir] = where the app keeps lookups.dat and the .brf files (BRouterEngine copies them from the assets). */
    fun of(profileDir: File, activity: Activity, sacLimit: Int, trails: Int = MarkedTrails.STANDARD): NetReader.Profile =
        NetReader.Profile(File(profileDir, RouterRules.profileFile(activity)), RouterRules.keyValues(activity, sacLimit, trails))
}
