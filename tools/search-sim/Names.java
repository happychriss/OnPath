import com.onpath.app.search.*;
import java.io.*; import java.nio.file.*; import java.util.*; import java.util.stream.*; import java.util.zip.*;
/** One name list for many areas, from the areas' own files: settlements, peaks, passes, lakes' names are not in the files; huts, castles, stations … from pois.
 *  java Names STORE OUT.bin */
public class Names {
  static final Set<String> KINDS = Set.of("hut", "castle", "ruins", "waterfall", "viewpoint", "train", "camping", "museum", "cave", "lift", "bivouac");
  public static void main(String[] a) throws Exception {
    List<Path> cells; try (var s = Files.walk(Path.of(a[0], "cells/f2/10"), 3)) { cells = s.filter(p -> p.getNameCount() == Path.of(a[0], "cells/f2/10").getNameCount() + 3 && Files.exists(p.resolve("base.pmtiles"))).toList(); }
    var count = new java.util.concurrent.ConcurrentHashMap<String, Integer>();
    var lines = cells.parallelStream().flatMap(c -> { var o = new ArrayList<String>();
      for (var i : BaseMapPlaces.INSTANCE.read(c.resolve("base.pmtiles").toFile())) { o.add(row(i.getName(), i.getAlt(), i.getLat(), i.getLon(), i.getKind())); count.merge(i.getKind() + "/" + i.getSub(), 1, Integer::sum); }
      for (Place p : OfflineIndex.Companion.readPois(c.resolve("pois.geojson").toFile())) if (p.getName() != null && KINDS.contains(p.getKind())) { o.add(row(p.getName(), p.getAlt(), p.getLat(), p.getLon(), p.getKind())); count.merge(p.getKind(), 1, Integer::sum); }
      return o.stream(); }).distinct().sorted().collect(Collectors.toList());
    byte[] d = (String.join("\n", lines) + "\n").getBytes("UTF-8"); var b = new ByteArrayOutputStream(); try (var g = new GZIPOutputStream(b)) { g.write(d); } Files.write(Path.of(a[1]), b.toByteArray());
    System.out.println(cells.size() + " areas, " + lines.size() + " names, raw " + d.length / 1e6 + " MB, packed " + b.size() / 1e6 + " MB\n" + new TreeMap<>(count));
    var sh = new TreeMap<String, StringBuilder>(); for (String l : lines) for (String w : new HashSet<>(SearchText.INSTANCE.tokens(l.split("\t")[0]))) if (w.length() > 1) sh.computeIfAbsent(w.substring(0, Math.min(3, w.length())), k -> new StringBuilder()).append(l).append('\n');
    var z = new ArrayList<Integer>(); for (var s : sh.values()) { var x = new ByteArrayOutputStream(); try (var g = new GZIPOutputStream(x)) { g.write(s.toString().getBytes("UTF-8")); } z.add(x.size()); } Collections.sort(z);
    System.out.println("shards by first 3 letters of each word: " + z.size() + ", median " + z.get(z.size() / 2) + " B, p95 " + z.get(z.size() * 95 / 100) + ", max " + z.get(z.size() - 1) + ", sum " + z.stream().mapToLong(x -> x).sum() / 1e6 + " MB");
  }
  static String row(String n, List<String> alt, double la, double lo, String k) { return String.format(Locale.ROOT, "%s\t\t\t\t%s\t%.4f\t%.4f\t\t0\t%s", n.replaceAll("[\t\n|]", " "), String.join("|", alt).replaceAll("[\t\n]", " "), la, lo, k); }
}
