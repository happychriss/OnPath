package com.onpath.app.ui.tour

import com.onpath.app.ui.AppViewModel

/** The app's [FollowPrefs]: the follow flag in the preferences. */
class AppFollowPrefs(private val vm: AppViewModel) : FollowPrefs {
    override var followIsTrack: Boolean
        get() = vm.prefs.followIsTrack
        set(v) { vm.prefs.followIsTrack = v }
}
