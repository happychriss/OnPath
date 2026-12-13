package com.onpath.app.sync

import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlanCode
import com.onpath.app.routing.SharedPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Pairing code, keys, item and blob formats, the conflict rule and the local ledger (docs/design/web-sync.md). */
class PlanSyncTest {
    private val secret = ByteArray(32) { (it * 7 + 1).toByte() }
    private val keys = SyncKeys(secret)
    private val phone = SyncFormat.newDevice(ByteArray(8) { 1 })
    private val web = SyncFormat.newDevice(ByteArray(8) { 2 })
    private val plan = PlanCode.encode(SharedPlan(listOf(GeoPoint(46.6717, 11.15), GeoPoint(46.6879, 11.1111)), Activity.HIKE, 3, title = "Waalweg"))
    private fun id(n: Int) = SyncFormat.newId(ByteArray(16) { n.toByte() })
    private fun item(n: Int, at: Long, dev: String = phone, title: String? = "Plan $n") =
        SyncItem(id(n), at, dev, title = title, plan = plan)

    // ---- pairing code ----

    @Test fun pairingLinkRoundTrip() {
        val link = PairCode.link("https://plan.onpath.earth/#p=old", secret)
        assertTrue(link, link.startsWith("https://plan.onpath.earth/#pair="))
        assertEquals(44, link.substringAfter("#pair=").length)
        assertTrue(secret.contentEquals(PairCode.parse(link)!!))
        assertTrue(secret.contentEquals(PairCode.parse("  pair=" + PairCode.encode(secret) + " ")!!))
        assertTrue(secret.contentEquals(PairCode.parse("https://x/?a=1&pair=" + PairCode.encode(secret))!!))
    }

    @Test fun pairingParseNeverThrows() {
        val code = PairCode.encode(secret)
        for (t in listOf("", " ", "pair=", "pair=!!", "#pair=" + code.dropLast(2), "#pair=A", PairCode.encode(secret),
            "#p=$code", "#pair=" + "B" + code.drop(1), "https://plan.onpath.earth/#p=$plan", "x".repeat(5000))) {
            assertNull(t.take(40), PairCode.parse(t))
        }
        val rnd = Random(1)
        repeat(500) { PairCode.parse("#pair=" + String(CharArray(rnd.nextInt(0, 60)) { "AZaz09-_x".random(rnd) })) }
    }

    @Test fun planLinksAndPairingLinksDoNotMix() {
        assertNull(PlanCode.parse(PairCode.link("https://plan.onpath.earth/", secret)))
        assertNull(PairCode.parse(PlanCode.link("https://plan.onpath.earth/", PlanCode.decode(plan)!!)))
    }

    /** Frozen: the browser test (web/app/test/sync-smoke.mjs) and the app's tests check the same values. */
    @Test fun keysAreFrozenForVersion1() {
        assertEquals("AQEIDxYdJCsyOUBHTlVcY2pxeH-GjZSboqmwt77FzNPa", PairCode.encode(secret))
        assertEquals(22, keys.mailbox.length)
        assertEquals(43, keys.token.length)
        assertEquals(FROZEN_MAILBOX, keys.mailbox)
        assertEquals(FROZEN_TOKEN, keys.token)
        assertEquals(FROZEN_CHECK, keys.check)
        assertTrue(Regex("""\d{3} \d{3}""").matches(keys.check))
        val other = SyncKeys(ByteArray(32))
        assertNotEquals(keys.mailbox, other.mailbox)
        assertNotEquals(keys.token, other.token)
        assertFalse(keys.content.contentEquals(other.content))
    }

    @Test fun blobIsFrozenForVersion1() {
        val it = SyncItem(id(9), 1_793_000_000_000, web, title = "Waalweg", plan = plan)
        val blob = SyncFormat.seal(keys, it, ByteArray(12) { 5 })
        assertEquals(FROZEN_BLOB, SyncFormat.toText(blob))
        assertEquals(it, SyncFormat.open(keys, id(9), blob))
    }

    // ---- item + blob ----

    @Test fun itemRoundTrip() {
        val a = SyncItem(id(1), 1_793_000_000_123, web, title = "Ü ß ✓ \u0007tab", plan = plan)
        val back = SyncFormat.decode(SyncFormat.encode(a))!!
        assertEquals(a.copy(title = "Ü ß ✓ tab"), back)
        val dev = SyncItem(SyncFormat.deviceItemId(phone), 5, phone, kind = SyncItem.DEVICE, name = "Pixel 8")
        assertEquals(dev, SyncFormat.decode(SyncFormat.encode(dev)))
        val tomb = SyncItem(id(2), 7, phone, deleted = true)
        assertEquals(tomb, SyncFormat.decode(SyncFormat.encode(tomb)))
        assertEquals(PlanCode.decode(plan), PlanCode.decode(back.plan!!))
    }

    @Test fun itemSkipsUnknownFieldsAndRefusesDamage() {
        val bytes = SyncFormat.encode(item(1, 10)) + byteArrayOf(42, 2, 1, 2) // tag 42 (unknown), 2 bytes (9 is the star since 2026-11-13)
        assertEquals(item(1, 10), SyncFormat.decode(bytes))
        val good = SyncFormat.encode(item(1, 10))
        for (n in 0 until good.size - 1) SyncFormat.decode(good.copyOf(n)) // never throws
        assertNull(SyncFormat.decode(good.copyOf(20)))
        assertNull(SyncFormat.decode(byteArrayOf(2) + good.drop(1)))
        val rnd = Random(3)
        repeat(2000) { SyncFormat.decode(rnd.nextBytes(rnd.nextInt(0, 80))) }
    }

    // ---- A-017: JOIN item and the role in a hello (docs/design/web-sync.md §5.1) ----

    /** Frozen: the web planner reads exactly these bytes (kind 4, id SHA-256("OnPath join"), field 5 = the code). */
    @Test fun joinItemIsFrozen() {
        assertEquals(FROZEN_JOIN_ID, SyncJoin.ID)
        val join = SyncJoin.item(secret, phone, 1_793_000_000_000)
        assertEquals(SyncItem.JOIN, join.kind)
        assertEquals(PairCode.encode(secret), join.pairCode)
        val bytes = SyncFormat.encode(join)
        assertEquals(FROZEN_JOIN_ITEM, B64.encode(bytes))
        val back = SyncFormat.decode(bytes)!!
        assertEquals(join, back)
        assertTrue(secret.contentEquals(SyncJoin.secretOf(back)!!))
        assertFalse("a JOIN is never a user item – never copied, never a route", back.isUserItem)
        // sealed with the browser's keys, readable only with them
        val browserKeys = SyncKeys(ByteArray(32) { (it + 100).toByte() })
        val blob = SyncFormat.seal(browserKeys, join, ByteArray(12) { 3 })
        assertNull(SyncFormat.open(keys, join.id, blob))
        val ledger = SyncLedger.empty()
        assertEquals(0, ledger.apply(browserKeys, listOf(Triple(join.id, 1L, blob)), 1))
        assertTrue(secret.contentEquals(SyncJoin.secretIn(ledger)!!))
        // no JOIN, a deleted one, a damaged code or another id: nothing to adopt
        assertNull(SyncJoin.secretIn(SyncLedger.empty()))
        assertNull(SyncJoin.secretOf(join.copy(deleted = true)))
        assertNull(SyncJoin.secretOf(join.copy(pairCode = "AQEI")))
        assertNull(SyncJoin.secretOf(join.copy(id = id(1))))
        assertNull(SyncJoin.secretOf(item(1, 10)))
    }

    @Test fun helloCarriesTheRoleAndOldHellosStillRead() {
        val hello = SyncItem(SyncFormat.deviceItemId(phone), 5, phone, kind = SyncItem.DEVICE, name = "Pixel 8", role = SyncItem.ROLE_PHONE)
        assertEquals(hello, SyncFormat.decode(SyncFormat.encode(hello)))
        val browser = hello.copy(device = web, role = SyncItem.ROLE_BROWSER)
        assertEquals(SyncItem.ROLE_BROWSER, SyncFormat.decode(SyncFormat.encode(browser))!!.role)
        // a hello from an older app / page: no field 6 → role unknown; its bytes are unchanged by the new code
        val old = hello.copy(role = null)
        assertNull(SyncFormat.decode(SyncFormat.encode(old))!!.role)
        assertEquals(SyncFormat.encode(old).size + 3, SyncFormat.encode(hello).size) // tag 6, length 1, value 1
        // an old reader skips field 6: the bytes before it are the old hello's
        assertTrue(SyncFormat.encode(hello).copyOf(SyncFormat.encode(old).size).contentEquals(SyncFormat.encode(old)))
        // the ledger writes the role and writes the hello again once when a role comes in
        val l = SyncLedger.empty()
        l.hello(phone, "Pixel 8", 10)
        assertNull(l.get(SyncFormat.deviceItemId(phone))!!.role)
        l.hello(phone, "Pixel 8", 20, SyncItem.ROLE_PHONE)
        assertEquals(SyncItem.ROLE_PHONE, l.get(SyncFormat.deviceItemId(phone))!!.role)
        val e = l.entries.getValue(SyncFormat.deviceItemId(phone))
        l.acked(e.item, 3)
        l.hello(phone, "Pixel 8", 30, SyncItem.ROLE_PHONE)
        l.hello(phone, "Pixel 8", 40) // a caller without a role keeps the one there
        assertTrue("unchanged hello: nothing to upload", l.outbox().isEmpty())
        assertEquals(SyncItem.ROLE_PHONE, l.get(SyncFormat.deviceItemId(phone))!!.role)
    }

    /**
     * Field 14 (owner 2026-12-06, 250 tours for phone + browser together): the phone's hello says how many tours it holds, so a
     * browser pairing for the first time knows the number before the phone's tours have all come up (30 a pass).
     */
    @Test fun helloCarriesTheTourCountAndOldReadersSkipIt() {
        val hello = SyncItem(SyncFormat.deviceItemId(phone), 5, phone, kind = SyncItem.DEVICE, name = "Pixel 8", role = SyncItem.ROLE_PHONE, tours = 300)
        assertEquals(hello, SyncFormat.decode(SyncFormat.encode(hello)))
        assertEquals(0, SyncFormat.decode(SyncFormat.encode(hello.copy(tours = 0)))!!.tours)
        // without the count (an older app, a browser): no field 14, the bytes as before
        val old = hello.copy(tours = null)
        assertNull(SyncFormat.decode(SyncFormat.encode(old))!!.tours)
        assertTrue(SyncFormat.encode(hello).copyOf(SyncFormat.encode(old).size).contentEquals(SyncFormat.encode(old)))
        // an older reader (fields up to 13) skips it and reads the same hello
        assertEquals(old, SyncFormat.decode(SyncFormat.encode(hello), knownTags = 13))
        // only a hello carries it
        assertNull(SyncFormat.decode(SyncFormat.encode(item(1, 10).copy(tours = 5)))!!.tours)
        // the ledger: the hello is written again when the count changes; a caller without a count keeps the one there
        val l = SyncLedger.empty()
        val id = SyncFormat.deviceItemId(phone)
        l.hello(phone, "Pixel 8", 5, SyncItem.ROLE_PHONE, tours = 2)
        // the number changes between two passes while the mailbox has not stored the hello (rev 0): the new hello says it
        l.hello(phone, "Pixel 8", 10, SyncItem.ROLE_PHONE, tours = 3)
        assertEquals(3, l.get(id)!!.tours)
        assertEquals(0L, l.entries.getValue(id).rev)
        assertEquals("one hello waits, with the new number", listOf(3), l.outbox().map { it.item.tours })
        l.acked(l.entries.getValue(id).item, 1)
        l.hello(phone, "Pixel 8", 20, SyncItem.ROLE_PHONE, tours = 3)
        l.hello(phone, "Pixel 8", 30, SyncItem.ROLE_PHONE)
        assertTrue("same count: nothing to upload", l.outbox().isEmpty())
        assertEquals(3, l.get(id)!!.tours)
        l.hello(phone, "Pixel 8", 40, SyncItem.ROLE_PHONE, tours = 4)
        assertEquals(4, l.get(id)!!.tours)
        assertEquals(listOf(id), l.outbox().map { it.item.id })
    }

    /** Hello field 15 (Chriss 2026-12-13): the phone says a tour runs; an older reader skips it, without it no tour runs. */
    @Test fun theHelloSaysThatATourRuns() {
        val id = SyncFormat.deviceItemId(phone)
        val l = SyncLedger.empty()
        l.hello(phone, "Pixel 8", 5, SyncItem.ROLE_PHONE, tours = 3)
        val before = l.get(id)!!
        assertFalse(before.onTour)
        l.hello(phone, "Pixel 8", 10, SyncItem.ROLE_PHONE, onTour = true)
        val on = l.get(id)!!
        assertEquals("the count stays", 3, on.tours)
        assertEquals(on, SyncFormat.decode(SyncFormat.encode(on)))
        assertTrue(on.onTour)
        assertEquals("an older reader: the same hello without it", on.copy(onTour = false), SyncFormat.decode(SyncFormat.encode(on), knownTags = 14))
        assertEquals("the stored ledger keeps it", on, SyncLedger.read(l.write()).get(id))
        // said once: nothing to upload again; a caller that does not know (null) leaves it
        l.acked(on, 1)
        l.hello(phone, "Pixel 8", 20, SyncItem.ROLE_PHONE, onTour = true)
        l.hello(phone, "Pixel 8", 30, SyncItem.ROLE_PHONE)
        assertTrue(l.outbox().isEmpty())
        l.hello(phone, "Pixel 8", 40, SyncItem.ROLE_PHONE, onTour = false)
        assertEquals(listOf(false), l.outbox().map { it.item.onTour })
        // the end: the bytes of a phone that never said it
        assertEquals(SyncFormat.encode(before.copy(updatedAt = 40)).toList(), SyncFormat.encode(l.get(id)!!).toList())
        // only a live hello carries it
        assertFalse(SyncFormat.decode(SyncFormat.encode(item(1, 10).copy(onTour = true)))!!.onTour)
    }

    // ---- routing fingerprint + routing data dates in a plan item (docs/design/routing-fingerprint.md "Sync fields") ----

    private val fp = "r1-3fa9c2e81b04"
    private val data = "E10_N45:20752,E5_N45:20750"

    @Test fun planItemWithRoutingFieldsIsFrozen() {
        val it = SyncItem(id(9), 1_793_000_000_000, web, title = "Waalweg", routing = fp, routingData = data)
        val bytes = SyncFormat.encode(it)
        // also built by hand in Python: …, 7 = "r1-…" (15 bytes), 8 = "E10_N45:20752,E5_N45:20750" (26 bytes)
        assertEquals(FROZEN_ROUTING_ITEM, B64.encode(bytes))
        assertEquals(it, SyncFormat.decode(bytes))
    }

    @Test fun routingFieldsRoundTripAndOldItemsStillRead() {
        val with = item(1, 10).copy(routing = fp, routingData = data)
        assertEquals(with, SyncFormat.decode(SyncFormat.encode(with)))
        val old = item(1, 10)
        val back = SyncFormat.decode(SyncFormat.encode(old))!!
        assertNull(back.routing); assertNull(back.routingData)
        assertEquals(old, back)
        // only one of the two
        assertEquals(old.copy(routing = fp), SyncFormat.decode(SyncFormat.encode(old.copy(routing = fp))))
        assertEquals(old.copy(routingData = data), SyncFormat.decode(SyncFormat.encode(old.copy(routingData = data))))
        // the item without them has the bytes of today's format (the blob stays frozen)
        assertTrue(SyncFormat.encode(with).copyOf(SyncFormat.encode(old).size).contentEquals(SyncFormat.encode(old)))
        // garbage in the fields: dropped, never a wrong value
        val bad = old.copy(routing = "r1 3fa9!" + "x".repeat(40), routingData = "E10_N45:x,../etc:1,E5_N45:20750")
        val b2 = SyncFormat.decode(SyncFormat.encode(bad))!!
        assertNull(b2.routing)
        assertEquals("E5_N45:20750", b2.routingData)
        // a newer fingerprint format passes through (only the comparer decides what it can compare)
        assertEquals("r2-abc", SyncFormat.decode(SyncFormat.encode(old.copy(routing = "r2-abc")))!!.routing)
    }

    /** PLAN items only: a track, a hello, a tombstone of a track never carry them. */
    @Test fun routingFieldsOnlyInPlans() {
        val hello = SyncItem(SyncFormat.deviceItemId(phone), 5, phone, kind = SyncItem.DEVICE, name = "Pixel 8")
        assertEquals(SyncFormat.encode(hello).size, SyncFormat.encode(hello.copy(routing = fp, routingData = data)).size)
        val tomb = SyncItem(id(2), 7, phone, deleted = true, kind = SyncItem.TRACK)
        assertNull(SyncFormat.decode(SyncFormat.encode(tomb.copy(routing = fp)))!!.routing)
    }

    /**
     * An older app / page reads a new item as the plain plan: fields 7 and 8 come after every field it knows and are
     * skipped like any unknown tag. Emulated with today's reader by renumbering 7 / 8 to tags it does not know either.
     */
    @Test fun anOldReaderSkipsTheRoutingFields() {
        val old = item(1, 10)
        val bytes = SyncFormat.encode(old.copy(routing = fp, routingData = data))
        val head = SyncFormat.encode(old).size
        // the rest are exactly two fields: tag 7 and tag 8
        assertEquals(7, bytes[head].toInt()); assertEquals(fp.length, bytes[head + 1].toInt())
        val second = head + 2 + fp.length
        assertEquals(8, bytes[second].toInt()); assertEquals(data.length, bytes[second + 1].toInt())
        assertEquals(bytes.size, second + 2 + data.length)
        val renumbered = bytes.copyOf().also { it[head] = 98; it[second] = 99 }
        assertEquals("tags it does not know: the old plan, nothing else", old, SyncFormat.decode(renumbered))
        // and the blob opens as before
        val blob = SyncFormat.seal(keys, old.copy(routing = fp, routingData = data), ByteArray(12) { 4 })
        assertEquals(fp, SyncFormat.open(keys, old.id, blob)!!.routing)
    }

    /** Not content: a re-save with other routing is the same plan – no conflict copy, one winner on every side. */
    @Test fun routingFieldsAreNoContent() {
        val a = item(1, 10).copy(routing = fp, routingData = data)
        val b = item(1, 20, dev = web).copy(routing = "r1-000000000000", routingData = "E10_N45:20760")
        assertTrue(a.sameContent(b.copy(device = phone, updatedAt = 10)))
        assertTrue(a.sameContent(item(1, 10)))
        assertFalse(a.sameContent(a.copy(title = "other")))
        val m = SyncMerge.merge(a, b)
        assertEquals(b, m.winner); assertNull("no copy for other routing", m.copy)
        assertEquals(m, SyncMerge.merge(b, a))
        // same time and device: content decides first, the routing fields only for the same content – a total order
        val c = item(1, 10).copy(routing = "r1-ffffffffffff")
        assertTrue(SyncMerge.newer(c, a) != SyncMerge.newer(a, c))
        assertEquals(SyncMerge.merge(a, c).winner, SyncMerge.merge(c, a).winner)
        assertNull(SyncMerge.merge(a, c).copy)
        val t = item(1, 10, title = "Zz")
        assertEquals("the title (content) decides, not the routing fields", SyncMerge.newer(t, item(1, 10)),
            SyncMerge.newer(t, a))
        // the ledger: a remote version with only other routing replaces the local one quietly
        val l = SyncLedger.empty()
        l.save(a.id, plan, "Plan 1", 10, phone, routing = fp, routingData = data)
        val mine = l.get(a.id)!!
        assertEquals(fp, mine.routing); assertEquals(data, mine.routingData)
        val merged = SyncMerge.reconcile(l.entries, listOf(RemoteItem(b, 5)))
        assertEquals(1, merged.size)
        assertEquals("r1-000000000000", merged.getValue(a.id).item.routing)
        // the ledger file keeps the fields; a rename keeps them (the plan was not routed again)
        val back = SyncLedger.read(l.write())
        assertEquals(mine, back.get(a.id))
        back.rename(a.id, "New name", 30, phone)
        assertEquals(fp, back.get(a.id)!!.routing)
    }

    // ---- favourites (owner 2026-11-13): field 9, one varint – 1 starred, 0 not; missing = not said ----

    @Test fun favouriteFieldIsFrozenAndOptional() {
        val old = item(1, 10)
        val head = SyncFormat.encode(old)
        // the item without a star has today's bytes (the blob stays frozen); with one, exactly the field 09 01 01 / 09 01 00
        assertTrue(SyncFormat.encode(old.copy(favourite = null)).contentEquals(head))
        val on = SyncFormat.encode(old.copy(favourite = true))
        val off = SyncFormat.encode(old.copy(favourite = false))
        assertTrue(on.copyOf(head.size).contentEquals(head))
        assertEquals(listOf(9, 1, 1), on.drop(head.size).map { it.toInt() })
        assertEquals(listOf(9, 1, 0), off.drop(head.size).map { it.toInt() })
        // after the routing fields too
        val routed = old.copy(routing = fp, routingData = data)
        assertEquals(listOf(9, 1, 1), SyncFormat.encode(routed.copy(favourite = true)).drop(SyncFormat.encode(routed).size).map { it.toInt() })
        // round trips
        for (f in listOf(true, false, null)) assertEquals(old.copy(favourite = f), SyncFormat.decode(SyncFormat.encode(old.copy(favourite = f))))
        val track = SyncItem(id(3), 5, phone, kind = SyncItem.TRACK, title = "Ritten", track = "AQID", favourite = true)
        assertEquals(track, SyncFormat.decode(SyncFormat.encode(track)))
    }

    /** An older app / page skips field 9 like any unknown tag: the plain item, nothing else. */
    @Test fun anOldReaderSkipsTheStar() {
        val old = item(1, 10)
        val bytes = SyncFormat.encode(old.copy(favourite = true))
        val renumbered = bytes.copyOf().also { it[SyncFormat.encode(old).size] = 99 }
        assertEquals(old, SyncFormat.decode(renumbered))
        // and the blob opens as before
        assertEquals(true, SyncFormat.open(keys, old.id, SyncFormat.seal(keys, old.copy(favourite = true), ByteArray(12) { 4 }))!!.favourite)
    }

    /** Plans and tracks only: a hello and a tombstone never carry a star. */
    @Test fun starOnlyOnLivePlansAndTracks() {
        val hello = SyncItem(SyncFormat.deviceItemId(phone), 5, phone, kind = SyncItem.DEVICE, name = "Pixel 8")
        assertEquals(SyncFormat.encode(hello).size, SyncFormat.encode(hello.copy(favourite = true)).size)
        val tomb = SyncItem(id(2), 7, phone, deleted = true, kind = SyncItem.PLAN)
        assertEquals(SyncFormat.encode(tomb).size, SyncFormat.encode(tomb.copy(favourite = true)).size)
        assertNull(SyncFormat.decode(SyncFormat.encode(tomb.copy(favourite = true)))!!.favourite)
    }

    /**
     * A star change is content (an edit, a new version); "not said" (null, an older writer) and "not starred" are the
     * same content – no conflict copy, no upload for every route after the update.
     */
    @Test fun aStarIsContentNotSaidIsNoStar() {
        val a = item(1, 10)
        assertFalse(a.sameContent(a.copy(favourite = true)))
        assertTrue(a.sameContent(a.copy(favourite = false)))
        assertTrue(a.copy(favourite = true).sameContent(a.copy(favourite = true, updatedAt = 99, device = web)))
        val l = SyncLedger.empty()
        l.save(a.id, plan, "Plan 1", 10, phone)
        assertNull(l.get(a.id)!!.favourite)
        assertTrue(l.setFavourite(a.id, true, 11, phone))
        val starred = l.get(a.id)!!
        assertEquals(true, starred.favourite); assertEquals(11, starred.updatedAt)
        // a Save / rename that says nothing about the star keeps it (the page's Save before it knows stars)
        l.save(a.id, plan, "Plan 1b", 12, web)
        assertEquals(true, l.get(a.id)!!.favourite)
        l.rename(a.id, "Plan 1c", 13, web)
        assertEquals(true, l.get(a.id)!!.favourite)
        l.save(a.id, plan, "Plan 1d", 14, phone, favourite = false)
        assertEquals(false, l.get(a.id)!!.favourite)
        // the same star again: no new version
        val at = l.get(a.id)!!.updatedAt
        assertTrue(l.setFavourite(a.id, false, 20, phone)); assertEquals(at, l.get(a.id)!!.updatedAt)
        // the ledger file keeps it; a tombstone has none, and no star on a deleted or missing item
        assertEquals(l.get(a.id), SyncLedger.read(l.write()).get(a.id))
        l.delete(a.id, 21, phone)
        assertNull(l.get(a.id)!!.favourite)
        assertFalse(l.setFavourite(a.id, true, 22, phone))
        assertFalse(l.setFavourite(id(5), true, 22, phone))
        // a track's new version keeps its star too
        l.saveTrack(id(6), "AQID", "Ritten", 30, phone, favourite = true)
        l.saveTrack(id(6), "AQIE", "Ritten", 31, web)
        assertEquals(true, l.get(id(6))!!.favourite)
    }

    // ---- a star never makes a copy (owner 2026-11-13): field 10 = the revision a star-only version re-stars ----

    @Test fun starBaseIsField10AndNoContent() {
        val old = item(1, 10)
        val star = old.copy(favourite = true, starBase = 7)
        val bytes = SyncFormat.encode(star)
        assertEquals(listOf(9, 1, 1, 10, 1, 7), bytes.drop(SyncFormat.encode(old).size).map { it.toInt() })
        assertEquals(star, SyncFormat.decode(bytes))
        // an older reader skips it like any unknown tag
        val renumbered = bytes.copyOf().also { it[SyncFormat.encode(old).size + 3] = 99 }
        assertEquals(old.copy(favourite = true), SyncFormat.decode(renumbered))
        assertTrue(star.sameContent(star.copy(starBase = null)))
        assertNull("never on a tombstone", SyncFormat.decode(SyncFormat.encode(star.copy(deleted = true)))!!.starBase)
    }

    /** setFavourite on a version in the mailbox marks it star-only (field 10 = that revision); after another edit it is a normal edit. */
    @Test fun aStarOnTopOfTheMailboxVersionIsStarOnly() {
        val l = SyncLedger.empty()
        l.save(id(1), plan, "Plan 1", 10, phone)
        l.acked(l.get(id(1))!!, 5)
        l.setFavourite(id(1), true, 11, phone)
        assertEquals(5L, l.get(id(1))!!.starBase)
        assertTrue(SyncMerge.starOnly(l.entries.getValue(id(1))))
        l.setFavourite(id(1), false, 12, phone)
        assertEquals("still star-only", 5L, l.get(id(1))!!.starBase)
        l.rename(id(1), "Plan 1b", 13, phone)
        assertNull(l.get(id(1))!!.starBase)
        l.setFavourite(id(1), true, 14, phone)
        assertNull("a star beside a rename waiting: a normal edit", l.get(id(1))!!.starBase)
        // a fresh, never uploaded item: no base
        l.save(id(2), plan, "Plan 2", 15, phone); l.setFavourite(id(2), true, 16, phone)
        assertNull(l.get(id(2))!!.starBase)
    }

    @Test fun reconcileNeverCopiesForAStar() {
        val base = item(1, 10, dev = web)
        // mine: star only on rev 5; theirs: renamed at rev 6 → their rename with my star, to upload, no copy
        val mine = SyncEntry(base.copy(updatedAt = 11, device = phone, favourite = true, starBase = 5), 5, dirty = true)
        val renamed = base.copy(updatedAt = 12, title = "Renamed")
        val out = SyncMerge.reconcile(mapOf(base.id to mine), listOf(RemoteItem(renamed, 6)))
        assertEquals(1, out.size)
        val e = out.getValue(base.id)
        assertEquals("Renamed", e.item.title); assertEquals(true, e.item.favourite); assertEquals(6L, e.item.starBase)
        assertTrue(e.dirty); assertEquals(6L, e.rev)
        // theirs a delete → the delete wins, the star goes
        val gone = SyncMerge.reconcile(mapOf(base.id to mine), listOf(RemoteItem(SyncItem(base.id, 12, web, deleted = true), 6)))
        assertEquals(1, gone.size); assertTrue(gone.getValue(base.id).item.deleted); assertFalse(gone.getValue(base.id).dirty)
        // the other way round: my rename / my delete on rev 5 meets their star-only version of rev 5
        val theirStar = base.copy(updatedAt = 12, device = phone, favourite = true, starBase = 5)
        val myRename = SyncEntry(base.copy(updatedAt = 11, title = "Mine"), 5, dirty = true)
        val r1 = SyncMerge.reconcile(mapOf(base.id to myRename), listOf(RemoteItem(theirStar, 6)))
        assertEquals(1, r1.size)
        assertEquals("Mine", r1.getValue(base.id).item.title); assertEquals(true, r1.getValue(base.id).item.favourite)
        assertTrue(r1.getValue(base.id).dirty); assertEquals(6L, r1.getValue(base.id).rev)
        val myDelete = SyncEntry(SyncItem(base.id, 11, web, deleted = true), 5, dirty = true)
        val r2 = SyncMerge.reconcile(mapOf(base.id to myDelete), listOf(RemoteItem(theirStar, 6)))
        assertEquals(1, r2.size); assertTrue("my delete wins over their star", r2.getValue(base.id).item.deleted)
        assertTrue(r2.getValue(base.id).dirty); assertEquals(6L, r2.getValue(base.id).rev)
        // a normal edit of theirs (no star base) still keeps my edit as a copy – the old rule
        val r3 = SyncMerge.reconcile(mapOf(base.id to myRename), listOf(RemoteItem(base.copy(updatedAt = 12, title = "Theirs"), 6)))
        assertEquals(2, r3.size)
    }

    @Test fun routingDataText() {
        assertEquals(20752L, SyncRoutingData.day(1_793_000_000_000)) // 2026-10-26
        assertEquals(0L, SyncRoutingData.day(0)); assertEquals(-1L, SyncRoutingData.day(-1))
        assertEquals("E10_N45:20752,E5_N45:20750", SyncRoutingData.encode(mapOf("E5_N45.rd5" to 20750L, "E10_N45.rd5" to 20752L)))
        assertEquals(mapOf("E10_N45" to 20752L, "E5_N45" to 20750L), SyncRoutingData.parse(data))
        assertEquals(mapOf("W5_S10" to 1L), SyncRoutingData.parse("W5_S10:1"))
        assertNull(SyncRoutingData.encode(emptyMap()))
        assertNull(SyncRoutingData.encode(mapOf("foo" to 1L, "E10_N45" to -3L)))
        for (g in listOf(null, "", ",", ":", "E10_N45", "E10_N45:", "E10_N45:12345678", "e10_n45:1", "E1000_N45:1")) {
            assertTrue(g.toString(), SyncRoutingData.parse(g).isEmpty())
        }
        // cut to whole entries before the field limit
        val many = (0 until 40).associate { "E${it}_N45" to 20752L }
        val text = SyncRoutingData.encode(many)!!
        assertTrue(text.length <= SyncFormat.MAX_ROUTING_DATA)
        assertEquals(text, SyncRoutingData.clean(text))
        assertTrue(SyncRoutingData.parse(text).size in 10..15)
        // never throws on random text
        val rnd = Random(5)
        repeat(500) { SyncRoutingData.parse(String(CharArray(rnd.nextInt(0, 40)) { "EN_:,0123456789x".random(rnd) })) }
    }

    @Test fun newerRoutingDataNamesOnlyNewerTilesOnTheDevice() {
        val own = mapOf<String, Long?>("E10_N45" to 20745L, "E5_N45" to 20750L, "E15_N45" to null)
        assertEquals(listOf("E10_N45"), SyncRoutingData.newer(data, own)) // E5_N45 the same day: nothing
        assertEquals(emptyList<String>(), SyncRoutingData.newer("E10_N45:20740", own)) // own is newer
        assertEquals(emptyList<String>(), SyncRoutingData.newer("E20_N45:20999", own)) // not on the device
        assertEquals(listOf("E15_N45"), SyncRoutingData.newer("E15_N45:1", own)) // own date unknown = older
        assertEquals(emptyList<String>(), SyncRoutingData.newer(null, own))
        assertEquals(listOf("E10_N45", "E15_N45"), SyncRoutingData.newer("E15_N45:20000,E10_N45:20800", own))
    }

    /** The stored copy marker stays " (copy)" everywhere; a phone shows it in its language and stores it back unchanged. */
    @Test fun copyMarkerIsShownLocalizedAndStoredStable() {
        val de = " (Kopie)"
        assertEquals("Waalweg (Kopie)", SyncMerge.shownTitle("Waalweg (copy)", de))
        assertEquals("Waalweg (copy)", SyncMerge.storedTitle("Waalweg (Kopie)", de))
        assertEquals("Waalweg (copy)", SyncMerge.storedTitle("Waalweg (Kopie) ", de))
        assertEquals("Waalweg (copy) (Kopie)", SyncMerge.shownTitle("Waalweg (copy) (copy)", de))
        assertEquals("Waalweg (copy) (copy)", SyncMerge.storedTitle("Waalweg (copy) (Kopie)", de))
        assertEquals("Waalweg", SyncMerge.shownTitle("Waalweg", de))
        assertEquals("Waalweg", SyncMerge.storedTitle("Waalweg", de))
        assertNull(SyncMerge.shownTitle(null, de))
        // English: unchanged both ways
        assertEquals("A (copy)", SyncMerge.shownTitle("A (copy)", SyncMerge.COPY))
        assertEquals("A (copy)", SyncMerge.storedTitle("A (copy)", SyncMerge.COPY))
        // the merge itself stays language free
        assertEquals("Plan 1 (copy)", SyncMerge.copyOf(item(1, 10)).title)
    }

    @Test fun blobOpensOnlyWithTheRightKeyAndPlace() {
        val it = item(1, 10)
        val blob = SyncFormat.seal(keys, it, ByteArray(12) { 3 })
        assertEquals(it, SyncFormat.open(keys, it.id, blob))
        assertNull(SyncFormat.open(SyncKeys(ByteArray(32)), it.id, blob))
        assertNull(SyncFormat.open(keys, id(2), blob)) // moved to another item
        assertNull(SyncFormat.open(keys, it.id, blob.copyOf(blob.size - 1)))
        assertNull(SyncFormat.open(keys, it.id, byteArrayOf(2) + blob.drop(1)))
        assertNull(SyncFormat.open(keys, "x", blob))
        assertFalse(String(blob, Charsets.ISO_8859_1).contains("Plan 1"))
        assertTrue(blob.size < SyncFormat.MAX_BLOB)
    }

    @Test fun javaxCryptoOpensTheSameBlob() {
        val jca = object : Aead {
            override fun seal(key: ByteArray, nonce: ByteArray, aad: ByteArray, plain: ByteArray): ByteArray =
                javax.crypto.Cipher.getInstance("AES/GCM/NoPadding").apply {
                    init(javax.crypto.Cipher.ENCRYPT_MODE, javax.crypto.spec.SecretKeySpec(key, "AES"), javax.crypto.spec.GCMParameterSpec(128, nonce))
                    updateAAD(aad)
                }.doFinal(plain)
            override fun open(key: ByteArray, nonce: ByteArray, aad: ByteArray, sealed: ByteArray): ByteArray? = try {
                javax.crypto.Cipher.getInstance("AES/GCM/NoPadding").apply {
                    init(javax.crypto.Cipher.DECRYPT_MODE, javax.crypto.spec.SecretKeySpec(key, "AES"), javax.crypto.spec.GCMParameterSpec(128, nonce))
                    updateAAD(aad)
                }.doFinal(sealed)
            } catch (_: javax.crypto.AEADBadTagException) { null }
        }
        val it = item(4, 99)
        val pure = SyncFormat.seal(keys, it, ByteArray(12) { 6 })
        assertTrue(pure.contentEquals(SyncFormat.seal(keys, it, ByteArray(12) { 6 }, jca)))
        assertEquals(it, SyncFormat.open(keys, it.id, pure, jca))
    }

    // ---- conflict rule ----

    @Test fun newerWinsOlderStaysAsCopy() {
        val older = item(1, 100, phone, "Phone name")
        val newer = item(1, 200, web, "Browser name")
        val m = SyncMerge.merge(older, newer)
        assertEquals(newer, m.winner)
        assertEquals("Phone name (copy)", m.copy!!.title)
        assertEquals(older.plan, m.copy!!.plan)
        assertNotEquals(older.id, m.copy!!.id)
        assertEquals(m, SyncMerge.merge(newer, older)) // order-independent
        assertEquals(SyncMerge.Merged(newer, null), SyncMerge.merge(newer, newer)) // idempotent
    }

    @Test fun sameTimeIsDecidedTheSameEverywhere() {
        val a = item(1, 100, phone, "A"); val b = item(1, 100, web, "B")
        assertEquals(SyncMerge.merge(a, b), SyncMerge.merge(b, a))
        val c = item(1, 100, phone, "C")
        assertEquals(SyncMerge.merge(a, c), SyncMerge.merge(c, a))
    }

    @Test fun deletesAndCopies() {
        val edit = item(1, 100, phone, "Kept")
        val del = SyncItem(id(1), 200, web, deleted = true)
        val m = SyncMerge.merge(edit, del)
        assertTrue(m.winner.deleted)
        assertEquals("Kept (copy)", m.copy?.title) // a newer delete still keeps the older edit
        val m2 = SyncMerge.merge(item(1, 300, phone), del)
        assertEquals(300, m2.winner.updatedAt)
        assertNull(m2.copy) // a losing delete leaves nothing
        val noTitle = SyncMerge.copyOf(item(1, 1, title = null))
        assertEquals("Plan (copy)", noTitle.title)
        assertEquals(SyncFormat.MAX_TITLE, SyncMerge.copyOf(item(1, 1, title = "x".repeat(200))).title!!.length)
        assertNull(SyncMerge.merge(item(1, 1, phone, "Same"), item(1, 2, web, "Same")).copy) // same content, no copy
    }

    @Test fun reconcileTakesNewUpdatesAndMergesConflicts() {
        val base = mapOf(id(1) to SyncEntry(item(1, 100), rev = 3, dirty = false))
        // plain update from the other side
        val upd = SyncMerge.reconcile(base, listOf(RemoteItem(item(1, 150, web, "Renamed"), 5)))
        assertEquals(SyncEntry(item(1, 150, web, "Renamed"), 5, false), upd[id(1)])
        // already seen: ignored
        assertEquals(base, SyncMerge.reconcile(base, listOf(RemoteItem(item(1, 999, web, "Old"), 3))))
        // new item
        assertEquals(2, SyncMerge.reconcile(base, listOf(RemoteItem(item(2, 1, web), 6))).size)
        // edited here and there (owner 2026-11-12: the version seen decides, not the clock): the mailbox moved past our
        // base, so its version keeps the id – even though ours has the later clock – and ours is a copy to upload
        val mine = mapOf(id(1) to SyncEntry(item(1, 300, phone, "Mine"), rev = 3, dirty = true))
        val out = SyncMerge.reconcile(mine, listOf(RemoteItem(item(1, 200, web, "Theirs"), 5)))
        assertEquals(SyncEntry(item(1, 200, web, "Theirs"), 5, false), out[id(1)])
        val copy = out.values.single { it.item.id != id(1) }
        assertEquals("Mine (copy)", copy.item.title)
        assertTrue(copy.dirty)
        // a delete made here on a version that is no longer current is dropped – the edit it never saw stays
        val myDelete = mapOf(id(1) to SyncEntry(SyncItem(id(1), 900, phone, deleted = true), rev = 3, dirty = true))
        assertEquals(mapOf(id(1) to SyncEntry(item(1, 200, web, "Theirs"), 5, false)),
            SyncMerge.reconcile(myDelete, listOf(RemoteItem(item(1, 200, web, "Theirs"), 5))))
        // the other side deleted what was edited here: the delete keeps the id, the edit stays as a copy
        val theirDelete = SyncMerge.reconcile(mine, listOf(RemoteItem(SyncItem(id(1), 100, web, deleted = true), 5)))
        assertTrue(theirDelete[id(1)]!!.item.deleted)
        assertEquals(listOf("Mine (copy)"), theirDelete.values.filter { !it.item.deleted }.map { it.item.title })
        // the same content on both sides: no copy, nothing to upload
        val same = SyncMerge.reconcile(mapOf(id(1) to SyncEntry(item(1, 900, phone, "Same"), 0, true)), listOf(RemoteItem(item(1, 5, web, "Same"), 5)))
        assertEquals(1, same.size)
        assertFalse(same[id(1)]!!.dirty)
        // the same page again changes nothing
        assertEquals(out, SyncMerge.reconcile(out, listOf(RemoteItem(item(1, 200, web, "Theirs"), 5))))
    }

    @Test fun bothSidesEndWithTheSameItems() {
        // phone and browser edit the same plan offline, then sync in either order: same two plans on both
        val start = SyncEntry(item(1, 100), 1, false)
        val p = SyncEntry(item(1, 200, phone, "Phone"), 1, true)
        val w = SyncEntry(item(1, 300, web, "Web"), 1, true)
        // browser uploads first (rev 2); phone then reads it and merges
        val phoneSide = SyncMerge.reconcile(mapOf(id(1) to p), listOf(RemoteItem(w.item, 2)))
        val phoneUploads = phoneSide.values.filter { it.dirty }.map { it.item }
        // browser reads the phone's uploads (copy as rev 3)
        val webSide = SyncMerge.reconcile(mapOf(id(1) to SyncEntry(w.item, 2, false)), phoneUploads.mapIndexed { i, it -> RemoteItem(it, 3L + i) })
        assertEquals(phoneSide.values.map { it.item }.toSet(), webSide.values.map { it.item }.toSet())
        assertEquals(setOf("Web", "Phone (copy)"), webSide.values.map { it.item.title }.toSet())
        assertNotNull(start)
    }

    @Test fun ackedKeepsALaterEditDirty() {
        val sent = item(1, 100)
        assertEquals(SyncEntry(sent, 7, false), SyncMerge.acked(SyncEntry(sent, 0, true), sent, 7))
        val later = item(1, 101, title = "Later")
        assertEquals(SyncEntry(later, 7, true), SyncMerge.acked(SyncEntry(later, 0, true), sent, 7))
    }

    /**
     * Field bug 2026-11-12: moving the tours of another folder in (the web's Without phone, the folder "Neu verbinden"
     * closed) saved them again with a stamp newer than the phone's – an old browser version replaced the phone's tour.
     * Moving is not an edit: nothing is stamped newer, nothing here is pushed away.
     */
    @Test fun takingAToursFolderNeverMakesOldDataNewer() {
        val phoneVersion = item(1, 500, phone, "Bad Honnef → Bonn")
        val l = SyncLedger.read(SyncLedger.empty().write())
        l.apply(keys, listOf(Triple(id(1), 7L, SyncFormat.seal(keys, phoneVersion, ByteArray(12)))), 7)
        // the old folder's version: older content, a clock far ahead
        val old = item(1, 9_999_999, web, "Bonn")
        assertTrue(l.take(old))
        assertEquals(SyncEntry(phoneVersion, 7, dirty = false), l.entries[id(1)]) // the phone's tour stays, not to upload
        val copy = l.entries.values.single { it.item.id != id(1) }
        assertEquals("Bonn (copy)", copy.item.title)
        assertEquals(9_999_999, copy.item.updatedAt) // never stamped
        assertEquals(web, copy.item.device)
        assertTrue(copy.dirty)
        // the same content again: nothing new, nothing to upload
        assertTrue(l.take(item(1, 1, web, "Bad Honnef → Bonn")))
        assertEquals(2, l.entries.size)
        // a tour not here yet comes as it is (its time, its device, routing fields), to upload with base 0
        val fresh = item(2, 123, web, "Ifinger").copy(routing = "r1-0123456789ab")
        assertTrue(l.take(fresh))
        assertEquals(SyncEntry(fresh, 0, dirty = true), l.entries[id(2)])
        // only live plans and tracks move
        assertFalse(l.take(SyncItem(id(3), 1, web, deleted = true)))
        assertFalse(l.take(SyncItem(SyncFormat.deviceItemId(web), 1, web, kind = SyncItem.DEVICE, name = "x")))
    }

    // ---- ledger ----

    @Test fun ledgerSaveRenameDeleteAndRoundTrip() {
        val l = SyncLedger.empty()
        assertNull(l.save("bad", plan, "x", 1, web))
        l.save(id(1), plan, "Waalweg", 1000, web)
        l.save(id(2), plan, "Ifinger", 2000, web)
        assertEquals(listOf("Ifinger", "Waalweg"), l.plans().map { it.title })
        assertTrue(l.rename(id(1), "Waalweg Algund", 500, web)) // clock behind: still a newer version
        assertEquals(1001, l.get(id(1))!!.updatedAt)
        assertTrue(l.delete(id(2), 3000, web))
        assertFalse(l.delete(id(2), 3001, web))
        assertFalse(l.rename(id(2), "x", 3002, web))
        assertEquals(listOf("Waalweg Algund"), l.plans().map { it.title })
        l.hello(web, "Firefox on Linux", 10)
        l.hello(web, "Firefox on Linux", 11) // unchanged: not written again
        assertEquals(10, l.get(SyncFormat.deviceItemId(web))!!.updatedAt)
        assertEquals(3, l.outbox().size)
        val back = SyncLedger.read(l.write())
        assertEquals(l.entries, back.entries)
        assertEquals(l.write(), back.write())
    }

    @Test fun ledgerNeverLosesWhatItCannotRead() {
        val l = SyncLedger.empty().apply { save(id(1), plan, "A", 1, web) }
        val text = l.write() + "garbage line\n5 d !!!\n"
        val back = SyncLedger.read(text)
        assertEquals(1, back.plans().size)
        assertEquals(2, back.unreadable)
        assertEquals(text, back.write())
        assertEquals(0, SyncLedger.read(null).plans().size)
        assertTrue(SyncLedger.read("onpath-sync 2 9\nfuture\n").write().contains("future"))
        val rnd = Random(5)
        repeat(300) { SyncLedger.read("onpath-sync 1 0\n" + String(CharArray(rnd.nextInt(0, 80)) { "0123 d-AZaz_\n".random(rnd) })) }
    }

    @Test fun twoLedgersSyncThroughAMailbox() {
        val box = FakeMailbox()
        val a = SyncLedger.empty(); val b = SyncLedger.empty()
        a.hello(web, "Browser", 1); b.hello(phone, "Pixel", 1)
        a.save(id(1), plan, "Waalweg", 100, web)
        box.round(a); box.round(b); box.round(a)
        assertEquals(listOf("Waalweg"), b.plans().map { it.title })
        assertEquals("Pixel", a.devices(web).single().name)
        assertEquals("Browser", b.devices(phone).single().name)
        // both edit offline; the phone's clock is later, but the browser reaches the mailbox first – that version keeps
        // the id, the phone's edit stays as a copy (owner 2026-11-12: the version seen decides, not the clock)
        a.rename(id(1), "Browser name", 200, web)
        b.rename(id(1), "Phone name", 300, phone)
        box.round(a) // browser first
        box.round(b) // phone: reads the browser's version, keeps its own as a copy and uploads it
        box.round(a)
        val want = setOf("Browser name", "Phone name (copy)")
        assertEquals(want, a.plans().map { it.title }.toSet())
        assertEquals(want, b.plans().map { it.title }.toSet())
        assertTrue(a.outbox().isEmpty() && b.outbox().isEmpty())
        // delete reaches the other side
        b.delete(id(1), 400, phone)
        box.round(b); box.round(a)
        assertEquals(listOf("Phone name (copy)"), a.plans().map { it.title })
        // unpair: plans stay, all to upload again
        a.forget()
        assertEquals(0, a.since)
        assertTrue(a.outbox().all { it.item.kind == SyncItem.PLAN } && a.outbox().size == 1)
        assertFalse(box.stored().contains("Waalweg"))
    }

    /** The mailbox's rules (web/host/src/sync.js) in a few lines: revisions, compare-and-set on the base revision. */
    /** Review sync H3: saving over a route the other side changed since it was opened here keeps both (a copy). */
    @Test fun saveOverARouteChangedElsewhereKeepsBoth() {
        val opened = SaveRule.pointsKey(listOf(46.1 to 11.1, 46.2 to 11.2))
        assertEquals(false, SaveRule.keepsOtherEdit(opened, SaveRule.pointsKey(listOf(46.1000000001 to 11.1, 46.2 to 11.2))))
        assertEquals(true, SaveRule.keepsOtherEdit(opened, SaveRule.pointsKey(listOf(46.1 to 11.1, 46.15 to 11.15, 46.2 to 11.2))))
        assertEquals("not known: overwrite as before", false, SaveRule.keepsOtherEdit(null, opened))
        assertEquals("deleted meanwhile: the caller inserts anyway", false, SaveRule.keepsOtherEdit(opened, null))
        // the web compares its plan codes the same way
        assertEquals(true, SaveRule.keepsOtherEdit("AQEB", "AQEC"))
    }

    private inner class FakeMailbox {
        private var rev = 0L
        private val items = LinkedHashMap<String, Pair<Long, ByteArray>>()
        private var n = 0
        fun stored() = items.values.joinToString { String(it.second, Charsets.ISO_8859_1) }

        fun round(l: SyncLedger) {
            repeat(3) {
                l.apply(keys, items.filter { it.value.first > l.since }.map { Triple(it.key, it.value.first, it.value.second) }, rev)
                var conflict = false
                for (e in l.outbox()) {
                    val cur = items[e.item.id]?.first ?: 0
                    if (cur != e.rev) { conflict = true; continue }
                    rev++
                    items[e.item.id] = rev to l.seal(keys, e, ByteArray(12) { (n++).toByte() })
                    l.acked(e.item, rev)
                }
                if (!conflict) return
            }
        }
    }

    companion object {
        // Frozen format version 1: values derived from the fixed test secret above (bytes 1, 8, 15 …) – test vectors,
        // not credentials of any real mailbox (GitGuardian flags the token by its name).
        const val FROZEN_MAILBOX = "6_ppugL_I2cbDsZYhdOddA"
        const val FROZEN_TOKEN = "wHErkFiAjM3dUXVy18TJETV0arl4vvuSa21gZUBEpjE" // ggignore: test vector
        const val FROZEN_CHECK = "395 514"
        const val FROZEN_JOIN_ID = "sAZCnWUrch6J4Mt9nYTAzw" // also from Python hashlib (A-017)
        const val FROZEN_JOIN_ITEM = "AQSwBkKdZStyHongy32dhMDPAQEBAQEBAQGAlIO5lzQABSxBUUVJRHhZZEpDc3lPVUJIVGxWY1kycHhlSC1HalpTYm9xbXd0NzdGek5QYQ"
        const val FROZEN_ROUTING_ITEM = "AQEJCQkJCQkJCQkJCQkJCQkJAgICAgICAgKAlIO5lzQAAQdXYWFsd2VnBw9yMS0zZmE5YzJlODFiMDQIGkUxMF9ONDU6MjA3NTIsRTVfTjQ1OjIwNzUw"
        const val FROZEN_BLOB = "AQUFBQUFBQUFBQUFBezwy_DS4VFukiv3lciLKrMNNEjd7xcqYoHVER5ZBI4rz0TPbKW5EUMZ1tFYUge1Y3M852rKXkBCQZmq1iHBROEndXRK7OMGVOO4YsmD_ALasLkzfJMGpmhFHoqWt-FC"
    }
}
