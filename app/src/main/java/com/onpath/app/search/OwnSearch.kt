package com.onpath.app.search

import com.onpath.app.BuildConfig
import com.onpath.app.debug.BuildName
import com.onpath.app.net.UserAgent

/**
 * Where OnPath's own place search ([OwnSearchProvider]) answers – the only online search there is. „OnPath Test“ asks the test
 * server, every other build the production one. The planner's addresses: SEARCH_HOST in web/host/wrangler.toml.
 */
object OwnSearch {
    private const val TEST_URL = "https://search-test.free-your-pictures.org/api/"

    /** The production service (set up only with the owner's word). While it does not answer, the app shows what the phone knows and says so. */
    private const val PRODUCTION_URL = "https://search.onpath.earth/api/"

    fun url(applicationId: String = BuildConfig.APPLICATION_ID): String = if (BuildName.isTest(applicationId)) TEST_URL else PRODUCTION_URL

    /** The page of the same service that names every source of its places (tools/search-trial). */
    fun sourcesUrl(applicationId: String = BuildConfig.APPLICATION_ID): String = url(applicationId).removeSuffix("api/") + "sources"

    fun provider(url: String = url()): SearchProvider = OwnSearchProvider(UserAgent.of(BuildConfig.VERSION_NAME), url)
}
