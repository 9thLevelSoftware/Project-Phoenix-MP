# Phoenix verification map

The maintained source for verifying what a Phoenix user sees. Read this index, then use the matching feature file as the recipe.

## Baseline preconditions

- Device harness: a debug APK built from the commit under test, installed on an emulator opened with `device_open`; `doctor.sh "$AD"` prints three `OK` lines.
- The emulator has no trainer. The top bar shows `Click to Connect`, and anything that needs a connected trainer (starting a cable set) belongs to the shell harness.
- Shell harness: `./gradlew -Pskip.supabase.check=true :shared:testAndroidHostTest --tests '<class>'` from the repo root.

## Driving conventions

- Device: refs come from `$AD snapshot -i`; re-snapshot after every navigation, since refs renumber. Tabs are groups named `Analytics`, `Insights`, `Home`, `Profile`, `Settings`; the top-bar back is the button `Back`.
- Shell: render production composables (`NavGraph`, `WorkoutTab`) at `w402dp-h874dp` and act through text and content descriptions.
- Set up preconditions any way you like; perform the behavior under test through the UI.

## Proof and skip reporting

- Device proof: a screenshot before and after the action, plus the `snapshot -i` lines that name the state.
- Shell proof: the passing test, its PNGs in `shared/build/reports/ux-fix/`, and any `EVIDENCE|` lines.
- An iOS-only behavior (edge swipe, HealthKit, the watch) can't be driven here. Prove the shared code path in the shell harness and list the iOS check as unverified.

## Features

- [Launch and splash](./launch-splash.md): cold start, the splash mark, landing on Home.
- [Daily Routines](./daily-routines.md): the routine list, expanding a routine, starting it, CSV import.
- [Routine flow and back](./routine-flow.md): overview, Set Ready, and back/swipe between them.
- [Workout HUD and rest](./workout-hud-rest.md): warm-up and working counters, the rest screen's Up next.
- [Settings integrations](./settings-integrations.md): My integrations rows and their status lines.
