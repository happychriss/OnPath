// Proof of concept "orange ways" on the JVM (poc/orange-ways): BRouter alone (jars onpath2), no OnPath code.
// Routes the same points twice – without and with extra ways from track files – and prints both routes as JSON
// (length, cost, how many metres run on the extra ways, the line). A third run after clear() must equal the first.
// Usage: java -cp <brouter jars>:. OrangeProof <segmentsDir> <profile.brf> <lon,lat;lon,lat[;…]> [track.txt …]
//   track.txt: one "lon,lat" per line. Env JOIN_M (default 15), END_JOIN_M (default 60).
import btools.mapaccess.OnPathExtraWays;
import btools.router.*;
import btools.util.CheapRuler;
import java.io.File;
import java.nio.file.Files;
import java.util.*;

public class OrangeProof {
  static int ilon(double lon) { return 180000000 + (int) Math.round(lon * 1e6); }
  static int ilat(double lat) { return 90000000 + (int) Math.round(lat * 1e6); }

  /** Track points every ≤ 10 m (so a junction next to a long straight piece is still seen). */
  static void addTrack(List<double[]> pts, int join, int endJoin) {
    List<int[]> out = new ArrayList<>();
    for (int i = 0; i < pts.size(); i++) {
      int x = ilon(pts.get(i)[0]), y = ilat(pts.get(i)[1]);
      if (!out.isEmpty()) {
        int[] p = out.get(out.size() - 1);
        double d = CheapRuler.distance(p[0], p[1], x, y);
        int n = (int) Math.ceil(d / 10.0);
        for (int k = 1; k < n; k++) out.add(new int[]{p[0] + (x - p[0]) * k / n, p[1] + (y - p[1]) * k / n});
      }
      out.add(new int[]{x, y});
    }
    int[] lons = new int[out.size()], lats = new int[out.size()];
    for (int i = 0; i < out.size(); i++) { lons[i] = out.get(i)[0]; lats[i] = out.get(i)[1]; }
    OnPathExtraWays.addTrack(lons, lats, null, join, endJoin);
  }

  static String route(File seg, String profile, List<double[]> wps) {
    List<OsmNodeNamed> wl = new ArrayList<>();
    for (double[] p : wps) { OsmNodeNamed n = new OsmNodeNamed(); n.name = "p" + wl.size(); n.ilon = ilon(p[0]); n.ilat = ilat(p[1]); wl.add(n); }
    RoutingContext rc = new RoutingContext();
    rc.localFunction = profile;
    String kv = System.getenv("KV"); // e.g. the app's hike values: SAC_scale_limit=2,SAC_scale_preferred=2
    if (kv != null && !kv.isEmpty()) {
      rc.keyValues = new HashMap<>();
      for (String p : kv.split(",")) { String[] s = p.split("=", 2); rc.keyValues.put(s[0], s[1]); }
    }
    RoutingEngine re = new RoutingEngine(null, null, seg, wl, rc);
    re.quite = true;
    long t0 = System.nanoTime();
    re.doRun(0);
    long ms = (System.nanoTime() - t0) / 1000000;
    if (re.getErrorMessage() != null) return "{\"error\":\"" + re.getErrorMessage().replace("\"", "'") + "\"}";
    OsmTrack t = re.getFoundTrack();
    StringBuilder line = new StringBuilder();
    double orange = 0;
    OsmPathElement prev = null;
    for (OsmPathElement e : t.nodes) {
      if (prev != null && OnPathExtraWays.isOwn(((long) e.getILon()) << 32 | e.getILat())
          && OnPathExtraWays.isOwn(((long) prev.getILon()) << 32 | prev.getILat()))
        orange += CheapRuler.distance(prev.getILon(), prev.getILat(), e.getILon(), e.getILat());
      if (line.length() > 0) line.append(',');
      line.append(String.format(Locale.ROOT, "[%.6f,%.6f]", (e.getILon() - 180000000) / 1e6, (e.getILat() - 90000000) / 1e6));
      prev = e;
    }
    return String.format(Locale.ROOT, "{\"m\":%d,\"cost\":%d,\"orangeM\":%.0f,\"ms\":%d,\"line\":[%s]}", t.distance, t.cost, orange, ms, line);
  }

  public static void main(String[] a) throws Exception {
    File seg = new File(a[0]);
    String profile = a[1];
    List<double[]> wps = new ArrayList<>();
    for (String p : a[2].split(";")) { String[] s = p.split(","); wps.add(new double[]{Double.parseDouble(s[0]), Double.parseDouble(s[1])}); }
    int join = Integer.parseInt(System.getenv().getOrDefault("JOIN_M", "15"));
    int endJoin = Integer.parseInt(System.getenv().getOrDefault("END_JOIN_M", "60"));
    String without = route(seg, profile, wps);
    for (int i = 3; i < a.length; i++) {
      List<double[]> pts = new ArrayList<>();
      for (String l : Files.readAllLines(new File(a[i]).toPath())) {
        l = l.trim(); if (l.isEmpty()) continue;
        String[] s = l.split(","); pts.add(new double[]{Double.parseDouble(s[0]), Double.parseDouble(s[1])});
      }
      addTrack(pts, join, endJoin);
    }
    OnPathExtraWays.joinTracks();
    String with = route(seg, profile, wps);
    int own = OnPathExtraWays.size();
    OnPathExtraWays.clear();
    String again = route(seg, profile, wps);
    System.out.println("{\"ownNodes\":" + own + ",\"without\":" + without + ",\"with\":" + with + ",\"cleared\":" + again
      + ",\"clearedSameAsWithout\":" + again.replaceAll("\"ms\":\\d+,", "").equals(without.replaceAll("\"ms\":\\d+,", "")) + "}");
  }
}
