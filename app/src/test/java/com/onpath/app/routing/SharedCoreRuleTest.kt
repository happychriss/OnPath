package com.onpath.app.routing

import com.onpath.app.testkit.Sources
import com.onpath.app.testkit.sourceFile
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Keeps the app's logic free of Android (owner: an iPhone version may come later, with one shared Kotlin
 * core – docs/design/multiplatform.md). The border of the module system guards what lives in `:core` (a plain JVM module:
 * the compiler and Animal Sniffer fail on android / maplibre; org.json and the BRouter jars are compile-only there), so the
 * old "no android / maplibre / btools / org.json in routing, navigation, time, rides, gpx, sync, setup" test is gone with the
 * move (umbau phase 1, piece D). What stays: the files of those packages (and the web-shared ones) that are still in `:app`.
 */
class SharedCoreRuleTest {
    /** Files of the shared-logic packages that still live in `:app` (package/name) – they must stay free of the platform. */
    private val appSide = listOf("map/ActivityLayers.kt", "sync/PlaceSync.kt", "rides/RideApply.kt")
    /** Files the old rule listed, in either module (the TourSplit test below reads them as code shared with the web). */
    private val files = appSide + listOf(
        "routing/PlanResult.kt", "routing/ProfileData.kt", "domain/PlanGaps.kt", "domain/RouteWarnings.kt", "data/Geo.kt",
        "data/RoutingDataNotice.kt", "routing/BreakdownRules.kt")
    private val platform = Regex("""\b(android|androidx|org\.maplibre|btools|org\.json)\.""")

    /**
     * JVM calls in :core that must go through a port (docs/design/multiplatform.md req. 2) – "may only shrink": the pattern, and
     * the files (below com/onpath/app) that may still hold it, each with its reason. Clock: only the driver itself.
     */
    private val jvmCallsInCore: List<Pair<Regex, Set<String>>> = listOf(
        Regex("""System\.(currentTimeMillis|nanoTime)""") to setOf("time/Clocks.kt"), // the clock port's JVM driver
        // HttpURLConnection / java.net.URL: the HTTP port (net/Http.kt) is the way; its JVM driver and the class 1 files (sync, live sharing, map download) may still hold it
        Regex("""\bjava\.net\.(HttpURLConnection|URL)\b""") to setOf(
            "net/JvmHttp.kt", // the HTTP port's JVM driver
            "plansync/HttpMailbox.kt", "live/HttpLiveBox.kt", "cells/CellApi.kt", "net/HttpDownload.kt", // class 1, own plan
        ),
        // java.io.File: 38 files, each with its reason; the list may only shrink. Disk (files/Disk.kt) is the port for whole small text files
        Regex("""\bjava\.io\.File\b""") to setOf(
            "files/JvmDisk.kt", // the file port's JVM driver
            "data/AtomicFiles.kt", "backup/TourBackup.kt", "data/LegFiles.kt", "data/DataImporter.kt", // class 1 (never lose a track), own plan
            "cells/CellStore.kt", "cells/MapCells.kt", "cells/AddressFetch.kt", "cells/CellApi.kt", "cells/PoiTilesJoin.kt", // class 1: map store, own plan
            "suggest/app/SuggestFetch.kt", "net/HttpDownload.kt", "domain/MapReload.kt", // class 1: map store / download, own plan
            "cells/GeoJsonMerge.kt", "cells/PmTiles.kt", "cells/PoiTiles.kt", "cells/RegionBounds.kt", "routing/Rd5Parts.kt", // streams / random access on map files
            "search/BaseMapPlaces.kt", "search/OfflineIndex.kt", "search/AddressSearch.kt", "navigation/StreetNames.kt", // read map files (random access / length stamps)
            "suggest/NetReader.kt", "suggest/RouterProfile.kt", "suggest/app/SuggestService.kt", "plansync/SyncRouting.kt", // read routing data (rd5 / profile files)
            "debug/EventLog.kt", "debug/Problems.kt", // the log files themselves (web: Problems has a stand-in)
            "data/FollowFile.kt", "data/SyncLater.kt", "navigation/FollowStore.kt", "navigation/NavSession.kt", // class 1: the follow / session file
            "recording/LatestFileWriter.kt", "time/TourTimesStore.kt", // class 1: recording (RecordingService hands a File), with A7
            "plansync/SyncFiles.kt", // small store of the sync (dir shared with the sync workers)
            "map/OverviewPictures.kt", "map/RouteThumbs.kt", "map/MapPictureGuard.kt", // small stores: file(uuid) is handed to the picture code, own slice
        ),
    )

    @Test fun sharedLogicStillInTheAppStaysFreeOfAndroid() {
        val coreRoot = Sources.appRoots.first { it.invariantSeparatorsPath.contains("core/src/main/kotlin") }
        val jvm = jvmCallsInCore.flatMap { (pattern, allowed) ->
            coreRoot.walkTopDown().filter { it.isFile && it.extension == "kt" }.flatMap { f ->
                val key = f.relativeTo(coreRoot).invariantSeparatorsPath
                if (key in allowed) emptyList() else f.readLines().mapIndexedNotNull { i, line ->
                    val code = line.substringBefore("//").trim()
                    if (code.startsWith("*") || code.startsWith("/*") || !pattern.containsMatchIn(code)) null else "$key:${i + 1}: $code"
                }
            }.toList()
        }
        assertEquals("JVM call in :core outside its port (Clocks.nowMs() / Clocks.nanos(); java.net.URL / HttpURLConnection → Http.request(); java.io.File: only the files listed in jvmCallsInCore, docs/design/multiplatform.md):\n" +
            jvm.joinToString("\n"), emptyList<String>(), jvm)

        val hits = appSide.flatMap { key ->
            val f = sourceFile(key)
            if (!f.isFile) listOf("$key: missing – update SharedCoreRuleTest.appSide (moved to :core? then drop it)")
            else f.readLines().mapIndexedNotNull { i, line ->
                val code = line.substringBefore("//").trim()
                if (code.startsWith("*") || code.startsWith("/*") || !platform.containsMatchIn(code)) null else "$key:${i + 1}: $code"
            }
        }
        assertEquals("Android / MapLibre / BRouter / org.json in shared logic – put it behind an interface in the app " +
            "layer instead (docs/design/multiplatform.md):\n" + hits.joinToString("\n"), emptyList<String>(), hits)
    }

    /**
     * Shared with the web planner's engine (TeaVM, `web/engine/build.gradle.kts` compiles the :core folder + app/web-shared-files.txt – owner: plans
     * and routes identical in browser and app): besides no Android, no reflection and no java.security (TeaVM has
     * neither; hashes use sync/Sha256). The engine build fails on java.security in code it reaches (checked 2026-11-19) but not on reflection (TeaVM accepts
     * Class.forName / getDeclared* at build time) and not at all in a file it does not reach – so this list stays by name.
     * Add a file here when WebApi reaches it.
     */
    private val webShared = listOf("gpx/PlanGpx.kt", "gpx/GpxWriter.kt", "gpx/SportType.kt", "routing/PlanPoints.kt",
        "routing/PlanEdits.kt", "routing/RoutingFingerprint.kt", "sync/SyncCrypto.kt", "data/RoutingDataNotice.kt",
        "routing/BreakdownRules.kt", "routing/LegCache.kt",
        // the BRouter adapter and its helper in BRouter's package (island retry without reflection, docs/design/web-planner.md)
        "routing/BRouterEngine.kt", "../../../btools/router/OnPathHints.java")
    private val notInTeaVm = Regex(
        """::class\.java|\.getClass\(\)|Class\.forName|kotlin\.reflect|java\.lang\.reflect|getDeclared|[sg]etAccessible|isAccessible|java\.security""")

    @Test fun webSharedFilesStayTeaVmFriendly() {
        val hits = webShared.flatMap { key ->
            val f = sourceFile(key)
            if (!f.isFile) listOf("$key: missing – update SharedCoreRuleTest.webShared")
            else f.readLines().mapIndexedNotNull { i, line ->
                val code = line.substringBefore("//").trim()
                if (code.startsWith("*") || code.startsWith("/*") || !notInTeaVm.containsMatchIn(code)) null else "$key:${i + 1}: $code"
            }
        }
        assertEquals("reflection / java.security in a file the web planner compiles:\n" + hits.joinToString("\n"), emptyList<String>(), hits)
    }

    /**
     * The position split of a running tour (navigation/TourSplit, docs/design/tour-edit-position.md) is the app's
     * only: the code the web planner compiles must not reach it – plans are computed and edited the same in both.
     */
    @Test fun theTourSplitStaysOutOfTheCodeSharedWithTheWeb() {
        val shared = listOf("routing", "gpx", "sync", "time").flatMap { p ->
            Sources.kotlinFiles(p).map { "$p/${it.name}" }
        } + files + webShared + listOf("navigation/JunctionCues.kt", "navigation/CueRule.kt", "navigation/SpeedWindow.kt")
        val hits = shared.distinct().filter { k -> sourceFile(k).let { it.isFile && it.readText().contains("TourSplit") } }
        assertEquals("the tour's position split in code the web planner shares:\n" + hits.joinToString("\n"), emptyList<String>(), hits)
    }
}
