package com.onpath.app.plansync

import com.onpath.app.data.Tour
import com.onpath.app.data.TourKind
import com.onpath.app.debug.Problems
import com.onpath.app.gpx.TrackPoint
import com.onpath.app.routing.GeoPoint
import com.onpath.app.sync.Aead
import com.onpath.app.sync.Mailbox
import com.onpath.app.sync.PlaceSync
import com.onpath.app.sync.SyncFormat
import com.onpath.app.sync.SyncItem
import com.onpath.app.sync.SyncKeys
import com.onpath.app.sync.JoinRound
import com.onpath.app.sync.SyncJoin
import com.onpath.app.sync.SyncLedger
import com.onpath.app.sync.SyncMerge
import com.onpath.app.sync.SyncRound
import com.onpath.app.sync.SyncRoutingData
import com.onpath.app.search.SavedPlaces

/**
 * The phone's saved routes and imported tracks as the sync sees them (AppSync: the tour database; tests: a list).
 * Every call may throw (database full / gone) – [PlanSyncPass] reports it and tries again next time.
 */
interface TourStore {
    /** Planned routes and imported tracks, recycle bin included (recordings are filtered out by the caller too). */
    fun tours(): List<Tour>
    fun segments(id: Long): List<List<TrackPoint>>
    /** How many of [tours] the sync brings (live, with a uuid) – a count only, no tour read: the hello during a tour. */
    fun count(): Int
    /** uuids of the tours the user deleted for good on this phone – only those are deleted in the browser. A tour that is just not in [tours] was lost here. */
    fun deletedForGood(): Set<String>
    /**
     * A new planned route from another device; returns the new tour (its line is routed later – [SyncPassResult.toRoute]).
     * [createdMs] = the tour's date, what My routes sorts by: its last change on the other side, never the moment it arrived.
     * [uuid] = the id of the tour that was lost here (a restored backup then never adds it twice); null = a new one.
     */
    fun addPlan(name: String, plan: PlanContent, createdMs: Long, uuid: String? = null): Tour
    fun replacePlan(t: Tour, plan: PlanContent): Boolean
    fun addTrack(name: String, track: TrackContent, createdMs: Long, uuid: String? = null): Tour
    fun replaceTrack(t: Tour, track: TrackContent): Boolean
    fun rename(t: Tour, name: String)
    /** Only the tour's date ([Tour.createdMs]); its plan, line and everything else stay ([PlanSyncPass] corrects old dates once). */
    fun setCreated(t: Tour, createdMs: Long)
    /** Starred or not (owner, item field 9). */
    fun setFavourite(t: Tour, favourite: Boolean)
    /** Into the recycle bin (C11: never deleted for good from outside). */
    fun toBin(t: Tour)
    fun fromBin(t: Tour)
}

/**
 * One sync pass of the phone (docs/design/web-sync.md + §11.3):
 * 1. **export** – the saved routes / imported tracks into the ledger (new → a new item, renamed, changed, moved to
 *    the recycle bin or deleted for good by the user ([TourStore.deletedForGood]) → a tombstone, restored → back; a tour
 *    that is missing without that note is never a delete: it comes back in step 3);
 * 2. **round** – hello, pull + merge, push ([SyncRound]);
 * 3. **import** – what came from the other side into the tours: a new plan / track is added (a plan is routed
 *    afterwards, [SyncPassResult.toRoute]), a change updates it, a delete moves it to the recycle bin – never deletes it.
 *    New and changed ones are marked until opened ([SyncFiles.marks], My routes: a "New" / "Changed" tag).
 * Kept places (Zuhause + favourites, [places], §5.4) go the same way: exported before the round ([PlaceSync.export]),
 * what the round changed is pending in the links until it is in the phone's places ([PlaceSync.import]).
 *
 * The ledger and the links are written after the round, also when it failed, and before the import starts; an import
 * that fails stays [SyncLinks.pending] and is tried again next pass. Runs on a background thread. During a
 * recording (owner: a change on the phone or the ⟳, or My routes opened) [run] imports too, only the
 * followed route and the kept places stay pending until the tour has ended; the recorded track is never read or written
 * here; or the pairing [handshake].
 */
class PlanSyncPass(
    private val files: SyncFiles,
    private val store: TourStore,
    private val mailbox: (SyncKeys) -> Mailbox,
    private val random: (Int) -> ByteArray,
    private val clock: () -> Long,
    private val deviceName: String,
    private val untitled: (kind: Int) -> String,
    private val aead: Aead,
    /** How a copy ("… (copy)" in the item) is named on this phone, e.g. " (Kopie)" ([SyncMerge.shownTitle]). */
    private val copyLabel: String = SyncMerge.COPY,
    /** This phone's routing: written into the plans it saves (fields 7, 8), compared with the plans that come in. */
    private val routing: RoutingStamp? = null,
    /** The phone's kept places (Zuhause + favourites, owner „Ja, mit Abgleich“); null = not synced. */
    private val places: PlaceStore? = null,
) {
    private val placeSync: PlaceSync? = places?.let { PlaceSync(it::encode, it::decode, withHome = false) } // the app has no Zuhause
    /** The kept places changed in this pass (reset by [run]). */
    private var placesChanged = false

    /** The phone's rd5 dates, read once per pass when a plan needs them. */
    private var days: Map<String, Long?>? = null
    private fun days(): Map<String, Long?> = days ?: (try { routing?.days() } catch (e: Exception) {
        // never blocks a plan: without the dates field 8 stays out and nothing is refreshed
        Problems.warn("sync", "Routing data dates not read – synced plans carry none this time", e); null
    } ?: emptyMap()).also { days = it }

    /** The tour's name as the item keeps it (the local copy label back to [SyncMerge.COPY]). */
    private fun title(t: Tour): String? = RouteItems.title(t, copyLabel)

    /**
     * Runs one pass; null when not paired. [followed] = the saved route the plan belongs to (tour id): left alone while
     * [recording]. Throws only when the sync files cannot be written (reported by the caller).
     */
    fun run(followed: () -> Long = { -1L }, recording: () -> Boolean): SyncPassResult? {
        days = null
        placesChanged = false
        val pairing = files.pairing() ?: return null
        val keys = SyncKeys(pairing.secret ?: return null)
        val device = files.device(random)
        val ledger = files.ledger()
        val links = files.links()
        val now = clock()
        val redated = !recording() && correctDates(ledger, links, device)
        export(ledger, links, now, device)
        val seen = exportPlaces(ledger, links, now, device, recording)
        // the hello says how many tours this phone brings into a mailbox (field 14): a browser pairing for the first time
        // knows the 500 together before all of them came up (owner). Only until the mailbox has stored a hello with
        // it – later changes do not rewrite it (a later browser comes by JOIN and reads the whole mailbox). The handshake
        // during a tour says it by a count ([handshake]); a pass adds it where an older hello has none. Counted: the
        // items linked to a tour of this phone – not a browser's route still waiting to come in
        val hello = ledger.entries[SyncFormat.deviceItemId(device)]
        val tours = if ((hello?.rev ?: 0L) == 0L || hello?.item?.tours == null)
            (ledger.plans() + ledger.tracks()).count { links.tourOf(it.id) != null } else null
        ledger.hello(device, deviceName, now, SyncItem.ROLE_PHONE, tours = tours)
        val before = ledger.entries.mapValues { it.value.item }
        val outcome = SyncRound(keys, mailbox(keys), { random(12) }, aead).run(ledger)
        // what the round changed (only the other side and the merge change items): new or different items, and the
        // copies the merge kept – all to bring into the tours; kept places likewise into the phone's places
        for ((id, e) in ledger.entries) if (e.item.isUserItem && e.item != before[id]) links.markPending(id, agreedStar(before[id]), before[id])
        if (places != null) for (id in PlaceSync.changed(before, ledger)) links.markPending(id)
        files.saveLinks(links)
        files.saveLedger(ledger)
        val peer = ledger.devices(device).firstOrNull()?.name
        if (outcome is SyncRound.Outcome.Ended) return SyncPassResult(outcome, peer, placesChanged = placesChanged, toursChanged = redated)
        val touring = recording()
        val r = import(ledger, links, before, now, device, if (touring) followed() else -1L)
        files.saveLinks(links)
        if (r.relinked > 0) {
            // the phone's own fresh items for routes the other side already had are tombstoned (import): send that now,
            // so the other side shows each route once without waiting for the next pass
            files.saveLedger(ledger)
            val before2 = ledger.entries.mapValues { it.value.item }
            SyncRound(keys, mailbox(keys), { random(12) }, aead).run(ledger)
            for ((id, e) in ledger.entries) if (e.item.isUserItem && e.item != before[id] && links.tourOf(id) == null && !e.item.deleted) links.markPending(id)
            if (places != null) for (id in PlaceSync.changed(before2, ledger)) links.markPending(id)
            files.saveLinks(links)
            files.saveLedger(ledger)
        }
        if (!touring) importPlaces(ledger, links, seen)
        files.saveLinks(links)
        val waits = touring && links.pending.isNotEmpty()
        if (outcome is SyncRound.Outcome.Done) files.saveLastOk(now)
        return r.copy(outcome = outcome, peer = peer, placesChanged = placesChanged, toursChanged = r.toursChanged || redated, skippedForRecording = waits,
            unreadable = r.unreadable + ((outcome as? SyncRound.Outcome.Done)?.unreadable ?: 0) +
            ledger.entries.values.count { !it.item.deleted && it.item.kind != SyncItem.DEVICE && it.item.kind != SyncItem.JOIN &&
                it.item.kind != SyncItem.PLACE && !it.item.isUserItem })
    }

    /**
     * Once per install ([SyncFiles.datesCorrected]): until 2026-12-27 a tour from the browser was dated by its arrival, so a
     * first pairing stood upside down in „Neueste zuerst“ (field bug Chriss). Where the ledger still knows better, the
     * tour gets the browser's date. Only a tour whose last change is another device's AND that is dated after that change:
     * one made on this phone and edited in the browser later is older than its item, so it keeps its date, and so does one
     * changed here since. Only the date is written; the date is no part of an item, so nothing goes to the browser. A
     * failure is tried again next pass. True when a date changed.
     */
    private fun correctDates(ledger: SyncLedger, links: SyncLinks, device: String): Boolean {
        if (files.datesCorrected()) return false
        var n = 0
        try {
            for (t in store.tours().filter(RouteItems::synced)) {
                val item = links.itemOf(t.uuid)?.let { ledger.get(it) } ?: continue
                if (item.deleted || !item.isUserItem || item.device == device || item.updatedAt !in 1 until t.createdMs) continue
                store.setCreated(t, item.updatedAt)
                n++
            }
            files.saveDatesCorrected()
        } catch (e: Exception) {
            Problems.warn("sync", "Sync: the dates of tours from the browser not all corrected – tried again next time", e)
        }
        if (n > 0) Problems.info("sync", "Sync: $n tour(s) from the browser dated as the browser has them")
        return n > 0
    }

    /**
     * The pairing handshake during a tour (paired while a tour recorded, the browser waited for
     * the phone forever): only this phone's hello goes up, and one pull shows the browser's hello. No export, no import
     * – the tours are not read or written (only counted, [TourStore.count]); routes the pull brought stay
     * [SyncLinks.pending] and come in after the tour, the phone's own routes stay in the outbox. Not a good pass ([SyncFiles.lastOk] stays). Null when not paired.
     */
    fun handshake(): SyncPassResult? {
        val pairing = files.pairing() ?: return null
        val keys = SyncKeys(pairing.secret ?: return null)
        val device = files.device(random)
        val ledger = files.ledger()
        val links = files.links()
        val hello = SyncFormat.deviceItemId(device)
        // the count as run() says it (field 14) – a browser waiting for it pairs without it after a while, and during a
        // tour no full pass comes: one SQL count, no tour read; it does not fail the handshake
        val stored = ledger.entries[hello]
        val tours = if ((stored?.rev ?: 0L) == 0L || stored?.item?.tours == null) try { store.count() } catch (e: Exception) {
            Problems.warn("sync", "Tours not counted for the pairing – the browser gets the number with the next pass", e); null
        } else null
        ledger.hello(device, deviceName, clock(), SyncItem.ROLE_PHONE, tours = tours)
        val before = ledger.entries.mapValues { it.value.item }
        val outcome = SyncRound(keys, mailbox(keys), { random(12) }, aead).run(ledger) { it.id == hello }
        for ((id, e) in ledger.entries) if (e.item.isUserItem && e.item != before[id]) links.markPending(id, agreedStar(before[id]), before[id])
        if (places != null) for (id in PlaceSync.changed(before, ledger)) links.markPending(id)
        files.saveLinks(links)
        files.saveLedger(ledger)
        val peer = ledger.devices(device).firstOrNull()?.name
        if (outcome is SyncRound.Outcome.Ended) return SyncPassResult(outcome, peer)
        return SyncPassResult(outcome, peer, skippedForRecording = true)
    }

    /** [tour] changed on this phone since [id] went pending: its name, plan or star differs from what both sides had. */
    private fun changedHere(links: SyncLinks, id: String, tour: Tour): Boolean {
        val base = links.agreed(id)
        val star = links.agreedStar(id)
        return (base != null && (title(tour) != base.first || (base.second != null && tour.kind == TourKind.PLANNED &&
            !RouteItems.samePlan(RouteItems.planOf(tour), base.second, RouteItems.PHONE_KEEPS_DAYS)))) || (star != null && tour.favourite != star)
    }

    /** The star a live item said before the round (what both sides had); null = no live item before. */
    private fun agreedStar(before: SyncItem?): Boolean? = before?.takeIf { !it.deleted && it.isUserItem }?.let { it.favourite ?: false }

    /** Local tours → ledger. */
    private fun export(ledger: SyncLedger, links: SyncLinks, now: Long, device: String) {
        val tours = store.tours().filter(RouteItems::synced)
        val byUuid = tours.associateBy { it.uuid }
        // a marked route that is in the recycle bin or gone: no mark (it was not opened, but it is not in the list)
        files.marks.retain(tours.filter { it.deletedMs == null }.mapTo(HashSet()) { it.uuid })
        for (t in tours) {
            if (t.uuid.isEmpty()) continue
            val id = links.itemOf(t.uuid)
            if (id != null && links.isPending(id)) continue // a change from outside is still to come in
            try {
                val live = t.deletedMs == null
                val item = id?.let { ledger.get(it) }
                when {
                    id == null -> if (live) {
                        val nid = SyncFormat.newId(random(SyncFormat.ID_BYTES))
                        // its own date, not this pass: the browser sorts by it, and a first pairing sends them all at once
                        if (save(ledger, nid, t, minOf(t.createdMs, now), device)) links.link(nid, t.uuid)
                    }
                    item == null -> if (live) save(ledger, id, t, now, device)
                    !live -> if (!item.deleted) ledger.delete(id, now, device)
                    item.deleted || item.kind != RouteItems.kindOf(t) -> save(ledger, id, t, now, device)
                    item.kind == SyncItem.PLAN && !RouteItems.samePlan(RouteItems.planOf(t), item.plan, RouteItems.PHONE_KEEPS_DAYS) -> save(ledger, id, t, now, device)
                    item.kind == SyncItem.TRACK && !RouteItems.sameTrackHeader(t, item) -> save(ledger, id, t, now, device)
                    item.title != title(t) -> ledger.rename(id, title(t), now, device)
                }
                // the star (owner): an edit of its own – also beside a rename in the same pass; an item that
                // never said it (null, an older writer) and a tour without a star are the same: nothing goes up
                val cur = links.itemOf(t.uuid)?.let { ledger.get(it) }
                if (live && cur != null && !cur.deleted && cur.isUserItem && (cur.favourite ?: false) != t.favourite)
                    ledger.setFavourite(cur.id, t.favourite, now, device)
            } catch (e: Exception) {
                Problems.warn("sync", "Sync: a saved route could not be prepared for the browser; tried again next time", e)
            }
        }
        // linked but not in the tours: deleted for good by the user (the note says so) → a tombstone, then the link goes; without
        // the note the tour was lost here (a corrupt database replaced by an empty one) → the import brings it back
        val missing = links.all.toList().filter { (id, uuid) -> uuid !in byUuid && !links.isPending(id) }
        if (missing.isEmpty()) return
        val byUser = try { store.deletedForGood() } catch (e: Exception) {
            Problems.warn("sync", "Sync: which tours were deleted here could not be read – no delete sent, tried again next time", e); return
        }
        var lost = 0
        for ((id, uuid) in missing) {
            val e = ledger.entries[id]
            when {
                e != null && !e.item.deleted && e.item.isUserItem && uuid !in byUser -> { links.markPending(id); lost++ }
                e != null && !e.item.deleted -> ledger.delete(id, now, device)
                e == null || !e.dirty -> links.unlink(id)
            }
        }
        if (lost > 0) Problems.warn("sync", "Sync: $lost tour(s) missing on this phone, not deleted by the user – nothing deleted in the browser, they come back")
    }

    private fun save(ledger: SyncLedger, id: String, t: Tour, now: Long, device: String): Boolean {
        val stored = title(t)
        return if (t.kind == TourKind.PLANNED) {
            val plan = RouteItems.planOf(t) ?: return false // fewer than two points: nothing to plan with
            // routed here: this phone's fingerprint and the dates of the plan's tiles (null = unknown, never a guess)
            val fp = routing?.fingerprint()
            val data = routing?.let { SyncRouting.dataFor(t.waypoints.map { w -> GeoPoint(w.lat, w.lon) }, days()) }
            ledger.save(id, plan, stored, now, device, fp, data, t.favourite) != null
        } else {
            val track = RouteItems.trackOf(t, store.segments(t.id)) ?: return false
            ledger.saveTrack(id, track, stored, now, device, t.favourite) != null
        }
    }

    /** Ledger → local tours for every pending item; the one of the tour [held] (followed while a tour records) stays pending. */
    private fun import(ledger: SyncLedger, links: SyncLinks, before: Map<String, SyncItem>, now: Long, device: String, held: Long = -1L): SyncPassResult {
        if (links.pending.isEmpty()) return SyncPassResult(null)
        val tours = store.tours().filter(RouteItems::synced).associateBy { it.uuid }
        var added = 0; var updated = 0; var binned = 0; var failed = 0; var unreadable = 0; var relinked = 0
        val claimed = HashSet<String>()
        val toRoute = ArrayList<Long>()
        val newer = sortedSetOf<String>()
        fun routedWith(item: SyncItem) {
            if (item.routingData != null && routing != null) newer += SyncRoutingData.newer(item.routingData, days())
        }
        for (id in links.pending.toList()) {
            val item = ledger.get(id)
            if (item?.kind == SyncItem.PLACE) continue // a kept place: importPlaces
            if (item == null || !item.isUserItem) { links.done(id); continue }
            val tour = links.tourOf(id)?.let { tours[it] }
            if (tour != null && tour.id == held) continue
            try {
                val name = SyncMerge.shownTitle(item.title, copyLabel) ?: untitled(item.kind)
                when {
                    // deleted in the browser while this phone changed the route (the delete waited): the change made here
                    // stays – an edit the deleting side never saw beats the delete; the next export sends it over the tombstone
                    item.deleted && tour != null && tour.deletedMs == null && changedHere(links, id, tour) ->
                        Problems.info("sync", "Sync: \"${tour.name}\" deleted in the browser but changed on the phone meanwhile – kept, sent again")
                    item.deleted -> if (tour != null && tour.deletedMs == null) { store.toBin(tour); binned++; files.marks.remove(tour.uuid) }
                    tour == null && twin(item, id, tours.values, links, ledger, device, claimed) != null -> {
                        // the same route is here already (same content and name): link it, never a second one
                        val t = twin(item, id, tours.values, links, ledger, device, claimed)!!
                        val own = links.itemOf(t.uuid)
                        links.link(id, t.uuid); claimed += t.uuid; relinked++
                        if (own != null && own != id) ledger.delete(own, now, device) // our fresh duplicate item goes
                    }
                    tour == null || RouteItems.kindOf(tour) != item.kind -> {
                        // lost on this phone (its id is still linked): back under its id and without the "New" tag – the user knows it
                        val back = if (tour == null) links.tourOf(id)?.takeIf { it !in store.deletedForGood() } else null
                        // dated as the browser's list has it – many come in one pass, in any order (a first pairing: newest first);
                        // a clock that runs ahead there never dates it in the future here
                        val at = minOf(item.updatedAt, now)
                        val t = if (item.kind == SyncItem.PLAN) RouteItems.planContent(item)?.let { store.addPlan(name, it, at, back) }
                            else RouteItems.trackContent(item)?.let { store.addTrack(name, it, at, back) }
                        if (t == null) unreadable++
                        else {
                            if (item.favourite == true) store.setFavourite(t, true)
                            links.link(id, t.uuid); added++
                            if (back == null) files.marks.arrived(t.uuid) // My routes: a "New" / "Changed" tag until opened
                            if (t.kind == TourKind.PLANNED) { toRoute += t.id; routedWith(item) }
                        }
                    }
                    else -> {
                        var changed = false
                        if (tour.deletedMs != null) { store.fromBin(tour); changed = true }
                        // changed HERE while the other side's change waited (a tour ran, the database was full – random sync days): never overwritten. Against what both sides had ([SyncLinks.agreed]): a part only the
                        // other side changed comes in; when both changed the route (name or plan) this phone's stays and the other side's
                        // version comes in as a copy („… (copy)“, the rule „newer wins, the older stays as a copy“); the next export sends ours
                        val base = links.agreed(id)
                        val localTitle = base != null && title(tour) != base.first
                        val localPlan = base != null && item.kind == SyncItem.PLAN && base.second != null &&
                            !RouteItems.samePlan(RouteItems.planOf(tour), base.second, RouteItems.PHONE_KEEPS_DAYS)
                        val remoteTitle = base == null || item.title != base.first
                        val remotePlan = base == null || (item.kind == SyncItem.PLAN && item.plan != base.second)
                        if ((localTitle || localPlan) && (remoteTitle || remotePlan)) { // both changed the route: as SyncMerge does per item
                            val copyName = SyncMerge.shownTitle((item.title ?: name).take(SyncFormat.MAX_TITLE - SyncMerge.COPY.length) + SyncMerge.COPY, copyLabel) ?: name
                            val copy = if (item.kind == SyncItem.PLAN) RouteItems.planContent(item)?.let { store.addPlan(copyName, it, now) }
                                else RouteItems.trackContent(item)?.let { store.addTrack(copyName, it, now) }
                            if (copy == null) unreadable++
                            else {
                                files.marks.arrived(copy.uuid)
                                if (copy.kind == TourKind.PLANNED) { toRoute += copy.id; routedWith(item) }
                                added++
                                Problems.info("sync", "Sync: \"${tour.name}\" changed on the phone and in the browser while a change waited – the phone's kept, the browser's as \"$copyName\"")
                            }
                            links.done(id)
                            continue
                        }
                        if (item.kind == SyncItem.PLAN && !localPlan) {
                            if (!RouteItems.samePlan(RouteItems.planOf(tour), item.plan, RouteItems.PHONE_KEEPS_DAYS)) {
                                val c = RouteItems.planContent(item)
                                if (c == null) unreadable++
                                else if (store.replacePlan(tour, c)) { toRoute += tour.id; changed = true; routedWith(item) }
                            } else RouteItems.planContent(item)?.takeIf { RouteItems.newDerived(tour, it) }?.let { c ->
                                // the same trip, now worked out in the browser (day numbers + overview line, night decision):
                                // kept quietly – no "Changed" tag, nothing to route
                                if (store.replacePlan(tour, c)) Problems.trace("sync", "Trip \"${tour.name}\": the browser's day numbers and overview line kept")
                            }
                        } else if (before[id]?.track != item.track || !RouteItems.sameTrackHeader(tour, item)) {
                            val c = RouteItems.trackContent(item)
                            if (c == null) unreadable++ else if (store.replaceTrack(tour, c)) changed = true
                        }
                        if (!localTitle && tour.name != name && title(tour) != item.title) { store.rename(tour, name); changed = true }
                        // the star from the other side (null = an older writer: the phone keeps its own); one set here while
                        // the change waited (not the star both had) stays – the next pass sends it; no "Changed" tag
                        val agreed = links.agreedStar(id)
                        val localStar = agreed != null && tour.favourite != agreed
                        val star = item.favourite?.takeIf { it != tour.favourite && !localStar }?.also { store.setFavourite(tour, it) } != null
                        if (changed) { updated++; files.marks.changed(tour.uuid) } // "Changed in the browser" until opened
                        else if (star) updated++
                    }
                }
                links.done(id)
            } catch (e: Exception) {
                failed++
                Problems.error("sync", "Sync: a route from the browser could not be saved on the phone; tried again next time", e)
            }
        }
        if (added + updated + binned > 0) Problems.info("sync", "Sync from the browser: $added new, $updated changed, $binned to the recycle bin")
        if (relinked > 0) Problems.info("sync", "Sync: $relinked routes from the browser were already on the phone – linked, not added again")
        if (newer.isNotEmpty()) Problems.info("sync", "Sync: a plan from the browser was routed with newer routing data " +
            "(${newer.joinToString()}) – checking for it now")
        return SyncPassResult(null, added = added, updated = updated, binned = binned, failed = failed, unreadable = unreadable,
            toRoute = toRoute, toursChanged = added + updated + binned > 0, newerData = newer.toList(), relinked = relinked)
    }

    /** Place items whose change from the other side is not in the phone's places yet. */
    private fun waitingPlaces(ledger: SyncLedger, links: SyncLinks): Set<String> =
        links.pending.filterTo(HashSet()) { ledger.get(it)?.kind == SyncItem.PLACE }

    /**
     * The phone's kept places → ledger (before the round). A change from the other side still waiting from an earlier
     * pass comes in first (not during a tour), so the export never takes it for the user's; while one still waits, or
     * the places cannot be read, they are left out of this pass. Returns what the phone kept at the export (null = left
     * out) – the import leaves a place the user changed since as he has it.
     */
    private fun exportPlaces(ledger: SyncLedger, links: SyncLinks, now: Long, device: String, recording: () -> Boolean): SavedPlaces? {
        val store = places ?: return null
        val sync = placeSync ?: return null
        // the places file is gone, not emptied by the user (he would have left an empty list): they come back, never a delete
        try { if (store.lost()) ledger.places().forEach { links.markPending(it.id) } } catch (e: Exception) {
            Problems.warn("sync", "Sync: kept places not read – left out of this pass, tried again next time", e); return null
        }
        if (waitingPlaces(ledger, links).isNotEmpty()) {
            if (recording()) return null
            importPlaces(ledger, links, null)
            if (waitingPlaces(ledger, links).isNotEmpty()) return null
        }
        return try {
            val kept = store.read()
            val n = sync.export(ledger, kept, now, device)
            if (n > 0) Problems.info("sync", "Sync: $n kept place change(s) for the browser")
            kept
        } catch (e: Exception) {
            Problems.warn("sync", "Sync: kept places not read – left out of this pass, tried again next time", e); null
        }
    }

    /**
     * Ledger → the phone's kept places for every pending place item ([PlaceSync.import]); done only once written. A
     * failure stays pending and is tried again next pass (reported). [seen] = what the phone kept at the export.
     */
    private fun importPlaces(ledger: SyncLedger, links: SyncLinks, seen: SavedPlaces?) {
        val store = places ?: return
        val sync = placeSync ?: return
        val ids = waitingPlaces(ledger, links)
        if (ids.isEmpty()) return
        try {
            if (store.update { cur -> sync.import(ledger, ids, cur, seen) }) {
                placesChanged = true
                Problems.info("sync", "Sync from the browser: kept places (Zuhause / favourites) changed")
            }
            ids.forEach(links::done)
        } catch (e: Exception) {
            Problems.error("sync", "Sync: kept places from the browser could not be saved on the phone; tried again next time", e)
        }
    }

    /**
     * A live route here that IS the incoming new item [item] (a reinstalled phone): the same kind,
     * name and content (plan code / track text exactly – two different routes with one name never meet), not taken by
     * another incoming item this pass, and either linked to nothing or only to an item this phone made itself with the
     * same content (its fresh id from this or an earlier pass, not changed by anyone since). Null = none: add it.
     */
    private fun twin(item: SyncItem, id: String, tours: Collection<Tour>, links: SyncLinks, ledger: SyncLedger, device: String,
                     claimed: Set<String>): Tour? {
        if (item.deleted || (item.kind != SyncItem.PLAN && item.kind != SyncItem.TRACK)) return null
        return tours.firstOrNull { t ->
            t.deletedMs == null && t.uuid.isNotEmpty() && t.uuid !in claimed && RouteItems.kindOf(t) == item.kind &&
                title(t) == item.title && sameContent(t, item) && links.itemOf(t.uuid).let { own ->
                    own == null || (own != id && !links.isPending(own) && ledger.get(own)?.let { o ->
                        !o.deleted && o.device == device && o.kind == item.kind &&
                            (if (o.kind == SyncItem.PLAN) RouteItems.samePlan(o.plan, item.plan) else o.track == item.track)
                    } == true)
                }
        }
    }

    private fun sameContent(t: Tour, item: SyncItem): Boolean = try {
        if (item.kind == SyncItem.PLAN) item.plan != null && RouteItems.samePlan(RouteItems.planOf(t), item.plan, RouteItems.PHONE_KEEPS_DAYS)
        else item.track != null && RouteItems.trackOf(t, store.segments(t.id)) == item.track
    } catch (e: Exception) {
        Problems.warn("sync", "Sync: a saved route could not be compared with one from the browser; it is added as new", e); false
    }

    /**
     * Unpair (Settings → Unpair): ends the mailbox for every device (DELETE), then forgets the pairing here. The plans
     * stay on the phone (and in the browser); the ledger keeps them, marked to upload again on a new pairing.
     * Returns the mailbox's answer ([Mailbox.Reply.OFFLINE] when it could not be reached – unpaired here anyway).
     */
    fun unpair(): Int {
        val pairing = files.pairing()
        val status = pairing?.secret?.let { mailbox(SyncKeys(it)).end().status } ?: 200
        forgetHere()
        return status
    }

    /**
     * Another browser's code scanned while paired (A-017, [SyncJoin]): one JOIN item with this phone's own pairing
     * code goes into that browser's mailbox ([browserSecret] = the scanned code), so the browser moves into this
     * phone's mailbox. The phone keeps its one pairing, ledger and links – nothing of them changes. Null when not
     * paired (then the scanned code is paired the normal way). Blocking network – background only.
     */
    fun join(browserSecret: ByteArray): SyncRound.Outcome? {
        val own = files.pairing()?.secret ?: return null
        val keys = SyncKeys(browserSecret)
        if (keys.mailbox == SyncKeys(own).mailbox) return null // the same browser: nothing to redirect
        val item = SyncJoin.item(own, files.device(random), clock())
        return JoinRound(keys, mailbox(keys), { random(12) }, aead).run(item)
    }

    /** The pairing ended (here or in the browser): plans stay, the mailbox is forgotten. */
    fun forgetHere() {
        val l = files.ledger()
        l.forget()
        files.saveLedger(l)
        files.marks.clear()
        files.clearScan()
        files.forgetPairing()
    }
}
