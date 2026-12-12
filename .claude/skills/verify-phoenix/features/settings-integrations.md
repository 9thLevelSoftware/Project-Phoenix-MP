# Settings integrations

Settings opens with My integrations: Fitness hub, Routine feed and Health Connect (Apple Health on iOS) with a status line each, plus `Health settings & CSV import/export`.

## Sub-features

- `integrations-status` shows each row's status (`Not set up`, `Off`, last sync).
- `integrations-health` opens Health settings from the Health Connect row.
- `integrations-more` opens the Integrations screen with CSV import/export.

## How to get to it (user POV)

- Tap the `Settings` tab.

## Driving it with agent-device

Preconditions:

- Any build. A build without `fitness.hub.*` or `routine.feed.*` in `local.properties` shows both as `Not set up`.

- **Open.** Press the `Settings` tab. The snapshot lists `Health Connect, Off` (or its current state) and `Health settings & CSV import/export`.
- **Proof.** Screenshot; the card titled `My integrations` lists Fitness hub, Routine feed and Health Connect.

## Gotchas

- Status rows that aren't configured are plain text, not buttons, so they have no snapshot ref; read them from the screenshot.
- Routine feed status is device-wide, not per profile.
