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

  /** A link found by joinAcross: rd5 node [from] → own node [to], with the way's description and shape. Kept for
   * every later search (BRouter's second pass re-tracks the route and must find the same links in any order). */
  private static final class Conn {
    final long from, to;
    final byte[] desc, geometry;
    Conn(long from, long to, byte[] desc, byte[] geometry) { this.from = from; this.to = to; this.desc = desc; this.geometry = geometry; }
  }
  private static HashMap<Long, List<Conn>> conns = new HashMap<>();
  private static HashMap<String, Conn> connKeys = new HashMap<>();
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
    conns = new HashMap<>();
    connKeys = new HashMap<>();
    regMap = null;
    reg = new HashMap<>();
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

  /**
   * The nodes this class completed or joined in the current search (one OsmNodesMap = one NodesCache): BRouter keeps
   * only HOLLOW nodes in its map, so a link to a node that is already complete must find the node object here – else
   * addLink would make a hollow copy of it (a dead end: the copy can never be completed).
   */
  private static OsmNodesMap regMap;
  private static HashMap<Long, OsmNode> reg = new HashMap<>();

  private static void register(OsmNode n, OsmNodesMap nodesMap) {
    if (regMap != nodesMap) {
      regMap = nodesMap;
      reg = new HashMap<>();
    }
    reg.put(n.getIdFromPos(), n);
  }

  /** The complete node at [id] from this search, or null. */
  private static OsmNode known(long id, OsmNodesMap nodesMap) {
    if (regMap != nodesMap) return null;
    OsmNode n = reg.get(id);
    return n != null && !n.isHollow() ? n : null;
  }

  private static boolean hasLinkTo(OsmNode node, long target) {
    for (OsmLink l = node.firstlink; l != null; l = l.getNext(node)) {
      if (l.getTarget(node).getIdFromPos() == target) return true;
    }
    return false;
  }

  private static void link(OsmNode node, long target, boolean isReverse, OsmNodesMap nodesMap, BExpressionContextWay ctx) {
    if (!hasLinkTo(node, target)) {
      OsmNode t = known(target, nodesMap);
      if (t != null) { // complete already: link the two objects directly (the same two-sided link the rd5 would give)
        OsmLink l = new OsmLink();
        node.addLink(l, isReverse, t);
        l.descriptionBitmap = description(ctx);
        return;
      }
    }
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
    register(node, nodesMap);
    applyConns(node, nodesMap);
    return true;
  }

  /** The kept joinAcross links that end or start at [node]. */
  private static void applyConns(OsmNode node, OsmNodesMap nodesMap) {
    List<Conn> l;
    synchronized (OnPathExtraWays.class) {
      l = conns.get(node.getIdFromPos());
    }
    if (l == null) return;
    for (Conn c : l) {
      long other = c.from == node.getIdFromPos() ? c.to : c.from;
      OsmNode o = resolve(other, nodesMap);
      if (c.from == node.getIdFromPos()) attach(node, o, c); else attach(o, node, c);
    }
  }

  /** The node object at [id] for this search: complete (registered), hollow (in BRouter's map) or a new hollow one. */
  private static OsmNode resolve(long id, OsmNodesMap nodesMap) {
    OsmNode t = known(id, nodesMap);
    int lon = (int) (id >> 32), lat = (int) (id & 0xffffffffL);
    if (t == null) t = nodesMap.get(lon, lat);
    if (t == null) {
      t = new OsmNode(lon, lat);
      t.setHollow();
      nodesMap.put(t);
    }
    return t;
  }

  /** Links [from] → [to] as [c] says, unless that very link is there already. */
  private static void attach(OsmNode from, OsmNode to, Conn c) {
    for (OsmLink l = from.firstlink; l != null; l = l.getNext(from)) {
      if (l.geometry == c.geometry && l.getTarget(from) == to) return;
    }
    OsmLink link = new OsmLink();
    from.addLink(link, false, to);
    link.descriptionBitmap = c.desc;
    link.geometry = c.geometry;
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
    boolean any = same != null;
    if (same != null) for (int i = 0; i < same.n; i++) link(node, same.links[i], same.reverse[i], nodesMap, ctx);
    for (Own o : cand) {
      if (o == same || dist(node.ilon, node.ilat, o.ilon, o.ilat) > o.joinM) continue;
      link(node, o.id, true, nodesMap, ctx);
      any = true;
    }
    if (crossings) any |= joinAcross(node, nodesMap);
    if (any) register(node, nodesMap);
    applyConns(node, nodesMap);
  }

  /** Whether a track also joins a way BETWEEN two network nodes (where it crosses or touches it). */
  public static volatile boolean crossings = true;

  /**
   * A track that crosses (or touches) the way between this node X and its neighbour Y joins it there: for each forward
   * way piece of X (X carries its description and shape) and each track with a point P within its join radius of the
   * piece, two links with the way's own description: X → (along the way to the foot point) → P and Y → … → P. The
   * rd5 stays as it is – the way is not cut, the router just gets two more ways that end on the track.
   */
  private static boolean joinAcross(OsmNode x, OsmNodesMap nodesMap) {
    boolean any = false;
    for (OsmLink l = x.firstlink; l != null; l = l.getNext(x)) {
      if (l.n1 != x || l.descriptionBitmap == null) continue; // only the piece's forward end has its data
      OsmNode y = l.getTarget(x);
      if (y == x) continue;
      // the piece as a line: X, its shape points, Y
      int[] lon = new int[8], lat = new int[8];
      short[] ele = new short[8];
      int n = 0;
      lon[n] = x.ilon; lat[n] = x.ilat; ele[n] = x.selev; n++;
      if (l.geometry != null) {
        btools.util.ByteDataReader r = new btools.util.ByteDataReader(l.geometry);
        int olon = x.ilon, olat = x.ilat, oele = x.selev;
        while (r.hasMoreData()) {
          olon += r.readVarLengthSigned(); olat += r.readVarLengthSigned(); oele += r.readVarLengthSigned();
          if (n == lon.length) { lon = grow(lon); lat = grow(lat); ele = grow(ele); }
          lon[n] = olon; lat[n] = olat; ele[n] = (short) oele; n++;
        }
      }
      if (n == lon.length) { lon = grow(lon); lat = grow(lat); ele = grow(ele); }
      lon[n] = y.ilon; lat[n] = y.ilat; ele[n] = y.selev; n++;
      // own points near the piece: the nearest one per track
      int minLon = Integer.MAX_VALUE, maxLon = Integer.MIN_VALUE, minLat = Integer.MAX_VALUE, maxLat = Integer.MIN_VALUE;
      for (int i = 0; i < n; i++) { minLon = Math.min(minLon, lon[i]); maxLon = Math.max(maxLon, lon[i]); minLat = Math.min(minLat, lat[i]); maxLat = Math.max(maxLat, lat[i]); }
      HashMap<Integer, Object[]> best = new HashMap<>(); // track → {Own, Double dist, Integer seg, int[] foot}
      synchronized (OnPathExtraWays.class) {
        int r = maxJoinM * 15 + CELL;
        for (int cx = (minLon - r) / CELL; cx <= (maxLon + r) / CELL; cx++) {
          for (int cy = (minLat - r) / CELL; cy <= (maxLat + r) / CELL; cy++) {
            List<Own> cl = grid.get(cellKey(cx, cy));
            if (cl == null) continue;
            for (Own o : cl) {
              // near an end node: the node join already covers it
              if (dist(o.ilon, o.ilat, x.ilon, x.ilat) <= o.joinM || dist(o.ilon, o.ilat, y.ilon, y.ilat) <= o.joinM) continue;
              for (int k = 0; k + 1 < n; k++) {
                int[] f = foot(o.ilon, o.ilat, lon[k], lat[k], lon[k + 1], lat[k + 1]);
                double d = dist(o.ilon, o.ilat, f[0], f[1]);
                if (d > o.joinM) continue;
                Object[] b = best.get(o.track);
                if (b == null || d < (Double) b[1]) best.put(o.track, new Object[]{o, d, k, f});
              }
            }
          }
        }
      }
      for (Object[] b : best.values()) {
        Own o = (Own) b[0];
        int k = (Integer) b[2];
        int[] f = (int[]) b[3];
        short fe = ele[k];
        // X → shape points 1..k → foot → T, and Y → shape points n-2 down to k+1 → foot → T; applied right away to the
        // nodes of this search and kept for later ones (applyConns)
        keep(x.getIdFromPos(), o.id, l.descriptionBitmap, shape(x, lon, lat, ele, 1, k, f, fe, true));
        keep(y.getIdFromPos(), o.id, l.descriptionBitmap, shape(y, lon, lat, ele, n - 2, k + 1, f, fe, false));
        any = true;
      }
    }
    return any;
  }

  private static synchronized void keep(long from, long to, byte[] desc, byte[] geometry) {
    String key = from + ">" + to;
    if (connKeys.containsKey(key)) return;
    Conn c = new Conn(from, to, desc, geometry);
    connKeys.put(key, c);
    for (long id : new long[]{from, to}) {
      List<Conn> l = conns.get(id);
      if (l == null) conns.put(id, l = new ArrayList<>());
      l.add(c);
    }
  }

  /** The shape of a link from [from] along the way's points [a]..[b] and the foot point (BRouter's geometry bytes). */
  private static byte[] shape(OsmNode from, int[] lon, int[] lat, short[] ele, int a, int b, int[] foot, short footEle, boolean up) {
    byte[] buf = new byte[16 * (Math.abs(b - a) + 3)];
    btools.util.ByteDataWriter w = new btools.util.ByteDataWriter(buf);
    int olon = from.ilon, olat = from.ilat;
    if (up) {
      for (int i = a; i <= b; i++) { w.writeVarLengthSigned(lon[i] - olon); w.writeVarLengthSigned(lat[i] - olat); w.writeVarLengthSigned(0); olon = lon[i]; olat = lat[i]; }
    } else {
      for (int i = a; i >= b; i--) { w.writeVarLengthSigned(lon[i] - olon); w.writeVarLengthSigned(lat[i] - olat); w.writeVarLengthSigned(0); olon = lon[i]; olat = lat[i]; }
    }
    // elevation: every shape point keeps the start node's (deltas 0) – the start may still be hollow here (no elevation
    // yet); the router takes the real elevation at both ends. Proof of concept: good enough.
    w.writeVarLengthSigned(foot[0] - olon); w.writeVarLengthSigned(foot[1] - olat); w.writeVarLengthSigned(0);
    byte[] geometry = new byte[w.size()];
    System.arraycopy(buf, 0, geometry, 0, geometry.length);
    return geometry;
  }

  /** The foot point of p on the piece a–b (flat projection, micro degrees). */
  private static int[] foot(int px, int py, int ax, int ay, int bx, int by) {
    double k = Math.cos(((py - 90000000) / 1e6) * Math.PI / 180);
    double dx = (bx - ax) * k, dy = by - ay, l2 = dx * dx + dy * dy;
    double t = l2 == 0 ? 0 : Math.max(0, Math.min(1, ((px - ax) * k * dx + (py - ay) * dy) / l2));
    return new int[]{(int) Math.round(ax + t * (bx - ax)), (int) Math.round(ay + t * (by - ay))};
  }

  private static int[] grow(int[] a) { int[] b = new int[a.length * 2]; System.arraycopy(a, 0, b, 0, a.length); return b; }

  private static short[] grow(short[] a) { short[] b = new short[a.length * 2]; System.arraycopy(a, 0, b, 0, a.length); return b; }

  /**
   * Planning points may snap onto an extra way too: its pieces near the points go through BRouter's waypoint matcher
   * like the rd5 ways (the nearest wins). Called by NodesCache.matchWaypointsToNodes after it read the rd5 around them.
   */
  static void feedMatcher(btools.codec.WaypointMatcher m, List<MatchedWaypoint> wps) {
    if (!active || m == null) return;
    synchronized (OnPathExtraWays.class) {
      for (MatchedWaypoint mw : wps) {
        int wx = mw.waypoint.ilon, wy = mw.waypoint.ilat;
        for (Own o : near(wx, wy, 600)) {
          for (int i = 0; i < o.n; i++) {
            if (o.reverse[i]) continue; // each piece once, from its forward end
            long t = o.links[i];
            int tx = (int) (t >> 32), ty = (int) (t & 0xffffffffL);
            if (dist(wx, wy, o.ilon, o.ilat) > 600 && dist(wx, wy, tx, ty) > 600) continue;
            if (m.start(o.ilon, o.ilat, tx, ty, false)) m.end();
          }
        }
      }
    }
  }
}
