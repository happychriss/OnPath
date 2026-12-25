#!/usr/bin/env bash
# Does an APK hold code of „OnPath Test“ (app/src/debug)? Looks for every class file there in the APK's dex files.
#   tools/dev/no_debug_code.sh <apk>    exit 0 = none, 1 = found (named), 2 = cannot tell
# play_bundle.sh runs it on the Play build. The proof that it sees the code: on an „OnPath Test“ APK it must exit 1.
set -uo pipefail
APK=$(realpath "${1:?usage: no_debug_code.sh <apk>}") || exit 2
cd "$(dirname "$0")/../.." || exit 2
SRC=app/src/debug/java
CLASSES=$(cd "$SRC" 2>/dev/null && find . \( -name '*.kt' -o -name '*.java' \) | sed 's|^\./||; s|\.[a-z]*$||' | sort)
[ -n "$CLASSES" ] || { echo "no_debug_code: no classes in $SRC – nothing to look for" >&2; exit 2; }
TMP=$(mktemp -d) || exit 2
trap 'rm -rf "$TMP"' EXIT
unzip -qo "$APK" 'classes*.dex' -d "$TMP" || { echo "no_debug_code: no dex files in $APK" >&2; exit 2; }
FOUND=0
for c in $CLASSES; do
  if grep -aqF "L$c" "$TMP"/classes*.dex; then echo "found: $c"; FOUND=1; fi
done
exit $FOUND
