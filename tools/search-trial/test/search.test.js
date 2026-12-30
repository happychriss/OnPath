// The trial's search as a user's ways, on a small index written by the real builder (needs python3).
import { test, before } from "node:test";
import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { mkdtempSync, readFileSync, existsSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { parts, Reader, search, twice } from "../src/search.js";
import { onlyKind } from "../src/kinds.js";
import { landIn } from "../src/lands.js";
import { queryWords } from "../src/names.js";
import worker from "../src/index.js";
import { photon } from "../src/photon.js";
import { measure, report } from "../src/page.js";

const HERE = new URL("..", import.meta.url).pathname, NEAR = { lat: 51.17, lon: 6.93 };
let dir, log;
const store = {
  async get(key, o) {
    log.push(key);
    const f = join(dir, key);
    if (!existsSync(f)) return null;
    let b = readFileSync(f);
    if (o?.range) b = b.subarray(o.range.offset, o.range.offset + o.range.length);
    return { size: b.length, body: new Blob([b]).stream() };
  },
};
const ask = async (q, memory = new Map(), near = NEAR) => { log = []; const reader = new Reader(store, memory); return { rows: await search(q, near, reader), reader }; };

before(() => {
  dir = mkdtempSync(join(tmpdir(), "search-trial-"));
  execFileSync("python3", ["-c", `
import os, sys
sys.path.insert(0, ${JSON.stringify(HERE)})
import build_index
from build_index import write_names, words_of, build_peaks, build_shards, pack
build_index.HEAVY = 3 # "San" is a common word here
out = ${JSON.stringify(dir)}
os.makedirs(out + "/cells")
def item(name, lat, lon, imp, kind, area="", **more):
    return dict(name=name, words=words_of(name), lat=round(lat * 1e5), lon=round(lon * 1e5), imp=imp, kind=kind, area=area, **more)
write_names(out + "/towns.bin.gz", [
    item("Bozen / Bolzano", 46.498, 11.354, 50, "city", "IT"), item("Bozna", 45.0, 25.0, 25, "village", "RO"),
    item("Meran", 46.6715, 11.1595, 47, "town", "IT", cells=[543 << 10 | 361]), *(item("Posta", 40 + i, 25, 22, "village", "RO") for i in range(6)), item("Fountain Green", 39.6, -111.6, 24, "village", "US"), item("Green Mountain", 39.7, -111.7, 20, "village", "US"), item("Kneipe", 53.0, 8.0, 24, "village", "DE"), item("Hilden", 51.169, 6.934, 47, "town", "DE"), item("Haan", 51.19, 7.01, 45, "town", "DE"),
    item("Weitstadt", 50.0, 9.0, 45, "town", "DE", cells=[531 << 10 | 342]),
    item("Burg", 52.27, 11.85, 43, "town", "DE", cells=[531 << 10 | 342]),
    item("京都市 / Kyoto", 35.01, 135.77, 61, "city", "JP"),
    *(item("San " + n, 10 + i, -100, 40, "town", "MX") for i, n in enumerate(["José", "Pedro", "Marcos", "Francisco"])),
    *(item("Bergen " + n, 10 + i, -90, 40, "town", "MX") for i, n in enumerate(["Uno", "Dos", "Tres", "Seis"])), item("Bergen", 51.1, 6.9, 45, "town", "DE"),
    *(item("Neuhof", 40 + i, 20, 40, "town", "RO") for i in range(5)), item("Neuhof", 51.1, 6.9, 20, "village", "DE"),
    item("أربيل / Erbil", 36.19, 44.01, 59, "city", "IQ", cells=[531 << 10 | 342]), item("กรุงเทพมหานคร / Bangkok", 13.75, 100.5, 67, "city", "TH"),
    item("元朗區 Yuen Long District", 51.2, 6.8, 18, "area", "HK", cells=[531 << 10 | 342]),
    item("Bruno", 46.70, 12.09, 24, "village", "AT"), item("Seeau", 47.72, 9.18, 24, "village", "AT"), item("Capri", 40.55, 14.24, 38, "village", "IT"), item("Prego", 8.4, -80.6, 38, "town", "PA"), item("Hildenbach", 50.1, 12.0, 24, "village", "DE"), item("Hilen", 20.0, 80.0, 20, "village", "IN"), item("Ouray", 38.02, -107.67, 20, "village", "US"),
    item("Luxemburg / Luxembourg", 49.61, 6.13, 52, "city", "LU"), item("Suisse", 48.97, 6.58, 20, "village", "FR"),
    item("Wiltz", 49.97, 5.93, 11, "village", "LU")])
open(out + "/AT.tsv", "w").write("""hut\tw1\tOlperer Hütte\t\t47.0361\t11.6906\t2389\t2
peak\tn1\tRothorn\t\t46.70\t8.20\t2500\t0
peak\tn2\tRothorn\t\t47.20\t10.20\t2400\t0
peak\tn31\t鳳凰山 Lantau Peak\t\t22.249\t113.92\t934\t0
peak\tn32\t鳳凰山\tFenghuangshan\t23.40\t120.60\t1500\t0
isolated_dwelling\tw70\tTennbachalm\t\t47.40\t12.00\t\t0
hut\tw71\tTennbachalm\t\t47.40\t13.00\t1500\t2
locality\tn33\tPosta Romania\t\t45.0\t24.0\t\t0
peak\tn34\tSanto Antão\t\t41.0\t-8.0\t900\t0
island\tr61\tSanto Antão\t\t17.07\t-25.17\t40\t2
lake\tr62\tLac Violet\t\t45.98\t6.89\t0\t2
lift\tw63\tLac Violet\t\t46.02\t6.70\t0\t0
lake\tr64\tBraunsee - Lago Bruno\t\t46.69\t12.08\t3\t2
lift\tw65\tLago Bruno\t\t46.70\t12.09\t0\t0
island\tw74\tIsola Bella\t\t45.90\t8.53\t1\t2
peak\tn980\tIsola Bella\t\t37.00\t15.30\t1500\t2
peak\tn981\tIsola Bella\t\t37.50\t15.30\t1500\t2
peak\tn982\tIsola Bella\t\t38.00\t15.30\t1500\t2
peak\tn983\tIsola Bella\t\t38.50\t15.30\t1500\t2
peak\tn984\tIsola Bella\t\t39.00\t15.30\t1500\t2
peak\tn985\tIsola Bella\t\t39.50\t15.30\t1500\t2
peak\tn986\tIsola Bella\t\t40.00\t15.30\t1500\t2
peak\tn987\tIsola Bella\t\t40.50\t15.30\t1500\t2
peak\tn988\tIsola Bella\t\t41.00\t15.30\t1500\t2
peak\tn989\tIsola Bella\t\t41.50\t15.30\t1500\t2
peak\tn990\tIsola Bella\t\t42.00\t15.30\t1500\t2
ferry\tn76\tIsola Bella\t\t45.89\t8.52\t3\t2
lake\tr67\tLago Grande\t\t46.72\t12.10\t40\t2
lake\tr900\tLago Grande A\t\t46.70\t12.10\t40\t2
lake\tr901\tLago Grande B\t\t46.71\t12.11\t40\t2
lake\tr902\tLago Grande C\t\t46.72\t12.12\t40\t2
lake\tr903\tLago Grande D\t\t46.73\t12.13\t40\t2
lake\tr904\tLago Grande E\t\t46.74\t12.14\t40\t2
lake\tr905\tLago Grande F\t\t46.75\t12.15\t40\t2
lake\tr906\tLago Grande G\t\t46.76\t12.16\t40\t2
lake\tr907\tLago Grande H\t\t46.77\t12.17\t40\t2
lake\tr908\tLago Grande I\t\t46.78\t12.18\t40\t2
lake\tr909\tLago Grande J\t\t46.79\t12.19\t40\t2
island\tw75\tCapri\t\t40.548\t14.228\t7\t2
island\tw77\tIsola Verde\t\t5.0\t100.0\t1\t0
island\tw72\tSeeau\t\t47.70\t9.19\t1\t2
island\tw73\tCrusoe-Insel\t\t47.71\t9.20\t1\t2
lake\tr910\tLago di Gronda\tLake Gronda\t45.6\t10.7\t40\t2
lake\tr911\tLake Gronda\t\t41.6\t-73.0\t1\t1
lake\tr66\tOuray\t\t38.3\t-107.0\t3\t2
hill\tn67\tKuhnock\t\t47.10\t11.00\t1500\t0
hill\tn68\tKuhnock - Monte Vacca\t\t47.00\t11.10\t1900\t0
glacier\tw68\tRotkees - Vedretta Lilla\t\t47.00\t12.00\t\t1
glacier\tw69\tRotkees - Vedretta Lilla\t\t47.01\t12.01\t\t1
isolated_dwelling\tw20\tKohleralm\t\t47.75\t12.80\t\t0
locality\tw21\tKohleralm\t\t47.7502\t12.8004\t\t0
locality\tw22\tStiegel-Alm\t\t47.73\t12.21\t\t0
hamlet\tn4\tKleinweiler\t\t47.30\t10.30\t\t0
island\tr6\tKleinholm\t\t51.16\t6.93\t5\t1
island\tr6\tKleinholm\t\t51.16\t6.93\t5\t1
lake\tw5\tEibsee\t\t47.45\t10.98\t9\t2
peak\tn3\tCerro Gordo\t\t51.17\t6.94\t900\t0
""")
open(out + "/IT.places.tsv", "w").write("town\\tSiena\\t\\t43.32\\t11.33\\t53000\\ncity\\tBolzano - Bozen\\tBozen|Bolzano\\t46.5\\t11.35\\t100000\\ntown\\tLienz\\t\\t46.83\\t12.77\\t12000\\n")
from extract_osm import region
def outline(level, **more): return region({"boundary": "administrative", "admin_level": level, **more})
assert [outline("4"), outline("6", wikidata="Q1"), outline("6"), outline("8", wikidata="Q1"), region({"admin_level": "4"})] == ["region", "county", None, None, None]
open(out + "/IT.regions.tsv", "w").write("""country\tn81\tCabo Verde\tKap Verde\t16.0\t-24.0\t90\t2
region\tn82\tToscana\tToskana\t43.4\t11.1\t60\t2
region\tr82\tRegione - Toscana\tToskana\t43.5\t11.2\t60\t2
county\tr83\tSiena\tSI\t43.3\t11.3\t20\t2
county\tr84\tBolzano - Bozen\tAlto Adige - Südtirol\t46.7\t11.4\t40\t2
county\tr85\tBezirk Lienz\tOsttirol\t46.8\t12.7\t10\t2
county\tr86\tCornwall\t\t50.4\t-4.8\t40\t2
ridge\tw87\tNordkette\t\t47.3\t11.4\t\t1
""")
open(out + "/DE.stations.tsv", "w").write("train\\ts1\\tHaan Hauptbahnhof\\t\\t51.19\\t7.01\\t\\t0\\ntrain\\ts2\\tHilden Hauptbahnhof\\t\\t51.169\\t6.934\\t\\t0\\n")
open(out + "/DE.sights.tsv", "w").write("""castle\\tw7\\tSchloss Neuschwanstein\\tNeuschwanstein Castle\\t47.5576\\t10.7498\\t60\\t2
hotel\\tr8\\tRheinkempinski\\tHotel Rheinadlon\\t51.17\\t6.935\\t0\\t2
church\\tw9\\tSankt Unbekannt\\t\\t47.0\\t11.0\\t0\\t1
lift\\tn12\\tHirzer Seilbahn\\tFunivia Hirzer\\t46.7\\t11.2\\t0\\t0
viewpoint\\tn1\\tRothorn\\t\\t46.70\\t8.20\\t0\\t0
waterfall\\tn13\\tPartschinser Wasserfall\\t\\t46.69\\t11.05\\t3\\t1
attraction\\tw11\\tAeroporto di Bologna\\t\\t44.535\\t11.288\\t12\\t2
castle\\tw10\\tSchloss Gruiten\\t\\t51.191\\t7.011\\t3\\t1
""")
open(out + "/AT.sights.tsv", "w").write(open(out + "/DE.sights.tsv").read().splitlines()[0] + "\\n") # on the border: in both extracts
open(out + "/countries.tsv", "w").write("DE\\t4757000\\t1074000\\nAT\\t4749000\\t1072000\\n")
houses = "40\\t0\\t0\\n40a\\t10\\t10".encode()
far = "7\\t0\\t0".encode()
piece = "90\\t0\\t0\\n12~30~2\\t0\\t0\\t180\\t-90".encode()
road = "5號\\t30\\t0".encode()
write_names(out + "/cells/531-342.bin.gz", [
    item("Randweg", 51.1, 6.9, 5, "street", "Weitstadt"),
    item("Teichweg", 51.1, 6.95, 5, "street", "Burg"),
    item("Restaurant Olive", 51.16821, 6.93212, 10, "restaurant"),
    item("Prego Restaurant", 51.1, 6.9, 10, "restaurant", "أربيل"), item("Isola Verde", 51.168, 6.931, 10, "cafe", "Hilden"),
    item("中山路", 51.12, 6.91, 5, "street", "元朗區", houses=(len(houses) + len(far) + len(piece), len(road))),
    item("Schloss Gruiten", 51.191, 7.011, 27, "castle", "Haan"),
    item("Mittelstraße", 51.169, 6.933, 5, "street", "Hilden", houses=(0, len(houses))),
    item("Mittelstraße", 51.19, 7.01, 5, "street", "Haan", houses=(len(houses), len(far))),
    item("Mittelstraße", 51.172, 6.937, 5, "street", "Hilden", houses=(len(houses) + len(far), len(piece)))])
write_names(out + "/cells/543-361.bin.gz", [{**item(n, la, lo, 5, k, "Meran"), "words": build_index.peak_words(n)} for k, n, la, lo in [
    ("train", "Meran", 46.6735, 11.1500), ("train", "Marling", 46.6560, 11.1390), ("bus", "Meran, Posta", 46.6700, 11.1700), ("train", "Untermais", 46.6590, 11.1620),
    ("bus", "Rennweg", 46.6712, 11.1600), ("bus", "Bahnhof Marling", 46.6562, 11.1392), ("bus", "Haltestelle Vellau", 46.6880, 11.1200), ("bus", "Bahnhofstraße", 46.6720, 11.1510),
    ("lift", "Korblift Vellau", 46.6950, 11.1180), ("lift", "Sessellift Vellau", 46.6880, 11.1210), ("lift", "Hirzer", 46.7000, 11.2000),
    ("restaurant", "Gasthof Sessellift", 46.6890, 11.1220), ("restaurant", "Pizzeria Francesco", 46.6800, 11.1700), ("restaurant", "Pizzeria Mamma", 46.6720, 11.1580), ("restaurant", "Zum Francesco", 46.6716, 11.1596),
    ("restaurant", "Forsterbräu", 46.6718, 11.1605), ("hut", "Meranerhütte", 46.6990, 11.2100), ("bus", "Rennweg", 46.6728, 11.1605), ("restaurant", "Olive Garten", 46.7400, 11.2400), ("restaurant", "Olive Garten Meran", 46.6714, 11.1590), ("cafe", "Café Alma", 46.6905, 11.1555), ("hamlet", "Dorf Tirol", 46.6900, 11.1550), ("hut", "Dreizinnenhütte", 46.6900, 11.2300), ("lift", "Seilbahn Latemar", 46.6100, 11.0800), ("hamlet", "Karersee", 46.6110, 11.0800), ("hut", "Leiteralm", 46.6980, 11.1150), ("bivouac", "Glocknerbiwak", 46.6990, 11.1100), ("street", "Bahnhofstraße", 46.6725, 11.1520),
    ("castle", "Schloss Tirol", 46.6930, 11.1440), ("castle", "Landesfürstliche Burg", 46.6722, 11.1610)]])
open(out + "/cells/543-361.houses", "wb").close()
open(out + "/cells/531-342.houses", "wb").write(houses + far + piece + road)
os.makedirs(out + "/parts/DE") # an area through the builder: the stop without a name, the hut from the other list
open(out + "/parts/DE/531-341.tsv", "w").write("bus\\t\\t\\tHaan\\t5\\t5150000\\t690000\\t\\nbus\\tRathaus\\t\\tHaan\\t5\\t5151000\\t690000\\t\\n")
open(out + "/parts/DE/540-341.tsv", "w").write("street\\tGoetheweg\\t\\tHaan\\t5\\t5151000\\t1000000\\t\\nbus\\tGoetheweg\\t\\tHaan\\t5\\t5151000\\t1000000\\t\\nbus\\tJuliette Dodu\\t\\tHaan\\t5\\t5151200\\t1000000\\t\\nrestaurant\\tTurnerova chata\\t\\tHaan\\t5\\t5151210\\t1000010\\t\\nbus\\tJuliette Dodu\\t\\tHaan\\t5\\t5151210\\t1000010\\t\\n")
os.makedirs(out + "/parts/IT")
open(out + "/parts/IT/544-370.tsv", "w").write("attraction\\tAeroporto di Bologna\\t\\tBologna\\t18\\t4453500\\t1128800\\t\\nattraction\\tFontana del Porto\\t\\tBologna\\t18\\t4453400\\t1128700\\t\\n")
open(out + "/DE.tsv", "w").write("hut\\tn77\\tWaldhütte\\t\\t51.52\\t6.9\\t\\t0\\n")
open(out + "/CH.tsv", "w").write("country\\tn181\\tSchweiz/Suisse/Svizzera\\tSwitzerland\\t46.80\\t8.23\\t200\\t2\\nridge\\tw182\\tItalia - Schweiz / Suisse / Svizzera\\t\\t46.35\\t9.80\\t0\\t0\\n")
open(out + "/LU.tsv", "w").write("country\\tn183\\tLëtzebuerg\\tLuxemburg|Luxembourg\\t49.82\\t6.13\\t200\\t2\\nregion\\tr184\\tWiltz\\t\\t49.95\\t5.90\\t0\\t0\\nregion\\tr185\\tWiltz\\t\\t50.20\\t7.70\\t0\\t0\\nregion\\tr186\\tWiltz\\t\\t49.10\\t7.10\\t0\\t0\\n")
import shutil
shutil.move(out + "/cells", out + "/kept")
build_index.pack = lambda out: None
build_index.build_cells(out, out + "/parts", [out + "/DE.tsv"])
build_peaks(out, [out + "/AT.sights.tsv", out + "/AT.tsv", out + "/CH.tsv", out + "/LU.tsv", out + "/IT.regions.tsv", out + "/DE.stations.tsv", out + "/DE.sights.tsv"])
for f in os.listdir(out + "/kept"): shutil.move(out + "/kept/" + f, out + "/cells/" + f)
pack(out)
build_shards(out)
`]);
});

test("a restaurant with its town is found in every way to say it, also with typing mistakes", async () => {
  for (const q of ["Restaurant Olive in Hilden", "Olive Hilden", "Hilden Olive", "Olvie Hildn", "Restaurnat Olive Hilden"]) assert.equal((await ask(q)).rows[0]?.name, "Restaurant Olive", q);
});

test("a restaurant whose town nobody knows is found near the person, not exact; not one far from a known city", async () => {
  const show = async (q, near) => (await ask(q, new Map(), near)).rows.map((r) => [r.name, r.exact]);
  assert.deepEqual(await show("Restaurant Olive, Kleinholm", { lat: 51.4, lon: 7.2 }), [["Restaurant Olive", true]]); // an island stands for a town
  assert.deepEqual(await show("Restaurant Olive, Quxland"), [["Restaurant Olive", false]]);
  assert.deepEqual(await show("Olive, Bangkok"), [["กรุงเทพมหานคร / Bangkok", false]]);
});

test("an address: the house where the data has it, else the street in the right town – never the house of another town", async () => {
  const house = (await ask("Mittelstr. 40, 40721 Hilden")).rows[0];
  assert.deepEqual([house.name, house.area, house.lat], ["Mittelstraße 40", "Hilden", 51.169]);
  const piece = (await ask("Mittelstraße 90 Hilden")).rows;
  assert.deepEqual([piece[0].name, piece[0].lat], ["Mittelstraße 90", 51.172], "the street is in the data in two pieces");
  assert.equal(piece.filter((r) => r.area === "Hilden").length, 1);
  const street = (await ask("Mittelstraße 7 Hilden")).rows[0];
  assert.deepEqual([street.name, street.area], ["Mittelstraße", "Hilden"]);
});

test("a street at the far edge of a large town is found, also with a word nobody knows; without the street the town is shown", async () => {
  const far = { lat: 48, lon: 11 };
  for (const q of ["Randweg 3, Weitstadt", "Randweg Weitstadt K", "Randweg 3, Weitstadt Kreisfrei"]) assert.equal((await ask(q, new Map(), far)).rows[0]?.name, "Randweg", q);
  assert.deepEqual((await ask("Teichweg 3, Burg", new Map(), far)).rows.map((r) => [r.name, r.area])[0], ["Teichweg", "Burg"], "Burg is a town here, not a castle");
  assert.deepEqual((await ask("Qqqstraße 3, Weitstadt", new Map(), far)).rows.map((r) => r.name), ["Weitstadt"]);
});

test("a station is the one of the town in the query, also with a mistake in the word station", async () => {
  for (const q of ["Hauptbahnhof Hilden", "Hilden Hbf", "Hautpbahnhof Hilden"]) assert.deepEqual((await ask(q, new Map(), { lat: 51.19, lon: 7.02 })).rows.filter((r) => r.kind === "train").map((r) => r.name), ["Hilden Hauptbahnhof"], q);
});

test("the country beside a name is understood, as people write it", async () => {
  const land = (q) => { const l = landIn(q); return l && [l.codes[0], l.rest]; };
  assert.deepEqual(["Santo Antao kap verden", "Schweiz, Bern", "Kapverden", "Bern", "Rue 5, Fribourg, Schweiz", "Granada Nicaragua", "Réunion Frankreich"].map(land), [["CV", "Santo Antao"], ["CH", "Bern"], null, null, ["CH", "Rue 5 Fribourg"], ["NI", "Granada"], ["FR", "Réunion"]]);
  assert.ok(landIn("Réunion Frankreich").codes.includes("RE"));
  for (const q of ["Santo Antao Österreich", "Santo Antão, Austria"]) assert.deepEqual((await ask(q)).rows.map((r) => r.kind), ["island", "peak"], q);
  assert.ok(!(await ask("Santo Antao Kapverden")).rows.some((r) => r.exact), "not the one of another country");
  for (const [q, area] of [["Bergen Deutschland", "DE"], ["Neuhof Rumänien", "RO"], ["Neuhof, Germany", "DE"]]) for (const near of [NEAR, { lat: 42, lon: 20 }]) {
    const { rows } = await ask(q, new Map(), near);
    assert.ok(rows[0].exact && rows.every((r) => r.area === area), `${q}: ${rows.map((r) => r.name + r.area)}`);
  }
  assert.deepEqual([(await ask("Rothorn Österreich", new Map(), { lat: 47.1, lon: 10.1 })).rows[0].lat], [47.2], "a peak");
  assert.deepEqual((await ask("Posta Romania")).rows.map((r) => r.name).filter((n, k, all) => all.indexOf(n) === k), ["Posta", "Posta Romania"], "the town before what is called like both");
  // countries and regions themselves; a province only by a name that is not its town's
  for (const [q, name, kind] of [["Kap Verden", "Cabo Verde", "country"], ["Kapverden", "Cabo Verde", "country"], ["Toskana", "Toscana", "region"], ["Südtirol", "Alto Adige / Südtirol", "region"], ["Osttirol", "Osttirol", "region"], ["Cornwall", "Cornwall", "region"], ["Nordkette", "Nordkette", "ridge"]]) {
    assert.deepEqual((await ask(q)).rows.map((r) => [r.name, r.kind]).slice(0, 1), [[name, kind]], q);
  }
  assert.equal((await ask("Toscana")).rows.filter((r) => r.kind === "region").length, 1, "its point and its outline are one");
  assert.ok(!(await ask("Siena")).rows.some((r) => r.kind === "region"), "called like its town");
  // alone it is the country itself, in any language, before a town of that name
  for (const q of ["Schweiz", "Suisse", "Switzerland"]) assert.equal((await ask(q)).rows[0].kind, "country", q);
  for (const near of [NEAR, { lat: 49.61, lon: 6.13 }]) assert.deepEqual((await ask("Luxemburg", new Map(), near)).rows.slice(0, 2).map((r) => r.kind), ["country", "place"]);
  assert.deepEqual((await ask("Wiltz")).rows.map((r) => r.kind).slice(0, 2), ["place", "region"], "the town before the region that is called after it");
});

test("the landing stage is a word for the ferry, as the app says it", () => {
  for (const q of ["Fähranleger", "Faehranleger", "Anlegestelle", "ferry terminal", "imbarcadero"]) assert.ok(onlyKind(queryWords(q))?.main.has("ferry"), q);
});

test("a stop is found from far away by its name, not one that is only called like its street", async () => {
  const far = { lat: 48, lon: 11 };
  for (const q of ["Juliette Dodu", "Haltestelle Juliette Dodu"]) assert.deepEqual((await ask(q, new Map(), far)).rows.map((r) => [r.name, r.kind, r.area]), [["Juliette Dodu", "bus", "DE"]], q);
  assert.equal((await ask("Turnerova chata", new Map(), far)).rows[0]?.name, "Turnerova chata", "a hut that is a restaurant on the map");
  assert.ok(!(await ask("Goetheweg", new Map(), far)).rows.some((r) => r.kind === "bus"));
});

test("exact rows stand alone, but a far more important town stays beside names that only begin like the query", async () => {
  assert.deepEqual((await ask("Bozn")).rows.map((r) => r.name), ["Bozen / Bolzano", "Bozna"]);
  assert.deepEqual((await ask("Haan")).rows.map((r) => r.name), ["Haan", "Haan Hauptbahnhof"]);
  assert.equal((await ask("Hildn")).rows[0].name, "Hilden");
});

test("a hut or peak is found without a town, written together, apart or with a mistake; of equal names the near one comes first", async () => {
  for (const q of ["Olpererhütte", "Olperer Hütte", "Olperehütte"]) assert.equal((await ask(q)).rows[0]?.name, "Olperer Hütte", q);
  for (const [q, name] of [["Kohleralpe", "Kohleralm"], ["Kohler Alm", "Kohleralm"], ["Stiegel Alpe", "Stiegel-Alm"], ["Stiegelalm", "Stiegel-Alm"]]) {
    assert.deepEqual((await ask(q, new Map(), { lat: 47.7, lon: 12.5 })).rows.map((r) => r.name), [name], `${q}: an alp is an Alm or an Alpe, and there once`);
  }
  const rothorn = async (lat, lon) => (await ask("Rothorn", new Map(), { lat, lon })).rows[0].lat;
  assert.equal((await ask("Rothorn", new Map(), { lat: 46.8, lon: 8.3 })).rows[0].kind, "peak", "also a viewpoint");
  assert.deepEqual([await rothorn(46.8, 8.3), await rothorn(47.1, 10.1)], [46.7, 47.2]);
  assert.equal((await ask("鳳凰山", new Map(), { lat: 22.4, lon: 114.1 })).rows[0].name, "鳳凰山 Lantau Peak", "one half of the name is the question to the letter");
  assert.deepEqual((await ask("Cerro Hilden")).rows.map((r) => r.name), ["Hilden"], "a common word and a town are no peak");
  const first = async (near) => (await ask("Tennbachalm", new Map(), near)).rows[0].kind;
  assert.deepEqual([await first({ lat: 47.35, lon: 12.0 }), await first({ lat: 47.35, lon: 13.0 }), await first(NEAR)], ["isolated_dwelling", "hut", "hut"], "an alp near by before the hut of its name far away; from home the known one leads");
});

test("the whole world: by the local name and the one in Latin letters, beside a common word; a small place far away without a mistake, near by with one", async () => {
  for (const q of ["京都", "京都市", "Kyoto", "Kyotto"]) assert.equal((await ask(q)).rows[0]?.name, "京都市 / Kyoto", q);
  for (const q of ["San Francisco", "San Fran", "San Francsico"]) {
    const memory = new Map();
    assert.deepEqual((await ask(q, memory)).rows.map((r) => r.name), ["San Francisco"], q);
    assert.ok(memory.has("pieces") && !memory.has("pieces asan"), "the many places called San are not read");
  }
  assert.equal((await ask("Randweg, Bergen", new Map(), { lat: 40, lon: 0 })).rows[0]?.name, "Randweg", "a town with a common name behind the comma");
  assert.equal((await ask("Randweg, Neuhof", new Map(), { lat: 40, lon: 0 })).rows[0]?.name, "Randweg", "the sixth town of that name has it");
  assert.equal((await ask("San")).rows.length, 6);
  assert.equal((await ask("Ouray")).rows[0]?.name, "Ouray");
  assert.deepEqual((await ask("Hilen")).rows.slice(0, 2).map((r) => r.name), ["Hilen", "Hilden"], "a village on another continent does not hide the town that was meant");
  assert.equal((await ask("Ourray", new Map(), { lat: 37, lon: -108 })).rows[0]?.name, "Ouray");
});

test("other scripts: a town and a restaurant in it, also with a mistake; Arabic without the article, Thai from its beginning on", async () => {
  for (const q of ["أربيل", "اربيل", "اربييل", "Erbil"]) assert.equal((await ask(q)).rows[0]?.name, "أربيل / Erbil", q);
  for (const q of ["Prego Restaurant, أربيل", "Prego, الأربيل"]) assert.equal((await ask(q)).rows[0]?.name, "Prego Restaurant", q);
  assert.equal((await ask("กรุงเทพ")).rows[0]?.name, "กรุงเทพมหานคร / Bangkok");
});

test("house numbers of other countries: between two known ones, in wide digits, before the word for number, in a district", async () => {
  const [between] = (await ask("Mittelstr. 18, Hilden")).rows;
  assert.deepEqual([between.name, between.lat.toFixed(4), between.lon.toFixed(4)], ["Mittelstraße 18", "51.1726", "6.9367"]);
  assert.equal((await ask("Mittelstr. 19, Hilden")).rows[0].name, "Mittelstraße", "the odd numbers are not known");
  for (const q of ["中山路 ５號, 元朗區", "中山路5号, 元朗區", "中山路12巷5號 YUEN LONG DISTRICT"]) assert.equal((await ask(q)).rows[0]?.number, "5號", q);
});

test("of several numbers one is the house, the others are the street's", () => {
  for (const [text, number, named] of [["10458 147 ST NW, EDMONTON", "10458", "147 st nw edmonton"], ["12210 16e Avenue, Montréal", "12210", "16e avenue montreal"], ["Straße des 17. Juni 135, Berlin", "135", "strasse des 17 juni berlin"],
    ["25 de Mayo 31, Pirarajá", "31", "25 de mayo piraraja"], ["Bulevar 26 de Marzo 3471, Montevideo", "3471", "bulevar 26 de marzo montevideo"], ["Ang Mo Kio Avenue 1 303, Singapore", "303", "ang mo kio avenue 1 singapore"],
    ["Mittelstr. 40, 40721 Hilden", "40", "mittelstrasse hilden"], ["Mittelstr. 12-14, Hilden", "12", "mittelstrasse hilden"], ["Mittelstr. 5 a, Hilden", "5a", "mittelstrasse hilden"], ["Mittelstr. 5 40721, Hilden", "5", "mittelstrasse hilden"], ["12 Rue des Clefs, 68000 Colmar", "12", "rue des clefs colmar"]]) {
    const p = parts(text);
    assert.deepEqual([p.number, p.named.join(" ")], [number, named], text);
  }
});

test("a hamlet and a lake are found by name from far away", async () => {
  assert.deepEqual((await ask("Kleinweiler")).rows.map((r) => [r.name, r.kind]), [["Kleinweiler", "hamlet"]]);
  assert.equal((await ask("Eibsee")).rows[0].kind, "lake");
  for (const q of ["Lac Violet", "Lago Bruno"]) assert.deepEqual((await ask(q)).rows.slice(0, 2).map((r) => r.kind), ["lake", "lift"], `${q}: the lake before the lift of its name, also by one of its two names`);
  assert.equal((await ask("Ouray")).rows[0].kind, "place", "never before the town");
  assert.equal((await ask("Kuhnock", new Map(), { lat: 47.0, lon: 11.05 })).rows[0].name, "Kuhnock", "the whole name before one of two");
  assert.equal((await ask("Vedretta Lilla")).rows.length, 1, "the pieces of one glacier are one row");
});

test("a well-known sight is found from far away, also by another name or with a mistake; a hotel by its everyday name with its town", async () => {
  for (const q of ["Attraktion Neuschwanstein", "Sehenswürdigkeit Neuschwanstein", "Attraction Neuschwanstein"]) assert.equal((await ask(q)).rows[0].name, "Schloss Neuschwanstein", q);
  assert.equal((await ask("Rothorn Peak")).rows[0]?.kind, "peak", "the map says only Rothorn");
  assert.deepEqual((await ask("Gipfel Rothorn")).rows.map((r) => r.kind), ["peak", "peak"]);
  for (const q of ["Schloss Neuschwanstein", "Neuschwanstein", "Neuschwanstein Castle", "Château Neuschwanstein", "Schloss Neuschwanstien"]) assert.equal((await ask(q)).rows[0]?.name, "Schloss Neuschwanstein", q);
  assert.equal((await ask("Schloss Neuschwanstein")).rows[0].area, "DE", "the side of the border");
  assert.equal((await ask("Hotel Rheinadlon Hilden")).rows[0]?.name, "Rheinkempinski");
  assert.equal((await ask("Flughafen Bologna")).rows[0]?.kind, "airport");
  for (const q of ["Flughafen", "Airport", "Lufthavn"]) assert.deepEqual((await ask(q, new Map(), { lat: 44.49, lon: 11.34 })).rows.map((r) => [r.name, r.kind]), [["Aeroporto di Bologna", "airport"]], `${q}: the next one, whatever its name says for it`);
  assert.deepEqual((await ask("Sankt Unbekannt")).rows, [], "a church that hardly anybody knows is only found in its own area");
});

test("a sight that stands in the list and in its area is one row, with its town", async () => {
  assert.deepEqual((await ask("Schloss Gruiten")).rows.filter((r) => r.kind === "castle").map((r) => [r.name, r.area]), [["Schloss Gruiten", "Haan"]]);
});

test("a lift and a waterfall are found from far away, and the app gets to know what they are", async () => {
  const first = async (q) => photon((await ask(q)).rows, "de", 10, NEAR).features[0].properties;
  for (const [q, name, key] of [["Hirzer Seilbahn", "Hirzer Seilbahn", "aerialway"], ["Seilbahn Hirzer", "Hirzer Seilbahn", "aerialway"], ["Partschinser Wasserfal", "Partschinser Wasserfall", "waterway"]]) {
    const row = await first(q);
    assert.deepEqual([row.name, row.osm_key], [name, key], q);
  }
});

test("only the word for a kind means the next one, also without a name; with a name nothing without one appears", async () => {
  const names = async (q, near) => photon((await ask(q, new Map(), near)).rows, "de", 10, NEAR).features.map((f) => f.properties.name);
  assert.deepEqual(await names("Bushaltestelle", { lat: 51.49, lon: 6.9 }), ["Bushaltestelle", "Rathaus"]);
  assert.deepEqual(await names("Bushaltestelle"), ["Bushaltestelle", "Rathaus"], "none in the own area: the ones around");
  assert.deepEqual(await names("Hütte", { lat: 51.49, lon: 6.9 }), ["Waldhütte"]);
  assert.deepEqual(await names("Restaurant"), ["Restaurant Olive", "Prego Restaurant"]);
  assert.ok(!(await names("Rathaus Haan", { lat: 51.49, lon: 6.9 })).includes("Bushaltestelle"));
});

test("a word for a kind says what is looked for, the other words what it is called, in any order and with a typing mistake", async () => {
  const MERAN = { lat: 46.6715, lon: 11.1595 }, rows = async (q) => (await ask(q, new Map(), MERAN)).rows, first = async (q) => { const [r] = await rows(q); return r && `${r.kind} ${r.name}`; };
  for (const [q, want] of [
    ["Bahnhof", "train Meran"], ["Banhof", "train Meran"], ["Bahnhof Marling", "train Marling"], ["Marling Bahnhof", "train Marling"], ["Banhof Marling", "train Marling"], ["Marling S", "train Marling"], ["Marling S-Bahn", "train Marling"], ["S-Bahn", "train Meran"],
    ["Korblift Vellau", "lift Korblift Vellau"], ["Sessellift Vellau", "lift Sessellift Vellau"], ["Vellau Sessellift", "lift Sessellift Vellau"], ["Sesellift Vellau", "lift Sessellift Vellau"],
    ["Sessellift", "lift Sessellift Vellau"], ["Sesellift", "lift Sessellift Vellau"], ["Gasthof Sessellift", "restaurant Gasthof Sessellift"],
    ["Meraner Hütte", "hut Meranerhütte"], ["Meraner Huette", "hut Meranerhütte"], ["Meraner Hüte", "hut Meranerhütte"], ["Hüte", "hut Leiteralm"], ["Glockner Biwk", "bivouac Glocknerbiwak"], ["Alm", "hut Leiteralm"], ["Drei Zinnen Hütte", "hut Dreizinnenhütte"], ["Karerseeseilbahn", "lift Seilbahn Latemar"], ["Glockner-Biwak", "bivouac Glocknerbiwak"], ["Biwak Glockner", "bivouac Glocknerbiwak"], ["Schloss Tirol", "castle Schloss Tirol"], ["Schloss", "castle Landesfürstliche Burg"],
    ["Bushaltestelle", "bus Rennweg"], ["Bushaltestele", "bus Rennweg"], ["Haltestelle Vellau", "bus Haltestelle Vellau"],
    ["Pizzeria", "restaurant Pizzeria Mamma"], ["Pizzeria Francesco", "restaurant Pizzeria Francesco"], ["Francesco Pizzeria", "restaurant Pizzeria Francesco"], ["Pizeria Francesco", "restaurant Pizzeria Francesco"], ["Sessellift Velau", "lift Sessellift Vellau"], ["Meranner Hütte", "hut Meranerhütte"], ["Francesko Pizzeria", "restaurant Pizzeria Francesco"]]) assert.equal(await first(q), want, q);
  assert.deepEqual((await rows("Café Tirol Dorf")).map((r) => r.name).slice(0, 1), ["Café Alma"], "none is called so: the ones in the village");
  assert.deepEqual((await ask("Green Mountain", new Map(), { lat: 39.6, lon: -111.6 })).rows.map((r) => r.name), ["Green Mountain"], "a mountain is no mistyped fountain");
  assert.deepEqual((await rows("Kneipe")).map((r) => r.name), [], "none near by: no village of that name far away");
  assert.deepEqual((await rows("Kaffee und Kuchen")).map((r) => r.name).slice(0, 1), ["Café Alma"]);
  assert.equal((await rows("Olive Garten"))[0].name, "Olive Garten Meran", "the near one, not the one that is called just so");
  assert.equal((await rows("Rennweg")).length, 1, "both sides of the road are one stop");
  assert.equal((await ask("Meran, Posta")).rows[0].name, "Meran, Posta", "a stop as Switzerland writes it, from far away");
  for (const q of ["Seilbahn Vellau", "Gondel Vellau", "Korblift Vellau", "Sessellift Vellau"]) assert.deepEqual((await rows(q)).slice(0, 2).map((r) => r.kind), ["lift", "lift"], q);
  assert.deepEqual((await rows("Bahnhof")).slice(0, 3).map((r) => r.kind), ["train", "train", "train"]);
  assert.deepEqual((await rows("Gasthof Sessellift")).map((r) => r.name), ["Gasthof Sessellift"]);
  assert.ok((await rows("Bahnhofstraße")).every((r) => r.kind !== "train"));
  // words that are a part of names as well: the kind, unless something is called as typed
  for (const [q, want] of [["Insel Kleinholm", "island Kleinholm"], ["Kleinholm island", "island Kleinholm"], ["Insel Santo Antao", "island Santo Antão"], ["Insle Santo Antao", "island Santo Antão"], ["Santo Antao Inssel", "island Santo Antão"], ["Insle Santo Antao Österreich", "island Santo Antão"], ["Gletcher Rotkees", "glacier Rotkees - Vedretta Lilla"], ["Moutain Kuhnock", "hill Kuhnock"], ["Isola di Santo Antao", "island Santo Antão"], ["Berg Santo Antao", "peak Santo Antão"], ["Insel Santo Antao Österreich", "island Santo Antão"],
    ["Berg Kuhnock", "hill Kuhnock"], ["See Ouray", "lake Ouray"], ["Gletscher Rotkees", "glacier Rotkees - Vedretta Lilla"], ["Lago Bruno", "lake Braunsee - Lago Bruno"], ["Lake Gronda", "lake Lago di Gronda"], ["See Bruno", "lake Braunsee - Lago Bruno"], ["Isola Bella", "island Isola Bella"], ["Insel Seeau", "island Seeau"], ["Lac Violet", "lake Lac Violet"], ["Monte Vacca", "hill Kuhnock - Monte Vacca"], ["Green Mountain", "place Green Mountain"]]) {
    const [r] = (await ask(q)).rows;
    assert.equal(r && `${r.kind} ${r.name}`, want, q);
  }
  assert.equal((await ask("Isola Bella", new Map(), { lat: 45.88, lon: 8.51 })).rows[0].kind, "island", "also at its landing stage");
  assert.deepEqual((await ask("Capri")).rows.slice(0, 2).map((r) => r.kind), ["island", "place"], "the island before the village on it");
  // a small place on another continent comes behind what is near, unless the question says that an island is meant
  assert.equal((await ask("Prego")).rows[0].name, "Prego Restaurant");
  assert.equal((await ask("Isola Verde")).rows[0].kind, "cafe");
  assert.equal((await ask("Insel Isola Verde")).rows[0]?.kind, "island");
});

test("a slow or failed read from the storage is started once more, a missing file is not an error", async () => {
  let n = 0;
  const hangs = (first) => () => (n++ ? Promise.resolve("data") : first());
  assert.equal(await twice(hangs(() => new Promise(() => {})), undefined, 5), "data");
  n = 0;
  assert.equal(await twice(hangs(() => Promise.reject(new Error("gone"))), undefined, 5), "data");
  assert.equal(await twice(() => Promise.resolve(null), undefined, 5), null);
  await assert.rejects(twice(() => Promise.reject(new Error("gone")), () => false, 5), /gone/);
});

test("the worker reads the index of its own version", async () => {
  log = [];
  await worker.fetch(new Request("https://trial.test/search?q=Hilden&cold"), { INDEX: store, INDEX_DIR: "77/" });
  assert.ok(log.length && log.every((k) => k.startsWith("77/")));
});

test("after a start one step for the words, one for a mistake in them, the areas and the house numbers; nothing is read twice, nor for a name nobody has more than the limit", async () => {
  const memory = new Map();
  const cold = (await ask("Mittelstraße 40 Hilden", memory, { lat: 46.5, lon: 11.3 })).reader; // asked from far away
  assert.deepEqual(cold.steps.map((s) => s.name), ["lists", "words", "areas", "house numbers"]);
  assert.deepEqual((await ask("Mittelstraße 40 Hilden", memory)).reader.steps.map((s) => s.name), ["house numbers"]);
  assert.deepEqual((await ask("Hliden")).rows[0].name, "Hilden");
  for (const q of ["Xilden", "ilden", "Ihlden", "Hhilden", "Hulden", "Hlden"]) assert.equal((await ask(q)).rows[0]?.name, "Hilden", q);
  // a name nobody knows in a town that is known: no look for mistakes in the first letters, and a limit to what is read
  const { rows, reader } = await ask("Qqqabel Xilden Wwwort, Hilden", new Map(), { lat: 46.5, lon: 11.3 });
  assert.equal(rows[0]?.name, "Hilden");
  assert.ok(!reader.steps.some((s) => s.name === "mistakes") && reader.reads <= 40, JSON.stringify(reader.steps));
  assert.equal((await ask("Restaurnat Olvie, Hilden")).rows[0]?.name, "Restaurant Olive", "a mistake in the name is found in the area");
  assert.equal((await ask("Olive, Hlden")).rows[0]?.name, "Restaurant Olive", "one in the town in the index");
});

test("the worker answers rows and its waits, and keeps the query out of the log when the index is missing", async (t) => {
  log = [];
  const get = (path, INDEX) => worker.fetch(new Request("https://trial.test" + path), { INDEX });
  const ok = await (await get("/search?q=Olive%20Hilden&cold", store)).json();
  assert.equal(ok.rows[0].name, "Restaurant Olive");
  assert.ok(ok.trial.reads >= 2);
  const api = async (q, lang = "de") => (await (await get(`/api/?q=${encodeURIComponent(q)}&lat=51.18&lon=6.93&limit=10&lang=${lang}`, store)).json()).features;
  const [house] = await api("Mittelstr. 40, Hilden");
  assert.deepEqual(house, { type: "Feature", geometry: { type: "Point", coordinates: [6.933, 51.169] }, properties: { osm_key: "place", osm_value: "house", type: "house", exact: true, street: "Mittelstraße", housenumber: "40", city: "Hilden" } });
  // where the app may take this answer alone, by town (longitude, latitude)
  const around = async (lon, lat) => (await (await get(`/api/?q=Hilden&lat=${lat}&lon=${lon}`, store)).json()).coverage;
  const covers = async (lon, lat) => (await around(lon, lat)).some((r) => r.kinds.join() === "place,peak,address,poi" && r.boxes.some(([w, s, e, n]) => lon >= w && lon <= e && lat >= s && lat <= n));
  for (const [lat, lon] of [[51.17, 6.94], [36.01, -5.6], [28.1, -15.4], [37.6, 15.1], [34.9, 33.6], [64.1, -21.9], [38.5, -28.6], [71, 25.8]]) assert.ok(await covers(lon, lat), `${lat}, ${lon}`);
  for (const [lat, lon] of [[16.73, -22.94], [55.75, 37.6], [35.77, -5.8], [36.75, 3.06], [36.8, 10.18], [33.9, 35.5], [30, 31.2], [70.5, -22]]) assert.ok(!await covers(lon, lat), `${lat}, ${lon}`);
  assert.ok(JSON.stringify(await around(6.94, 51.17)).length < 1500 && (await around(-179.9, -38)).length); // only what lies around, also across the date line
  const town = async (lang) => (await api("Bolzano", lang))[0].properties;
  assert.deepEqual([(await town("de")).name, (await town("it")).name, (await town("de")).osm_value, (await town("de")).country], ["Bozen", "Bolzano", "city", "Italien"]);
  assert.equal((await api("Kyoto"))[0].properties.name, "京都市 / Kyoto");
  assert.deepEqual(await api("Xyzzyxyz"), []);
  const said = t.mock.method(console, "error", () => {});
  assert.equal((await get("/search?q=Geheim&cold", { get: async () => null })).status, 500);
  assert.ok(said.mock.calls.length === 1 && !said.mock.calls[0].arguments.join(" ").includes("Geheim"));
  assert.match(await (await get("/", store)).text(), /Suche messen[^]*ODbL/);
  const keys = [], limited = (success, ip = "1.2.3.4") => worker.fetch(new Request("https://trial.test/", { headers: { "cf-connecting-ip": ip } }), { INDEX: store, SALT: "s", RATE_EACH: { limit: async ({ key }) => ({ success: (keys.push(key), success) }) } });
  assert.match(await (await limited(true)).text(), /OnPath place search[^]*ODbL/);
  assert.equal((await limited(false)).status, 429);
  await limited(true, "1.2.3.5");
  assert.ok(keys[0] === keys[1] && keys[1] !== keys[2] && keys.every((k) => /^[0-9a-f]{32}$/.test(k)), "each device counted by itself, by a hash");
  writeFileSync(join(dir, "sources.txt"), "europe/germany\t2026-12-26T20:21:00Z\n");
  assert.match(await (await get("/sources", store)).text(), /^europe\/germany\t2026[^]*LINZ[^]*Esri/);
  assert.equal((await worker.fetch(new Request("https://trial.test/sources", { method: "HEAD" }), { INDEX: store })).status, 200, "asked by a monitor");
  assert.equal((await get("/ping", store)).status, 200);
  assert.equal((await get("/other", store)).status, 404);
});

test("the page's measurement splits network and storage, and counts failures instead of stopping", async () => {
  let n = 0;
  const ask = async (path) => {
    if (++n === 2) throw new Error("offline");
    if (path === "ping") return { ms: 40, body: {} };
    const cold = path.includes("cold");
    return { ms: cold ? 1200 : 100, body: { trial: { colo: "DUS", fresh: n === 1, steps: cold ? [{ ms: 600 }, { ms: 400 }] : [] } } };
  };
  const r = await measure(ask, async () => {}, () => {});
  assert.deepEqual([r.net, r.failed, r.count, r.fresh, r.place], [40, 1, 47, 1, "DUS"]);
  assert.deepEqual(r.cold, { half: 1200, most: 1200, storage: 1000, rest: 160 });
  assert.match(report(r), /Alles neu gelesen: Ziel verfehlt[^]*Orte schon im Speicher: Ziel erreicht/);
  assert.match(report(r), /Fehler: 1 \(1 × [^)]+\)$/);
});
