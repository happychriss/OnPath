#!/usr/bin/env bash
# One agent per device (owner 2026-11-01: a session may split work over 3–4 sub-agents on the same computer). The Pixel
# on USB and each of the two emulators get a machine-wide lock, like Gradle's (`gate.sh`, ~/onpath-cells-work/gradle.lock):
#   tools/dev/device.sh pixel    [--try] [--max SEC] -- <command…>   run <command> while holding the Pixel
#   tools/dev/device.sh emulator [--try] [--max SEC] -- <command…>   … the emulator (start, connectedAndroidTest, Rundgang)
#   tools/dev/device.sh emulator2 [--try] [--max SEC] -- <command…>  … the second emulator, side by side with the first
#   tools/dev/device.sh usb --serial S [--try] [--max SEC] -- <cmd…>   … any other phone on USB, by its serial (own lock each)
#   tools/dev/device.sh status                                        who holds what, since when
# Default: wait for the device (a line says who has it). --try: busy → exit 75 at once, so the agent does other work
# first. --max SEC: give up after SEC seconds (exit 75). Exit: the command's, 75 = device busy, 3 = refused, 2 = usage.
# Phones (docs/team/owner-preferences.md "The phones"): an install command (adb install / installDebug) is refused while OnPath
# records a tour on THAT phone – asked with `adb -s <serial>` (the usb target's serial, else the command's `adb -s`); when it
# cannot be asked (no serial, adb fails, two phones and `-d`) it is refused too, never let through (captain 2026-12-04). A serial
# listed in ~/.config/onpath/device-never.txt (the owner's own phone; one per line, # comments) is never used – exit 3. The pixel
# target is the test Pixel of ~/.config/onpath/device-pixel.txt; pixel and usb hand their serial on as ANDROID_SERIAL.
# Emulators: at most two (owner 2026-12-12, donald 64 GB), each target its own lock, AVD and port – handed on as
# ONPATH_EMU_AVD / ONPATH_EMU_PORT (release_rundgang.sh, emu_app.sh start that one when none runs) and ANDROID_SERIAL:
# emulator = Rundgang, 5590, or any running emulator but the second one's; emulator2 = Rundgang2, always 5592. A command that
# names the other target's serial is refused.
# Env: ONPATH_AGENT = a short name for the status line (default: folder + branch), WORK (default ~/onpath-cells-work).
set -uo pipefail
dev=${1:-}; shift || true
WORK=${WORK:-$HOME/onpath-cells-work}
usage() { sed -n '2,/^set -uo/p' "$0" | sed '$d; s/^# \{0,1\}//'; }
who() { echo "${ONPATH_AGENT:-$(basename "$PWD")@$(git rev-parse --abbrev-ref HEAD 2>/dev/null || echo -)} (pid $$)"; }

if [ "$dev" = status ]; then
  for d in pixel emulator emulator2 gradle $(cd "$WORK" 2>/dev/null && ls usb-*.lock 2>/dev/null | sed 's/\.lock$//'); do
    f=$WORK/$d.lock
    if [ -f "$f" ] && command -v flock >/dev/null && ! flock -n "$f" true 2>/dev/null; then
      echo "$d: busy – $(cat "$f.info" 2>/dev/null || echo "held (no info)")"
    else echo "$d: free"; fi
  done
  exit 0
fi
case "$dev" in pixel|emulator|emulator2|usb) ;; -h|--help|"") usage; exit 0 ;; *) echo "device: pixel | emulator | emulator2 | usb --serial S | status" >&2; exit 2 ;; esac

TRY=0 MAX=0 SERIAL=""
while [ $# -gt 0 ]; do
  case "$1" in
    --try) TRY=1 ;;
    --max) MAX=${2:?}; shift ;;
    --serial) SERIAL=${2:?}; shift ;;
    --) shift; break ;;
    *) break ;;
  esac
  shift
done
[ $# -gt 0 ] || { echo "device: no command after --" >&2; exit 2; }

[ "$dev" = usb ] && [ -z "$SERIAL" ] && { echo "device: usb needs --serial <serial> (adb devices -l)" >&2; exit 2; }
conf() { grep -vE '^[[:space:]]*(#|$)' "$HOME/.config/onpath/$1" 2>/dev/null | tr -d '[:space:]' | grep -v '^$' || true; }
# the test Pixel's serial: ~/.config/onpath/device-pixel.txt (not in the repo)
[ "$dev" = pixel ] && SERIAL=$(conf device-pixel.txt | head -1)
# called inside another device.sh emulator target: its serial is not a wish of this command
[ -n "${ONPATH_DEVICE_HELD:-}" ] && [[ "${ANDROID_SERIAL:-}" == emulator-* ]] && unset ANDROID_SERIAL
# the serials the command names (adb -s S / ANDROID_SERIAL=S), and one already in the environment
cmd_serials=$(printf '%s\n' "$*" ${ANDROID_SERIAL:+"ANDROID_SERIAL=$ANDROID_SERIAL"} | grep -oE -- '(-s[[:space:]]+|ANDROID_SERIAL=)[A-Za-z0-9._:-]+' | sed -E 's/^(-s[[:space:]]+|ANDROID_SERIAL=)//' | sort -u)
never=$(conf device-never.txt)
for s in $SERIAL $cmd_serials; do
  if printf '%s\n' "$never" | grep -qxF -- "$s"; then echo "device: refused – this phone is never used by the agents (~/.config/onpath/device-never.txt)."; exit 3; fi
done
EMU2=emulator-5592
phone=1; case "$dev" in emulator|emulator2) phone=0 ;; esac
if [ $phone = 0 ]; then
  for s in $(printf '%s\n' "$cmd_serials" | grep '^emulator-'); do
    owner=emulator; [ "$s" = "$EMU2" ] && owner=emulator2
    [ "$owner" = "$dev" ] || { echo "device: refused – $s belongs to the target $owner, not to $dev."; exit 3; }
  done
fi
if [ $phone = 1 ] && [ -n "$SERIAL" ] && [ -n "$cmd_serials" ] && [ "$cmd_serials" != "$SERIAL" ]; then
  echo "device: refused – the command names another phone than the $dev ($SERIAL)."; exit 3
fi
[ "$dev" = pixel ] && [ -z "$SERIAL" ] && [ "$(printf '%s\n' "$cmd_serials" | grep -c .)" = 1 ] && SERIAL=$cmd_serials
if [ $phone = 1 ] && [[ " $* " =~ (adb[^|]*[[:space:]]install|installDebug|installRelease) ]]; then
  target=${SERIAL:-$cmd_serials}
  if [ -z "$target" ] || [ "$(printf '%s\n' "$target" | wc -l)" != 1 ]; then
    echo "device: refused – an install needs exactly one phone serial: could not check for a running tour."
    [ "$dev" = pixel ] && echo "  Put the test Pixel's serial (adb devices -l) into ~/.config/onpath/device-pixel.txt – one line, not in the repo."
    exit 3
  fi
  if ! command -v adb >/dev/null; then echo "device: refused – adb not found: could not check for a running tour."; exit 3; fi
  svc=$(adb -s "$target" shell dumpsys activity services com.onpath.app 2>/dev/null); src=$?
  if [ $src != 0 ] || ! printf '%s' "$svc" | grep -q "ACTIVITY MANAGER"; then
    echo "device: refused – could not ask $target whether a tour is recording."; exit 3
  fi
  if printf '%s' "$svc" | grep -q RecordingService; then
    echo "device: refused – a tour is recording on that phone (RecordingService). No install now (owner rule)."; exit 3
  fi
fi

mkdir -p "$WORK" 2>/dev/null
LOCK=$WORK/$dev.lock
[ "$dev" = usb ] && LOCK=$WORK/usb-$SERIAL.lock
if ! command -v flock >/dev/null; then echo "device: ⚠ flock missing – running without the $dev lock"; exec "$@"; fi
# an adb server started by the command would inherit fd 8 and keep the lock after we end: start it before
command -v adb >/dev/null && { adb start-server >/dev/null 2>&1 || true; } # expected: adb missing → the command fails itself
exec 8>>"$LOCK"
if ! flock -n 8; then
  holder=$(cat "$LOCK.info" 2>/dev/null || echo "another agent")
  if [ "$TRY" = 1 ]; then echo "device: $dev busy – $holder"; exit 75; fi
  echo "device: waiting for the $dev – $holder"
  if [ "$MAX" -gt 0 ]; then flock -w "$MAX" 8 || { echo "device: $dev still busy after ${MAX}s – giving up"; exit 75; }
  else flock 8; fi
fi
echo "$(who) since $(date '+%H:%M:%S'): $*" > "$LOCK.info"
# the command may take the same lock itself (release_rundgang.sh): tell it we hold it, else it waits for us forever
export ONPATH_DEVICE_HELD="$dev"
case "$dev" in
  emulator)
    export ONPATH_EMU_AVD=Rundgang ONPATH_EMU_PORT=5590
    # the one the command names, else the running one, else the one its scripts start
    SERIAL=$(printf '%s\n' "$cmd_serials" | grep -m1 '^emulator-')
    [ -n "$SERIAL" ] || SERIAL=$(adb devices 2>/dev/null | awk -v no="$EMU2" '$1 ~ /^emulator-/ && $1 != no && $2 == "device" && !s {s = $1} END {print s}')
    SERIAL=${SERIAL:-emulator-5590} ;;
  emulator2)
    # its own folder for logs and test output, the scripts write fixed names there
    export ONPATH_EMU_AVD=Rundgang2 ONPATH_EMU_PORT=${EMU2#emulator-} ANDROID_TMP="$WORK/emu-tmp2"
    mkdir -p "$ANDROID_TMP"; SERIAL=$EMU2 ;;
esac
# adb and Gradle without -s reach this phone too, also with two phones on USB
[ -n "$SERIAL" ] && export ANDROID_SERIAL="$SERIAL"
"$@"; rc=$?
: > "$LOCK.info"
exit $rc
