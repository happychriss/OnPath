@file:JvmName("WebApiKt") // one facade with WebApi.kt: the page's exports stay top-level names of the module
@file:JvmMultifileClass
package com.onpath.web

import com.onpath.app.debug.Problems
import com.onpath.app.search.Place
import com.onpath.app.search.SavedPlaces
import com.onpath.app.sync.PairCode
import com.onpath.app.sync.PlaceSync
import com.onpath.app.sync.SyncFormat
import com.onpath.app.sync.SyncItem
import com.onpath.app.sync.SyncKeys
import com.onpath.app.sync.SyncJoin
import com.onpath.app.sync.SyncLedger
import com.onpath.app.sync.SyncLimits
import com.onpath.app.sync.SyncPlaces
import com.onpath.app.sync.SyncRound
import com.onpath.app.sync.SyncTrack
import com.onpath.app.sync.TrackCode
import com.onpath.app.sync.TrackMark
import com.onpath.app.sync.TrackPt
import org.teavm.jso.JSExport
import kotlin.math.roundToLong

/**
 * The plan sync for the page (docs/design/web-sync.md): the app's own sync code (com.onpath.app.sync) behind small
 * string calls. Stateless: the page keeps the ledger text and the pairing code (IndexedDB) and passes them in.
 * Random bytes come from the page (crypto.getRandomValues) as Base64url text; TeaVM has no SecureRandom.
 * The exports (syncPairNew, …) sit in WebApi.kt – TeaVM exports only from the main class.
 */
object WebSync {
    private fun b64(s: String): ByteArray = SyncFormat.fromText(s) ?: ByteArray(0)

    /** A new pairing code from 32 random bytes, or "" when [random] is too short. */
    fun pairNew(random: String): String = b64(random).takeIf { it.size >= 32 }?.let { PairCode.encode(it.copyOf(32)) } ?: ""

    /** The pairing code in a link or text (normalised), or "". */
    fun pairParse(text: String): String = PairCode.parse(text)?.let { PairCode.encode(it) } ?: ""

    /** {mailbox, token, check} for a pairing code, or "null". */
    fun keys(pair: String): String {
        val k = SyncKeys.of("pair=$pair") ?: return "null"
        return "{\"mailbox\":" + str(k.mailbox) + ",\"token\":" + str(k.token) + ",\"check\":" + str(k.check) + "}"
    }

    fun newId(random: String): String = b64(random).takeIf { it.size >= SyncFormat.ID_BYTES }?.let(SyncFormat::newId) ?: ""
    fun newDevice(random: String): String = b64(random).takeIf { it.size >= SyncFormat.DEVICE_BYTES }?.let(SyncFormat::newDevice) ?: ""

    /**
     * Saved plans and imported tracks, newest first: [{id, kind, title, plan, track, updatedAt, device, mine, dirty, onPhone,
     * favourite, activity, sac, roundTrip, days}]
     * ([kind] "plan" / "track", [mine] = last changed on this device, [device] = who changed it last, [dirty] = not in
     * the mailbox in this version yet – what Save sends, [onPhone] = a version of it is in the mailbox: web-sync.md;
     * [favourite] = sync field 9, not said = false (§5.3); [activity] / [sac] / [roundTrip] = [factsFields], for My routes' row).
     */
    fun list(ledger: String, device: String): String {
        val l = SyncLedger.read(ledger)
        return (l.plans() + l.tracks()).sortedWith(compareByDescending<SyncItem> { it.updatedAt }.thenBy { it.id }).joinToString(",", "[", "]") {
            val e = l.entries[it.id]
            "{\"id\":" + str(it.id) + ",\"kind\":" + str(if (it.kind == SyncItem.TRACK) "track" else "plan") +
                ",\"title\":" + (it.title?.let(::str) ?: "null") + ",\"plan\":" + str(it.plan ?: "") + ",\"track\":" + str(it.track ?: "") +
                ",\"updatedAt\":" + it.updatedAt + ",\"device\":" + str(it.device) + ",\"mine\":" + (it.device == device) +
                ",\"dirty\":" + (e?.dirty ?: false) + ",\"onPhone\":" + ((e?.rev ?: 0L) > 0L) +
                ",\"routing\":" + (it.routing?.let(::str) ?: "null") + ",\"routingData\":" + (it.routingData?.let(::str) ?: "null") +
                ",\"favourite\":" + (it.favourite ?: false) + "," + factsFields(it) + "}"
        }
    }

    /**
     * What My routes' row says of a plan or track besides its name (owner 2026-11-13): its activity (the enum name, null
     * = unreadable), the T level and "↻ Rundtour" – the app's core RoundTrip (shared since 2026-11-20):
     * a plan is a round trip when its points end at its start ([PlanEdits.isRoundTrip], the plan sheet's ↻ rule: certain);
     * an imported track has no plan to ask – a guess from its line (RoundTrip.guess). [days] = a multi-day tour's N (its
     * plan code's tour part – the app's "6 Tage · …"), null = a normal plan or a track.
     */
    private fun factsFields(it: SyncItem): String {
        var act: com.onpath.app.routing.Activity? = null
        var sac = 0
        var loop = false
        var days: Int? = null
        if (it.kind == SyncItem.TRACK) {
            TrackCode.of(it.track ?: "")?.let { t ->
                act = t.activity; sac = t.sac
                loop = com.onpath.app.domain.routes.RoundTrip.guess(t.segments.map { seg -> seg.map { p -> com.onpath.app.routing.GeoPoint(p.lat, p.lon) } })
            }
        } else {
            com.onpath.app.routing.PlanCode.parse(it.plan ?: "")?.let { p ->
                act = p.activity; sac = p.sac; loop = com.onpath.app.routing.PlanEdits.isRoundTrip(p.points); days = p.days
            }
        }
        return "\"activity\":" + (act?.name?.let(::str) ?: "null") + ",\"sac\":" + sac + ",\"roundTrip\":" + loop + ",\"days\":" + days
    }

    /** [factsFields] of a plan code alone (a Zuletzt draft, kept in this browser – no sync item): {activity, sac, roundTrip, days}. */
    fun planFacts(plan: String): String {
        val p = com.onpath.app.routing.PlanCode.parse(plan) ?: return "{\"activity\":null,\"sac\":0,\"roundTrip\":false,\"days\":null}"
        return "{\"activity\":" + str(p.activity.name) + ",\"sac\":" + p.sac + ",\"roundTrip\":" +
            com.onpath.app.routing.PlanEdits.isRoundTrip(p.points) + ",\"days\":" + p.days + "}"
    }

    /** The other devices: [{name, device, updatedAt}], newest first. */
    /**
     * The phone [phone] (the open folder's key) unpaired itself: its hello is in the ledger and written as deleted (the
     * app's guard, b585cbc – "connected" only with a live hello). A phone never seen here is not gone.
     */
    fun phoneGone(ledger: String, phone: String): Boolean {
        val e = SyncLedger.read(ledger).entries[SyncFormat.deviceItemId(phone)] ?: return false
        return e.item.kind == SyncItem.DEVICE && e.item.deleted
    }

    fun devices(ledger: String, device: String): String = SyncLedger.read(ledger).devices(device).joinToString(",", "[", "]") {
        "{\"name\":" + str(it.name ?: "") + ",\"device\":" + str(it.device) + ",\"updatedAt\":" + it.updatedAt + "}"
    }

    /** Tours per phone (the shared [SyncLimits]): {"max":500,"warn":400}. */
    /** The tour limits, and the pacing every device keeps (SyncRound: writes per round, next batch, back-off – §8). */
    fun limits(): String = "{\"max\":" + SyncLimits.MAX_TOURS + ",\"warn\":" + SyncLimits.WARN_TOURS +
        ",\"writes\":" + SyncRound.WRITES_PER_ROUND + ",\"batchMs\":" + SyncRound.NEXT_BATCH_MS +
        ",\"retryMs\":" + SyncRound.RETRY_MS + ",\"maxRetryMs\":" + SyncRound.MAX_RETRY_MS + "}"

    /**
     * {pending, unsaved, since, unreadable}: [pending] items wait for upload, [unsaved] of them are the user's (plans,
     * tracks, their deletes – not the own hello): what "Save" sends to the phone (A-017).
     */
    fun state(ledger: String): String = SyncLedger.read(ledger).let { l ->
        val out = l.outbox()
        "{\"pending\":" + out.size + ",\"unsaved\":" + out.count { it.item.isUserItem } + ",\"since\":" + l.since +
            ",\"unreadable\":" + l.unreadable + "}"
    }

    /**
     * Stores a plan item as it is – a route moved into another folder keeps the routing fields of whoever saved it
     * ([routing] / [routingData] as `syncList` gave them, "" = none). The page's own Save is [saveRouted].
     */
    fun save(ledger: String, id: String, plan: String, title: String, now: Double, device: String,
             routing: String = "", routingData: String = ""): String =
        SyncLedger.read(ledger).also { it.save(id, plan, title.ifBlank { null }, now.toLong(), device,
            routing.ifEmpty { null }, routingData.ifEmpty { null }) }.write()

    /**
     * The live routes and tracks of folder [from] moved into folder [into] (the web's Without phone, the folder
     * "Neu verbinden" closed – sync.ts adopt): moving is not an edit (owner 2026-11-12, the shared [SyncLedger.take]) –
     * nothing is stamped newer, a route already in [into] with other content stays and the moved one comes as a copy.
     * Returns [into]'s new ledger text.
     */
    fun take(into: String, from: String): String {
        val target = SyncLedger.read(into)
        val src = SyncLedger.read(from)
        for (it in src.plans() + src.tracks()) target.take(it)
        return target.write()
    }

    /**
     * The page's Save (Speichern) of the plan it shows – the route the user saw is this engine's: field 7 = its routing
     * fingerprint, field 8 = the creation days of the rd5 it routed with under the plan's points (web-sync.md, as
     * the app writes them). Unknown stays unknown (no field), never a guess.
     */
    fun saveRouted(ledger: String, id: String, plan: String, title: String, now: Double, device: String): String {
        val fp = Engine.routingFingerprint().takeIf { com.onpath.app.routing.RoutingFingerprint.isComparable(it) }
        val pts = com.onpath.app.routing.PlanCode.parse(plan)?.points.orEmpty()
        // the overview line (field 13, captain 2026-12-05): this page's routed line day by day when it is this plan's
        val line = try { WebDays.overview(plan) } catch (e: Exception) { Problems.warn("sync", "Overview line not made – saved without it", e); null }
        return SyncLedger.read(ledger).also {
            // refused (too long for an item): the page's Save fails and says so – never "saved" with nothing written
            it.save(id, plan, title.ifBlank { null }, now.toLong(), device, fp, Engine.routingData(pts), overview = line)
                ?: throw IllegalArgumentException("plan code of ${plan.length} characters not saved")
        }.write()
    }

    fun rename(ledger: String, id: String, title: String, now: Double, device: String): String =
        SyncLedger.read(ledger).also { it.rename(id, title.ifBlank { null }, now.toLong(), device) }.write()

    /**
     * Stars a saved plan or track or takes the star away (owner 2026-11-13, the shared [SyncLedger.setFavourite]): an
     * edit like [rename] – on a version already in the mailbox a star-only one (field 10), so a star never makes a copy.
     */
    fun setFavourite(ledger: String, id: String, favourite: Boolean, now: Double, device: String): String =
        SyncLedger.read(ledger).also { it.setFavourite(id, favourite, now.toLong(), device) }.write()

    fun delete(ledger: String, id: String, now: Double, device: String): String =
        SyncLedger.read(ledger).also { it.delete(id, now.toLong(), device) }.write()

    /** Saves an imported track ([track] from [trackFit]) as a new item or a new version of [id]. */
    fun saveTrack(ledger: String, id: String, track: String, title: String, now: Double, device: String): String =
        SyncLedger.read(ledger).also { it.saveTrack(id, track, title.ifBlank { null }, now.toLong(), device) }.write()

    /**
     * A shown GPX track as the item's track text ([TrackCode.fit], thinned when long), or "". [segments] = segments
     * split by '|', points by ';', "lat,lon[,ele]"; [marks] = lines "lat lon name".
     */
    fun trackFit(segments: String, marks: String, activity: String, sac: Int): String {
        val act = com.onpath.app.routing.Activity.entries.firstOrNull { it.name == activity } ?: return ""
        val segs = segments.split('|').map { s ->
            s.split(';').mapNotNull { p ->
                val v = p.split(',')
                val la = v.getOrNull(0)?.toDoubleOrNull(); val lo = v.getOrNull(1)?.toDoubleOrNull()
                if (la == null || lo == null) null else TrackPt(la, lo, v.getOrNull(2)?.toDoubleOrNull())
            }
        }.filter { it.isNotEmpty() }
        val m = marks.split('\n').mapNotNull { l ->
            val v = l.split(' ', limit = 3)
            val la = v.getOrNull(0)?.toDoubleOrNull(); val lo = v.getOrNull(1)?.toDoubleOrNull()
            if (la == null || lo == null) null else TrackMark(la, lo, v.getOrNull(2)?.ifBlank { null })
        }
        return TrackCode.fit(SyncTrack(segs, act, sac, m)) ?: ""
    }

    /** A synced track as GPX text (the app's GpxWriter, Komoot's type) – the page opens it like an imported file. */
    fun trackGpx(track: String, title: String): String {
        val t = TrackCode.of(track) ?: return ""
        return com.onpath.app.gpx.GpxWriter.write(title.ifBlank { "Track" },
            t.segments.map { s -> s.map { com.onpath.app.gpx.TrackPoint(it.lat, it.lon, it.ele) } },
            waypoints = t.marks.map { com.onpath.app.gpx.GpxWaypoint(it.lat, it.lon, it.name) },
            type = com.onpath.app.gpx.SportType.typeOf(t.activity, t.sac))
    }

    /**
     * A synced track's own line and numbers for its row in Meine Touren (Chriss 2026-12-13) – read from the track text alone:
     * nothing routed, nothing downloaded. The numbers are the opened track's ([WebImport.read] over [trackGpx]: the one
     * [com.onpath.app.time.TimeEstimate.trackStats]). JSON {m, up, down, s, here, segments}; here = the routing data along
     * it is in this page already (the rule of the quiet plans, [Engine.planIdle]) – only then the page makes its map
     * picture, which loads the map there. "" = no readable track or no line (TrackLine).
     */
    fun trackLine(track: String): String {
        val t = TrackCode.of(track) ?: return ""
        val segs = t.segments.map { s -> s.map { com.onpath.app.gpx.TrackPoint(it.lat, it.lon, it.ele) } }
        val st = com.onpath.app.time.TimeEstimate.trackStats(segs, t.activity, WebPace.factors(t.activity))
        if (!com.onpath.app.domain.tour.TrackLine.has(segs.sumOf { it.size }, st.distanceM)) return ""
        val all = segs.flatten()
        val step = maxOf(1, all.size / 200)
        val along = all.filterIndexed { i, _ -> i % step == 0 || i == all.size - 1 }.joinToString(";") { "${it.lat},${it.lon}" }
        return buildString {
            append("{\"m\":").append(Engine.num(st.distanceM, 1)).append(",\"up\":").append(Engine.num(st.ascentM, 1))
            append(",\"down\":").append(Engine.num(st.descentM, 1)).append(",\"s\":").append(Engine.num(st.durationS, 0))
            append(",\"here\":").append(!Engine.dataMissing(along, t.activity.name))
            append(",\"segments\":").append(segs.joinToString(",", "[", "]") { s ->
                s.joinToString(",", "[", "]") { "[" + Engine.num(it.lat, 6) + "," + Engine.num(it.lon, 6) + "]" }
            }).append('}')
        }
    }

    /** The id of [device]'s hello item (to delete this browser's own hello on Unpair, A-017 point 8). */
    fun helloId(device: String): String = SyncFormat.deviceItemId(device)

    /**
     * The ledger read again from the start of the mailbox ([since] = 0, A-017 point 3). [sameMailbox] false (the
     * folder's phone has a new mailbox now): the hellos and tombstones of the old mailbox go; every route and track
     * stays, as not sent yet with base 0 – like the phone's [SyncLedger.forget]. The phone may never have pulled a route
     * this browser sent (review 2026-11-01, sync H1: unpaired / reinstalled before its next pass), so "it comes back
     * from the phone" is not safe. Nothing is stamped (owner 2026-11-12): the next pull meets the phone's versions –
     * where the mailbox has the route already, its version keeps the id and this browser's only stays as a copy when
     * it differs (the same content → nothing to send).
     */
    fun rebase(ledger: String, sameMailbox: Boolean): String {
        val l = SyncLedger.read(ledger)
        return buildString {
            append(SyncLedger.HEADER).append(' ').append(SyncLedger.VERSION).append(" 0\n")
            for (e in l.entries.values) {
                if (!sameMailbox && (!e.item.isUserItem || e.item.deleted)) continue
                val dirty = e.dirty || !sameMailbox
                append(if (sameMailbox) e.rev else 0).append(' ').append(if (dirty) 'd' else '-').append(' ')
                    .append(SyncFormat.toText(SyncFormat.encode(e.item))).append('\n')
            }
        }
    }

    /**
     * What a mailbox page says beyond the shared decoder (§5.1): the JOIN item ({device, code} with a valid pairing code)
     * and every device hello with its role. JSON {join, hellos:[{device, name, role, deleted, updatedAt}]}.
     */
    fun peek(pair: String, page: String): String {
        val keys = SyncKeys.of("pair=$pair") ?: return "{\"join\":null,\"hellos\":[]}"
        var join = "null"
        val hellos = ArrayList<String>()
        for (line in page.split('\n')) {
            val p = line.trim().split(' ')
            if (p.size != 3) continue
            val x = SyncFormat.open(keys, p[0], b64(p[2])) ?: continue
            val secret = SyncJoin.secretOf(x)
            if (secret != null) {
                join = "{\"device\":" + str(x.device) + ",\"code\":" + str(PairCode.encode(secret)) + "}"
            } else if (x.kind == SyncItem.DEVICE) {
                hellos += "{\"device\":" + str(x.device) + ",\"name\":" + (x.name?.let(::str) ?: "null") + ",\"role\":" + (x.role ?: "null") +
                    ",\"tours\":" + (x.tours ?: "null") + ",\"deleted\":" + x.deleted + ",\"updatedAt\":" + x.updatedAt + "}"
            }
        }
        return "{\"join\":" + join + ",\"hellos\":" + hellos.joinToString(",", "[", "]") + "}"
    }

    /**
     * The JOIN item a phone writes into a browser's fresh mailbox ([pair] = the browser's code it scanned), sealed with
     * [nonce] (12 random bytes): "id blob". The phone app does this (A-017 app point 1); the page's tests play the phone.
     */
    fun joinBlob(pair: String, device: String, phoneCode: String, now: Double, nonce: String): String {
        val keys = SyncKeys.of("pair=$pair") ?: return ""
        val n = b64(nonce).takeIf { it.size >= 12 }?.copyOf(12) ?: return ""
        // field 5 is the bare code text, also when given a #pair= link
        val secret = PairCode.parse(phoneCode) ?: PairCode.parse("pair=" + phoneCode.trim()) ?: return ""
        return SyncJoin.ID + " " + SyncFormat.toText(SyncFormat.seal(keys, SyncJoin.item(secret, device, now.toLong()), n))
    }

    fun hello(ledger: String, device: String, name: String, now: Double): String =
        SyncLedger.read(ledger).also { it.hello(device, name, now.toLong()) }.write()

    /** This device's hello with its role ([SyncItem.ROLE_PHONE] / [SyncItem.ROLE_BROWSER], §5.1 field 6). */
    fun hello(ledger: String, device: String, name: String, now: Double, role: Int): String =
        SyncLedger.read(ledger).also { it.hello(device, name, now.toLong(), role.takeIf { r -> r > 0 }) }.write()

    /** A hello with its role and the tour count (field 14, as the phone app says it; the page's tests play the phone). */
    fun hello(ledger: String, device: String, name: String, now: Double, role: Int, tours: Int): String =
        SyncLedger.read(ledger).also { it.hello(device, name, now.toLong(), role.takeIf { r -> r > 0 }, tours.takeIf { n -> n >= 0 }) }.write()

    fun forget(ledger: String): String = SyncLedger.read(ledger).also { it.forget() }.write()

    /**
     * One mailbox page: [page] = lines "id rev blob", [upTo] its revision. Returns the new ledger text, then a line
     * with the number of blobs that could not be opened.
     */
    fun apply(ledger: String, pair: String, page: String, upTo: Double): String {
        val keys = SyncKeys.of("pair=$pair") ?: return ledger + "\n#bad -1"
        val l = SyncLedger.read(ledger)
        val blobs = page.split('\n').mapNotNull { line ->
            val p = line.trim().split(' ')
            if (p.size != 3) return@mapNotNull null
            val rev = p[1].toLongOrNull() ?: return@mapNotNull null
            Triple(p[0], rev, b64(p[2]))
        }
        val bad = l.apply(keys, blobs, upTo.toLong())
        return l.write() + "#bad $bad"
    }

    /**
     * What to upload: lines "id baseRev blob sent" ([sent] = the item bytes, handed back to [acked]). [random] =
     * 12 random bytes per item (nonces); at most as many items as it has nonces.
     */
    fun outbox(ledger: String, pair: String, random: String): String = outbox(ledger, pair, random, "")

    /**
     * As [outbox], only the items in [only] (comma-separated ids; "" = all) – the browser sends its hello without
     * "Save", everything else only with it (A-017).
     */
    fun outbox(ledger: String, pair: String, random: String, only: String): String {
        val keys = SyncKeys.of("pair=$pair") ?: return ""
        val rnd = b64(random)
        val l = SyncLedger.read(ledger)
        val ids = only.split(',').filter { it.isNotEmpty() }.toSet()
        l.reportTooLong()
        // the hello first, as in SyncRound: the browser sends a batch per round (pacing, §8) and the phone waits for it
        return l.outbox().filter { ids.isEmpty() || it.item.id in ids }.sortedBy { it.item.kind != SyncItem.DEVICE }
            .take(rnd.size / 12).mapIndexed { i, e ->
            val blob = l.seal(keys, e, rnd.copyOfRange(12 * i, 12 * i + 12))
            e.item.id + " " + e.rev + " " + SyncFormat.toText(blob) + " " + SyncFormat.toText(SyncFormat.encode(e.item))
        }.joinToString("\n")
    }

    fun acked(ledger: String, sent: String, rev: Double): String {
        val item: SyncItem = SyncFormat.fromText(sent)?.let(SyncFormat::decode) ?: return ledger
        return SyncLedger.read(ledger).also { it.acked(item, rev.toLong()) }.write()
    }

    // ---- kept places (Zuhause + favourites) ⇄ the open folder's ledger (web-sync.md, web-planner.md) ----
    // The shared sync/PlaceSync with the planner's line codec (WebKept = the app's SearchStore line). Home = one line or "",
    // favourites = lines joined with "\n", ids = comma-separated item ids.

    private val placeSync = PlaceSync(WebKept::encode, WebKept::decode)

    private fun ids(s: String) = s.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    private fun lines(s: String) = s.split('\n').filter { it.isNotBlank() }

    /** The page's lines as [SavedPlaces]; lines the planner cannot read are left out (never exported, never deleted). */
    private fun saved(home: String, favourites: String) = SavedPlaces(
        home = home.takeIf { it.isNotBlank() }?.let(WebKept::decode),
        favourites = lines(favourites).mapNotNull(WebKept::decode))

    /**
     * Before the round: what this browser keeps ([home], [favourites]) into [ledger] – the shared [PlaceSync.export]
     * (a favourite without a live item of the same place → kept, a live item no longer kept → its tombstone, Zuhause →
     * the home item). Items in [waiting] (comma-separated: their change from the phone is not in the browser's places
     * yet) and lines this browser cannot read are left alone. Returns the new ledger text. The page never calls this
     * with a store it could not read (keptplaces.ts forExport): "nothing kept" would delete every place on the phone.
     */
    fun placesExport(ledger: String, home: String, favourites: String, now: Double, device: String, waiting: String): String {
        val l = SyncLedger.read(ledger)
        val n = placeSync.export(l, saved(home, favourites), now.toLong(), device, ids(waiting).toSet())
        return if (n > 0) l.write() else ledger
    }

    /**
     * After the round: the place items [ids] (those the round changed, and any still waiting) into what this browser
     * keeps now ([home], [favourites]) – the shared [PlaceSync.import]. [seenKnown] false = what was kept at the export
     * is not known (a leftover from an earlier round, a restore), else [seenHome] / [seenFavourites]. JSON {home,
     * favourites} as [WebKept.apply]. A place keeps the line it came with (a newer app's further fields stay); lines the
     * planner cannot read stay as they are.
     */
    fun placesImport(ledger: String, ids: String, home: String, favourites: String,
                     seenHome: String, seenFavourites: String, seenKnown: Boolean): String {
        val l = SyncLedger.read(ledger)
        val out = placeSync.import(l, ids(ids), saved(home, favourites), if (seenKnown) saved(seenHome, seenFavourites) else null)
        // each place's own line: the browser's as it was, else the item's (encoded afresh only when neither is known)
        val lineOf = HashMap<Place, String>()
        for (e in l.entries.values) e.item.place?.let { line -> WebKept.decode(line)?.let { p -> lineOf.getOrPut(p) { line } } }
        for (line in listOfNotNull(home.takeIf { it.isNotBlank() }) + lines(favourites)) WebKept.decode(line)?.let { lineOf[it] = line }
        val enc = { p: Place -> lineOf[p] ?: WebKept.encode(p) }
        val unreadable = lines(favourites).filter { WebKept.decode(it) == null }
        val h = out.home?.let(enc) ?: home.takeIf { it.isNotBlank() && WebKept.decode(it) == null }
        return "{\"home\":" + (h?.let(::str) ?: "null") + ",\"favourites\":" +
            (out.favourites.map(enc) + unreadable).joinToString(",", "[", "]") { str(it) } + "}"
    }

    /** The kept-place items [after] changed against [before] (both ledger texts): comma-separated ids ([PlaceSync.changed]). */
    fun placesChanged(before: String, after: String): String =
        PlaceSync.changed(SyncLedger.read(before).entries.mapValues { it.value.item }, SyncLedger.read(after)).joinToString(",")

    /** The kept-place items of [ledger]: [{id, home, deleted, dirty, device, place}] (place = the line, null = none). */
    fun placeItems(ledger: String): String = SyncLedger.read(ledger).entries.values.filter { it.item.kind == SyncItem.PLACE }
        .joinToString(",", "[", "]") { e ->
            "{\"id\":" + str(e.item.id) + ",\"home\":" + (e.item.id == SyncPlaces.HOME_ID) + ",\"deleted\":" + e.item.deleted +
                ",\"dirty\":" + e.dirty + ",\"device\":" + str(e.item.device) + ",\"place\":" + (e.item.place?.let(::str) ?: "null") + "}"
        }

    /**
     * [ledger] without its kept-place items, read again from the start (since = 0): a folder that opens (a pairing) takes
     * the phone's places fresh from its mailbox and exports this browser's again – the same line meets as one item, no
     * old tombstone of a closed folder deletes what this browser keeps (web-sync.md „Pairing“, like the phone's
     * forget). Every other line stays as it is.
     */
    fun placesForget(ledger: String): String {
        val all = lines(ledger)
        val head = all.firstOrNull()?.split(' ') ?: return ledger
        if (head.size < 3 || head[0] != SyncLedger.HEADER || head[1].toIntOrNull() != SyncLedger.VERSION) return ledger
        return buildString {
            append(head[0]).append(' ').append(head[1]).append(" 0\n")
            for (line in all.drop(1)) {
                val item = line.split(' ').getOrNull(2)?.let(SyncFormat::fromText)?.let(SyncFormat::decode)
                if (item?.kind == SyncItem.PLACE) continue
                append(line).append('\n')
            }
        }
    }

    private fun str(s: String): String = buildString {
        append('"')
        for (c in s) when {
            c == '"' -> append("\\\"")
            c == '\\' -> append("\\\\")
            c < ' ' -> append("\\u").append(c.code.toString(16).padStart(4, '0'))
            else -> append(c)
        }
        append('"')
    }
}

// ---- plan sync (WebSync.kt, docs/design/web-sync.md) ----
@JSExport fun syncPairNew(random: String): String = WebSync.pairNew(random)
@JSExport fun syncPairParse(text: String): String = WebSync.pairParse(text)
@JSExport fun syncKeys(pair: String): String = WebSync.keys(pair)
@JSExport fun syncNewId(random: String): String = WebSync.newId(random)
@JSExport fun syncNewDevice(random: String): String = WebSync.newDevice(random)
@JSExport fun syncList(ledger: String, device: String): String = WebSync.list(ledger, device)
@JSExport fun syncDevices(ledger: String, device: String): String = WebSync.devices(ledger, device)
@JSExport fun syncPhoneGone(ledger: String, phone: String): Boolean = WebSync.phoneGone(ledger, phone)
@JSExport fun syncState(ledger: String): String = WebSync.state(ledger)
@JSExport fun syncLimits(): String = WebSync.limits()
@JSExport fun syncSave(ledger: String, id: String, plan: String, title: String, now: Double, device: String,
                       routing: String, routingData: String): String =
    WebSync.save(ledger, id, plan, title, now, device, routing, routingData)
/**
 * What the phone will read of the plan item [id] in [ledger] – the shared readers it runs too (captain 2026-12-05 „the day is
 * the unit“: tag 11 / field 13 by day key): `{"facts":[{"m":…,"up":…,"down":…,"s":…}|null,…]|null,"overview":{"segments":[n,…],
 * "tol":30,"bytes":…,"days":[[n,…]|null,…],"hash":["…"|null,…],"tips":[[lat,lon,lat,lon],…]}|null,"nights":[i,…],"ends":k}` – per
 * day its piece's point counts and a short hash of its points (null = no piece for that day), each segment's first and last
 * point, the plan points with a night mark and the count of open ends (tag 9). For the tests and the diagnostics.
 */
@JSExport fun syncItemDerived(ledger: String, id: String): String = try {
    val item = com.onpath.app.sync.SyncLedger.read(ledger).get(id)
    val facts = item?.plan?.let { com.onpath.app.routing.PlanCode.decode(it) }?.dayFacts
    val line = com.onpath.app.sync.PlanOverview.read(item?.plan, item?.overview)
    val days = com.onpath.app.sync.PlanOverview.readDays(item?.plan, item?.overview)?.second
    val plan = item?.plan?.let { com.onpath.app.routing.PlanCode.decode(it) }
    buildString {
        append("{\"facts\":")
        append(facts?.joinToString(",", "[", "]") { f -> f?.let { "{\"m\":${it.distanceM},\"up\":${it.ascentM},\"down\":${it.descentM},\"s\":${it.timeS}}" } ?: "null" } ?: "null")
        append(",\"overview\":")
        append(line?.let { l -> "{\"segments\":" + l.segments.joinToString(",", "[", "]") { it.size.toString() } + ",\"tol\":${l.toleranceM},\"bytes\":${item?.overview?.length ?: 0}" +
            ",\"days\":" + days.orEmpty().joinToString(",", "[", "]") { d -> d?.joinToString(",", "[", "]") { it.size.toString() } ?: "null" } +
            ",\"hash\":" + days.orEmpty().joinToString(",", "[", "]") { d -> d?.let { "\"" + pieceHash(it) + "\"" } ?: "null" } +
            ",\"tips\":" + l.segments.joinToString(",", "[", "]") { s -> listOf(s.first(), s.last()).joinToString(",", "[", "]") { "${it.lat},${it.lon}" } } + "}" } ?: "null")
        append(",\"nights\":"); append(plan?.nights?.keys?.sorted()?.joinToString(",", "[", "]") ?: "[]")
        append(",\"ends\":"); append(plan?.openEnds?.size ?: 0)
        append('}')
    }
} catch (e: Exception) {
    com.onpath.app.debug.Problems.warn("sync", "Reading a plan item's derived parts failed", e); "{\"facts\":null,\"overview\":null}"
}
/** A short hash of a day's piece (FNV-1a over its points in 1e-5°) – the same piece, the same hash. */
internal fun pieceHash(segs: List<List<com.onpath.app.routing.GeoPoint>>): String {
    var h = 0x811c9dc5L
    fun mix(v: Long) { h = ((h xor (v and 0xffffffffL)) * 0x01000193L) and 0xffffffffL }
    for (s in segs) { mix(0x7fL); for (g in s) { mix((g.lat * 1e5).roundToLong()); mix((g.lon * 1e5).roundToLong()) } }
    return h.toString(16)
}
/** Save (Speichern) of the page's plan: with this engine's routing fingerprint and rd5 dates (fields 7 / 8, §5.2). */
@JSExport fun syncSaveRouted(ledger: String, id: String, plan: String, title: String, now: Double, device: String): String =
    WebSync.saveRouted(ledger, id, plan, title, now, device)
@JSExport fun syncRename(ledger: String, id: String, title: String, now: Double, device: String): String =
    WebSync.rename(ledger, id, title, now, device)
@JSExport fun syncSetFavourite(ledger: String, id: String, favourite: Int, now: Double, device: String): String =
    WebSync.setFavourite(ledger, id, favourite != 0, now, device)
@JSExport fun syncPlanFacts(plan: String): String = WebSync.planFacts(plan)
@JSExport fun syncDelete(ledger: String, id: String, now: Double, device: String): String = WebSync.delete(ledger, id, now, device)
@JSExport fun syncHello(ledger: String, device: String, name: String, now: Double): String = WebSync.hello(ledger, device, name, now)
@JSExport fun syncForget(ledger: String): String = WebSync.forget(ledger)
/** The mailbox lost its history (review sync M4, the app's SyncRound): read from 0, every live item to send again. */
@JSExport fun syncRestart(ledger: String): String = com.onpath.app.sync.SyncLedger.read(ledger).also { it.restart() }.write()
/** Save over a saved route that sync changed meanwhile → a copy (review sync H3, the app's sync/SaveRule). */
@JSExport fun saveKeepsOtherEdit(opened: String, stored: String): Boolean =
    com.onpath.app.sync.SaveRule.keepsOtherEdit(opened.ifEmpty { null }, stored.ifEmpty { null })
@JSExport fun syncApply(ledger: String, pair: String, page: String, upTo: Double): String = WebSync.apply(ledger, pair, page, upTo)
@JSExport fun syncOutbox(ledger: String, pair: String, random: String): String = WebSync.outbox(ledger, pair, random)
@JSExport fun syncAcked(ledger: String, sent: String, rev: Double): String = WebSync.acked(ledger, sent, rev)
// A-017 (web-sync.md folders): JOIN redirect, device role, tracks, push only on Save, read again from the start
@JSExport fun syncOutboxOf(ledger: String, pair: String, random: String, only: String): String =
    WebSync.outbox(ledger, pair, random, only)
@JSExport fun syncHelloAs(ledger: String, device: String, name: String, now: Double, role: Int): String =
    WebSync.hello(ledger, device, name, now, role)
/** A hello with the tour count (field 14) as the phone app writes it – for the page's tests that play the phone. */
@JSExport fun syncHelloTours(ledger: String, device: String, name: String, now: Double, role: Int, tours: Int): String =
    WebSync.hello(ledger, device, name, now, role, tours)
@JSExport fun syncPeek(pair: String, page: String): String = WebSync.peek(pair, page)
@JSExport fun syncJoinBlob(pair: String, device: String, phoneCode: String, now: Double, nonce: String): String =
    WebSync.joinBlob(pair, device, phoneCode, now, nonce)
@JSExport fun syncHelloId(device: String): String = WebSync.helloId(device)
@JSExport fun syncRebase(ledger: String, sameMailbox: Int): String = WebSync.rebase(ledger, sameMailbox != 0)
/** Tours of folder [from] moved into folder [into] – never stamped newer, nothing in [into] pushed away (owner 2026-11-12). */
@JSExport fun syncTake(into: String, from: String): String = WebSync.take(into, from)
@JSExport fun syncSaveTrack(ledger: String, id: String, track: String, title: String, now: Double, device: String): String =
    WebSync.saveTrack(ledger, id, track, title, now, device)
@JSExport fun syncTrackFit(segments: String, marks: String, activity: String, sac: Int): String = WebSync.trackFit(segments, marks, activity, sac)
@JSExport fun syncTrackGpx(track: String, title: String): String = WebSync.trackGpx(track, title)
/** A synced track's line and numbers for its row in Meine Touren (WebSync.trackLine). */
@JSExport fun syncTrackLine(track: String): String = WebSync.trackLine(track)
// kept places ⇄ the sync (web-sync.md: kind 5, the shared PlaceSync with WebKept's line codec)
@JSExport fun syncPlacesExport(ledger: String, home: String, favourites: String, now: Double, device: String, waiting: String): String =
    WebSync.placesExport(ledger, home, favourites, now, device, waiting)
@JSExport fun syncPlacesImport(ledger: String, ids: String, home: String, favourites: String, seenHome: String, seenFavourites: String,
    seenKnown: Int): String = WebSync.placesImport(ledger, ids, home, favourites, seenHome, seenFavourites, seenKnown != 0)
@JSExport fun syncPlacesChanged(before: String, after: String): String = WebSync.placesChanged(before, after)
@JSExport fun syncPlaceItems(ledger: String): String = WebSync.placeItems(ledger)
@JSExport fun syncPlacesForget(ledger: String): String = WebSync.placesForget(ledger)
