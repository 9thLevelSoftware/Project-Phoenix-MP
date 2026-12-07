---
name: phoenix-design-system
description: Project Phoenix's "Phoenix Rising" design system, with its rules for building phone UI. Use before designing a screen, adding or restyling a composable, writing user-visible copy, reviewing a UI change, or making an HTML mockup or prototype of the app. Covers colour roles, type, shapes, spacing, motion, icons, copy rules, and the shared Phoenix* Compose components.
---

# Phoenix design system

The design system lives in `docs/design-system/`. Read the files in this order:

1. `docs/design-system/README.md`: scope, precedence, and what each file is.
2. `docs/design-system/compose.md`: the rules for production Compose code, and where each token and component lives in Kotlin.
3. `docs/design-system/reference/readme.md`: the brand guide (copy rules, visual foundations, iconography).

The Kotlin theme (`shared/src/phoneMain/kotlin/com/devil/phoenixproject/ui/theme/`) and the shared components (`presentation/components/PhoenixHomeComponents.kt`) are the source of truth. When `docs/design-system/reference/` disagrees with them, the code wins.

## Production Compose: the rules most often broken

- Colours come from `MaterialTheme.colorScheme`, `AccessibilityTheme.colors`, `DataColors` or `SupersetTheme`. No hex literals and no `Color.White`/`Black`/`Red`/`Green`/`Gray`: dynamic colour and the light theme won't follow them.
- Don't call `isSystemInDarkTheme()`; `PhoenixTheme` resolves the user's System/Light/Dark choice.
- Surfaces are flat: no card borders or elevation. Depth comes from the surface roles (`surfaceContainer` for rows and groups, `surfaceContainerHigh` for controls, `surfaceContainerHighest` for summary cards).
- Build screens from the shared components: `PhoenixScreenBackground`, `PhoenixScreenDefaults`, `PhoenixSectionTitle`, `PhoenixMutedText`, `PhoenixActivityRow`, `PhoenixNavRow`, `PhoenixGroupCard`, `PhoenixFlatCard`, `AnimatedActionButton`, `PhoenixButton`, `PhoenixSegmentedControl`, `PhoenixFilterPill`, `PhoenixModalDialogFrame`. Not `ExpressiveCard`.
- Only scale values: `MaterialTheme.typography`, `MaterialTheme.shapes`, `PhoenixActionShape`/`PhoenixPrimaryActionShape`, `Spacing`. Touch targets are at least 48dp, and animations snap when `reduceMotion` is on.
- Every visible string goes into `strings.xml` and all five translations. Title Case for actions and titles, sentence case with a full stop for status, " • " between metadata, no emoji or exclamation marks. Loads are labelled per cable.

## Mockups and prototypes

For a throwaway HTML mock, copy what you need from `docs/design-system/reference/` (`styles.css`, `tokens/`, `assets/phoenix_logo.png`, and `_ds_bundle.js` for the React components) into your own output folder, or link to it. Use `var(--…)` tokens and the `ph-*` classes, never raw hex or px values. `reference/ui_kits/app/index.html` shows the Home screen built this way, and `reference/_adherence.oxlintrc.json` lists the allowed component props. Dark is the default theme; set `data-theme="light"` on `<html>` for light. Serve pages over HTTP to view them: the React pages fail as `file://` URLs.

If you are asked to design something without further detail, ask what screen or flow it is for, whether it is a mock or production code, and which existing screen it sits next to.
