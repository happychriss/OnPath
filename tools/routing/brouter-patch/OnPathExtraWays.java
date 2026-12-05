/*
 * OnPath (MIT, 2026) – proof of concept "orange ways": ways from GPX tracks woven into BRouter's graph while it loads
 * nodes. Copied into brouter-mapaccess (package btools.mapaccess) by tools/routing/build_brouter_jars.sh; NodesCache
 * calls it from obtainNonHollowNode (tools/routing/brouter-patch/NodesCache.patch).
 *
 * The table holds "own" nodes (track points, id = position like every BRouter node) and their links. Nothing is
 * written into the rd5: a node is completed the moment BRouter asks for it, with the same two-sided link protocol the
 * rd5 uses (the forward entry carries the way description, the other end a reverse entry without it):
 *  - an own node: its track neighbours, other tracks' points within the join radius, and every rd5 node within the
 *    join radius (read from the micro caches around it);
 *  - an rd5 node, right after BRouter parsed it: every own node within that own node's join radius (reverse entries).
 * So a track only joins the network AT real network nodes – no way is cut in two, no junction is invented mid-way.
 * Planning points still snap to rd5 ways only (the waypoint matcher never sees own nodes).
 *
 * Empty table (the default) = BRouter exactly as before: every hook returns at its first line.
 */
package btools.mapaccess;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import btools.codec.MicroCache;
import btools.expressions.BExpressionContextWay;
import btools.util.CheapRuler;

public final class OnPathExtraWays {
  private OnPathExtraWays() {
  }

  /** Way tags every extra way gets (key=value, space separated), as lookups.dat knows them. */
  public static volatile String wayTags = "highway=path route_hiking_lwn=yes";

  private static final class Own {
    final long id;
    final int ilon;
    final int ilat;
    final short selev;
    final int track;
    final int joinM;
    long[] links = new long[4]; // target ids
    boolean[] reverse = new boolean[4];
    int n;

    Own(long id, int ilon, int ilat, short selev, int track, int joinM) {
      this.id = id;
      this.ilon = ilon;
      this.ilat = ilat;
      this.selev = selev;
      this.track = track;
      this.joinM = joinM;
    }

    void add(long target, boolean isReverse) {
      for (int i = 0; i < n; i++) if (links[i] == target) return;
      if (n == links.length) {
        long[] l = new long[n * 2];
        boolean[] r = new boolean[n * 2];
        System.arraycopy(links, 0, l, 0, n);
        System.arraycopy(reverse, 0, r, 0, n);
        links = l;
        reverse = r;
      }
      links[n] = target;
      reverse[n] = isReverse;
      n++;
    }
  }

  private static HashMap<Long, Own> own = new HashMap<>();
  private static HashMap<Long, List<Own>> grid = new HashMap<>();
  private static int maxJoinM = 0;
  private static int tracks = 0;
  private static volatile boolean active = false;

  private static byte[] description;
  private static BExpressionContextWay descriptionCtx;
  private static String descriptionTags;

  /** Grid cell size in micro degrees (~110 m north-south). */
  private static final int CELL = 1000;

  private static long cellKey(int cx, int cy) {
    return ((long) cx) << 32 | (cy & 0xffffffffL);
  }

  /** Forgets every extra way: BRouter routes exactly as before. */
  public static synchronized void clear() {
    own = new HashMap<>();
    grid = new HashMap<>();
    maxJoinM = 0;
    tracks = 0;
    active = false;
  }

  public static boolean isActive() {
    return active;
  }

  /** Whether [id] (a BRouter node id = position) is a point of an extra way – to mark the route parts on orange. */
  public static synchronized boolean isOwn(long id) {
    return own.containsKey(id);
  }

  public static synchronized int size() {
    return own.size();
  }

  /**
   * One track: positions in BRouter's integer form (ilon = (lon + 180) * 1e6, ilat = (lat + 90) * 1e6), elevation in
   * BRouter's quarter metres (Short.MIN_VALUE = unknown). The caller thins / densifies; consecutive equal positions are
   * skipped. [joinM] = join radius of the inner points, [endJoinM] = of the two end points.
   */
  public static synchronized void addTrack(int[] ilons, int[] ilats, short[] selevs, int joinM, int endJoinM) {
    int t = ++tracks;
    Own prev = null;
    for (int i = 0; i < ilons.length; i++) {
      long id = ((long) ilons[i]) << 32 | ilats[i];
      if (prev != null && prev.id == id) continue;
      boolean end = i == 0 || i == ilons.length - 1;
      Own o = own.get(id);
      if (o == null) {
        short e = selevs == null ? Short.MIN_VALUE : selevs[i];
        if (e == -12345) e = -12344; // never BRouter's "hollow" marker
        o = new Own(id, ilons[i], ilats[i], e, t, end ? endJoinM : joinM);
        own.put(id, o);
        long k = cellKey(o.ilon / CELL, o.ilat / CELL);
        List<Own> l = grid.get(k);
        if (l == null) grid.put(k, l = new ArrayList<>());
        l.add(o);
        maxJoinM = Math.max(maxJoinM, o.joinM);
      }
      if (prev != null) {
        prev.add(id, false); // forward entry (carries the description)
        o.add(prev.id, true); // reverse entry
      }
      prev = o;
    }
    active = !own.isEmpty();
  }

  /** Joins points of different tracks that lie within the join radius (call once after the last addTrack). */
  public static synchronized void joinTracks() {
    for (Own a : own.values()) {
      for (Own b : near(a.ilon, a.ilat, a.joinM)) {
        if (b.track == a.track || b.id <= a.id) continue;
        if (dist(a.ilon, a.ilat, b.ilon, b.ilat) > Math.min(a.joinM, b.joinM)) continue;
        a.add(b.id, false);
        b.add(a.id, true);
      }
    }
  }

  private static List<Own> near(int ilon, int ilat, int radiusM) {
    List<Own> out = new ArrayList<>();
    int r = radiusM * 15 + CELL; // micro degrees of longitude at up to ~60° latitude, plus one cell
    for (int cx = (ilon - r) / CELL; cx <= (ilon + r) / CELL; cx++) {
      for (int cy = (ilat - r) / CELL; cy <= (ilat + r) / CELL; cy++) {
        List<Own> l = grid.get(cellKey(cx, cy));
        if (l != null) out.addAll(l);
      }
    }
    return out;
  }

  private static double dist(int lon1, int lat1, int lon2, int lat2) {
    return CheapRuler.distance(lon1, lat1, lon2, lat2);
  }

  private static byte[] description(BExpressionContextWay ctx) {
    String tags = wayTags;
    if (description != null && descriptionCtx == ctx && tags.equals(descriptionTags)) return description;
    int[] ld = ctx.createNewLookupData();
    int i = 0;
    while (i < tags.length()) { // split at blanks (no regex: the web planner runs this under TeaVM)
      int j = tags.indexOf(' ', i);
      if (j < 0) j = tags.length();
      String kv = tags.substring(i, j);
      int eq = kv.indexOf('=');
      if (eq > 0) ctx.addLookupValue(kv.substring(0, eq), kv.substring(eq + 1), ld);
      i = j + 1;
    }
    byte[] ab = ctx.encode(ld);
    description = ctx.unify(ab, 0, ab.length);
    descriptionCtx = ctx;
    descriptionTags = tags;
    return description;
  }

  private static void link(OsmNode node, long target, boolean isReverse, OsmNodesMap nodesMap, BExpressionContextWay ctx) {
    node.addLink((int) (target >> 32), (int) (target & 0xffffffffL), isReverse ? null : description(ctx), null, nodesMap, isReverse);
  }

  /**
   * Completes [node] if it is an own node that the rd5 does not have. Returns false (and does nothing) otherwise.
   */
  static boolean fillOwn(NodesCache nc, OsmNode node, OsmNodesMap nodesMap, BExpressionContextWay ctx) {
    if (!active) return false;
    Own o;
    synchronized (OnPathExtraWays.class) {
      o = own.get(node.getIdFromPos());
    }
    if (o == null) return false;
    node.selev = o.selev;
    for (int i = 0; i < o.n; i++) link(node, o.links[i], o.reverse[i], nodesMap, ctx);
    // rd5 nodes within the join radius: forward entries from here (the rd5 node adds the reverse one when parsed –
    // or already did: then addLink finds that link and only sets the description)
    if (nc != null && o.joinM > 0) {
      int dLat = o.joinM * 10 + 10; // micro degrees, generous
      int dLon = o.joinM * 20 + 10;
      MicroCache[] seen = new MicroCache[9];
      int ns = 0;
      for (int sx = -1; sx <= 1; sx++) {
        for (int sy = -1; sy <= 1; sy++) {
          MicroCache mc = nc.getSegmentFor(o.ilon + sx * dLon, o.ilat + sy * dLat);
          if (mc == null) continue;
          boolean dup = false;
          for (int k = 0; k < ns; k++) if (seen[k] == mc) dup = true;
          if (dup) continue;
          seen[ns++] = mc;
          int size = mc.getSize();
          for (int i = 0; i < size; i++) {
            long id = mc.getIdForIndex(i);
            int lon = (int) (id >> 32);
            int lat = (int) (id & 0xffffffffL);
            if (id == o.id || dist(o.ilon, o.ilat, lon, lat) > o.joinM) continue;
            link(node, id, false, nodesMap, ctx);
          }
        }
      }
    }
    nodesMap.remove(node);
    return true;
  }

  /** Right after BRouter parsed an rd5 node: its links to own nodes nearby (and its track links if it is one, too). */
  static void addExtras(OsmNode node, OsmNodesMap nodesMap, BExpressionContextWay ctx) {
    if (!active) return;
    List<Own> cand;
    Own same;
    synchronized (OnPathExtraWays.class) {
      same = own.get(node.getIdFromPos());
      cand = near(node.ilon, node.ilat, maxJoinM);
    }
    if (same != null) for (int i = 0; i < same.n; i++) link(node, same.links[i], same.reverse[i], nodesMap, ctx);
    for (Own o : cand) {
      if (o == same || dist(node.ilon, node.ilat, o.ilon, o.ilat) > o.joinM) continue;
      link(node, o.id, true, nodesMap, ctx);
    }
  }
}
