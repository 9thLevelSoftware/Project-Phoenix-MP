# Project Phoenix Design System

Project Phoenix is a free, community-built mobile app (Android + iOS, Kotlin Multiplatform / Compose) that gives owners of Bluetooth cable resistance trainers full local control of their machine. It is a "community rescue project" by 9th Level Software: no ads, no account, offline by default.

This system is built from the **app's Home screen** ("Choose Your Workout") and the shell around it, plus the theme files. Home is treated as the canonical expression of the "Phoenix Rising" theme; deeper screens (Settings and others) drift from it and are deliberately not recreated.

## Sources

- GitHub: https://github.com/9thLevelSoftware/Project-Phoenix-MP (branch `main`)
  - `shared/src/phoneMain/kotlin/com/devil/phoenixproject/presentation/screen/HomeScreen.kt` — Home layout
  - `.../presentation/components/AnimatedActionButton.kt` — launch buttons and fire effect
  - `.../presentation/components/ExpressiveComponents.kt` — card convention
  - `.../presentation/screen/EnhancedMainScreen.kt` — top bar, connection pill, sync icon, bottom navigation
  - `.../presentation/theme/PhoenixChromeColorContracts.kt` — chrome surface roles
  - `.../ui/theme/` — `Color.kt`, `Theme.kt`, `Type.kt`, `Shapes.kt`, `Spacing.kt`, `ThemeHelpers.kt`, `Material3Expressive.kt`, `DataColors.kt`, `SupersetTheme.kt`
  - `shared/src/commonMain/composeResources/values/strings.xml` — copy
  - `shared/src/commonMain/composeResources/drawable/phoenix_logo.png` — logo

Explore the repository's `presentation/components/` (87 composables) and `presentation/screen/` (49 screens) directly when designing beyond Home.

## Content fundamentals

- **Title Case for anything tappable or titling a screen:** "Start Workout", "Just Lift", "Single Exercise", "Choose Your Workout", "Recent Activity", "Click to Connect".
- **Sentence case with a full stop for status and empty states:** "No recent workouts yet.", "No routine assigned".
- **Labels are one or two words.** Tabs: Analytics, Insights, Home, Profile, Settings. Shortcuts: Routines, Cycles. Compact fallbacks exist for narrow bars (Connect, Retry, Rack, Logs, Portal).
- **Imperative and literal.** Buttons say what happens; no marketing voice, no exclamation marks, no "we". The user is addressed implicitly.
- **Metadata is joined with " • "**: "Day 3 • Legs • Leg Day A", "12 sets • 96 total reps", "Dec 1 • 6:42 PM". Ellipsis is the single character "…" ("Connecting…").
- **Singular/plural are separate strings:** "1 set" / "4 sets", "1 total rep" / "38 total reps".
- **Lifting vocabulary is used plainly:** routine, cycle, set, rep, superset, deload, 1RM, TUT.
- **Brand name:** "Project Phoenix" (app label "Phoenix"). It appears as a tiny gradient line under each screen title, not as a logo.
- **No emoji** in app UI. Accessibility descriptions are full sentences ("Connected to machine. Tap to disconnect").

## Visual foundations

- **Concept:** "Phoenix Rising" — high-energy fire grounded by slate. Dark theme is the reference; a light theme uses the same roles.
- **Colour:** Material 3 roles. Primary "Phoenix Flame" `#FF9149` (light `#BF360C`), secondary "Ember Gold" `#E2C446`, tertiary "Cooling Ash" `#6ED2FF`. Neutrals are blue-tinted slate (`#020617` → `#F8FAFC`), never pure grey. Status colours (green, amber, red) are intentionally not orange.
- **Surfaces:** depth comes from stepping up the slate scale, not from opacity or shadow: screen base 950, rows and top bar 900, nav and shortcut buttons 800, cards 700.
- **Backgrounds:** every screen sits on an opaque vertical gradient: slate-950 at top and bottom with a 12% primary wash at the midpoint. Celebration screens swap in the flame triplet. No images, patterns, textures or blur.
- **Type:** the platform system font (Roboto / SF). Material 3 Expressive scale, larger and bolder than stock: all display, headline and title-large styles are Bold; titles SemiBold; labels Medium; body Regular. A 120px Black counter style is reserved for rep and countdown HUDs. All-caps section labels add 1px tracking.
- **Shape:** rounder than stock Material: 8 / 12 / 20 / 28 / 32. Launch buttons use 24, shortcut buttons 18, the connection pill is a 32px stadium.
- **Buttons:** large full-width blocks, 72px primary and 56–60px shortcuts. Primary is solid orange with dark-brown ink; secondary is slate-800 with a 1px outline-variant hairline at 65%; the Just Lift button is a near-black ember gradient with live additive flame particles.
- **Cards:** static cards are flat slate-700 with 20px radius. Interactive cards add a 2px outline-variant border, 8dp elevation and a press spring.
- **Borders:** 1px hairlines on secondary buttons, 2px on interactive cards, 1px ring on today's dot. No dividers on Home; spacing separates groups.
- **Elevation:** minimal. 3dp under primary and fire buttons, 8dp on interactive cards, otherwise none. No inner shadows.
- **Motion:** spring-based. Press scales buttons to 0.97 (medium-bouncy) and cards to 0.95 (low-bouncy); icons pulse (0.94), rotate (18°) or tilt (−8°) on press only. The connecting pill sweeps a blue/green gradient once per second; the sync icon rotates. Everything snaps when reduce-motion is on.
- **Hover:** none; this is a touch UI. **Press:** scale-down plus the platform ripple.
- **Selection:** the active bottom tab gets a 22% primary capsule (28px radius) and primary ink, weight 600.
- **Transparency:** only as tints of primary (22%, 30%) and the 65% hairline. No blur anywhere.
- **Layout:** single column, 20px side padding, content capped at 720px and centred on tablets. 14px between sections, 10px inside the launch pad, 8px between shortcuts and list rows. Minimum touch target 48px. Fixed top bar (64px) and bottom nav (68px).
- **Data colours:** blue for volume, yellow for intensity; supersets cycle indigo, pink, green, amber. These do not change with theme.
- **Imagery:** only the phoenix logo. Exercise demo images exist elsewhere in the app but not on Home.

## Iconography

- **Material Icons** via Compose `material-icons`; almost all **Filled**, with **Outlined** used for `fitness_center`. Here they load as the Google Fonts icon fonts (`tokens/icons.css`) and render through the `Icon` component by ligature name.
- **Sizes:** 28 in primary buttons, 22 in shortcuts and nav, 20 in the top bar and streak pill, 18 for chevrons, 24 for the back arrow.
- **Colour:** inherits the content colour; orange for selected or accent (streak flame, active tab), muted slate-400 otherwise.
- **Home set:** play_arrow, local_fire_department, fitness_center, format_list_bulleted, loop, chevron_right, bar_chart, auto_awesome, home, person, settings, cloud_done, cloud_off, sync, arrow_back.
- **No custom SVG icons, no emoji, no PNG icons.** Unicode is limited to "•" separators and "…".
- **Logo:** `assets/phoenix_logo.png` (1024², transparent): a flame phoenix over steel-blue cable hardware. Used for the app icon and splash; inside the app the brand shows as text.

## Fonts

No font files ship; the app uses the system font. `--font-sans` is `system-ui`, so it resolves to the platform UI font (Roboto on Android, SF on Apple). If you need pixel parity with Android in a browser, supply Roboto.

## Index

- `styles.css` — entry point; imports everything in `tokens/`
- `tokens/` — `colors.css` (dark default + `[data-theme="light"]`), `typography.css`, `shape.css` (spacing, radii, elevation, motion), `icons.css`, `components.css` (`.ph-*` classes)
- `assets/phoenix_logo.png`
- `guidelines/` — specimen cards (Colors, Type, Spacing, Brand)
- `components/` — React primitives, listed below
- `ui_kits/app/` — Home screen recreation
- `thumbnail.html`, `SKILL.md`, `github.md`

### Components

Core (`components/core/`): Icon, ActionButton, Card

Shell (`components/shell/`): TopBar, ConnectionPill, SyncStatusIcon, BottomNav

Home (`components/home/`): CycleContextRow, WeekStrip, ActivityRow

### Intentional additions

- `Icon` — thin wrapper over the Material Icons font so glyphs are addressable by name.
- Shadows and spring curves are CSS approximations of Material elevation and Compose springs.
