package com.onpath.app.ui.setup

import android.provider.Settings
import com.onpath.app.setup.Brand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.annotation.SQLiteMode

/** The brand page: the steps stand in the app, the button opens the brand's page or App info (captain 2026-12-12). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
@LooperMode(LooperMode.Mode.LEGACY)
@SQLiteMode(SQLiteMode.Mode.LEGACY) // as UpdatePermissionBackTest: native SQLite breaks Paparazzi in the same test JVM
class BrandPageTest {
    private val pkg = "com.onpath.app"

    @Test fun samsungOpensItsListOfAppsThatNeverSleep() {
        val i = BrandPage.intent(Brand.SAMSUNG, pkg) { true }
        assertEquals("com.samsung.android.sm.ACTION_OPEN_CHECKABLE_LISTACTIVITY", i.action)
        assertEquals("com.samsung.android.lool", i.`package`)
        assertEquals(2, i.getIntExtra("activity_type", -1))
    }

    @Test fun aSamsungWithoutThatPageOpensAppInfo() = appInfo(Brand.SAMSUNG, resolves = false)

    @Test fun theOtherBrandsOpenAppInfo() = Brand.entries.filter { it != Brand.SAMSUNG }.forEach {
        assertNull(BrandPage.own(it))
        appInfo(it, resolves = true)
    }

    private fun appInfo(b: Brand, resolves: Boolean) {
        val i = BrandPage.intent(b, pkg) { resolves }
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, i.action)
        assertEquals("package:$pkg", i.data.toString())
    }

    @Test fun everyBrandHasItsSteps() = Brand.entries.forEach { assertTrue(it.name, BrandPage.steps(it).size in 2..3) }
}
