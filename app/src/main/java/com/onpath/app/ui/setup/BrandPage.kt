package com.onpath.app.ui.setup

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.onpath.app.BuildConfig
import com.onpath.app.debug.Problems
import com.onpath.app.setup.Brand
import com.onpath.strings.*
import org.jetbrains.compose.resources.StringResource
import java.io.File

/**
 * The brand page's steps and its button (captain 2026-12-12 for Chriss: the app knows it runs on a Samsung, so the steps
 * stand in the app, not on a website). The button opens the brand's own page where it documents one and the phone has it
 * ([intents], asked with resolveActivity), else Android's App info. No permission, no exemption dialog.
 */
object BrandPage {
    /**
     * Samsung's list of apps that are never put to sleep – its documented deep link
     * (developer.samsung.com/mobile/app-management.html, activity_type 2 = never sleeping apps).
     */
    const val SAMSUNG_ACTION = "com.samsung.android.sm.ACTION_OPEN_CHECKABLE_LISTACTIVITY"
    const val SAMSUNG_PACKAGE = "com.samsung.android.lool"

    /** The brand's own page; null = it documents none (Xiaomi, Huawei, OnePlus), App info it is. */
    fun own(brand: Brand?): Intent? = when (brand) {
        Brand.SAMSUNG -> Intent(SAMSUNG_ACTION).setPackage(SAMSUNG_PACKAGE).putExtra("activity_type", 2)
        else -> null
    }

    fun appInfo(packageName: String) = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))

    /** What the button opens on this phone; [resolves] = the phone has that page. */
    fun intent(brand: Brand?, packageName: String, resolves: (Intent) -> Boolean): Intent =
        own(brand)?.takeIf(resolves) ?: appInfo(packageName)

    /** Opens it; a page that refuses goes on to App info. */
    fun open(ctx: Context, brand: Brand?) {
        val i = intent(brand, ctx.packageName) { it.resolveActivity(ctx.packageManager) != null }
        Problems.trace("setup", "Brand page button ($brand) opens ${i.action}")
        try { ctx.startActivity(i) } catch (e: Exception) {
            Problems.warn("ui", "Could not open ${i.action}", e)
            if (i.action != Settings.ACTION_APPLICATION_DETAILS_SETTINGS) try { ctx.startActivity(appInfo(ctx.packageName)) } catch (e: Exception) {
                Problems.warn("ui", "Android app settings could not be opened", e)
            }
        }
    }

    /** The steps in order, each a path through the phone's settings (docs/design/onboarding-phone-check.md §6). */
    fun steps(brand: Brand): List<StringResource> = when (brand) {
        Brand.SAMSUNG -> listOf(Res.string.setup_brand_samsung_1, Res.string.setup_brand_samsung_2, Res.string.setup_brand_samsung_3)
        Brand.XIAOMI -> listOf(Res.string.setup_brand_xiaomi_1, Res.string.setup_brand_xiaomi_2, Res.string.setup_brand_lock)
        Brand.HUAWEI -> listOf(Res.string.setup_brand_huawei_1, Res.string.setup_brand_huawei_2, Res.string.setup_brand_huawei_3)
        Brand.ONEPLUS -> listOf(Res.string.setup_brand_oneplus_1, Res.string.setup_brand_lock)
    }

    /**
     * Debug builds only: plays another brand (pictures from the emulator, a brand nobody has here):
     *   adb shell run-as com.onpath.app.test sh -c 'echo samsung > files/debug-brand'   # then reopen the app
     */
    const val FILE = "debug-brand"

    fun manufacturer(ctx: Context): String = played(ctx.filesDir) ?: Build.MANUFACTURER ?: ""

    private fun played(dir: File): String? = try {
        if (BuildConfig.DEBUG) File(dir, FILE).takeIf { it.exists() }?.readText()?.trim()?.takeIf { it.isNotEmpty() } else null
    } catch (e: Exception) {
        Problems.info("setup", "$FILE not readable", e)
        null
    }
}
