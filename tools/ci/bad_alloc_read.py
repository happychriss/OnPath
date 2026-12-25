"""HELPER: the graphics / memory lines around each std::bad_alloc in the E2E reports. The log is public: an allowlist of
tags, the app's lines only as their bare kind."""
import glob, os, re, sys
root = sys.argv[1]
line = re.compile(r"^\d\d-\d\d (\d\d):(\d\d):(\d\d)\.(\d{3})\s+(\d+)\s+(\d+) (\w) (.*?)\s*: (.*)")
TAGS = re.compile(r"^(EGL_emulation|GLES|gles|OpenGLRenderer|HWUI|libEGL|GL2Encoder|eglCodecCommon|goldfish\S*|HostConnection|emuglGLESv2_enc|RenderPipe\S*|Mbgl\S*|mbgl|Gralloc\S*|GraphicBuffer\S*|BufferQueue\S*|gfxstream\S*|lowmemorykiller|ActivityManager|libc|DEBUG|art)$")
AM = re.compile(r"[Ll]ow ?[Mm]em|Killing|oom", re.I)
KINDS = re.compile(r"std::bad_alloc|Style load #\d+ asked|native heap \d+ MB|First POI list|First-point menu opened|pin set|New point by a hold|Map picture made|trim level \d+|Screen #\d+ (?:created|destroyed)")
sec = lambda m: int(m[1]) * 3600 + int(m[2]) * 60 + int(m[3]) + int(m[4]) / 1000
def show(m):
    tag, msg = m[8].strip(), m[9]
    if tag == "OnPath":
        k = KINDS.findall(msg); return "app: " + ", ".join(k) if k else None
    if not TAGS.match(tag) or (tag == "ActivityManager" and not AM.search(msg)): return None
    return f"{m[7]} {tag}: " + re.sub(r"\S*(?:://|=[A-Za-z0-9_\-]{20,})\S*", "<cut>", msg)[:200]
for d in sorted(os.listdir(root)):
    logs = sorted(glob.glob(f"{root}/{d}/**/*logcat*.txt", recursive=True), key=os.path.getsize, reverse=True)
    print(f"### {d}: {len(logs)} logcats"); seen = set()
    for f in logs:
        ls = [m for m in map(line.match, open(f, encoding="utf-8", errors="replace").read().splitlines()) if m]
        for b in ls:
            key = (b[2], b[3], b[4], b[5])
            if "Mbgl-MapRenderer): std::bad_alloc" not in b[9] or b[8].strip() != "OnPath" or key in seen: continue
            seen.add(key); print(f"--- bad_alloc {b[1]}:{b[2]}:{b[3]}.{b[4]} pid {b[5]} tid {b[6]}"); n = 0
            for m in ls:
                dt = sec(m) - sec(b); same = m[5] == b[5]
                if not -12 <= dt <= 3 or (not same and dt < -4): continue
                s = show(m)
                if s and n < 160: n += 1; print(f"  {dt:+7.3f} {'APP' if same else '   '}{' GLTHREAD' if m[6] == b[6] and same else ''} {s}")
