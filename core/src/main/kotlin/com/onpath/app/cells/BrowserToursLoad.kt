package com.onpath.app.cells

/**
 * Browser tours load their maps by themselves – build step 2 (owner + captain): the rules of the background queue,
 * pure. After a sync pass that brought tours, every browser tour whose corridor ([BrowserToursMaps.corridorOf]) lacks detail
 * areas is asked for here, one tour after the other:
 *  1. at most [BrowserToursMaps.NEW_AREAS_PER_PHONE_DAY] areas per phone and day ([leftToday]) – the rest waits for the next day;
 *  2. the network follows Settings → „Karten nur im WLAN“ ([Net.wifiOnly]) as all background map loading;
 *  3. a tour of [CellTriggers.ASK_BYTES] or more loads by itself only on Wi-Fi; a user tap ([decide]'s `tapped`) loads at once on
 *     any network the setting allows (and is not held by the day's count – it is the user's own load, as planning is); under
 *     „nur WLAN“ without Wi-Fi a tap waits too ([Wait.WIFI_SETTING]) and the row says so;
 *  4. a load starts only when at least [RESERVE_BYTES] of storage stay free after it, else it waits until space is free.
 * `BrowserToursLoadTest`.
 */
object BrowserToursLoad {
    /** Free storage a background load leaves at least (owner: 2 GB). */
    const val RESERVE_BYTES = 2L * 1024 * 1_048_576

    /** The network as the rules see it: the setting „Karten nur im WLAN“ and whether the phone is on Wi-Fi / unmetered now. */
    data class Net(val wifiOnly: Boolean, val unmetered: Boolean)

    /** Why (part of) a tour waits. */
    enum class Wait {
        /** Rule 3: a large tour waits for Wi-Fi; a tap loads it on mobile data. */
        WIFI,
        /** Rule 2: „nur WLAN“ and no Wi-Fi – nothing loads, a tap neither; the row says „wartet auf WLAN“. */
        WIFI_SETTING,
        /** Rule 1: today's areas are used up – the next day. */
        DAY,
        /** Rule 4: less than [RESERVE_BYTES] would stay free. */
        STORAGE,
    }

    /** What one tour does now: ask for [load] (maybe empty); [wait] = why (the rest of) it waits, null = nothing waits. */
    data class Go(val load: List<CellId>, val wait: Wait?)

    /**
     * One tour: [missing] = its corridor areas neither on the phone nor asked for, [tourBytes] = all its missing areas' bytes
     * (rule 3 is about the tour), [bytesOf] the bytes of a part (rule 4 is about what loads now). [freeBytes] null = not known
     * (no storage check). [leftToday] = areas the day still allows (rule 1).
     */
    fun decide(missing: List<CellId>, tourBytes: Long, bytesOf: (List<CellId>) -> Long, tapped: Boolean, net: Net,
               freeBytes: Long?, leftToday: Int): Go {
        if (missing.isEmpty()) return Go(emptyList(), null)
        if (!net.unmetered && net.wifiOnly) return Go(emptyList(), Wait.WIFI_SETTING)
        if (!tapped && !net.unmetered && tourBytes >= CellTriggers.ASK_BYTES) return Go(emptyList(), Wait.WIFI)
        val take = if (tapped) missing else missing.take(leftToday.coerceAtLeast(0))
        if (take.isEmpty()) return Go(emptyList(), Wait.DAY)
        if (freeBytes != null && freeBytes - bytesOf(take) < RESERVE_BYTES) return Go(emptyList(), Wait.STORAGE)
        return Go(take, if (take.size < missing.size) Wait.DAY else null)
    }

    /**
     * A network change opened something a waiting tour may wait for ([was] → [now]): Wi-Fi / unmetered came, or the setting
     * „nur WLAN“ went off; [was] null = not looked yet. Anything else (signal, Wi-Fi gone, the same network again) opens nothing.
     */
    fun opened(was: Net?, now: Net): Boolean = was == null || (now.unmetered && !was.unmetered) || (!now.wifiOnly && was.wifiOnly)

    // ------------------------------------------------------------------------------------------- the day's count

    /** Areas asked for on [day] ("2026-12-06") as kept in [stored] ("2026-12-06|17"); another day or unreadable = 0. */
    fun usedOn(stored: String?, day: String): Int {
        val p = stored?.split('|')?.takeIf { it.size == 2 && it[0] == day } ?: return 0
        return p[1].toIntOrNull()?.coerceAtLeast(0) ?: 0
    }

    /** [stored] after [n] more areas on [day]. */
    fun add(stored: String?, day: String, n: Int): String = "$day|${usedOn(stored, day) + n.coerceAtLeast(0)}"

    /** Areas [day] still allows. */
    fun leftToday(stored: String?, day: String): Int = (BrowserToursMaps.NEW_AREAS_PER_PHONE_DAY - usedOn(stored, day)).coerceAtLeast(0)

    /** Where the day's count is kept over a restart (the app: its own preferences file). */
    interface DayCount { var stored: String? }

    /** In memory (tests, and until the app gives its own). */
    class MemoryDayCount(override var stored: String? = null) : DayCount

    // ------------------------------------------------------------------------------------------- a row's state

    /** A tour's maps in My routes (Fassung E): ✓ there, ⟳ loading, ⚠ missing. */
    enum class Offline { READY, LOADING, MISSING }

    /**
     * What the row shows; [lowStorage] = it waits for free space (rule 4), [waitsWifi] = it waits for Wi-Fi under „nur WLAN“
     * ([Wait.WIFI_SETTING]) – the row and its box say why.
     */
    data class TourMaps(val offline: Offline, val lowStorage: Boolean = false, val waitsWifi: Boolean = false,
                        /** About how much the missing maps are; 0 = not known. */ val bytes: Long = 0)

    /**
     * The state of a corridor of [areas] areas of which [notOnPhone] are not on the phone and [notAsked] of those not asked
     * for either. Null = no corridor (a line too short): no sign.
     */
    fun stateOf(areas: Int, notOnPhone: Int, notAsked: Int, wait: Wait?): TourMaps? = when {
        areas <= 0 -> null
        notOnPhone <= 0 -> TourMaps(Offline.READY)
        notAsked <= 0 -> TourMaps(Offline.LOADING)
        else -> TourMaps(Offline.MISSING, lowStorage = wait == Wait.STORAGE, waitsWifi = wait == Wait.WIFI_SETTING)
    }
}
