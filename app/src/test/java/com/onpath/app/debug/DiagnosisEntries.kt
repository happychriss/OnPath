package com.onpath.app.debug

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.onpath.app.MainActivity

/** The ways into „An OnPath senden“, read as Android reads them from the built manifest: there in „OnPath Test“, not in the Play app. */
object DiagnosisEntries {
    fun shareTargets(app: Context, mimeType: String): List<String> = app.packageManager
        .queryIntentActivities(Intent(Intent.ACTION_SEND).setType(mimeType).setPackage(app.packageName), PackageManager.MATCH_DEFAULT_ONLY)
        .map { it.activityInfo.name }

    fun shortcuts(app: Context): Boolean = app.packageManager
        .getActivityInfo(ComponentName(app, MainActivity::class.java), PackageManager.GET_META_DATA)
        .metaData?.containsKey("android.app.shortcuts") == true
}
