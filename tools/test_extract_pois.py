"""Offline tests for the POI placement priority: cd tools && python3 -m unittest -v test_extract_pois
(no pyosmium / shapely needed – stubbed, only the pure helpers are tested; the
one test that measures distances runs where shapely is, else it is skipped)."""
import os
import sys
import types
import unittest

for name in ("osmium", "shapely", "shapely.geometry"):
    if name not in sys.modules:
        try:
            __import__(name)
        except ImportError:
            m = types.ModuleType(name)
            m.SimpleHandler = object
            m.LineString = m.Polygon = None
            sys.modules[name] = m

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import extract_pois as ep  # noqa: E402
import extract_addresses as ea  # noqa: E402
import overview_names as on  # noqa: E402


def feat(lon, lat, **tags):
    return {"type": "Feature", "geometry": {"type": "Point", "coordinates": [lon, lat]},
            "properties": ep.props("n", 1, "restaurant", tags)}


class Names(unittest.TestCase):
    def test_other_names(self):
        both = ep.props("n", 1, "lift", {"name": "Sessellift Vellau - Seggiovia Velloi", "name:de": "Sessellift Vellau", "name:it": "Seggiovia Velloi"})
        self.assertEqual(("Sessellift Vellau - Seggiovia Velloi", "Sessellift Vellau", None), (both["name"], both["name_de"], both.get("alt")))
        # the local name first (Chriss 2026-12-26); the others stay in the data, where they are other texts, and are found
        hut = ep.props("n", 1, "hut", {"name": "Rifugio Bolzano", "name:de": "Schlernhaus", "name:en": "Rifugio Bolzano"})
        self.assertEqual({"name": "Rifugio Bolzano", "name_de": "Schlernhaus", "alt": "Schlernhaus"}, {k: v for k, v in hut.items() if k.startswith("name") or k == "alt"})
        self.assertEqual("Schlernhaus", ep.props("n", 1, "hut", {"name:de": "Schlernhaus"})["name"])
        # another script: a line in Latin letters, when OSM has one
        stop = ep.props("n", 1, "bus", {"name": "Скопје", "name:sr-Latn": "Skoplje", "name:en": "Skopje"})
        self.assertEqual(("Скопје", "Skoplje", "Skopje", 1), (stop["name"], stop["name:latin"], stop["name_en"], stop["name:nonlatin"]))
        self.assertNotIn("name:nonlatin", ep.props("n", 1, "bus", {"name": "Скопје"}))
        self.assertNotIn("alt", ep.props("n", 1, "hut", {"name": "Meraner Hütte", "name:de": "Meraner Hütte", "alt_name": "Meraner Hutte"}))

        # addresses: `name` stays the German one for older apps, beside it what stands on the sign and the apps' languages
        def address(**t):
            disp, words = ea.names_of(t)
            return disp, ea.shown_names(t, disp), words
        self.assertEqual(("Romstraße", ("Via Roma - Romstraße", "Romstraße", None, None), ["Via Roma - Romstraße", "Via Roma", "Romstraße"]),
                         address(name="Via Roma - Romstraße"))
        self.assertEqual(("Rom", ("Roma", "Rom", "Rome", None), ["Rom", "Roma", "Rome"]), address(name="Roma", **{"name:de": "Rom", "name:en": "Rome"}))
        self.assertEqual(("Hauptstraße", (None, None, None, None)), address(name="Hauptstraße")[:2])
        self.assertEqual((None, None, "Lenina", "Lenina"), address(name="улица", **{"name:en": "Lenina"})[1])
        # the world overview's towns
        towns = on.LocalNames.__new__(on.LocalNames)
        towns.langs = {"CZ": ("cs",), "GR": ("el",), "JP": ("ja",), "US": ()}
        row = lambda i, name, cc: [i, name] + [""] * 6 + [cc, "", "", ""]
        towns.town = {1: row("1", "Prague", "CZ"), 2: row("2", "Athens", "GR"), 3: row("3", "Tokyo", "JP"), 4: row("4", "Athens", "US")}
        towns.names = {"1": {"cs": [((0,), "Praha")]}}
        self.assertEqual({"name": "Praha", "name_de": "Prag", "name_en": "Prague", "name:latin": "Praha"}, on.town_names(towns, 1, {"de": "Prag"}, "Prague"))
        self.assertEqual({"name": "Αθήνα", "name_de": "Athen", "name_en": "Athens", "name:nonlatin": 1, "name:latin": "Athens"},
                         on.town_names(towns, 2, {"de": "Athen", "el": "Αθήνα"}, "Athens"))
        self.assertEqual({"name": "Tokyo", "name_de": "Tokio"}, on.town_names(towns, 3, {"de": "Tokio", "ja": "東京都"}, "Tokyo"))  # no glyphs
        self.assertEqual({"name": "Athens", "name:latin": "Athens"}, on.town_names(towns, 4, {"en": "Athens"}, "Athens"))

    def test_lifts_get_their_line(self):
        self.assertEqual("lift", ep.classify({"railway": "station", "station": "funicular"}))
        lift = lambda lat, **t: {"type": "Feature", "geometry": {"type": "Point", "coordinates": [11.1, lat]}, "properties": ep.props("n", 1, "lift", t)}
        fs = [lift(46.70), lift(46.71, name="Bergstation"), lift(46.75)]
        self.assertEqual("Vellaubahn", ep.lift_line({"aerialway": "chair_lift", "name": "Vellaubahn"}))
        self.assertIsNone(ep.lift_line({"aerialway": "drag_lift", "name": "Übungslift"}))
        self.assertEqual("Sessellift Vellau - Seggiovia Velloi", ep.clean(" Sessellift Vellau  -  Seggiovia Velloi"))
        self.assertEqual(1, ep.name_lifts(fs, [({"name": "Vellaubahn", "name_de": "Vellaulift"}, [(11.1, 46.70), (11.1, 46.7101)])]))
        self.assertEqual(["Vellaubahn", "Bergstation", None], [f["properties"].get("name") for f in fs])
        self.assertEqual(["Vellaulift", None, None], [f["properties"].get("name_de") for f in fs])
        self.assertEqual(["Vellaulift", "Vellaubahn|Vellaulift", None], [f["properties"].get("alt") for f in fs])
        # and its kind: the line it stands on before a bigger one beside it, the biggest of several, none without a line
        self.assertEqual(["chair", "gondola", "drag", None], [ep.lift_kind({"aerialway": a}) for a in ("chair_lift", "mixed_lift", "t-bar", "station")])
        self.assertEqual("funicular", ep.lift_kind({"railway": "funicular"}))
        fs += [lift(46.80, station="funicular")]
        self.assertEqual(3, ep.kind_lifts(fs, [("chair", 1, [(11.1, 46.70), (11.1, 46.71)]), ("drag", 0, [(11.1, 46.71)]), ("gondola", None, [(11.1, 46.7003)])]))
        self.assertEqual([("chair", 1), ("chair", 1), (None, None), ("funicular", None)],
                         [(f["properties"].get("lift_kind"), f["properties"].get("lift_summer")) for f in fs])
        self.assertEqual({"lift"}, {f["properties"]["kind"] for f in fs})  # apps that do not know the kinds
        said = [{"aerialway:summer:access": "no"}, {"aerialway:summer:access": "both"}, {"seasonal": "winter"}, {"opening_hours": "Dec 08-Apr 10 08:30-16:30"},
                {"opening_hours": "Jan-Mar off; May 20-Nov 03: 09:00-17:00"}, {"opening_hours": "Mo-Su 09:00-17:00"}, {}]
        self.assertEqual([0, 1, 0, 0, 1, None, None], [ep.runs_in_summer(t) for t in said])

        # one station mapped twice is one sign (Talstation Wildkogelbahn, Neukirchen, OSM 2026-12-30: the point on the rope and its building)
        def at(oid, lon, lat, **t):
            return {"type": "Feature", "geometry": {"type": "Point", "coordinates": [lon, lat]}, "properties": ep.props(oid[0], oid[1:], "lift", t)}
        house = [(12.28066, 47.25426), (12.28066, 47.25458), (12.28092, 47.25458), (12.28092, 47.25426), (12.28066, 47.25426)]
        first = ("gondola", None, [(12.28077, 47.25439), (12.28082, 47.27050), (12.28093, 47.27048)])
        second = ("gondola", None, [(12.28093, 47.27048), (12.2850, 47.2830)])
        beside = ("chair", None, [(12.28130, 47.25440), (12.2900, 47.2600)])  # 30 m east of the building
        ropes = [first, second, beside]

        def stations(fs, outlines, ropes):
            fs = ep.without_outlines(fs, outlines, ropes)
            ep.name_lifts(fs, [({"name": n}, pts) for n, (_, _, pts) in zip(("Wildkogelbahn I", "Wildkogelbahn II"), ropes)])
            ep.kind_lifts(fs, ropes)
            return {f["properties"]["id"]: f["properties"] for f in ep.one_station(fs, ropes)}
        got = stations([at("w40293262", 12.28079, 47.25438, website="https://w.example"), at("n469635998", 12.28077, 47.25439, name="Talstation Wildkogelbahn"),
                        at("n469635999", 12.28082, 47.27050, name="Mittelstation Wildkogelbahn"), at("n4581777680", 12.28093, 47.27048, name="Mittelstation Wildkogelbahn"),
                        at("n5", 12.28130, 47.25440, name="Sessellift")], {"w40293262": house}, ropes)
        self.assertEqual({"n469635998": "Talstation Wildkogelbahn", "n4581777680": "Mittelstation Wildkogelbahn", "n5": "Sessellift"},
                         {i: p["name"] for i, p in got.items()})
        # the station's own name leads, the lift's is found too (Chriss 2026-12-30: the station's name is what one looks for)
        self.assertEqual(["Wildkogelbahn I", "Wildkogelbahn I|Wildkogelbahn II"], [got[i]["alt"] for i in ("n469635998", "n4581777680")])
        self.assertEqual("Neukirchen", stations([at("w1", 12.28079, 47.25438, name="Neukirchen"), at("n1", 12.28077, 47.25439, name="Talstation")], {"w1": house}, ropes)["n1"]["alt"].split("|")[0])
        self.assertEqual(("https://w.example", "gondola"), (got["n469635998"]["website"], got["n469635998"]["lift_kind"]))
        # another lift's building without a point of its own stays
        self.assertEqual({"n5", "w1"}, set(stations([at("w1", 12.28079, 47.25438), at("n5", 12.28130, 47.25440, name="Sessellift")], {"w1": house}, ropes)))
        # „Bergstation“ of two ropes 20 m apart: two; of one rope: one
        up = [("chair", None, [(11.1, 46.70), (11.1, 46.71)]), ("chair", None, [(11.12, 46.70), (11.10026, 46.71)])]
        two = lambda: [at("n1", 11.1, 46.71, name="Bergstation"), at("n2", 11.10026, 46.71, name="Bergstation")]
        self.assertEqual({"n1", "n2"}, set(stations(two(), {}, up)))
        self.assertEqual({"n1"}, set(stations(two(), {}, [("chair", None, [(11.1, 46.70), (11.1, 46.71), (11.10026, 46.71)])])))

    def test_observation_towers(self):
        self.assertEqual("viewpoint", ep.classify({"man_made": "tower", "tower:type": "observation", "name": "Turm"}))
        self.assertIsNone(ep.classify({"man_made": "tower", "tower:type": "communication"}))
        self.assertIsNone(ep.classify({"man_made": "tower", "tower:type": "observation", "access": "private"}))

    def test_subway_stations_and_wells(self):
        self.assertEqual("train", ep.classify({"railway": "station", "station": "subway"}))
        self.assertEqual(1, ep.props("n", 1, "train", {"station": "subway"})["detail"])
        self.assertNotIn("detail", ep.props("n", 1, "train", {"railway": "station"}))
        self.assertEqual("water", ep.classify({"man_made": "water_well", "drinking_water": "yes"}))
        self.assertIsNone(ep.classify({"man_made": "water_well"}))

    def test_ferries(self):
        self.assertEqual("ferry", ep.classify({"public_transport": "platform", "ferry": "yes", "man_made": "pier"}))
        self.assertIsNone(ep.classify({"highway": "footway", "ferry": "yes"}))
        self.assertEqual("ferry", ep.classify({"amenity": "ferry_terminal", "name": "Konstanz"}))
        self.assertIsNone(ep.classify({"amenity": "ferry_terminal", "foot": "no"}))  # freight
        f = lambda oid, lat, **t: {"type": "Feature", "geometry": {"type": "Point", "coordinates": [9.18, lat]}, "properties": ep.props("n", oid, "ferry", t)}
        fs = [f(1, 47.660, name="Hafen"), f(2, 47.6605, name="Hafen", website="x"), f(3, 47.67, name="Hafen"), f(4, 47.660), f(5, 47.68), f(6, 47.6601, name="Terminal Hafen"),
              f(7, 47.6601, name="Seestraße")]
        self.assertEqual({"n2", "n3", "n5", "n7"}, {x["properties"]["id"] for x in ep.one_each(fs)})

    def test_tram_via_ferrata_rescue_and_pastures(self):
        self.assertEqual("tram", ep.classify({"railway": "tram_stop", "name": "Markt"}))
        self.assertEqual("via_ferrata", ep.classify({"highway": "via_ferrata"}))
        self.assertIsNone(ep.classify({"highway": "via_ferrata", "access": "no"}))
        self.assertEqual("rescue", ep.classify({"emergency": "phone"}))
        self.assertIsNone(ep.classify({"emergency": "phone", "level": "-2"}))
        point = {"highway": "emergency_access_point", "ref": "WM-123"}
        self.assertEqual("rescue", ep.classify(point))
        self.assertEqual("WM-123", ep.props("n", 1, "rescue", point)["name"])
        self.assertEqual("Forsthaus (WM-123)", ep.props("n", 1, "rescue", {**point, "name": "Forsthaus"})["name"])
        self.assertEqual("place", ep.classify({"place": "locality", "name": "Obere Stiegalm"}))
        self.assertEqual("place", ep.classify({"place": "locality", "name": "Malga Fane"}))
        self.assertIsNone(ep.classify({"place": "locality", "name": "Kreuzacker"}))
        self.assertEqual("hut", ep.classify({"place": "locality", "name": "Stiegalm", "tourism": "alpine_hut"}))

    @unittest.skipUnless(ep.LineString, "shapely not installed")
    def test_motorway_phones_go(self):
        f = lambda lat: {"type": "Feature", "geometry": {"type": "Point", "coordinates": [11.0, lat]}, "properties": ep.props("n", 1, "rescue", {})}
        fs = [f(47.0001), f(47.01)]
        self.assertEqual(fs[1:], ep.off_motorway(fs, [[(10.9, 47.0), (11.1, 47.0)]]))
        self.assertEqual(fs, ep.off_motorway(fs, []))


class Priority(unittest.TestCase):
    def test_range(self):
        bare = ep.priority(ep.importance({}), 11.16, 46.67)
        rich = {f"k{i}": "v" for i in range(80)}
        rich.update(wikipedia="de:X", website="x", opening_hours="Mo", phone="1", cuisine="pizza")
        top = ep.priority(ep.importance(rich), 11.16, 46.67)
        self.assertGreaterEqual(bare, 0)
        self.assertLess(top, ep.PR_LEVELS * ep.PR_TIE)
        self.assertLess(top, 50000)  # make_style.POI_SORT_UNNAMED

    def test_importance_order(self):
        bare = ep.importance({"amenity": "restaurant", "name": "A"})
        hours = ep.importance({"amenity": "restaurant", "name": "A", "opening_hours": "Mo-Su 11:00-22:00"})
        wiki = ep.importance({"amenity": "restaurant", "name": "A", "wikidata": "Q1"})
        self.assertLess(bare, hours)
        self.assertLess(hours, wiki)
        # the importance level always outranks the tie-break
        self.assertLess(ep.priority(bare, 11.0, 46.0) // ep.PR_TIE, ep.priority(hours, 11.0, 46.0) // ep.PR_TIE)
        self.assertLess(max(ep.priority(bare, 11 + i / 1e4, 46.0) for i in range(200)),
                        min(ep.priority(hours, 11 + i / 1e4, 46.0) for i in range(200)))

    def test_deterministic_and_spread(self):
        a = ep.priority(5, 11.16251, 46.67012)
        self.assertEqual(a, ep.priority(5, 11.16251, 46.67012))
        # same position as a float with more digits (rounded in the output) gives the same priority
        self.assertEqual(a, ep.priority(5, 11.162512, 46.670118))
        ties = {ep.priority(5, 11.16 + i * 1e-5, 46.67) for i in range(100)}
        self.assertGreater(len(ties), 95)  # neighbours of equal importance almost never tie

    def test_add_priorities_after_merge(self):
        fs = [feat(11.16251, 46.67012, name="Bus", highway="bus_stop"),
              feat(11.16261, 46.67022, name="Bus", highway="bus_stop", shelter="yes")]
        for f in fs:
            f["properties"]["kind"] = "bus"
        merged, n = ep.merge_duplicates(fs)
        ep.add_priorities(merged)
        self.assertEqual(n, 1)
        for f in merged:
            lon, lat = f["geometry"]["coordinates"]
            pr = f["properties"]["pr"]
            self.assertIsInstance(pr, int)
            self.assertEqual(pr % ep.PR_TIE, ep.priority(0, lon, lat))


class Lodging(unittest.TestCase):
    """Places to stay (owner 2026-11-26, the „Übernachten“ chip; core PoiKinds.LODGING)."""

    def test_kinds(self):
        self.assertEqual(ep.classify({"tourism": "hotel"}), "hotel")
        self.assertEqual(ep.classify({"tourism": "motel"}), "hotel")
        self.assertEqual(ep.classify({"tourism": "guest_house"}), "guest_house")
        self.assertEqual(ep.classify({"tourism": "hostel"}), "hostel")
        # huts / bivouacs / campsites as before; holiday flats and chalets stay out
        self.assertEqual(ep.classify({"tourism": "alpine_hut"}), "hut")
        self.assertEqual(ep.classify({"tourism": "wilderness_hut"}), "bivouac")
        self.assertEqual(ep.classify({"tourism": "camp_site"}), "camping")
        self.assertIsNone(ep.classify({"tourism": "apartment"}))
        self.assertIsNone(ep.classify({"tourism": "chalet"}))

    def test_a_hotel_with_a_restaurant_stays_a_restaurant(self):
        # the restaurant rule comes first: a Gasthof tagged amenity=restaurant keeps showing as a restaurant (as today)
        self.assertEqual(ep.classify({"tourism": "hotel", "amenity": "restaurant"}), "restaurant")


if __name__ == "__main__":
    unittest.main()
