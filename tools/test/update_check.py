#!/usr/bin/python3
"""The update over an older „OnPath Test“ (docs/team/full-suite.md, captain 2026-12-27): nothing the user made may be lost.

The older build on a cleared app, used as a person does: two multi-day trips from plan links, the maps of the place loaded,
one day of a trip started, walked and saved. Then the new build over it (`install -r`), opened in airplane mode, so nothing
can be loaded again. Before and after, read from the phone's own files: every tour with all its points, the plan copy of the
recorded tour, the map areas in the store, the settings. Anything gone or changed is red.

Usage (through tools/dev/device.sh, both builds debuggable and with the same key):
  tools/test/update_check.py --serial <id> --old <old.apk> --new <new.apk> --out <dir>
Clears the app's data first. Exit 0 = everything there, 1 = something lost or a step failed.
"""
import argparse, json, os, re, sqlite3, subprocess, sys, threading, time
import xml.etree.ElementTree as ET

PKG = "com.onpath.app.test"
EXT = f"/sdcard/Android/data/{PKG}/files/onpath"
START = (46.6700, 11.1600)  # Meran, where the links' trips start
LINKS = {  # the debug build opens the test planner's links
    "Flow3-old-1": "https://plan-test.onpath.earth/p/#p=AQUCA_DZuQTAnYgB0A_PD9APnx8AAQtGbG93My1vbGQtMQMBAgUCAQE",
    "Flow3-old-2": "https://plan-test.onpath.earth/p/#p=AQUCA_DZuQTAnYgB5wegH9gJqBQAAQtGbG93My1vbGQtMgMBAgUCAQE",
}
# what a fresh app or „Los geht’s“ may ask, the first one shown is tapped (German, both builds' words)
ANSWERS = ["Zulassen", "Bei Nutzung der App", "Weiter", "Später", "Schließen", "Im Hintergrund laden", "Verstanden", "OK"]


class Red(Exception):
    pass


class Phone:
    def __init__(self, serial, out):
        self.serial, self.out, self.n, self.pos, self.walking = serial, out, 0, START, True

    def adb(self, *a, binary=False, check=False, timeout=180):
        r = subprocess.run(["adb", "-s", self.serial, *a], capture_output=True, timeout=timeout)
        if check and r.returncode != 0:
            raise Red(f"adb {' '.join(a)[:120]}: {(r.stderr or r.stdout).decode(errors='replace')[:300]}")
        return r.stdout if binary else r.stdout.decode(errors="replace").replace("\r", "")

    def sh(self, cmd, **k):
        return self.adb("shell", cmd, **k)

    def feed(self):
        while self.walking:
            self.sh(f"cmd location providers set-test-provider-location gps --location {self.pos[0]:.6f},{self.pos[1]:.6f} --accuracy 4")
            time.sleep(1)

    def shot(self, name):
        self.n += 1
        with open(os.path.join(self.out, f"{self.n:02d}-{name}.png"), "wb") as f:
            f.write(self.adb("exec-out", "screencap", "-p", binary=True))

    def nodes(self):
        xml = self.adb("exec-out", "uiautomator", "dump", "/dev/tty")
        end = xml.rfind("</hierarchy>")
        if end < 0:
            return []
        res = []
        for e in ET.fromstring(xml[xml.index("<?xml"):end + 12]).iter("node"):
            m = re.findall(r"\d+", e.get("bounds", ""))
            if len(m) == 4:
                x1, y1, x2, y2 = map(int, m)
                res.append((e.get("text", ""), e.get("content-desc", ""), (x1 + x2) // 2, (y1 + y2) // 2))
        return res

    def find(self, *words, nodes=None):
        for w in words:
            for t, d, x, y in nodes if nodes is not None else self.nodes():
                # a button may say more than its word: „Los geht’s · Meran“
                if w in (t, d) or d.startswith(w + " · ") or t.startswith(w + " · "):
                    return w, x, y
        return None

    def tap(self, *words, s=20, answers=False):
        """Taps the first of [words] shown within [s] seconds; with [answers] what stands in the way is answered."""
        end = time.time() + s
        while True:
            ns = self.nodes()
            hit = self.find(*words, nodes=ns) or (self.find(*ANSWERS, nodes=ns) if answers else None)
            if hit:
                self.sh(f"input tap {hit[1]} {hit[2]}")
                if hit[0] in words:
                    return
                print(f"  answered „{hit[0]}“")
            elif time.time() > end:
                self.shot("not-found")
                raise Red(f"„{words[0]}“ not shown – on the screen: {[t or d for t, d, _, _ in ns if t or d][:40]}")
            time.sleep(1)

    def quiet(self):
        """Awake, no voice, no vibration (Chriss 2026-12-27); [loud] puts back what was there."""
        engine = self.sh("settings get secure tts_default_synth").strip()
        engine = engine if "." in engine else "com.google.android.tts"
        self.was = {"vibrate": self.sh("settings get system vibrate_on").strip(), "awake": self.sh("settings get global stay_on_while_plugged_in").strip(),
                    "ops": {a: "deny" if "deny" in self.sh(f"cmd appops get {a} PLAY_AUDIO") else "default" for a in (engine, PKG)}}
        self.sh("settings put system vibrate_on 0; svc power stayon usb; input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")
        for a in self.was["ops"]:
            self.sh(f"cmd appops set {a} PLAY_AUDIO deny")

    def loud(self):
        v = self.was["vibrate"]
        self.sh("settings delete system vibrate_on" if v == "null" else f"settings put system vibrate_on {v}")
        self.sh(f"settings put global stay_on_while_plugged_in {self.was['awake']}")
        for a, op in self.was["ops"].items():
            self.sh(f"cmd appops set {a} PLAY_AUDIO {op}")

    def recording(self):
        return "RecordingService" in self.sh(f"dumpsys activity services {PKG}")

    def cells(self):
        """The map areas in the newest complete store."""
        gens = sorted(re.findall(r"^g\d+$", self.sh(f"ls {EXT}/cells/store 2>/dev/null"), re.M))
        for g in reversed(gens):
            raw = self.sh(f"cat {EXT}/cells/store/{g}/store.json 2>/dev/null")
            if raw.strip().startswith("{"):
                return sorted(set(re.findall(r'"(\d+-\d+-\d+)"', raw)))
        return []

    def snapshot(self, name):
        """The app's own files, read while it is stopped: tours, points, plan copies, map areas, settings."""
        d = os.path.join(self.out, name)
        os.makedirs(d, exist_ok=True)
        for f in ("onpath.db", "onpath.db-wal"):
            data = self.adb("exec-out", "run-as", PKG, "cat", f"databases/{f}", binary=True)
            if data and not data.startswith(b"cat:"):
                open(os.path.join(d, f), "wb").write(data)
        prefs = self.adb("exec-out", "run-as", PKG, "cat", "shared_prefs/onpath.xml")
        prefs = re.sub(r"&#(x[0-9a-fA-F]+|\d+);", lambda m: f"[{m[1]}]", prefs)  # Android writes control characters no XML reader takes
        db = sqlite3.connect(os.path.join(d, "onpath.db"))
        db.row_factory = sqlite3.Row
        snap = {"schema": db.execute("PRAGMA user_version").fetchone()[0], "integrity": db.execute("PRAGMA integrity_check").fetchone()[0], "tours": {}}
        for t in db.execute("SELECT * FROM tours"):
            t = dict(t)
            pts = [list(p) for p in db.execute("SELECT seq,seg,lat,lon,ele,time,acc,way FROM points WHERE tour_id=? ORDER BY seq", (t["id"],))]
            plan = db.execute("SELECT * FROM tour_plan WHERE tour_id=?", (t["id"],)).fetchone()
            snap["tours"][str(t["id"])] = {"row": t, "points": pts, "plan": dict(plan) if plan else None}
        snap["cells"] = self.cells()
        snap["prefs"] = {e.get("name"): (e.get("value") if e.get("value") is not None else (e.text or "")) for e in ET.fromstring(prefs)} if prefs.strip().startswith("<?xml") else {}
        json.dump(snap, open(os.path.join(d, "snapshot.json"), "w"), ensure_ascii=False, indent=1)
        return snap


def compare(a, b):
    """What the user would miss after the update."""
    lost = []
    if b["integrity"] != "ok":
        lost.append(f"the database is damaged: {b['integrity']}")
    for i, t in a["tours"].items():
        n, u = t["row"]["name"], b["tours"].get(i)
        if u is None:
            lost.append(f"the tour „{n}“ is gone")
            continue
        for k, v in t["row"].items():
            if u["row"].get(k) != v:
                lost.append(f"„{n}“: {k} was {str(v)[:80]!r}, is {str(u['row'].get(k))[:80]!r}")
        if t["points"] != u["points"]:
            lost.append(f"„{n}“: its {len(t['points'])} points are not the same any more ({len(u['points'])} now)")
        if t["plan"] and any((u["plan"] or {}).get(k) != v for k, v in t["plan"].items()):
            lost.append(f"„{n}“: the plan it followed changed or is gone")
    gone = sorted(set(a["cells"]) - set(b["cells"]))
    if gone:
        lost.append(f"map areas gone: {gone}")
    keys = sorted(set(a["prefs"]) - set(b["prefs"]))
    if keys:
        print(f"  note: settings keys not there any more: {keys}")
    return lost


def run(p, old, new):
    print("the older build on a cleared app")
    p.sh("cmd connectivity airplane-mode disable")
    p.sh(f"am force-stop {PKG}")
    p.sh(f"pm clear {PKG}")
    p.adb("install", "-r", "-d", "-t", old, check=True)
    p.sh(f"pm clear {PKG}; cmd appops set {PKG} PLAY_AUDIO deny")
    for g in ("ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION", "POST_NOTIFICATIONS"):
        p.sh(f"pm grant {PKG} android.permission.{g}")
    p.sh("appops set com.android.shell android:mock_location allow; cmd location providers add-test-provider gps; cmd location providers set-test-provider-enabled gps true")
    threading.Thread(target=p.feed, daemon=True).start()
    p.sh(f"am start -n {PKG}/com.onpath.app.MainActivity")
    p.tap("Menü", s=60, answers=True)
    p.adb("shell", "input", "keyevent", "KEYCODE_BACK")
    for name, link in reversed(LINKS.items()):  # the first one last: its day sheet stands open
        said = p.sh(f"am start -a android.intent.action.VIEW -d '{link}' -p {PKG} 2>&1")
        if "Error" in said:
            raise Red(f"the link does not open the older build: {said.strip()[-200:]}")
        time.sleep(8)
        p.shot(f"link-{name}")
    print("a day of the trip: started, walked, saved")
    p.tap("Tag 1", s=30, answers=True)
    end = time.time() + 120
    while not p.recording():
        if time.time() > end:
            p.shot("no-recording")
            raise Red("the older build starts no recording")
        try:
            p.tap("Los geht’s", s=6, answers=True)
        except Red:
            pass  # expected: the start's own boxes are being answered, the next look decides
        time.sleep(3)
    for _ in range(90):  # 2 m a second to the north-east, three minutes with adb's own time
        p.pos = (p.pos[0] + 2e-5, p.pos[1] + 1e-5)
        time.sleep(1.5)
    p.shot("walked")
    hit = p.find("Anhalten")
    if not hit:
        p.shot("no-stop")
        raise Red("no „Anhalten“ while the tour runs")
    p.sh(f"input swipe {hit[1]} {hit[2]} {hit[1]} {hit[2]} 1700")
    p.tap("Tour beenden")
    time.sleep(1)
    p.tap("Tour speichern")
    end = time.time() + 30
    while p.recording() and time.time() < end:
        time.sleep(1)
    p.shot("saved")
    print("the maps: until none came for 30 s")
    last, since, end = None, time.time(), time.time() + 600
    while time.time() < end and (time.time() - since < 30 or not last):
        c = p.cells()
        if c != last:
            last, since = c, time.time()
        time.sleep(5)
    p.sh(f"am force-stop {PKG}")
    a = p.snapshot("before")
    rec = [t for t in a["tours"].values() if t["row"]["kind"] == "RECORDED"]
    names = [t["row"]["name"] for t in a["tours"].values()]
    print(f"  before: schema {a['schema']}, tours {names}, recorded points {[len(t['points']) for t in rec]}, {len(a['cells'])} map areas, {len(a['prefs'])} settings")
    if not rec or len(rec[0]["points"]) < 20 or any(n not in names for n in LINKS) or not a["cells"]:
        raise Red("the older build has not made everything (a recorded tour, two trips, maps) – the check would prove nothing")
    print("the new build over it, in airplane mode")
    p.sh("cmd connectivity airplane-mode enable")
    p.adb("install", "-r", "-t", new, check=True)
    p.sh("logcat -c")
    p.sh(f"am start -n {PKG}/com.onpath.app.MainActivity")
    p.tap("Menü", s=60, answers=True)
    p.tap("Meine Touren", s=10)
    time.sleep(3)
    p.shot("new-planned")
    shown = [t for t, _, _, _ in p.nodes() if t]
    missing = [n for n in LINKS if n not in shown]
    p.sh("input keyevent KEYCODE_BACK")
    time.sleep(5)
    p.shot("new-map")
    log = p.adb("logcat", "-d")
    open(os.path.join(p.out, "logcat-new.txt"), "w").write(log)
    p.sh(f"am force-stop {PKG}")
    b = p.snapshot("after")
    print(f"  after: schema {b['schema']}, {len(b['tours'])} tours, {len(b['cells'])} map areas, {len(b['prefs'])} settings")
    lost = compare(a, b) + [f"„{n}“ not shown in My tours" for n in missing]
    if "FATAL EXCEPTION" in log:
        lost.append("the new build crashed (logcat-new.txt)")
    return lost


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    for k in ("serial", "old", "new", "out"):
        ap.add_argument(f"--{k}", required=True)
    o = ap.parse_args()
    os.makedirs(o.out, exist_ok=True)
    p = Phone(o.serial, o.out)
    p.quiet()
    try:
        lost = run(p, o.old, o.new)
    except (Red, subprocess.TimeoutExpired) as e:
        lost = [str(e)]
    finally:
        p.walking = False
        time.sleep(2)
        p.sh("cmd location providers remove-test-provider gps; cmd connectivity airplane-mode disable")
        p.loud()
    for x in lost:
        print(f"RED: {x}")
    if not lost:
        print("GREEN: every tour, point, plan and map area of the older build is there")
    return 1 if lost else 0


if __name__ == "__main__":
    sys.exit(main())
