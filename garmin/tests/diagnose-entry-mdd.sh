#!/usr/bin/env bash
# CI-only observer for the fenix7 single-test controls, never a suite verdict.
set -euo pipefail
: "${RUNNER_TEMP:?}" "${CONNECT_IQ_HOME:?}"
cd "$RUNNER_TEMP/maps/${1:?missing comparison arm}"
for file in probe.prg probe.prg.debug.xml; do test -s "$file"; done
source_file="$RUNNER_TEMP/entry/tests/Smoke.mc"
line=$(grep -nF 'logger.debug("SETUP_CONNECTIQ_SIMULATOR_SMOKE_EXECUTED")' "$source_file" | cut -d: -f1)
[[ $line =~ ^[0-9]+$ ]]
"$CONNECT_IQ_HOME/bin/simulator" &
simulator=$!
trap 'kill "$simulator" 2>/dev/null || true' EXIT
for ((i=0; i<60; i++)); do
    kill -0 "$simulator"
    if (: > /dev/tcp/127.0.0.1/1234) 2>/dev/null; then break; fi
    sleep 0.5
done
(( i < 60 )) || { printf 'Simulator port not ready\n' >&2; exit 1; }
# SDK 9.2.0 FileCommandHelper accepts run mode and test names after product.
# Queue commands on stdin; mdd may block at file/run. Retain partial output.
{
    printf 'file probe.prg probe.prg.debug.xml fenix7 tests simulatorSmoke\n'
    printf 'break %s:%s\nrun\n' "$source_file" "$line"
    sleep 10
    printf 'backtrace\ncontinue\n'
    sleep 5
    printf 'quit\n'
} | "$CONNECT_IQ_HOME/bin/mdd"
