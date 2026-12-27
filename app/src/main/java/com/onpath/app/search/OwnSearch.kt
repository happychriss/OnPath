package com.onpath.app.search

import com.onpath.app.BuildConfig
import com.onpath.app.debug.BuildName
import com.onpath.app.net.UserAgent

/**
 * Where OnPath's own place search ([OwnSearchProvider]) answers – the only online search there is. Its server is a test one
 * so far, for „OnPath Test“ only (owner): every other build has no address, asks nobody and finds what the phone knows.
 */
object OwnSearch {
    private const val TEST_URL = "https://search-test.free-your-pictures.org/api/"

    fun url(applicationId: String = BuildConfig.APPLICATION_ID): String? = TEST_URL.takeIf { BuildName.isTest(applicationId) }

    fun provider(url: String? = url()): SearchProvider? = url?.let { OwnSearchProvider(UserAgent.of(BuildConfig.VERSION_NAME), it) }
}
