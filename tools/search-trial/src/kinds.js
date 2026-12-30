// Words for kinds: "Bahnhof", "Pizzeria", "Sessellift" say what is looked for, not what it is called. The app's list and rule (core
// QueryMeaning.kt, KindWords), and the words of more languages. Not here: words that are first of all a town ("Essen", "Zug") or a
// usual part of names ("Berg", "Weg"; "Pass" and the like only alone: ALONE).
import { oneMistake, queryWords, tokens } from "./names.js";

const plain = (s) => tokens(s).join(" ");
const words = new Map(); // word or two words → { main: kinds it means, named: kinds whose name must say it or that fit less, narrow }
const add = (list, main, named = "", narrow = 0) => {
  const written = list.replace(/[äöü]/g, (c) => ({ ä: "ae", ö: "oe", ü: "ue" })[c]); // "Huette"
  for (const w of new Set(`${list},${written}`.split(",").map(plain))) {
    const o = words.get(w);
    words.set(w, { main: new Set([...o?.main ?? [], ...main.split(" ")]), named: new Set([...o?.named ?? [], ...named.split(" ").filter(Boolean)]), narrow: narrow || o?.narrow || 0 });
  }
};
add("hauptbahnhof, hbf", "train", "", 0.15);
add("bahnhof, bahnhöfe, bhf, train station, railway station, stazione, stazione ferroviaria, treno, gare, station, estacion, estacao, gara, stanica, nadrazi, dworzec, stasjon, halt, zastavka, railway, jernbanestasjon, ferroviaria", "train");
add("tram, straßenbahn, tramway", "tram", "train");
add("öffis, öpnv, nahverkehr, public transport", "bus tram train");
add("postaja", "train bus");
add("seilbahn, seilbahnen, bergbahn, bergbahnen, gondel, gondelbahn, kabinenbahn, luftseilbahn, umlaufbahn, lift, lifte, skilift, funivia, cabinovia, telecabina, ovovia, funicolare, cable car, cableway, gondola, ropeway, aerialway, téléphérique, télécabine, žičnica, gondola lift, lanovka, lanová dráha, kabínková lanovka, kolej linowa, kolej krzesełkowa, wyciąg, teleférico, funiculaire, gondolbane", "lift");
add("sessellift, sesselbahn, korblift, seggiovia, chairlift, chair lift, télésiège, standseilbahn, funicular, sedežnica", "lift", "", 0.07);
add("bergstation, talstation, mittelstation", "lift", "", 0.15);
add("fähre, fähren, fähranleger, fähranlegestelle, schiffsanleger, schiffsanlegestelle, bootsanleger, anleger, anlegestelle, ferry, ferry terminal, ferry landing, traghetto, imbarcadero", "ferry");
add("bus, bushaltestelle, bushaltestellen, haltestelle, haltestellen, busbahnhof, bus stop, bus station, stop, fermata, autobus, arrêt, holdeplass, hållplats, przystanek", "bus tram");
add("hütte, hütten, berghütte, berghütten, alpenhütte, schutzhütte, schutzhaus, hut, huts, mountain hut, alpine hut, rifugio, rifugi, refuge, cabane, koča, chata, schronisko", "hut bivouac", "shelter restaurant guest_house hostel");
add("alm, almen, alpe, alp, alpage, malga, malghe, baita, jausenstation, almhütte", "hut", "restaurant guest_house cafe bar bivouac shelter isolated_dwelling locality farm hamlet", 0.15);
add("biwak, biwakschachtel, bivacco, bivacchi, bivouac, bivak", "bivouac", "hut shelter");
add("unterstand, unterstände, shelter, wetterschutz, riparo, abri", "shelter", "bivouac");
add("aussicht, aussichtspunkt, aussichtspunkte, viewpoint, view point, lookout, belvedere, panorama, point de vue, mirador, miradouro, vyhlídka, utsiktspunkt", "viewpoint", "peak restaurant attraction");
add("trinkwasser, trinkbrunnen, brunnen, wasserstelle, drinking water, water fountain, fountain, acqua potabile, fontana, fontanella, eau potable, fontaine", "water", "spring attraction");
add("quelle, quellen, spring, sorgente, source, fuente", "spring", "water");
add("wasserfall, wasserfälle, waterfall, waterfalls, cascata, cascate, cascade", "waterfall", "viewpoint attraction");
add("höhle, höhlen, cave, grotta, grotte, caverna, cueva", "cave", "attraction");
add("gipfel, peak, summit, sommet, vetta", "peak", "hill ridge"); // "Lenin Peak" is only "Lenin" on some maps
add("parkplatz, parkplätze, wanderparkplatz, parking, car park, parking lot, parcheggio, parcheggi", "parking");
add("restaurant, restaurants, ristorante, ristoranti, restaurante, restoran, restorant, مطعم, رستوران, מסעדת, מסעדה, ռեստորան, რესტორანი", "restaurant", "cafe bar fast_food hotel guest_house hut bakery");
add("einkehr, jause, essen gehen, was essen, etwas essen, place to eat", "restaurant cafe hut fast_food", "guest_house hotel bar");
add("gostilna, gostišče", "restaurant", "guest_house hotel cafe bar", 0.15);
add("gasthof, gasthaus, wirtshaus, berggasthof, berggasthaus, trattoria, osteria, auberge, buschenschank", "restaurant", "cafe bar fast_food hotel guest_house hut", 0.15);
add("pizzeria, pizza", "restaurant", "fast_food cafe bar", 0.15);
add("imbiss, fast food, snackbar", "fast_food", "restaurant cafe");
add("cafe, kaffee, kaffee kuchen, coffee, caffè, kafe, كافيه, مقهى, קפה", "cafe", "bar restaurant bakery fast_food");
add("eisdiele, eiscafe, gelateria, ice cream, konditorei", "cafe", "bakery fast_food", 0.15);
add("bar, pub, kneipe", "bar", "cafe restaurant");
add("biergarten, beer garden", "bar", "restaurant cafe hotel guest_house", 0.3);
add("bäckerei, bäcker, bakery, boulangerie, panaderia, padaria, panetteria, panificio", "bakery", "cafe");
add("camping, campingplatz, campingplätze, zeltplatz, campsite, camp site, campground, campeggio", "camping");
add("hotel, hotels, motel, albergo, alberghi, فندق, מלון", "hotel", "guest_house hostel");
add("unterkunft, unterkünfte, übernachtung, übernachten, lodging, accommodation, alloggio", "hotel guest_house hostel");
add("pension, gästehaus, ferienhof, bed and breakfast, guesthouse, guest house, garni, pensione, affittacamere", "guest_house", "hotel");
add("hostel, jugendherberge, herberge, ostello, youth hostel", "hostel", "hut");
// "Schloss Rambouillet" is "Château de Rambouillet" on the map, "Flughafen Bologna" is "Aeroporto di Bologna"
add("burg, schloss, castello, castel, château, castillo, castell, castelo, kasteel, zamek, hrad, slot, slott, palais, palast, palace, palazzo, palacio", "castle", "ruins museum hotel attraction", 0.07);
add("castle, burgen, schlösser, festung, fortezza", "castle", "ruins museum attraction");
add("ruine, burgruine, ruins, rovine, ruderi", "ruins", "castle attraction");
add("kirche, kirchen, church, chiesa, église, dom, duomo, kloster, kathedrale, basilika, abtei, cathedral, basilica, abbey, monastery, cathédrale, basilique, abbaye, cattedrale, abbazia, catedral, iglesia, monasterio, kerk, katedra, kosciol", "church", "museum attraction");
add("kapelle, chapel, cappella, chapelle", "church", "", 0.15);
add("wc, toilette, toiletten, toilet, toilets, klo, bagno, bagni, restroom", "toilets");
add("naturschutzgebiet, nsg, landschaftsschutzgebiet, naturpark, nationalpark, naturreservat, nasjonalpark, nature reserve, national park, natural park, réserve naturelle, parc naturel, parc national, riserva naturale, parco naturale, parco nazionale, reserva natural, parque natural, parque nacional, rezerwat", "park", "attraction lake valley hill locality"); // "Huntloser Moor" on the map
add("museum, museen, museo, musée, musee, muzeum", "museum", "attraction castle");
add("attraktion, attraction, sehenswürdigkeit, sehenswürdigkeiten, sight", "museum attraction castle church");
add("supermarkt, supermarket, supermercato, lebensmittel, alimentari, grocery", "shop");
add("fahrradladen, fahrradwerkstatt, radwerkstatt, radladen, bike shop", "bike_shop");
add("ladestation, charging station", "charging");
add("tourismusbüro, touristinfo, tourist information, tourismusverein", "info");
add("rastplatz, picknickplatz, picnic, area picnic", "picnic");
const AIRPORT = "flughafen, airport, aéroport, aeroporto, aeropuerto, lufthavn, flygplats, lotnisko, letiste, letisko"; // the app's list too (KindWords)
add(AIRPORT, "airport");

const ALONE = new Map(Object.entries({ peaks: "peak", berg: "peak", mountain: "peak", pass: "saddle", passo: "saddle", joch: "saddle", sattel: "saddle", saddle: "saddle", forcella: "saddle", scharte: "saddle", wasser: "water", water: "water",
  information: "info", info: "info", supermarkets: "shop" }).map(([w, k]) => [w, { main: new Set([k]), named: new Set(), narrow: 0 }]));

// a usual part of names as well ("Zell am See", "Monte Rosa", "Rhode Island"): such a word means the kind only when nothing is called as typed
const LANDSCAPE = new Map(Object.entries({
  island: "insel inseln eiland island isle islet isola isole ile iles isla islas ilha ilhas",
  lake: "see bergsee stausee weiher lake lago laghetto lac jezero",
  peak: "berg cima monte mont piz mountain mount montagna montagne pico",
  valley: "tal valley val valle vallee",
  glacier: "gletscher ferner glacier ghiacciaio vedretta glaciar",
}).flatMap(([kind, list]) => list.split(" ").map((w) => [w, { main: new Set([kind]), named: new Set(kind === "peak" ? ["hill", "ridge"] : []), narrow: 0 }])));

/** "Insel Helgoland", "Berg Brocken": the kind that a word beside the name says, and the question without that word; null when there is none or the question has
 *  another word for a kind. "Insel Isola Bella" has two such words, and each may belong to the name. */
export function landscapeOf(text, joins) {
  const asked = queryWords(text), kinds = kindsOf(asked, true), at = asked.flatMap((w, i) => (kinds[i] ? [i] : []));
  if (!at.length || kindsOf(asked).some(Boolean) || at.some((i) => kinds[i].main.isDisjointFrom(kinds[at[0]].main)) || asked.every((w, i) => kinds[i] || joins.has(w))) return null;
  const { main, named } = kinds[at[0]], said = (list) => list.join(" ");
  const without = at.map((i) => asked.filter((_, k) => k !== i)).flatMap((list) => { const from = list.findIndex((w) => !joins.has(w)); return [said(list), said(list.slice(from))]; });
  return { whole: said(asked), without: new Set(without), is: (kind) => main.has(kind) || named.has(kind) };
}

// real words one letter from such a word, never its typing mistake: the app's list (QueryMeaning.kt, REAL_WORDS), those of five letters and more
const REAL_WORDS = new Set("ponte ponti conte baden faden alpen sasso butte steil malta basta plage moste mente monde hotte halle stelle porte forte fonts rouge irland ville walle".split(" "));

/** "Insle Helgoland": the question with the word for an island, a lake … spelled right, and the kinds it means; null when there is none. As in the app one mistake
 *  from five letters on, only beside a name ([joins] are none) and without another word for a kind. */
export function landscapeSlip(asked, joins) {
  if (kindsOf(asked, true).some(Boolean)) return null;
  const right = asked.map((w) => (w.length < 5 || REAL_WORDS.has(w) ? undefined : [...LANDSCAPE.keys()].sort().find((k) => k.length > 4 && oneMistake(w, k))));
  if (right.filter(Boolean).length !== 1 || !asked.some((w, i) => !right[i] && !joins.has(w))) return null;
  const { main, named } = LANDSCAPE.get(right.find(Boolean));
  return { text: asked.map((w, i) => right[i] ?? w).join(" "), kinds: new Set([...main, ...named]) };
}

/** Every single word that names a kind. */
export const KIND_WORDS = [...words.keys()].filter((w) => !w.includes(" "));
/** Towns are called so as well. */
export const alsoTown = (w) => ["castle", "church"].some((k) => words.get(w)?.main.has(k) && !words.get(w).main.has("museum"));

/** For each word of a question the kind it names, also with its neighbour ("cable car"), or undefined. [landscape]: also "Insel", "Berg". */
export function kindsOf(asked, landscape = false) {
  const out = asked.map((w) => words.get(w) ?? (landscape ? LANDSCAPE.get(w) : undefined));
  asked.forEach((w, i) => { const two = words.get(`${w} ${asked[i + 1]}`); if (two) out[i] = out[i + 1] = two; });
  return out;
}

/** The whole question is words for one kind: the next one is meant. null: it is not. */
export function onlyKind(asked) {
  const all = kindsOf(asked).map((k, i) => k ?? (asked.length === 1 ? ALONE.get(asked[i]) : undefined));
  if (!all.length || !all.every(Boolean)) return null;
  const main = all.map((k) => k.main).reduce((a, b) => a.intersection(b));
  return main.size ? { main, named: all.map((k) => k.named).reduce((a, b) => a.intersection(b)), narrow: Math.max(...all.map((k) => k.narrow)) } : null;
}

/** Does [name] say [w], by itself or at the end of a word ("Sauerlandhütte")? */
export const says = (name, w) => tokens(name).some((t) => t === w || w.length > 2 && w !== "burg" && t.endsWith(w) || w === "hauptbahnhof" && t === "hbf");

const AIRPORTS = AIRPORT.split(",").map(plain);
/** The files of the areas have an airport among the attractions: its name tells, in whatever language. */
export const sortOf = (kind, name) => (kind === "attraction" && AIRPORTS.some((w) => says(name(), w)) ? "airport" : kind);
