package com.onpath.app.e2e.suite

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.onpath.app.e2e.E2EBase
import org.junit.Test
import org.junit.runner.RunWith

/** Helper branch only (never merge): flow 1's search step alone, on GitHub's emulator. */
@RunWith(AndroidJUnit4::class)
class SearchStepE2ETest : E2EBase() {
    @Test fun townsAndRestaurantOnTop() {
        launch()
        SearchPlacesSteps(hands).townsAndRestaurantOnTop()
    }
}
