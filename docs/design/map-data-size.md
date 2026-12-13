# Map data size

## Idea
A holiday area must fit on a phone and load over mobile data in minutes. So every map area carries only what the map
draws and the search reads, in compact tiled formats: relief as small lossless images at the zooms where it shows, all
overlay lines (paths, tracks, streets, routes, trail names) as one vector tile file instead of loose line files, and a
base map without layers, languages and lines the style never uses. Compact tiles also mean little memory on the phone
and areas that join by copying tiles.

The area's file set has a format number. The app says which formats it understands, so the files can change later
without breaking older apps.

Routing data comes from BRouter's public files, which cover 5° × 5° but consist of 25 separate 1° × 1° parts. The phone
fetches only the parts under the user's areas, points and routes, and keeps them in one local file per 5° tile that
BRouter reads as usual. So routing data costs megabytes, not hundreds of megabytes, and comes with the map.

How areas are loaded and kept: `map-cells.md`.

## Requirements
**Map areas**
1. An area carries only tiles of the detailed zooms that lie inside it; lower zooms come from the world overview and
   the region packages.
2. An area's files are tiled and compressed, so a typical area is a few megabytes and a holiday area of nine areas
   stays around a hundred megabytes.
3. Every area names its file format; the server builds and serves the newest format the asking app understands.

**Routing data in parts**
4. The phone loads routing data as 1° parts: the parts under a point (with a small margin), under each map area, and
   along a route's margin (wider on the bike than on foot).
5. The size of the parts is known before loading, also offline once the tile's index was read, so the loading window
   shows the real size.
6. A part downloads with resume; a broken or interrupted download never replaces the routing file in use.
7. Parts of two versions are never mixed in one file: when the server's version is newer, the parts already on the
   phone are fetched again with the new ones.
8. A point in a part that is not on the phone counts as "no routing data here": the route is a straight line, the part
   loads, and the user is never told "no way nearby".
9. A whole routing file without a parts list (an older download) counts as complete.
10. Removing parts rewrites the file without them; the last part removed deletes the file.
11. A refresh fetches only the parts the phone already has.
