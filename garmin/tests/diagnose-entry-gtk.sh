#!/usr/bin/env bash
# After-failure observer only. Each invocation owns its X display and D-Bus.
set -euo pipefail
: "${RUNNER_TEMP:?}" "${CONNECT_IQ_HOME:?}"
arm=${1:?missing arm}
[[ $arm == minimal || $arm == full ]]
[[ $(uname -m) == x86_64 ]]
prg="$RUNNER_TEMP/maps/$arm/probe.prg"
trace="$RUNNER_TEMP/gtk-$arm.log"
output="$RUNNER_TEMP/monkeydo-$arm.log"
sha256sum "$prg"
gdb -nx -batch -ex 'set disable-randomization off' -ex 'source garmin/tests/trace-gtk.py' \
    -ex run --args "$CONNECT_IQ_HOME/bin/simulator" >"$trace" 2>&1 &
observer=$!
cleanup() {
    kill "$observer" 2>/dev/null || true
    wait "$observer" 2>/dev/null || true
    tail -c 65536 "$trace"
}
trap cleanup EXIT
for ((i=0; i<60; i++)); do
    kill -0 "$observer"
    if (: > /dev/tcp/127.0.0.1/1234) 2>/dev/null; then break; fi
    sleep 0.5
done
(( i < 60 )) || { printf 'Simulator port not ready\n' >&2; exit 1; }
timeout -k 3s 60s "$CONNECT_IQ_HOME/bin/monkeydo" "$prg" fenix7 -t 2>&1 | tee "$output"
grep -Fq "GTK gtk_window_set_title b'CIQ Simulator" "$trace"
grep -Fq SETUP_CONNECTIQ_SIMULATOR_SMOKE_EXECUTED "$output"
grep -Eq '^Executing test simulatorSmoke([.( ]|$)' "$output"
grep -Eq '^PASSED \(passed=1, failed=0, errors=0\)[[:space:]]*$' "$output"
