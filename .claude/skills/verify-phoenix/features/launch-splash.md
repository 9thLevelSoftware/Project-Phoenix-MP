# Launch and splash

A cold start shows the splash (the phoenix mark over "PROJECT PHOENIX") for about two seconds, then Home with its four workout entries.

## Sub-features

- `splash-mark` shows the logo over the dark background with ember particles.
- `splash-home` hands off to Home without a blank frame.

## How to get to it (user POV)

- Launch the app from the launcher, or relaunch it after it was killed.

## Driving it with agent-device

Preconditions:

- The debug APK under test is installed.

- **Cold start.** Run `$AD open com.devil.phoenixproject.debug --relaunch` and immediately `$AD screenshot /tmp/verify-phoenix/<run>/01-splash.png`. The screenshot shows the splash mark and "PROJECT PHOENIX".
- **Home.** Wait two seconds and run `$AD snapshot -i`. It lists `Open Single Exercise workout`, `Open Routines`, `Open Training Cycles`, `Open Just Lift`.

## Gotchas

- The splash animates in. A screenshot taken in the first ~300 ms can show the mark faded; take a second one if the first is blank.
- Android 12+ shows the system splash (launcher icon) before the Compose splash. Don't mistake one for the other.
