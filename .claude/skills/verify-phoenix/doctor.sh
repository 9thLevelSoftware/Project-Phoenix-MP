#!/usr/bin/env bash
# Read-only readiness check for the verify-phoenix device harness.
# Usage: doctor.sh <agent-device-path>
set -uo pipefail

ad="${1:-}"
pkg="com.devil.phoenixproject.debug"
root="$(git rev-parse --show-toplevel)"
apk="$root/androidApp/build/outputs/apk/debug/androidApp-debug.apk"

fail() { echo "FAIL $*"; exit 1; }

[ -n "$ad" ] && [ -x "$ad" ] || fail "agent-device path missing; call device_open and pass its command path"
[ -f "$apk" ] || fail "no debug APK at $apk; run ./gradlew -Pskip.supabase.check=true :androidApp:assembleDebug"

apk_time=$(stat -c %Y "$apk")
code_time=$(git -C "$root" log -1 --format=%ct -- . ':!.claude' ':!docs')
[ "$apk_time" -ge "$code_time" ] || fail "APK is older than the last code commit ($(git -C "$root" log -1 --format=%h -- . ':!.claude' ':!docs')); rebuild"
[ -z "$(git -C "$root" status --porcelain -- shared androidApp)" ] || echo "WARN uncommitted app changes; the APK may not include them"
echo "OK apk $(date -d "@$apk_time" '+%F %T') newer than the last code commit"

apps="$("$ad" apps 2>&1)" || fail "agent-device apps failed: $apps"
grep -q "$pkg" <<<"$apps" || fail "$pkg not installed; run: $ad install $pkg $apk"
echo "OK $pkg installed"

snap="$("$ad" snapshot 2>&1)" || fail "snapshot failed (open the app first: $ad open $pkg): $snap"
grep -q "$pkg\|Home\|Settings\|PROJECT PHOENIX" <<<"$snap" || fail "foreground app is not Phoenix; run: $ad open $pkg"
echo "OK Phoenix in foreground"
