#!/usr/bin/env python3
"""OnPath proof of concept "orange ways" (poc/orange-ways): weaves OnPathExtraWays into BRouter's NodesCache.

Applied to a BRouter source tree (abrensch/brouter 29898106) before tools/routing/build_brouter_jars.sh compiles it.
Four small edits in btools/mapaccess/NodesCache.java, plus the new file OnPathExtraWays.java:
 1. direct weaving off while extra ways are loaded (one hook place instead of two);
 2. an own node the rd5 does not have is completed from the table;
 3. after BRouter parsed an rd5 node, its links to own nodes nearby are added;
 4. planning points may snap onto extra ways (the waypoint matcher gets their pieces).
With no extra ways loaded every hook returns at once: routes stay as before.
Usage: apply.py <brouter source dir>   (idempotent)
"""
import pathlib
import shutil
import sys

src = pathlib.Path(sys.argv[1])
here = pathlib.Path(__file__).resolve().parent
pkg = src / "brouter-mapaccess/src/main/java/btools/mapaccess"
shutil.copy(here / "OnPathExtraWays.java", pkg / "OnPathExtraWays.java")
f = pkg / "NodesCache.java"
s = f.read_text()
if "OnPathExtraWays" in s:
    print("NodesCache.java already patched")
    sys.exit(0)
edits = [
    ('private boolean directWeaving = !Boolean.getBoolean("disableDirectWeaving");',
     'private boolean directWeaving = !Boolean.getBoolean("disableDirectWeaving") && !OnPathExtraWays.isActive(); // OnPath'),
    ("""    MicroCache segment = getSegmentFor(node.ilon, node.ilat);
    if (segment == null) {
      return false;
    }""",
     """    MicroCache segment = getSegmentFor(node.ilon, node.ilat);
    if (segment == null) {
      return OnPathExtraWays.fillOwn(this, node, nodesMap, expCtxWay); // OnPath: an own node where the rd5 has nothing
    }"""),
    ("""    if (segment.getAndClear(id)) {
      node.parseNodeBody(segment, nodesMap, expCtxWay);
    }""",
     """    if (segment.getAndClear(id)) {
      node.parseNodeBody(segment, nodesMap, expCtxWay);
      OnPathExtraWays.addExtras(node, nodesMap, expCtxWay); // OnPath: links to own nodes nearby
    } else if (node.isHollow()) {
      OnPathExtraWays.fillOwn(this, node, nodesMap, expCtxWay); // OnPath: an own node (not in the rd5)
    }"""),
    ("""    if (first_file_access_failed) {
      throw new IllegalArgumentException("datafile " + first_file_access_name + " not found");
    }
    int len = unmatchedWaypoints.size();""",
     """    if (first_file_access_failed) {
      throw new IllegalArgumentException("datafile " + first_file_access_name + " not found");
    }
    OnPathExtraWays.feedMatcher(waypointMatcher, unmatchedWaypoints); // OnPath: planning points may snap onto extra ways
    int len = unmatchedWaypoints.size();"""),
]
for old, new in edits:
    if s.count(old) != 1:
        sys.exit(f"NodesCache.java: expected text not found once: {old[:60]!r}")
    s = s.replace(old, new)
f.write_text(s)
print("NodesCache.java patched")
