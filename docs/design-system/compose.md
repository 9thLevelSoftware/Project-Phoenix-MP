# Building Phoenix UI in Compose

Rules for production UI in `shared/src/phoneMain`, and where each token and component of the [design system](README.md) lives in Kotlin. Where this file and `reference/` disagree, this file and the code win.

Kotlin paths below (`ui/…`, `presentation/…`) are relative to `shared/src/phoneMain/kotlin/com/devil/phoenixproject/`. Other paths are relative to the repo root, except `reference/…`, which is this folder's export.

## Rules

1. **Take every colour from the theme, never from a hex literal.** Use `MaterialTheme.colorScheme.<role>`. For status, use `AccessibilityTheme.colors`; for data series, `DataColors` and `SupersetTheme` (see the mapping below). The user can turn on Material You dynamic colour (`PhoenixTheme(dynamicColorEnabled = true)`), which replaces the whole scheme, and light and dark resolve to different values. A hex literal follows neither, and neither does `Color.White`, `Color.Black`, `Color.Red`, `Color.Green` or `Color.Gray`. The existing literals (flame effects, connection pill, brand line, profile colours, OAuth logos) are deliberate; don't add new ones.
2. **Status colours are never orange.** Orange is `primary`. Success, warning, error and info come from `AccessibilityTheme.colors`, which also holds darker light-theme values that meet WCAG AA.
3. **Build depth by stepping up the surface roles, not with shadows or opacity.** The screen sits on the gradient backdrop, whose base is `surfaceContainerLowest`. On top of it, rows and group cards use `surfaceContainer`, controls and the bottom bar `surfaceContainerHigh`, and summary cards `surfaceContainerHighest`.
4. **Keep it flat.** Realigned screens have no card borders and no card elevation. The only shadow is 3dp under primary and fire action buttons. Hairline borders (1dp, `outlineVariant` at 65%) belong to secondary buttons, segmented tracks, filter pills and text fields, all of which draw their own. Don't use `ExpressiveCard` or `PhoenixSectionCard` for new work: neither has a call site, and their border and elevation are the pre-realignment look. The KDoc in `ExpressiveComponents.kt` still recommends `ExpressiveCard`; it is out of date.
5. **Don't branch on `isSystemInDarkTheme()`.** The user picks System, Light or Dark (`ThemeMode`) and `PhoenixTheme` resolves it; the colour roles already differ per theme. If a composable really must know, test `MaterialTheme.colorScheme.background.luminance() < 0.5f`, as `ui/theme/ThemeHelpers.kt` does. `ThemeModeUiContractGuardTest` guards the theme wiring.
6. **Use the shared components** (table below) before writing a new one. If you need a variant, extend the shared component rather than copying its styling into a screen.
7. **Lay out screens the way Home does.** Put `PhoenixScreenBackground` at the root, then a single column with `PhoenixScreenDefaults.ContentPadding` (20dp sides), sections spaced by `PhoenixScreenDefaults.SectionSpacing` (14dp), rows by `RowSpacing` (8dp), and content capped at `MaxContentWidth` (720dp) and centred. `presentation/screen/SettingsTab.kt` is a typical example. The shell (`presentation/screen/EnhancedMainScreen.kt`) owns the top bar and bottom navigation: a screen doesn't draw its own, and adds top-bar buttons with `TopBarActions { }`.
8. **Use only the type scale.** `MaterialTheme.typography.<style>`, `workoutCounterStyle` for rep and countdown numbers, `labelAllCaps` or `labelSmallAllCaps` for all-caps headers. Don't set a `fontFamily` (the app uses the system font) and don't set sizes inline.
9. **Use only the shape and spacing scales.** Shapes: `MaterialTheme.shapes.*` (8/12/20/28/32dp), `PhoenixActionShape` (18dp) for buttons and fields, `PhoenixPrimaryActionShape` (24dp) for primary buttons, `CircleShape` for pills and dots. Don't add new `RoundedCornerShape(N.dp)` literals. Spacing: `Spacing.*` on an 8dp grid, plus `PhoenixScreenDefaults`.
10. **Every tappable element is at least 48dp** in both directions, including the touch area around smaller visuals (pills are 40dp inside a 48dp target).
11. **Respect accessibility settings.** When `LocalPlatformAccessibilitySettings.current.reduceMotion` is true, animate with `snap()` or not at all. Under large font scales or bold text, `isCompactAccessibilityLayout()` returns true: stack rows instead of squeezing them. For width, use `LocalWindowSizeClass`. Don't make anything depend on hover: this is a touch UI.
12. **Icons are Material Icons** from `androidx.compose.material.icons`: `Icons.Default.*` (Filled), `Icons.AutoMirrored.Filled.*` for directional glyphs such as `ArrowBack`, `Icons.Outlined.FitnessCenter`. No emoji, and no custom drawables for anything Material Icons already covers. Give an icon `contentDescription = null` when its parent already carries the label.
13. **Every visible string is a resource.** Add it to `shared/src/commonMain/composeResources/values/strings.xml` and to all five translations (`values-de`, `-es`, `-fr`, `-it`, `-nl`). `ComposeResourceStringsTest` fails on a missing key, an extra key or a placeholder mismatch. Write plain apostrophes, never `\'`. There are no `<plurals>`: singular and plural are separate strings.
14. **Follow the copy rules** in `reference/readme.md` ("Content fundamentals"). Title Case for buttons, tabs and screen titles. Sentence case with a full stop for status and empty states. Join metadata with " • ". Use the single "…" character. No emoji, exclamation marks or "we".
15. **Label loads.** Weights are per cable (see `CLAUDE.md`); say so with the existing strings (`label_per_cable`, `weight_kg_per_cable`, `hud_weight_per_cable_label`). Only Just Lift's live two-cable reading is "Total load". Bodyweight loads keep their unit without "/cable".

## Tokens in Kotlin

### Colour

| Reference token | Compose |
| --- | --- |
| Material 3 roles: `--primary`, `--on-primary`, `--primary-container`, `--secondary*`, `--tertiary*`, `--background`, `--surface*`, `--error*`, `--outline*` | `MaterialTheme.colorScheme.<role>`, in camelCase (`--surface-container-high` → `surfaceContainerHigh`). Defined in `ui/theme/Theme.kt` from `ui/theme/Color.kt` |
| `--success`, `--on-success`, `--signal-success`, `--signal-warning`, `--signal-error` | `AccessibilityTheme.colors.success`, `.onSuccess`, `.warning`, `.error` (`ui/theme/AccessibilityColors.kt`) |
| `--signal-info` | `AccessibilityTheme.colors.info` |
| `--forge-green` | `AccessibilityTheme.colors.connectedGreen` (its dark value is `ForgeGreen`) |
| (not in the reference) velocity zones, rep quality, asymmetry | `velocityZoneColor(zone)`, `qualityScoreColor(score)`, `AccessibilityTheme.colors.asymmetry*` |
| `--data-volume`, `--data-intensity` | `DataColors.Volume`, `DataColors.Intensity`. Fixed across themes |
| `--superset-indigo`, `-pink`, `-green`, `-amber` | `SupersetTheme.colorForIndex(index)`. Fixed across themes |
| `--flame-orange`, `-yellow`, `-red` | `FlameOrange`, `FlameYellow`, `FlameRed`. Only for Just Lift and celebrations |
| `--fire-base-*`, `--fire-spark-*`, `--fire-bg` | Private to `AnimatedActionButton(isFireButton = true)`. Use the button; don't recreate the effect |
| `--brand-grad` | Private to the shell's "Project Phoenix" line and `presentation/screen/SplashScreen.kt` |
| `--conn-blue`, `--conn-green`, `--conn-red` | Private to `ConnectionStatusIndicator` in `presentation/screen/EnhancedMainScreen.kt` |
| `--screen-bg` | `PhoenixScreenBackground { }`, or `screenBackgroundBrush()` for a custom container |
| `--celebration-bg` | `celebrationBackgroundBrush()` |
| `--primary-22` | `colorScheme.primary.copy(alpha = 0.22f)`: the selected fill of the nav capsule, segments and filter pills |
| `--primary-30` | `colorScheme.primary.copy(alpha = 0.3f)`: today's dot in the week strip |
| `--outline-variant-65` | `controlBorderColor()` (internal to `presentation/components`) |
| `--surface-row` | `surfaceContainer` (`PhoenixRowSurface`, `PhoenixGroupCard`) |
| `--surface-card` | `surfaceContainerHighest` (`PhoenixFlatCard`) |
| `--surface-chrome-top`, `--surface-chrome-bottom` | `surface` and `surfaceContainerHigh`, behind `phoenixTopAppBarContainerColor()` and `phoenixBottomNavigationContainerColor()` in `presentation/theme/PhoenixChromeColorContracts.kt` |
| `--slate-*` | No API. In the dark theme the slate steps are the roles: 950 `surfaceContainerLowest`, 900 `surface`/`surfaceContainer`, 800 `surfaceContainerHigh`, 700 `surfaceContainerHighest`/`outlineVariant`, 400 `onSurfaceVariant`/`outline`, 200 `onSurface` |

### Type

| Reference token | Compose |
| --- | --- |
| `--type-<style>` | `MaterialTheme.typography.<style>` (`--type-title-medium` → `titleMedium`). Defined in `ui/theme/Type.kt` |
| `--type-workout-counter` | `workoutCounterStyle` |
| `.ph-all-caps`, `--ls-all-caps` | `labelAllCaps`, `labelSmallAllCaps` |
| `.ph-section-title` | `PhoenixSectionTitle(text)` |
| `.ph-empty`, muted captions | `PhoenixMutedText(text)` |
| `--font-sans` | `FontFamily.Default`, which is the theme default; never set it |

### Shape, spacing and layout

| Reference token | Compose |
| --- | --- |
| `--radius-xs`, `-sm`, `-md`, `-lg`, `-xl` (8/12/20/28/32) | `MaterialTheme.shapes.extraSmall`, `.small`, `.medium`, `.large`, `.extraLarge` (`ui/theme/Shapes.kt`) |
| `--radius-action` (18) | `PhoenixActionShape` |
| `--radius-action-primary` (24) | `PhoenixPrimaryActionShape` |
| `--radius-full` | `CircleShape` |
| `--space-xs` … `--space-huge` (4/8/16/24/32/48) | `Spacing.extraSmall`, `.small`, `.medium`, `.large`, `.extraLarge`, `.huge` (`ui/theme/Spacing.kt`) |
| `--home-pad-x`, `--home-gap`, `--home-max-width` | `PhoenixScreenDefaults.HorizontalPadding`, `.SectionSpacing`, `.MaxContentWidth`; also `.ContentPadding` and `.RowSpacing` |
| `--action-h-primary`, `--action-h-shortcut` | `phoenixActionHeight(isPrimary)` (internal): 72/56dp at compact width, 76/60 medium, 80/64 expanded, 72 for both under large text. Home overrides to 72/60, or 56/48 on short screens |
| `--touch-min` | 48dp |
| `--top-bar-h`, `--bottom-nav-h` | Owned by the shell; don't reproduce |

### Elevation and motion

| Reference token | Compose |
| --- | --- |
| `--elev-3` | 3dp shadow on `AnimatedActionButton` (primary and fire) and `PhoenixButton` (primary). Nothing else gets a shadow in new work |
| `--elev-2`, `--elev-8` | Only the routine cards in `presentation/screen/RoutinesTab.kt` (`routineCardDefaultElevation()`: 2dp collapsed, 8dp expanded; `RoutineCardElevationContractTest` pins it) and the unused `ExpressiveCard`. Don't extend it to new surfaces |
| `--spring-bouncy` | `ExpressiveMotion.SpringBouncy` (emphasis), in `ui/theme/Material3Expressive.kt` |
| `--spring-snappy` | `ExpressiveMotion.SpringSnappy` (toggles); `SpringCollapseToZero` for scaling to 0 |
| `--press-scale-action` (0.97), icon pulse, rotate and tilt | Built into `AnimatedActionButton` via `iconAnimation = IconAnimation.PULSE`, `ROTATE` or `TILT` |
| `--press-scale-card` (0.95) | Only in the unused `ExpressiveCard` |
| `prefers-reduced-motion` | `LocalPlatformAccessibilitySettings.current.reduceMotion` |

## Components in Kotlin

All in `presentation/components/` unless noted.

| Reference | Compose |
| --- | --- |
| `ActionButton` (`primary`, `secondary`, `fire`) | `AnimatedActionButton(label, icon, onClick, isPrimary, isFireButton, iconAnimation, supportingText, heightOverride)` in `AnimatedActionButton.kt`. Full-width launch buttons. At most one fire button per screen, and it is reserved for Just Lift |
| (not in the reference) | `PhoenixButton(label, onClick, style = Primary / Secondary / Destructive, icon, loading)` in `PhoenixHomeComponents.kt`: for a progress state, a destructive action, or a button sharing a line with another control |
| `Card` (static) | `PhoenixFlatCard` for a static summary (`surfaceContainerHighest`); `PhoenixGroupCard` to group rows and controls (`surfaceContainer`) |
| `Card interactive` | Use a tappable row (`PhoenixNavRow`, `PhoenixActivityRow`) on a flat surface, not a bordered, elevated card |
| `ActivityRow` | `PhoenixActivityRow(title, details, dotColor, leadingIcon, showChevron, onClick)` |
| `CycleContextRow` | Home's private `CycleContextRow` in `presentation/screen/HomeScreen.kt`. For the same pattern elsewhere use `PhoenixNavRow(title, onClick, detail, leadingIcon)` |
| `WeekStrip` | Home's private `WeeklyComplianceStrip` in `presentation/screen/HomeScreen.kt` |
| `TopBar`, `SyncStatusIcon`, `ConnectionPill`, `BottomNav` | Private to `presentation/screen/EnhancedMainScreen.kt` (`SyncStatusIcon`, `ConnectionStatusIndicator`, `PhoenixBottomNavigationBar`). Screens add top-bar buttons with `TopBarActions { }` (`TopBarActions.kt`) |
| (not in the reference) row primitives | `PhoenixRowSurface`, `PhoenixStatusDot` |
| (not in the reference) selectors | `PhoenixSegmentedControl` (single choice); `ResponsiveSegmentedSelector` (in `PhoenixUiPrimitives.kt`, falls back to wrapping pills when compact); `PhoenixFilterPill` |
| (not in the reference) text fields | `OutlinedTextField(shape = PhoenixActionShape, colors = phoenixTextFieldColors())`, or `ConfirmEditTextField` |
| (not in the reference) dialogs and sheets | `PhoenixModalDialogFrame` (in `PhoenixUiPrimitives.kt`; the overload taking `confirmLabel`/`onConfirm` builds the action row for you), `PhoenixDialogActions`/`PhoenixDialogButton` (`PhoenixDialogActions.kt`), `DestructiveConfirmDialog`, `PhoenixSheetHeader` |
| (not in the reference) empty states | `EmptyState(icon, title, message, actionText, onAction)` in `EmptyStateComponent.kt`; for a single muted line, `PhoenixMutedText` |

## Where the reference is out of date

- **Interactive cards.** `reference/readme.md` and the `Card interactive` component describe a 2px border, 8dp elevation and a 0.95 press scale (`ExpressiveCard`). The realignment dropped that look: nothing uses `ExpressiveCard`, and new surfaces stay flat.
- **"Deeper screens drift from Home."** Not since the realignment PRs (#1454 to #1481): most screens now follow Home.
- **Button heights.** The reference gives Home's 72/60dp. Elsewhere, heights come from `phoenixActionHeight()` (see the table above).
- **Missing from the reference:** dynamic colour, the `AccessibilityTheme` palette (zones, quality, asymmetry, info), dialogs, sheets, fields, selectors, sliders, charts and the workout HUD. Use the code and the realigned screens as the reference for these.

## Checking a UI change

- Look at it in dark and light. If it touches the top bar, bottom bar or cards, also check it with dynamic colour on (`PhoenixChromeColorContracts.kt` and its tests guard issue #640).
- Look at it at 360dp width, at font scale 1.3, and in German (the longest strings), the conditions the realignment PRs were checked under.
- Run `./gradlew -Pskip.supabase.check=true :shared:testAndroidHostTest`. It includes `ComposeResourceStringsTest`, the theme contract tests in `shared/src/androidHostTest/.../presentation/theme/` (chrome colours, routine card elevation, theme mode) and the Robolectric render tests under `shared/src/androidHostTest/.../presentation/`.
