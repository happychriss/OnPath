# Licence of the map data

The [Apache License 2.0](LICENSE) covers the code in this repository. The map data made with it has other licences.

## Files made from OpenStreetMap: ODbL

© [OpenStreetMap contributors](https://www.openstreetmap.org/copyright). These files are derived from OpenStreetMap and are
available under the [Open Database License (ODbL) 1.0](https://opendatacommons.org/licenses/odbl/1-0/):

| Files | Built by |
| --- | --- |
| Map areas (zoom 10–14): `base.pmtiles`, `overlays.pmtiles`, `pois.geojson`, `addresses/*.sqlite`, `suggest.bin` | [`tools/cells/build_cell.sh`](tools/cells/build_cell.sh) |
| Region packages (zoom 7–9): `base.pmtiles`, `overlays.pmtiles` | [`tools/cells/build_package.sh`](tools/cells/build_package.sh) |
| World overview in the app: the coast and oceans in `base.pmtiles` ([water polygons](https://osmdata.openstreetmap.de/)); the rest of the file is Natural Earth, public domain | [`tools/build_overview.sh`](tools/build_overview.sh) |

**Get the files.** Free of charge and without a key. An area is a map tile `<z>/<x>/<y>` (z 10, region packages z 7):

1. `https://plan.onpath.earth/data/cells/f2/<z>/<x>/<y>/current.json` names the current version.
2. `https://plan.onpath.earth/data/cells/f2/<z>/<x>/<y>/<version>/manifest.json` lists its files, the OpenStreetMap extracts
   it was built from and their date (`sources`, `osm_date`).

The world overview is inside the app's APK (`assets/overview/`).

**Build them yourself.** [`docs/map-pipeline.md`](docs/map-pipeline.md) describes every step, the tools and the inputs.
Questions, or a file you cannot get this way: info@onpath.earth.

## Search index

The search index is a derivative of OpenStreetMap data under the [ODbL](https://opendatacommons.org/licenses/odbl/1-0/). Build it yourself with
[this code](https://github.com/happychriss/OnPath/tree/main/tools/search-trial), or ask us for the files: info@onpath.earth.
It also holds town data of the [Overture Maps Foundation](https://docs.overturemaps.org/attribution/).

## Routing data

The `.rd5` files are made by [BRouter](https://brouter.de/brouter/segments4/) from OpenStreetMap data (ODbL). OnPath does not
change them. BRouter's software is under the MIT License. BRouter names
[the sources of their elevation data](https://brouter.de/brouter/elevation.html): SRTM 4.1 of CGIAR-CSI and, in northern
Europe, the terrain models of [Sonny](https://sonny.4lima.de/) (CC BY 4.0).

## Other data

- **Map tile schema:** `base.pmtiles` uses the schema of [© OpenMapTiles](https://openmaptiles.org/) (CC BY 4.0).
- **Terrain** (`terrain.pmtiles`, `contours.pmtiles`, `hillshade.pmtiles`): made from the
  [Terrain Tiles](https://registry.opendata.aws/terrain-tiles/) of Mapzen / AWS Open Data and changed by OnPath (rounded
  heights, contour lines, shading). Not under the ODbL; its sources and their licences:
  [attribution list](https://github.com/tilezen/joerd/blob/master/docs/attribution.md).
- **Town list in the app** (`towns.bin`): [GeoNames](https://www.geonames.org/), CC BY 4.0, changed by OnPath; source files and
  dates in [`tools/towns-sources.txt`](tools/towns-sources.txt).
