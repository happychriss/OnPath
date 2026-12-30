"""HELPER, never merge: the probe's numbers and pictures into the public job log – never the app's own lines."""
import base64, glob, io, re, xml.etree.ElementTree as ET
try:
    log = open("e2e-out/logcat.txt", errors="replace").read()
except OSError:
    log = ""
for m in re.findall(r"MEASURE\|.*", log): print(m)
print("BADALLOC|%d" % log.count("std::bad_alloc"))
for f in sorted(glob.glob("e2e-out/results/**/*.xml", recursive=True)):
    for tc in ET.parse(f).getroot().iter("testcase"):
        bad = tc.find("failure") if tc.find("failure") is not None else tc.find("error")
        why = "" if bad is None else " ".join((bad.text or "").split())[:300]
        res = "ok" if bad is None and tc.find("skipped") is None else "skipped" if bad is None or "AssumptionViolated" in why else "RED"
        print("CASE|%s#%s|%s|%s|%s" % (tc.get("classname").rsplit(".", 1)[-1], tc.get("name"), tc.get("time"), res, why if res == "RED" else ""))
import subprocess
subprocess.run("pip install -q pillow || pip install -q --break-system-packages pillow", shell=True)
from PIL import Image
for f in sorted(glob.glob("e2e-out/e2e/**/*measure-*.png", recursive=True)):
    b = io.BytesIO(); Image.open(f).convert("RGB").save(b, "JPEG", quality=80)
    d = base64.b64encode(b.getvalue()).decode()
    for i in range(0, len(d), 3000): print("PIC|%s|%d|%s" % (f.rsplit("-", 2)[-2] + "-" + f.rsplit("-", 1)[-1], i // 3000, d[i:i + 3000]))
