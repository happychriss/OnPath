"""Web-Mercator tile math, one place for the map build tools (cells.py, build_terrain.py, build_suggest.py,
dev/area_cells.py, routing/wayclass/consistency.py). Standard library only.

The float expressions are the ones these tools had each on their own – a change here moves cell edges and changes
the built files byte for byte.
"""
import math


def tile_lon(x, z):
    return x / 2 ** z * 360.0 - 180.0


def tile_lat(y, z):
    return math.degrees(math.atan(math.sinh(math.pi * (1 - 2 * y / 2 ** z))))


def tile_bbox(z, x, y):
    """(minlon, minlat, maxlon, maxlat) of tile z/x/y – exact, not rounded."""
    return tile_lon(x, z), tile_lat(y + 1, z), tile_lon(x + 1, z), tile_lat(y, z)


def tile_of(z, lon, lat):
    """(x, y) of the tile z that holds the point – not clamped: a point outside ±85.05° or ±180° gives x / y
    outside 0..2^z-1."""
    n = 2 ** z
    x = int((lon + 180) / 360 * n)
    y = int((1 - math.asinh(math.tan(math.radians(lat))) / math.pi) / 2 * n)
    return x, y
