package com.onpath.app.search

import com.onpath.app.BuildConfig
import com.onpath.app.debug.BuildName

/**
 * OnPath's own place search ([OwnSearchFirst]) is on trial in „OnPath Test“ only (owner 2026-12-25). Every other build has no
 * address for it and asks Photon as before – until the privacy text names it.
 */
object OwnSearch {
    private const val TEST_URL = "https://search-test.free-your-pictures.org/api/"

    fun url(applicationId: String = BuildConfig.APPLICATION_ID): String? = TEST_URL.takeIf { BuildName.isTest(applicationId) }
}
