---
name: verify-phoenix
description: Drive the Phoenix (Project Phoenix MP) phone app the way a user does and capture proof. Two harnesses: the real Android debug app on an emulator through the T3 device tools (agent-device), and the Robolectric + Compose host-test harness that renders production screens over a real MainViewModel with a fake trainer. Use it to prove a UI change, reproduce a reported screen, or check navigation before calling a Phoenix change done.
---

# Verify Phoenix

Phoenix controls a cable trainer over BLE. An emulator has no trainer, so the two harnesses split the work:

| Need | Harness |
| --- | --- |
| Launch, splash, tabs, Daily Routines, routine overview, Settings, anything reachable without a trainer | **Device**: the debug APK on an Android emulator, driven with `agent-device` |
| Set Ready → set → rest → next set, warm-up HUD, rest "Up next", back/swipe navigation during a workout | **Shell harness**: Robolectric host tests that render the production `NavGraph` or screen over a real `MainViewModel` and `FakeBleRepository` |

iOS shares the Compose UI (`shared/src/phoneMain`). No iOS simulator is driven by this skill; say so in the proof when a change is iOS-only.

## Launch

Device harness:

1. Build: `./gradlew -Pskip.supabase.check=true :androidApp:assembleDebug` (several minutes cold). Output: `androidApp/build/outputs/apk/debug/androidApp-debug.apk`, package `com.devil.phoenixproject.debug`. Check the exit code and the APK's timestamp; a build piped through `tail` reports the pipe's status, not Gradle's.
   - `Timeout waiting to lock journal cache (~/.gradle/caches/journal-1)` means another project's Gradle daemon holds the shared cache. Don't stop it. Build with a private home that reads dependencies from the shared cache: `export GRADLE_USER_HOME=$HOME/.cache/phoenix-gradle GRADLE_RO_DEP_CACHE=$HOME/.gradle/caches`, after hard-linking the wrapper once: `mkdir -p $HOME/.cache/phoenix-gradle/wrapper/dists && cp -al $HOME/.gradle/wrapper/dists/gradle-9.8.2-bin $HOME/.cache/phoenix-gradle/wrapper/dists/` (match the version in `gradle/wrapper/gradle-wrapper.properties`). The first build in that home compiles cold.
2. Open the emulator for this thread: `device_list`, then `device_open` with its `hostId` and `deviceId`. Keep the returned `agent-device` path; call it `$AD` below. It is bound to that device and session, so it takes no device flags. Never drive the device with `adb`/`simctl` UI commands.
3. Install and launch: `$AD install com.devil.phoenixproject.debug androidApp/build/outputs/apk/debug/androidApp-debug.apk`, then `$AD open com.devil.phoenixproject.debug --relaunch`.
4. Ready: `$AD snapshot -i` lists the bottom tabs `Analytics`, `Insights`, `Home`, `Profile`, `Settings`. A fresh install first shows the splash (about 2 s), then Home.

Shell harness: no launch. Each test class builds its own `RoutineCompleteRuntimeFixture` (`shared/src/androidHostTest/.../presentation/screen/RoutineCompleteRuntimeHarness.kt`), which wires a real `MainViewModel` to the fakes in `commonTest/testutil`. `RoutineCompleteFullShellNavigationTest` shows how to render the production `NavGraph` with Koin and drive routes.

## Doctor

Run before driving and whenever something looks off:

```bash
.claude/skills/verify-phoenix/doctor.sh "$AD"
```

It checks the APK exists and is newer than the last commit, the package is installed with the same version, and the app process is up. It prints `OK` lines or the first failure. It changes nothing.

## Drive

Device: `$AD snapshot -i` gives `@eN` refs from the accessibility tree; press with `$AD press @eN --settle`. Refs renumber after every navigation, so look them up by label each time:

```bash
ref() { "$AD" snapshot -i 2>/dev/null | grep -m1 "$1" | grep -o "@e[0-9]*"; }
"$AD" press "$(ref '"Home"')" --settle
"$AD" press "$(ref 'Open Routines')" --settle
```

Prefer the labels in [features/](features/README.md) over coordinates. `$AD back --settle` is system back, `$AD scroll down` scrolls the focused list. Screenshots: `$AD screenshot <path>` or the `device_screenshot` tool. Save the `snapshot -i` lines next to each screenshot as the text proof of state.

Shell harness: add or run a test under `shared/src/androidHostTest`.

```bash
./gradlew -Pskip.supabase.check=true :shared:testAndroidHostTest --tests '*DailyRoutinesPlanUiTest*'
```

Use `@Config(sdk = [34], qualifiers = "w402dp-h874dp-xxhdpi")` (iPhone 17 Pro point size) and `@GraphicsMode(NATIVE)`. Drive with `onNodeWithText`/`onNodeWithContentDescription` and `performClick`; for system back use `Espresso.pressBack()` or `rule.activity.onBackPressedDispatcher.onBackPressed()` inside `rule.runOnIdle`. A test file that needs the full shell copies the Koin module from `RoutineCompleteFullShellNavigationTest`.

## Evidence

- Device screenshots go to `/tmp/verify-phoenix/<run-id>/`. Name each after the step (`01-daily-routines.png`).
- Shell harness screenshots: `rule.onRoot().captureToImage().asAndroidBitmap().compress(PNG, 100, out)` into `shared/build/reports/ux-fix/<name>.png`. `println("EVIDENCE|<feature>|...")` lines land in the Gradle test report under `shared/build/test-results/testAndroidHostTest/`.
- Prove the action and the result: the screen before, the user action, the screen after, plus the state behind it (route, `routineFlowState`, saved rows) when the change is about state.
- A test that pokes coordinator state directly to set up a precondition is fine; the behavior under test must go through the screen (a click, a back press), not a setter.
- Never commit screenshots, TestFlight attachments or personal data. Evidence stays under `/tmp` and `build/`.

## Cleanup

- Device: `$AD close` closes the app and ends the agent-device session. It stops the emulator only if this session booted it; an emulator that was already running stays up. Then `device_close` removes it from the Device panel. Never uninstall from a shared emulator: the debug app on `ObeliskMiner` holds routines other runs rely on, and uninstalling deletes them. `install` over the existing app keeps its data.
- Shell harness: nothing runs after the test JVM exits.
- Evidence under `/tmp/verify-phoenix/` and `shared/build/reports/ux-fix/` survives cleanup.

## Helpers

- `doctor.sh <agent-device-path>`: read-only readiness check (above).
