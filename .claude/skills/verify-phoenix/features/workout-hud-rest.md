# Workout HUD and rest

During a set the HUD shows the exercise, `Set X / Y`, the set type, the rep counter (warm-up `n / 3`, then working reps against the target) and the load gauge. Between sets the rest screen counts down and shows what's next: the next exercise, its mode, and which set comes next (`Set 1 of 2`).

## Sub-features

- `hud-warmup` shows `WARMUP n / 3` until the warm-up reps are done.
- `hud-working` shows the working counter and `n / target`.
- `rest-up-next` shows the next exercise, its mode and `Set X of Y`.
- `rest-controls` shows `+30s`, `Pause`, `Reset`, `Skip Rest`, `End Workout`.

## How to get to it (user POV)

- Start a cable set from Set Ready with a trainer connected. The rest screen follows each set while sets remain.

## Driving it with the shell harness

No trainer on the emulator, so these run as host tests that render the production `WorkoutTab`:

- **Warm-up.** `UxWorkoutHudTest` renders `WorkoutTab` with `Scenario.WARMUP` (`RepCount(warmupReps = 1, isWarmupComplete = false)`); the counter reads `1 / 3`.
- **Rest.** Render `WorkoutTab` with `WorkoutState.Resting(nextExerciseIndex = …, currentSet = …)` and a `loadedRoutine`; `Issue1360RestTimerUiTest` drives `RestTimerCard` directly.
- **Fit.** `UxWorkoutHudTest.smallPortrait|portrait|landscape|largeLandscape` render every HUD scenario at several text scales and fail on any clipped or overlapping text.
- **Run.** `./gradlew -Pskip.supabase.check=true :shared:testAndroidHostTest --tests '*UxWorkoutHudTest*'`. PNGs: `shared/build/reports/ux-fix/hud-*.png`.

## Gotchas

- `WorkoutState.Resting.currentSet` is the 0-based index of the next set, not the one just finished.
- The rest screen's reps slider edits the next set only.
- Echo sets still carry a rep target; only Just Lift has none.
