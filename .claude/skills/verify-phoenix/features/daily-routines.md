# Daily Routines

The routine list: routines planned for today and the week (when dated), then the Library. Each card expands to its exercises and the start buttons. CSV import sits on the Library header once routines exist, and floats above the `+` button only when the list is empty.

## Sub-features

- `routines-list` lists every routine with its exercise count and estimated time.
- `routines-expand` expands a card to its exercises and `Start Workout`.
- `routines-start` opens the routine overview.
- `routines-import` opens the CSV file picker from the Library header.
- `routines-fab` keeps `Add new routine` clear of the last card's controls.

## How to get to it (user POV)

- Home → `Open Routines`.

## Driving it with agent-device

Preconditions:

- At least one routine exists. The shared emulator `ObeliskMiner` already has `Pull and Rope (Dec 1)` and others; never delete them.

- **Open.** Run `$AD press <ref of "Home">`, then the ref of `Open Routines`. The snapshot lists one group per routine, named `<name>, <n> exercises • <m>m (est.), Expand`.
- **Expand.** Press the routine's group. Its name changes to `…, Collapse, 1. <exercise>, <sets>x<reps>, …` and `Start Workout`, `Start Active Recovery…`, `Start Heavy Deload…` appear.
- **Start.** Press `Start Workout`. The overview opens (see [routine-flow](./routine-flow.md)).
- **Import placement.** Scroll to the bottom (`$AD scroll down`) and screenshot. The upload icon `Import routines from CSV` sits on the `Library` header row, not over a card; the `Add new routine` button sits below the last card's chevron.

## Gotchas

- Tapping a card expands it; it does not start the routine.
- A build older than Dec 10 2026 shows import as a floating button above `+`. Check the build before judging the layout.
- With a routine feed configured, foreground entry can rename or replace routines mid-run.
