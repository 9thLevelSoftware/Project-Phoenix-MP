# Simulated set test host

This is its own Gradle build. Neither app is Phoenix: each starts only the local simulated fixture. The repository wrapper supplies Gradle, not production modules or settings. Run these commands on macOS from the repository root, with a JDK 17+ suitable for AGP, Android SDK platform 37 and platform-tools (`adb`) installed. Set `JAVA_HOME` and `ANDROID_HOME` to those installations. Building for the first time requires dependency downloads; the fixture itself needs no network or trainer.

```sh
cd tools/simulated-set
mkdir -p "$HOME/.hermes/locks"
LOCK="$HOME/.hermes/locks/phoenix-native-build-serial.lock"
# Common fixture tests on the JVM via the standalone Android target:
/usr/bin/lockf -k "$LOCK" ../../gradlew --max-workers=1 :shared:testAndroidHostTest
```

## Android emulator

Boot one API 26+ emulator and verify it is the only target in `adb devices` (or export `ANDROID_SERIAL` for your target).

```sh
/usr/bin/lockf -k "$LOCK" ../../gradlew --max-workers=1 :androidApp:assembleDebug
adb install -r androidApp/build/outputs/apk/debug/androidApp-debug.apk
adb shell am start -n org.example.simulatedset/.MainActivity
```

## iOS Simulator (Apple silicon)

Use full Xcode with an installed iOS 16+ Simulator runtime. Do not run native builds with low free disk space. From `tools/simulated-set`, pick an available iPhone UDID, boot it if necessary, then run:

```sh
xcrun simctl list devices available
read -r UDID  # paste the simulator UUID and press Return
xcrun simctl bootstatus "$UDID" -b
open -a Simulator
sh iosApp/run-simulator.sh "$UDID"
```

The script builds the isolated debug framework, links the UIKit launcher, ad-hoc signs the simulator bundle, installs it and launches `org.example.simulatedset`. It does not build a physical-device or distribution app.
