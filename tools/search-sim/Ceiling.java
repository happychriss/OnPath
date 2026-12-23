import com.onpath.app.data.Geo; import com.onpath.app.search.*; import java.nio.file.*; import java.util.*;
/** Is the wanted thing in our map data at all? java Ceiling QUESTIONS OUT – looks around the TRUE position, in the area it lies in (cache only, or net=1). */
public class Ceiling { public static void main(String[] a) throws Exception {
  if (a.length > 2) Sim.opt.put("net", "1"); Sim.netlog = new java.io.PrintWriter(new java.io.FileWriter(Sim.home.resolve("search-sim/net.tsv").toFile(), true));
  try (var o = new java.io.PrintWriter(a[1], "UTF-8")) { o.println("id\tstate\tnearest");
    for (String l : Files.readAllLines(Path.of(a[0]))) { if (l.startsWith("#")) continue; String[] q = l.split("\t"); boolean ad = q[1].startsWith("adresse"), poi = q[1].startsWith("restaurant") || q[1].startsWith("poi") || q[1].equals("pflichtfall"); if (!ad && !poi) continue;
      double la = Double.parseDouble(q[3]), lo = Double.parseDouble(q[4]); int[] t = Sim.tile(la, lo); Sim.Cell c = Sim.cell(t[0], t[1]); if (!c.built()) { o.println(q[0] + "\tunbuilt\t"); continue; }
      String st = "missing", near = "";
      if (poi) { var want = Sim.core(q[6]).stream().filter(w -> SearchText.INSTANCE.kindsFor(w).isEmpty() && !Sim.FILL.contains(w)).toList(); double b = 1e9; if (want.isEmpty()) want = Sim.core(q[6]);
        for (var e : Sim.pois(c)) { var p = e.getPlace(); if (p.getName() == null) continue; double d = Geo.INSTANCE.distance(la, lo, p.getLat(), p.getLon()); if (d > 300 || p.getKind().equals("bus")) continue; final var w0 = want; long n = want.stream().filter(w -> Arrays.stream(e.getWords()).anyMatch(x -> Sim.same(w, x))).count(); if (n * 2 >= w0.size() && n > 0 && d < b) { b = d; near = p.getName() + " " + Math.round(d) + " m"; st = "there"; } } }
      else { var rd = Sim.read(q[2]); String num = AddressQuery.Companion.parse(rd.text()).getNumber(); var words = Sim.core(rd.text()); int e5la = (int) (la * 1e5), e5lo = (int) (lo * 1e5);
        for (Object[] r : new Sim.Db(c.addr()).rows("SELECT s.name, s.alt, h.num, h.lat, h.lon FROM house h JOIN street s ON s.id = h.street WHERE h.lat BETWEEN " + (e5la - 90) + " AND " + (e5la + 90) + " AND h.lon BETWEEN " + (e5lo - 160) + " AND " + (e5lo + 160))) {
          if (Geo.INSTANCE.distance(la, lo, (Long) r[3] / 1e5, (Long) r[4] / 1e5) > 100) continue; var s = Sim.core(r[0] + " " + (r[1] == null ? "" : r[1])).stream().filter(x -> !Sim.FILL.contains(x)).toList();
          boolean name = s.stream().anyMatch(x -> words.stream().anyMatch(w -> !Sim.FILL.contains(w) && Sim.same(w, x))); if (!name) continue;
          String n = AddressQuery.Companion.normNumber((String) r[2]); if (num != null && (n.equals(num) || n.startsWith(num) && !Character.isDigit(n.charAt(num.length())))) { st = "there"; near = r[0] + " " + r[2]; break; } st = "street-only"; near = r[0] + " " + r[2]; } }
      o.println(q[0] + "\t" + st + "\t" + near); } } System.exit(0); } }
