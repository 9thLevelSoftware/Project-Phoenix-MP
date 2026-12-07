# Project Phoenix design system

The "Phoenix Rising" visual language of the phone app (Android and iOS, `shared/src/phoneMain`). Read this before designing a screen, changing a composable's look, or building a mockup.

## Read in this order

1. This file: scope, precedence, and what is in the folder.
2. [`compose.md`](compose.md): the rules for production Compose code, and where each design token and component lives in Kotlin. Read it before you touch a composable.
3. [`reference/readme.md`](reference/readme.md): the brand guide. Copy rules ("Content fundamentals"), visual foundations, iconography.
4. [`reference/tokens/`](reference/tokens/): exact values as CSS custom properties.
5. Rendered specimens, viewed in a browser (see "Two uses" for how to serve them): `reference/guidelines/*.html`, `reference/components/*/*.card.html`, and the Home screen kit `reference/ui_kits/app/index.html`.

## Precedence

1. **Kotlin is the source of truth.** The theme in `shared/src/phoneMain/kotlin/com/devil/phoenixproject/ui/theme/` and the shared components in `presentation/components/PhoenixHomeComponents.kt`, `PhoenixDialogActions.kt` and `PhoenixUiPrimitives.kt`. When `reference/` disagrees with the code, the code wins. Change the code only when the design itself is meant to change.
2. **[`compose.md`](compose.md)**, maintained in this repo. It records where the reference is out of date.
3. **`reference/`**, a generated export (see "Updating" below).

## Scope

- Covers the phone UI. The tvOS app (`tvosApp/`, `shared/src/tvosMain`) has its own UI and is not covered.
- The export was built from the Home screen and its shell on 2026-12-03. The same days, the realignment PRs (#1454 to #1481) moved Settings, Profile, Analytics, routines, cycles, dialogs, sheets, pickers and charts onto Home's design. So the reference readme's note that deeper screens "drift from it" is out of date: realigned screens follow it and are good examples to copy.
- Not in the export: dialogs and sheets, form fields, segmented controls, sliders, charts, the workout HUD, velocity-zone and rep-quality colours, and Material You dynamic colour. `compose.md` says where each lives in code.

## Two uses

**Production Compose.** Follow [`compose.md`](compose.md). Use the theme APIs and shared components. Never copy a hex value from the CSS into Kotlin.

**Mockups and prototypes (HTML).** Link `reference/styles.css`, use the `ph-*` classes and `var(--…)` tokens, and load the React components from `reference/_ds_bundle.js` (`reference/ui_kits/app/index.html` shows how). `reference/_adherence.oxlintrc.json` is the lint config for such mocks: no raw hex or px values, and only each component's declared props. The pages load React, ReactDOM and Babel from unpkg and the Material Icons font from Google Fonts, so they need network access. Serve the folder over HTTP to view them (for example `python3 -m http.server` run in `reference/`, then open `http://localhost:8000/ui_kits/app/index.html`): opened as `file://`, the Home kit fails because the browser blocks loading `HomeScreen.jsx`. The guideline pages work either way. Dark is the default theme; set `data-theme="light"` on `<html>` for light.

## What is in `reference/`

| Path | Contents |
| --- | --- |
| `readme.md` | Brand guide: copy rules, visual foundations, iconography, fonts |
| `SKILL.md` | The design tool's skill stub. The repo's skill is `.agents/skills/phoenix-design-system/` |
| `github.md` | Source files the export was built from, and the last sync time |
| `styles.css` | Entry stylesheet; imports everything in `tokens/` |
| `tokens/colors.css` | Slate, flame, signal, data and superset colours; Material 3 roles, dark default plus `[data-theme="light"]` |
| `tokens/typography.css` | Type scale (`--type-*`) and tracking (`--ls-*`) |
| `tokens/shape.css` | Spacing, Home layout sizes, radii, elevation, motion |
| `tokens/icons.css` | Material Icons font import |
| `tokens/components.css` | `ph-*` classes for the components below |
| `components/core/` | `Icon`, `ActionButton`, `Card` (JSX, `.d.ts` props, `.prompt.md` usage notes) |
| `components/shell/` | `TopBar`, `ConnectionPill`, `SyncStatusIcon`, `BottomNav` |
| `components/home/` | `CycleContextRow`, `WeekStrip`, `ActivityRow` |
| `guidelines/` | Specimen pages: colours, type, spacing, radii, elevation, motion, brand |
| `ui_kits/app/` | Interactive Home screen inside the app shell |
| `assets/phoenix_logo.png` | The logo; same bytes as `shared/src/commonMain/composeResources/drawable/phoenix_logo.png` |
| `_ds_bundle.js`, `_ds_manifest.json`, `thumbnail.html`, `.thumbnail` | Design-tool build output: compiled components, index, cover image |

## Updating `reference/`

`reference/` is a verbatim export from the design tool. Replace the whole folder with a new export rather than editing single files, so the next export does not silently undo a hand fix. After replacing it:

1. Diff `reference/tokens/*.css` against the Kotlin theme files listed in `reference/github.md`.
2. Re-check the "Where the reference is out of date" list in `compose.md` and update it.
