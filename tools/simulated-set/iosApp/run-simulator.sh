#!/bin/sh
# Run from any directory; the argument must name an already booted simulator.
set -eu
: "${1:?Usage: run-simulator.sh <booted simulator UDID>}"
cd "$(dirname "$0")/.."
udid=$1
xcrun simctl bootstatus "$udid"
lock="$HOME/.hermes/locks/phoenix-native-build-serial.lock"
mkdir -p "$(dirname "$lock")"
/usr/bin/lockf -k "$lock" ../../gradlew --max-workers=1 :shared:linkDebugFrameworkIosSimulatorArm64
framework=shared/build/bin/iosSimulatorArm64/debugFramework/SimulatedSetKit.framework
app=iosApp/build/SimulatedSet.app
mkdir -p "$app/Frameworks"
ditto "$framework" "$app/Frameworks/SimulatedSetKit.framework"
cp iosApp/Info.plist "$app/Info.plist"
sdk=$(xcrun --sdk iphonesimulator --show-sdk-path)
xcrun --sdk iphonesimulator swiftc -parse-as-library -target arm64-apple-ios16.0-simulator \
    -sdk "$sdk" -F "$app/Frameworks" -framework SimulatedSetKit \
    -Xlinker -rpath -Xlinker '@executable_path/Frameworks' iosApp/App.swift -o "$app/SimulatedSet"
codesign --force --sign - "$app/Frameworks/SimulatedSetKit.framework"
codesign --force --sign - "$app"
xcrun simctl install "$udid" "$app"
xcrun simctl launch --terminate-running-process "$udid" org.example.simulatedset
