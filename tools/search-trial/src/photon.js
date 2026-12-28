import { COVERAGE } from "./coverage.js";

// The rows in the form of Photon's answer (GeoJSON), which the app already reads; "exact" is ours: false = only similar.
const TAGS = {
  street: ["highway", "residential"], address: ["place", "house"], peak: ["natural", "peak"], hut: ["tourism", "alpine_hut"], bivouac: ["tourism", "wilderness_hut"], train: ["railway", "station"],
  restaurant: ["amenity", "restaurant"], cafe: ["amenity", "cafe"], bar: ["amenity", "bar"], fast_food: ["amenity", "fast_food"], hotel: ["tourism", "hotel"],
  guest_house: ["tourism", "guest_house"], hostel: ["tourism", "hostel"], museum: ["tourism", "museum"], camping: ["tourism", "camp_site"], castle: ["historic", "castle"],
  attraction: ["tourism", "attraction"], church: ["amenity", "place_of_worship"], airport: ["aeroway", "aerodrome"],
  bakery: ["shop", "bakery"], hill: ["natural", "hill"], ridge: ["natural", "ridge"], saddle: ["natural", "saddle"], lake: ["natural", "water"],
  lift: ["aerialway", "station"], bus: ["highway", "bus_stop"], tram: ["railway", "tram_stop"], ferry: ["amenity", "ferry_terminal"], parking: ["amenity", "parking"],
  viewpoint: ["tourism", "viewpoint"], waterfall: ["waterway", "waterfall"], cave: ["natural", "cave_entrance"], spring: ["natural", "spring"], ruins: ["historic", "ruins"],
  shelter: ["amenity", "shelter"], park: ["boundary", "national_park"], valley: ["natural", "valley"], glacier: ["natural", "glacier"], water: ["amenity", "drinking_water"],
  toilets: ["amenity", "toilets"], info: ["tourism", "information"], picnic: ["tourism", "picnic_site"], shop: ["shop", "supermarket"], bike_shop: ["shop", "bicycle"],
  charging: ["amenity", "charging_station"],
};
// what has no name on the map is called by its kind: German, English
const NAMELESS = { lift: ["Lift", "Lift"], bus: ["Bushaltestelle", "Bus stop"], water: ["Trinkwasser", "Drinking water"], spring: ["Quelle", "Spring"], toilets: ["Toiletten", "Toilets"],
  shelter: ["Unterstand", "Shelter"], viewpoint: ["Aussichtspunkt", "Viewpoint"], camping: ["Campingplatz", "Campsite"] };
const SMALL = new Set(["hamlet", "neighbourhood", "isolated_dwelling", "farm", "locality", "island", "region", "country"]);
const TYPE = { street: "street", address: "house", place: "city" };

function country(code, lang) {
  if (!/^[A-Z]{2}$/.test(code) || code === "XX") return {};
  return { countrycode: code, country: new Intl.DisplayNames([lang], { type: "region" }).of(code) };
}

const AROUND = 5; // degrees
/** The part of COVERAGE around the asking person: for the whole world it is far longer than an answer. What is not said counts as not known. */
const coverageAt = ({ lat, lon }) => COVERAGE.map(({ kinds, boxes }) => ({ kinds, boxes: boxes.filter(([w, s, e, n]) =>
  lat > s - AROUND && lat < n + AROUND && [lon - 360, lon, lon + 360].some((x) => x > w - AROUND && x < e + AROUND)) })).filter((r) => r.boxes.length);

export function photon(rows, language, limit, near) {
  const lang = /^[a-z]{2}$/.test(language ?? "") ? language : "en";
  return {
    type: "FeatureCollection",
    coverage: coverageAt(near),
    features: rows.slice(0, Math.max(1, limit)).map((r) => {
      const place = r.kind === "place" || SMALL.has(r.kind), [osm_key, osm_value] = place ? ["place", r.sub === "area" ? "locality" : r.sub] : TAGS[r.kind] ?? ["other", r.kind];
      // a town is "Bozen / Bolzano" in the index: the German name for a German phone, else the town's own; "京都市 / Kyoto" stays as it is
      const both = r.kind === "place" && /^\p{sc=Latin}/u.test(r.name) ? r.name.split(" / ") : [r.name], name = lang === "de" ? both[0] : both.at(-1);
      const properties = { osm_key, osm_value, type: TYPE[r.kind] ?? "other", exact: r.exact };
      if (r.kind === "address") Object.assign(properties, { street: r.street, housenumber: r.number }); else properties.name = name || NAMELESS[r.kind]?.[lang === "de" ? 0 : 1];
      if (/^[A-Z]{2}$/.test(r.area)) Object.assign(properties, country(r.area, lang));
      else { // the nearest place, the town, the town of the addresses
        const [near, town = near] = r.area.split(", ");
        if (town) properties.city = town;
        if (near && near !== town) properties.district = near;
      }
      return { type: "Feature", geometry: { type: "Point", coordinates: [+r.lon.toFixed(5), +r.lat.toFixed(5)] }, properties };
    }),
  };
}
