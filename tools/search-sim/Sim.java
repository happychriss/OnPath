import com.onpath.app.data.Geo;
import com.onpath.app.search.*;
import com.onpath.app.search.OfflineIndex.Entry;
import java.io.*; import java.net.URI; import java.net.http.*; import java.nio.file.*; import java.sql.*; import java.util.*; import java.util.concurrent.*; import java.util.zip.*;

/** Two-stage place search, simulated with OnPath's own search classes (core.jar of fix/place-search-towns-first c13d7f533).
 *  java Sim.java QUESTIONS.tsv OUT.tsv list=FILE [nature=FILE] [names=DIR] [base=1] [ring=1] [k=3] [net=1]
 *  QUESTIONS: id, group, query, lat, lon, tolerance_m, wanted, source   (# = comment) */
public class Sim {
  static final String ROOT = "https://plan.onpath.earth/data/";
  static final double REF_LAT = 51.17, REF_LON = 6.93; // Hilden
  static Path home = Path.of(System.getProperty("user.home"), "onpath-cells-work");
  static Path cache = home.resolve("search-sim/cells"), local = home.resolve("store-production-new");
  static Map<String, String> opt = new HashMap<>();
  static HttpClient http = HttpClient.newHttpClient();
  static PrintWriter netlog;

  record Cell(int x, int y, Path pois, Path addr, Path base, long bytes, boolean built) {}
  static Map<String, Cell> cells = new ConcurrentHashMap<>();
  static Map<String, List<Entry>> poiIdx = new ConcurrentHashMap<>();
  static Map<String, AddressFile> addrIdx = new ConcurrentHashMap<>();

  static int[] tile(double lat, double lon) {
    double n = 1024, r = Math.toRadians(lat);
    return new int[]{(int) Math.floor((lon + 180) / 360 * n), (int) Math.floor((1 - Math.log(Math.tan(r) + 1 / Math.cos(r)) / Math.PI) / 2 * n)};
  }
  static long last = 0;
  static synchronized byte[] get(String path) throws Exception { // one at a time, at most ~4 a second
    long w = last + 250 - System.currentTimeMillis(); if (w > 0) Thread.sleep(w);
    last = System.currentTimeMillis(); long t = System.nanoTime();
    var r = http.send(HttpRequest.newBuilder(URI.create(ROOT + path)).header("Accept-Encoding", "gzip").header("User-Agent", "onpath-search-sim").build(), HttpResponse.BodyHandlers.ofByteArray());
    netlog.println(path + "\t" + r.statusCode() + "\t" + r.body().length + "\t" + (System.nanoTime() - t) / 1000000); netlog.flush();
    if (r.statusCode() == 404) return null;
    if (r.statusCode() != 200) throw new IOException("HTTP " + r.statusCode() + " " + path);
    if (r.headers().firstValue("content-encoding").orElse("").equals("gzip")) return new GZIPInputStream(new ByteArrayInputStream(r.body())).readAllBytes();
    return r.body();
  }
  static Path fetch(String path, Path to) throws Exception {
    if (Files.exists(to)) return to;
    byte[] b = get(path); if (b == null) return null;
    Files.createDirectories(to.getParent()); Path tmp = to.resolveSibling(to.getFileName() + ".tmp" + ProcessHandle.current().pid()); Files.write(tmp, b); Files.move(tmp, to, StandardCopyOption.ATOMIC_MOVE); return to;
  }
  static Cell cell(int x, int y) {
    return cells.computeIfAbsent(x + "/" + y, k -> { try {
      String rel = "cells/f2/10/" + x + "/" + y + "/", sq = "addresses/10-" + x + "-" + y + ".sqlite";
      Path l = local.resolve(rel); boolean base = opt.containsKey("base");
      if (Files.exists(l.resolve("current.json"))) {
        String v = Files.readString(l.resolve("current.json")).replaceAll(".*\"version\": *\"([^\"]+)\".*", "$1").trim();
        Path d = l.resolve(v); return new Cell(x, y, d.resolve("pois.geojson"), d.resolve(sq), d.resolve("base.pmtiles"), Files.size(d.resolve("pois.geojson")) + Files.size(d.resolve(sq)), true);
      }
      Path c = cache.resolve(x + "-" + y), none = c.resolve("none");
      if (Files.exists(none)) return new Cell(x, y, null, null, null, 0, false);
      Path cur = c.resolve("current.json");
      if (!Files.exists(cur) && !opt.containsKey("net")) return new Cell(x, y, null, null, null, 0, false);
      if (fetch(rel + "current.json", cur) == null) { Files.createDirectories(c); Files.writeString(none, ""); return new Cell(x, y, null, null, null, 0, false); }
      String v = Files.readString(cur).replaceAll(".*\"version\": *\"([^\"]+)\".*", "$1").trim();
      Path p = fetch(rel + v + "/pois.geojson", c.resolve("pois.geojson")), a = fetch(rel + v + "/" + sq, c.resolve("a.sqlite"));
      Path b = c.resolve("base.pmtiles"); if (base && opt.containsKey("net")) fetch(rel + v + "/base.pmtiles", b);
      return new Cell(x, y, p, a, b, (p == null ? 0 : Files.size(p)) + (a == null ? 0 : Files.size(a)), true);
    } catch (Exception e) { throw new RuntimeException(e); } });
  }
  static List<Entry> pois(Cell c) { return poiIdx.computeIfAbsent(c.x + "/" + c.y, k -> {
    var out = new ArrayList<Entry>();
    if (c.pois != null) for (Place p : OfflineIndex.Companion.readPois(c.pois.toFile())) out.add(new Entry(p));
    if (opt.containsKey("base") && c.base != null && Files.exists(c.base)) for (var i : BaseMapPlaces.INSTANCE.read(c.base.toFile())) out.add(new Entry(OfflineIndex.Companion.placeOf(i)));
    return out; }); }
  static class Db implements AddressDb {
    final Connection c; Db(Path p) throws SQLException { c = DriverManager.getConnection("jdbc:sqlite:file:" + p + "?mode=ro&immutable=1"); }
    public synchronized List<Object[]> rows(String sql, String... a) {
      try (var s = c.prepareStatement(sql)) { for (int i = 0; i < a.length; i++) s.setString(i + 1, a[i]);
        var r = s.executeQuery(); int n = r.getMetaData().getColumnCount(); var out = new ArrayList<Object[]>();
        while (r.next()) { var o = new Object[n]; for (int i = 0; i < n; i++) { Object v = r.getObject(i + 1); o[i] = v instanceof Integer q ? (Long) q.longValue() : v; } out.add(o); }
        return out; } catch (SQLException e) { throw new RuntimeException(e); } }
    public void close() {} }
  static AddressFile addr(Cell c) { return c.addr == null ? null : addrIdx.computeIfAbsent(c.x + "/" + c.y, k -> { try { return new AddressFile(new Db(c.addr), c.x + "-" + c.y); } catch (SQLException e) { throw new RuntimeException(e); } }); }

  // ---- reading the text: postcodes of every form, words that name a street type or are only filler
  static final Set<String> FILL = new HashSet<>(Arrays.asList(("calle c cl carrer avenida avda av avinguda plaza plaça placa pl paseo passeig p travesia camino carretera barrio b etorbidea kalea via viale vicolo piazza piazzale largo corso strada localita loc rue avenue boulevard bd bld place chemin route allee allees quai impasse square " +
    "ul ulica al aleja plac os trida namesti nam cesta trg vej gade alle straat laan plein weg strasse str gasse platz steig street st road rd lane ln square rua travessa praca praça estrada de del della delle dello dei degli di da do dos das du des la le les el los las l d y e i a o van von der den dem am an im in the und et of no nr num").split(" ")));
  static final java.util.regex.Pattern PC = java.util.regex.Pattern.compile("\\b(\\d{2}-\\d{3}|\\d{3} \\d{2}|\\d{4}-\\d{3}|\\d{4} ?[A-Z]{2}|\\d{4,5})\\b|\\b([A-Z]{1,2}\\d[0-9A-Z]? ?\\d[A-Z]{2})\\b");
  record Read(String text, String pc) {}
  static Read read(String t) { var m = PC.matcher(t); if (!m.find() || m.group().length() == t.length()) return new Read(t, null);
    return new Read((t.substring(0, m.start()) + " , " + t.substring(m.end())).trim(), m.group().replaceAll("[ -]", "")); }
  static Map<String, List<double[]>> postal = new HashMap<>();
  static void loadPostal(Path f) throws IOException { for (String l : new String(new GZIPInputStream(new ByteArrayInputStream(Files.readAllBytes(f))).readAllBytes(), "UTF-8").split("\n")) { String[] c = l.split("\t");
      for (String k : c[1].length() > 5 ? List.of(c[1], c[1].substring(0, 4)) : List.of(c[1])) postal.computeIfAbsent(k, x -> new ArrayList<>()).add(new double[]{Double.parseDouble(c[3]), Double.parseDouble(c[4])}); } }
  static double nearPostal(String pc, double la, double lo) { double b = 1e9; for (double[] p : postal.getOrDefault(pc, postal.getOrDefault(pc.length() > 4 ? pc.substring(0, 4) : pc, List.of()))) b = Math.min(b, Geo.INSTANCE.distance(la, lo, p[0], p[1])); return b; }

  // ---- stage 1: which town does the text name?
  record Cand(TownList.Town t, int from, int to, double score, boolean typo) {}
  record Row(String[] norms, String line) {}
  static List<Row> rows; static TownList towns; static Map<String, List<Row>> byName = new HashMap<>(), byWord = new HashMap<>();
  static final Set<String> KIND2 = new HashSet<>(Arrays.asList("restaurant restaurante ristorante restauracja restaurace restavracija gostilna gostisce gasthaus gasthof gaststatte wirtshaus wirtschaft brauhaus brauerei bistro bistrot brasserie auberge taverne taverna tasca trattoria osteria pizzeria enoteca cafe caffe cafeteria kavarna kawiarnia kavarna konditorei backerei bakery eetcafe grand grandcafe bar pub inn grill imbiss hotel hostel pension museum musee museo muzeum muzej hospoda pivnice hostinec bageri kro".split(" ")));
  static void load(Path f) throws IOException {
    byte[] b = Files.readAllBytes(f); towns = TownList.Companion.read(b); rows = new ArrayList<>();
    for (String l : new String(new GZIPInputStream(new ByteArrayInputStream(b)).readAllBytes(), "UTF-8").split("\n")) {
      String[] c = l.split("\t"); var n = new LinkedHashSet<String>();
      for (int i = 0; i < 4; i++) add(n, c[i]); for (String o : c[4].split("\\|")) add(n, o);
      Row r = new Row(n.toArray(new String[0]), l); rows.add(r); for (String s : n) for (String x : s.split(" ")) { var z = byWord.computeIfAbsent(x, k -> new ArrayList<>()); if (z.isEmpty() || z.get(z.size() - 1) != r) z.add(r); }
      for (String s : n) byName.computeIfAbsent(s, k -> new ArrayList<>()).add(r);
    } }
  static void add(Set<String> n, String s) { String x = SearchText.INSTANCE.normalize(s); if (!x.isEmpty()) n.add(x); }
  static TownList.Town town(Row r) {
    String[] f = r.line.split("\t"); int pop = Integer.parseInt(f[8]); String shown = f[1].isEmpty() ? f[0] : f[1]; var alt = new ArrayList<String>();
    for (int i = 0; i < 4; i++) if (!f[i].isEmpty() && !f[i].equals(shown)) alt.add(f[i]); for (String o : f[4].split("\\|")) if (!o.isEmpty()) alt.add(o);
    return new TownList.Town(new Place("g:" + f[7] + ":" + f[5] + "," + f[6], shown, "place", Double.parseDouble(f[5]), Double.parseDouble(f[6]), null, pop >= 100000 ? "city" : pop >= 5000 ? "town" : "village", f[7], Place.Source.MAP, alt, null, f[7], null, null, null, false, null), pop, true);
  }
  static double townScore(TownList.Town t, int words, int all, AddressQuery q) {
    double d = Geo.INSTANCE.distance(REF_LAT, REF_LON, t.getPlace().getLat(), t.getPlace().getLon());
    double s = 10 * Math.log(Math.max(t.getPopulation(), 50) / 50.0) - SearchRanking.INSTANCE.distancePenalty(d) + 40.0 * words;
    if (q.getCountry() != null && q.getCountry().equals(t.getPlace().getCc())) s += 60;
    return s; }
  static List<Cand> locate(String text, AddressQuery q, String pc) {
    int comma = SearchText.INSTANCE.tokens(text.replaceAll(",[^,]*$", "")).size(); // words before the last comma
    List<String> w = SearchText.INSTANCE.tokens(text); var out = new ArrayList<Cand>();
    for (int i = 0; i < w.size(); i++) for (int j = i + 1; j <= Math.min(w.size(), i + 6); j++) {
      if (w.get(i).matches("[0-9].*") || (j - i == 1 && w.get(i).length() < 2)) continue;
      boolean dull = j - i == 1 && w.size() > 1 && (FILL.contains(w.get(i)) || KIND2.contains(w.get(i)) || w.get(i).equals("bad"));
      for (Row r : byName.getOrDefault(String.join(" ", w.subList(i, j)), List.of())) { var t = town(r); if (dull && t.getPopulation() < 20000) continue;
        // the last words are the town more often than the first ("Laurinstraße 5, Meran"), except a text that starts with it
        out.add(new Cand(t, i, j, townScore(t, j - i, w.size(), q) + (j == w.size() ? 25 : i == 0 ? 10 : 0) + (i >= comma && text.contains(",") ? 25 : 0) + (pc != null && nearPostal(pc, t.getPlace().getLat(), t.getPlace().getLon()) < 10000 ? 120 : 0), false)); } }
    boolean tail = text.contains(",") && comma < w.size() && out.stream().noneMatch(c -> c.from >= comma); // the part after the comma names no known town: perhaps misspelled
    boolean pcHit = pc != null && out.stream().anyMatch(c -> nearPostal(pc, c.t.getPlace().getLat(), c.t.getPlace().getLon()) < 10000);
    if (out.isEmpty() || tail || (pc != null && !postal.isEmpty() && !pcHit)) for (int i = 0; i < w.size(); i++) for (int j = i + 1; j <= Math.min(w.size(), i + 4); j++) {
      String s = String.join(" ", w.subList(i, j)); if (s.length() < 5 || Character.isDigit(s.charAt(0))) continue;
      for (Row r : rows) for (String n : r.norms) if (Math.abs(n.length() - s.length()) <= 1 && SearchText.INSTANCE.osaAtMostOne(s, n, n.length())) { var t = town(r);
        out.add(new Cand(t, i, j, townScore(t, j - i, w.size(), q) + (j == w.size() ? 25 : 0) + (pc != null && nearPostal(pc, t.getPlace().getLat(), t.getPlace().getLon()) < 10000 ? 120 : 0), true)); break; } }
    if (w.stream().noneMatch(x -> x.matches("[0-9].*"))) { List<Row> b = null; for (String x : w) { var l = byWord.getOrDefault(x, List.of()); if (b == null || l.size() < b.size()) b = l; } // "Frankfurt" = Frankfurt am Main, "Neustadt Weinstraße"
      if (b != null) for (Row r : b) for (String n : r.norms) { var nw = Arrays.asList(n.split(" ")); if (nw.size() > w.size() && nw.get(0).equals(w.get(0)) && nw.containsAll(w)) { var t = town(r); if (t.getPopulation() >= 5000 || w.size() > 1) { out.add(new Cand(t, 0, w.size(), townScore(t, w.size(), w.size(), q), false)); break; } } } }
    if (pc != null && out.stream().noneMatch(c -> nearPostal(pc, c.t.getPlace().getLat(), c.t.getPlace().getLon()) < 10000)) { var l = postal.getOrDefault(pc, List.of()); var seen = new ArrayList<double[]>();
      for (double[] p : l) if (seen.stream().noneMatch(z -> Geo.INSTANCE.distance(z[0], z[1], p[0], p[1]) < 15000)) { seen.add(p); // the postcode alone; the words after the last comma are the (unknown) town
        double d = Geo.INSTANCE.distance(REF_LAT, REF_LON, p[0], p[1]); out.add(new Cand(new TownList.Town(new Place("p:" + pc + p[0], pc, "place", p[0], p[1], null, "village", null, Place.Source.MAP, List.of(), null, null, null, null, null, false, null), 0, true), Math.min(comma, w.size()), w.size(), 100 - SearchRanking.INSTANCE.distancePenalty(d), false)); } }
    out.sort(Comparator.comparingDouble((Cand c) -> -c.score));
    return out; }

  // ---- stage 2: the text in the area's own files
  record Hit(Place p, double score, int tier) {}
  static List<String> core(String s) { var t = new ArrayList<String>(); for (String w : SearchText.INSTANCE.tokens(s)) if (!w.matches("[0-9]+[a-z]?")) t.addAll(AddressQuery.Companion.splitSuffix(w)); return t; }
  static boolean same(String a, String b) { return a.equals(b) || (a.length() >= 3 && b.startsWith(a)) || (b.length() >= 3 && a.startsWith(b)) || (a.length() >= 5 && SearchText.INSTANCE.osaAtMostOne(a, b, b.length())); }
  /** 0..1.3: how well a street's name fits the words asked for; words of the street type count little. */
  static double fit(List<String> q, Place p) { double best = 0; for (String n : p.getAlt()) { var s = core(n); double got = 0, all = 0, extra = 0;
      for (String w : q) { double v = FILL.contains(w) ? .15 : 1; all += v; if (s.contains(w)) got += v; else if (s.stream().anyMatch(x -> same(w, x))) got += .85 * v; }
      for (String x : s) if (!FILL.contains(x) && q.stream().noneMatch(w -> same(w, x))) extra++; best = Math.max(best, all == 0 ? 0 : got / all - .12 * Math.min(4, extra)); } return best; }
  static Map<String, String[]> vocab = new ConcurrentHashMap<>();
  /** A word the area's streets do not have: the nearest one (1 wrong letter from 4 letters on, 2 from 8), or null. */
  static String known(Cell c, AddressFile af, String w) {
    String[] v = vocab.computeIfAbsent(c.x + "/" + c.y, k -> { try { return new Db(c.addr).rows("SELECT DISTINCT w FROM word").stream().map(o -> (String) o[0]).toArray(String[]::new); } catch (SQLException e) { throw new RuntimeException(e); } });
    for (String x : v) if (x.startsWith(w)) return w;
    if (w.length() >= 4) for (String x : v) if (SearchText.INSTANCE.osaAtMostOne(w, x, x.length())) return x;
    if (w.length() >= 8) for (String x : v) if (Math.abs(x.length() - w.length()) < 3 && AddressFile.Companion.editDistance(w, x) <= 2) return x;
    return null; }
  static final double KM = .04, FAR_KM = 25;
  static List<Hit> inCell(Cell c, String rest, TownList.Town t, String text) {
    var out = new ArrayList<Hit>(); if (!c.built) return out; var at = t.getPlace(); AddressFile af = addr(c);
    if (opt.containsKey("old")) { // the search as it is on main: the whole text against the area, one ranking
      List<AddressHit> ah = af == null ? List.of() : af.search(AddressQuery.Companion.parse(text), 30); int n = 0;
      for (String q : new LinkedHashSet<>(List.of(text, rest))) { for (SearchHit h : SearchRanking.INSTANCE.rank(pois(c), new SearchQuery(q, null, at.getLat(), at.getLon(), null, 20), ah)) out.add(new Hit(h.getPlace(), h.getTier() + h.getScore() / 1000 - .01 * n++, h.getTier())); if (!out.isEmpty()) break; }
      return out; }
    if (core(rest).isEmpty()) rest = at.getName() + " " + rest; // "Příseka 18": the houses of a village without street names
    var q = AddressQuery.Companion.parse(rest); var words = core(rest);
    if (af != null) { var strong = new ArrayList<String>(); for (String w : words) if (!FILL.contains(w)) { String k = known(c, af, w); if (k != null) strong.add(k); } if (strong.isEmpty() && words.stream().allMatch(FILL::contains)) strong.addAll(words);
      if (!strong.isEmpty()) { var hits = new ArrayList<AddressHit>(af.search(new AddressQuery(strong, q.getNumber(), null, null), 400));
        if (hits.isEmpty() && strong.size() > 1) for (String w : strong) if (w.length() > 3) hits.addAll(af.search(new AddressQuery(List.of(w), q.getNumber(), null, null), 400));
        var best = new HashMap<String, Hit>();
        for (AddressHit h : hits) { Place p = h.getPlace(); double f = fit(words, p), km = Geo.INSTANCE.distance(at.getLat(), at.getLon(), p.getLat(), p.getLon()) / 1000; if (f < .5 || km > FAR_KM) continue; boolean no = p.getId().split(":").length > 3;
          best.merge(p.getId(), new Hit(p, f + (no ? .25 : 0) - km * KM, no ? 3 : f > .8 ? 2 : 1), (x, y) -> x.score > y.score ? x : y); }
        out.addAll(best.values()); } }
    // places by name: every word counts, a word of the kind ("Restaurant") little; a missing word costs, it does not exclude
    var kinds = new ArrayList<Set<String>>(); var ws = words.stream().filter(w -> !FILL.contains(w) || w.length() > 3).toList(); for (String w : ws) kinds.add(SearchText.INSTANCE.kindsFor(w));
    for (Entry e : pois(c)) { double got = 0, all = 0; if (e.getPlace().getName() == null) continue;
      for (int i = 0; i < ws.size(); i++) { String w = ws.get(i); double v = FILL.contains(w) ? .15 : kinds.get(i).isEmpty() && !KIND2.contains(w) ? 1 : .3, m = 0; all += v;
        for (String x : e.getWords()) m = Math.max(m, x.equals(w) ? 1 : x.startsWith(w) ? .9 : w.length() >= 4 && SearchText.INSTANCE.osaAtMostOne(w, x, x.length()) ? .8 : w.length() >= 8 && Math.abs(x.length() - w.length()) < 3 && AddressFile.Companion.editDistance(w, x) <= 2 ? .7 : w.length() >= 4 && x.contains(w) ? .6 : 0);
        if (m == 0 && kinds.get(i).contains(e.getPlace().getKind())) m = .8; got += v * m; }
      double f = all == 0 ? 0 : got / all; if (f < .75 && Arrays.stream(e.getWords()).filter(x -> !FILL.contains(x) && !KIND2.contains(x)).mapToInt(String::length).sum() >= 5 && Arrays.stream(e.getWords()).filter(x -> !FILL.contains(x) && !KIND2.contains(x)).allMatch(ws::contains)) f = .75; /* the whole name stands in the text */ if (f < .55) continue; double km = Geo.INSTANCE.distance(at.getLat(), at.getLon(), e.getPlace().getLat(), e.getPlace().getLon()) / 1000; if (km > FAR_KM) continue;
      long extra = Arrays.stream(e.getWords()).filter(x -> !FILL.contains(x) && ws.stream().noneMatch(w -> same(w, x))).count();
      out.add(new Hit(e.getPlace(), f + .1 - .04 * Math.min(4, extra) - km * KM - (q.getNumber() != null ? .3 : 0) - (e.getPlace().getKind().matches("bus|parking|train") ? .1 : 0), f > .8 ? 2 : 1)); }
    return out; }
  /** Enough to stop loading: the house, or the street of that name near the town. */
  static boolean good(Hit h) { return opt.containsKey("old") ? h.tier >= 2 : h.score >= .75; }

  static final Comparator<Hit> BEST = Comparator.comparingDouble((Hit h) -> -h.score);
  record Answer(List<Place> list, String town, int nCells, long bytes, int missing, double ms1, double ms2, String note) {}
  static Answer ask(String text) {
    long t0 = System.nanoTime(); var rd = opt.containsKey("postal") || true ? read(text) : new Read(text, null); if (!opt.containsKey("old")) text = rd.text; String pc = postal.isEmpty() ? null : rd.pc; var aq = AddressQuery.Companion.parse(text); var cands = locate(text, aq, pc); double ms1 = (System.nanoTime() - t0) / 1e6;
    int k = Integer.parseInt(opt.getOrDefault("k", "3")); var list = new ArrayList<Place>(); var tok = SearchText.INSTANCE.tokens(text);
    var wholes = cands.stream().filter(c -> c.to - c.from == tok.size()).map(c -> c.t.getPlace()).limit(5).toList();
    list.addAll(wholes);
    if (nature != null && aq.getNumber() == null) list.addAll(nature(tok));
    long t1 = System.nanoTime(); var used = new LinkedHashMap<String, Cell>(); var hits = new ArrayList<Hit>(); int n = 0, missing = 0; var tried = new HashSet<String>(); String note = "";
    if (wholes.isEmpty()) for (Cand c : cands) {
      if (n >= k) break; var p = c.t.getPlace(); if (!tried.add(p.getId())) continue; n++;
      var r = new ArrayList<String>(tok); r.subList(c.from, c.to).clear();
      String rest = String.join(" ", r); if (rest.isEmpty()) { list.add(p); continue; }
      int[] xy = tile(p.getLat(), p.getLon()); var got = new ArrayList<Hit>(); Cell mid = cell(xy[0], xy[1]); used.put(xy[0] + "/" + xy[1], mid); if (!mid.built) missing++;
      got.addAll(inCell(mid, rest, c.t, text));
      if (got.stream().noneMatch(h -> good(h)) && opt.containsKey("ring")) { // the neighbours, nearest edge first, up to 12 km from the town
        note = "ring"; for (int[] q : ring(p, xy)) { Cell z = cell(q[0], q[1]); used.put(q[0] + "/" + q[1], z); var g = inCell(z, rest, c.t, text); got.addAll(g); if (g.stream().anyMatch(h -> good(h))) break; } }
      for (Hit h : got) hits.add(new Hit(h.p, h.score + Math.max(-60, c.score - cands.get(0).score) * .003, h.tier));
      if (got.stream().anyMatch(h -> good(h))) break;
    }
    hits.sort(BEST); for (Hit h : hits) if (list.stream().noneMatch(q -> q.getId().equals(h.p.getId()))) list.add(h.p);
    if (list.isEmpty()) for (Cand c : cands) { list.add(c.t.getPlace()); if (list.size() == 3) break; }
    long bytes = used.values().stream().mapToLong(Cell::bytes).sum();
    return new Answer(list, cands.isEmpty() ? "-" : cands.get(0).t.getPlace().getName() + "/" + cands.get(0).t.getPlace().getCc(), used.size(), bytes, missing, ms1, (System.nanoTime() - t1) / 1e6, note); }
  static List<int[]> ring(Place p, int[] xy) {
    var l = new ArrayList<double[]>(); for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) if (dx != 0 || dy != 0) {
      int x = xy[0] + dx, y = xy[1] + dy; double w = x / 1024.0 * 360 - 180, e = (x + 1) / 1024.0 * 360 - 180, no = Math.toDegrees(Math.atan(Math.sinh(Math.PI * (1 - 2 * y / 1024.0)))), so = Math.toDegrees(Math.atan(Math.sinh(Math.PI * (1 - 2 * (y + 1) / 1024.0))));
      double d = Geo.INSTANCE.distance(p.getLat(), p.getLon(), Math.max(so, Math.min(no, p.getLat())), Math.max(w, Math.min(e, p.getLon()))); if (d < 8000) l.add(new double[]{d, x, y}); }
    l.sort(Comparator.comparingDouble(a -> a[0])); return l.stream().limit(3).map(a -> new int[]{(int) a[1], (int) a[2]}).toList(); }

  // ---- names without a town: one list for all areas (GeoNames nature or our own names)
  static List<Entry> nature; static Map<String, List<Entry>> natWords = new HashMap<>();
  static void loadNature(Path f) throws IOException { nature = new ArrayList<>();
    for (String l : new String(new GZIPInputStream(new ByteArrayInputStream(Files.readAllBytes(f))).readAllBytes(), "UTF-8").split("\n")) { String[] c = l.split("\t"); if (c[0].isEmpty()) continue;
      String kind = c.length < 10 ? "other" : c[9].startsWith("H") ? "hut" : c[9].startsWith("M") || c[9].startsWith("PK") ? "peak" : c[9].equals("PASS") ? "saddle" : c[9].matches("peak|saddle|hut|place|castle|viewpoint|waterfall") ? c[9] : "other";
      var alt = new ArrayList<String>(); for (int i = 1; i < 4; i++) if (!c[i].isEmpty()) alt.add(c[i]); for (String o : c[4].split("\\|")) if (!o.isEmpty()) alt.add(o);
      Entry e = new Entry(new Place("n:" + nature.size(), c[0], kind, Double.parseDouble(c[5]), Double.parseDouble(c[6]), null, null, c[7], Place.Source.MAP, alt, null, c[7], null, null, null, false, null));
      nature.add(e); for (String w : e.getWords()) natWords.computeIfAbsent(w, k -> new ArrayList<>()).add(e); } }
  static List<Place> nature(List<String> tok) {
    List<Entry> best = null; for (String w : tok) { var l = natWords.get(w); if (l != null && (best == null || l.size() < best.size())) best = l; }
    if (best == null) { best = new ArrayList<>(); for (var en : natWords.entrySet()) for (String w : tok) if (w.length() >= 5 && Math.abs(en.getKey().length() - w.length()) <= 1 && SearchText.INSTANCE.osaAtMostOne(w, en.getKey(), en.getKey().length())) { best.addAll(en.getValue()); break; } }
    return SearchRanking.INSTANCE.rank(best, new SearchQuery(String.join(" ", tok), null, REF_LAT, REF_LON, null, 5), List.of()).stream().map(SearchHit::getPlace).toList(); }

  public static void main(String[] a) throws Exception {
    for (int i = 2; i < a.length; i++) { String[] kv = a[i].split("=", 2); opt.put(kv[0], kv[1]); }
    netlog = new PrintWriter(new FileWriter(home.resolve("search-sim/net.tsv").toFile(), true));
    load(Path.of(opt.get("list"))); if (opt.containsKey("postal")) loadPostal(Path.of(opt.get("postal"))); if (opt.containsKey("nature")) loadNature(Path.of(opt.get("nature")));
    var qs = Files.readAllLines(Path.of(a[0])).stream().filter(l -> !l.startsWith("#") && !l.isBlank()).map(l -> l.split("\t")).toList();
    try (var out = new PrintWriter(a[1], "UTF-8")) {
      out.println("id\tgroup\tquery\twanted\trank\tdist1_m\ttown\tcells\tbytes\tnot_built\tms1\tms2\tnote\ttop3");
      for (String[] q : qs) { Answer r; try { r = ask(q[2]); } catch (Exception e) { System.err.println(q[2] + ": " + e); r = new Answer(List.of(), "-", 0, 0, 0, 0, 0, "ERROR " + e); }
        double la = Double.parseDouble(q[3]), lo = Double.parseDouble(q[4]), tol = Double.parseDouble(q[5]); int rank = 0; var top = new StringJoiner(" | ");
        for (int i = 0; i < r.list.size(); i++) { Place p = r.list.get(i); double d = Geo.INSTANCE.distance(la, lo, p.getLat(), p.getLon()); if (d <= tol && rank == 0) rank = i + 1; if (i < 3) top.add(p.getName() + " (" + p.getKind() + " " + Math.round(d) + " m)"); }
        double d1 = r.list.isEmpty() ? -1 : Geo.INSTANCE.distance(la, lo, r.list.get(0).getLat(), r.list.get(0).getLon());
        out.printf(Locale.ROOT, "%s\t%s\t%s\t%s\t%d\t%.0f\t%s\t%d\t%d\t%d\t%.1f\t%.1f\t%s\t%s%n", q[0], q[1], q[2], q.length > 6 ? q[6] : "", rank, d1, r.town, r.nCells, r.bytes, r.missing, r.ms1, r.ms2, r.note, top); } }
    System.exit(0);
  }
}
