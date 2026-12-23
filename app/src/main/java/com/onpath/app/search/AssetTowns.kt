package com.onpath.app.search

import android.content.Context
import com.onpath.app.debug.Problems
import java.io.IOException

/** The world's towns from the app (assets/search/towns.bin), read at the first call; without the file the search runs without them. */
class AssetTowns(private val context: Context) : () -> TownList {
    private val list by lazy {
        try {
            TownList.read(context.assets.open("search/" + TownList.FILE).use { it.readBytes() })
        } catch (e: IOException) {
            Problems.warn("search", "Town list not in the app; searched without it", e); TownList.EMPTY
        }
    }

    override fun invoke(): TownList = list
}
