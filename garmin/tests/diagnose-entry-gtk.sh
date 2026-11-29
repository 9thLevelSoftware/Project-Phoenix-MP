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
# Report each status before cleanup prints the trace. Any failure still rejects the arm.
set +e
timeout -k 3s 60s "$CONNECT_IQ_HOME/bin/monkeydo" "$prg" fenix7 -t 2>&1 | tee "$output"
pipeline=("${PIPESTATUS[@]}")
set -e
printf 'arm=%s monkeydo_with_timeout=%s tee=%s\n' "$arm" "${pipeline[@]}"
rc=${pipeline[1]}
if (( rc == 0 )); then rc=${pipeline[0]}; fi
check() {
    local name=$1 status=0
    shift
    grep "$@" || status=$?
    printf 'arm=%s check=%s status=%s\n' "$arm" "$name" "$status"
    if (( rc == 0 )); then rc=$status; fi
}
check main_title -Fq "GTK gtk_window_set_title b'CIQ Simulator" "$trace"
check marker -Fq SETUP_CONNECTIQ_SIMULATOR_SMOKE_EXECUTED "$output"
check execution -Eq '^Executing test simulatorSmoke([.( ]|$)' "$output"
check summary -Eq '^PASSED \(passed=1, failed=0, errors=0\)[[:space:]]*$' "$output"
exit "$rc"
