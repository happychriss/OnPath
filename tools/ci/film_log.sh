#!/usr/bin/env bash
# helper branch only, never on main: films and pictures into the job log
adb logcat -d -s SURVEY:I AndroidRuntime:E | tail -60 | sed 's/^/SURV|/'
adb logcat -d | grep -E ' (OnPath|SURVEY|NewcomerE2E|TestRunner) *: ' | grep -E 'Generation|Style load|Joined|Download (start|finished)|Failed to load|pbf|started:|finished:|network|Offline|hidden|stopped|installed|Requested' | cut -c1-330 | tail -250 | sed 's/^/GEN|/'
grep -rh "<failure" -A12 app/build/outputs/androidTest-results | head -30 | sed 's/^/FAIL|/'
adb pull /sdcard/e2e /tmp/e2e-pics >/dev/null 2>&1
python3 - <<'P'
import glob,base64,os
vids=glob.glob('/tmp/e2e-pics/**/*.mp4',recursive=True)
for f in sorted(glob.glob('/tmp/e2e-pics/**/*',recursive=True)):
    if not (f.endswith('.mp4') or 'bau-' in f or ('Offline' in f and any(k in f for k in ('after-ok','no-offline-word','no-window','first-map-stopped','map-offline'))) or ('neuanfang' in f and any(k in f for k in ('after-ok','no-offline-word','no-window','first-map-stopped','map-offline')))) or os.path.isdir(f): continue
    b=base64.b64encode(open(f,'rb').read()).decode(); n=f.split('/')[-1]
    for i in range(0,len(b),8000): print(f'VID|{n}|{i//8000}|{b[i:i+8000]}',flush=True)
P
