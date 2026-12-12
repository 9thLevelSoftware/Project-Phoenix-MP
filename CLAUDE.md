# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) and other coding agents (`AGENTS.md` points here) when working with code in this repository.

## Working Rules

- BEFORE ANYTHING ELSE: check the portal sibling `../Phoenix-portal` (Edge Functions in `supabase/functions/`, schema in `supabase/migrations/`) for how a feature is implemented on the other side before troubleshooting or changing it. Mobile and portal share a parity-critical contract (see Sync Architecture below).
- Spawned agents must stay within this project's tools and skills (`.agents/skills/`: `agent-browser`, `update-phoenix-version`); don't pull in tooling from unrelated projects.
- All weight fields are **per cable** unless the name says *Total*. Never treat a machine total (200/220 kg) as a per-cable value.
- Never use `INSERT OR REPLACE` on a table with FK children. REPLACE deletes the old row, and `ON DELETE CASCADE` children (e.g. of `WorkoutSession`, `Exercise`) go with it. Use `INSERT OR IGNORE` + `UPDATE` instead.

## Project Overview

Kotlin Multiplatform app for controlling Phoenix Trainer workout machines via BLE. Community rescue project to keep machines functional after company bankruptcy.

## Build Commands

Every Gradle invocation configures `androidApp`, which fails without Supabase credentials. For test-only or local builds pass `-Pskip.supabase.check=true`. For a build that can sync, set `supabase.url` and `supabase.anon.key` in `local.properties` (or env `SUPABASE_URL` / `SUPABASE_ANON_KEY`).

```bash
# Android debug APK
./gradlew -Pskip.supabase.check=true :androidApp:assembleDebug

# Tests (the test suites CI runs). The shared suite holds most tests; don't stop at androidApp.
# :androidApp:testReleaseDexTypes self-tests the release dex checker against valid/invalid
# fixtures; verifyReleaseDexTypes dependsOn it, so release verification cannot run on a broken checker (#1368).
./gradlew -Pskip.supabase.check=true :shared:testAndroidHostTest :androidApp:testDebugUnitTest :androidApp:testReleaseDexTypes --continue
./gradlew -Pskip.supabase.check=true :shared:testAndroidHostTest --tests '*SchemaParityTest*'   # one class

# Schema manifest check (also runs automatically before SQLDelight codegen)
./gradlew -Pskip.supabase.check=true :shared:validateSchemaManifest

# Minified release APK + check that R8 output passes ART's reference-type verification (#1365).
# Release packaging needs non-blank supabase.url/supabase.anon.key (placeholders are fine locally).
./gradlew -Pskip.supabase.check=true :androidApp:assembleRelease :androidApp:verifyReleaseDexTypes -Pversion.code=1

# iOS (macOS only; verified by the CI iOS workflows, not on Windows/Linux).
# Xcode links shared/build/bin/iosArm64/xcodeFramework for Debug and Release.
# Local debug uses linkDebugFrameworkIosArm64 and install-xcode-framework.sh debug.
./gradlew -Pskip.supabase.check=true :shared:linkReleaseFrameworkIosArm64 :shared:generateComposeResClass :shared:iosArm64ProcessResources
iosApp/install-xcode-framework.sh release
```

There is no `:shared:testDebugUnitTest`. Gradle runs can modify `gradle.properties` or create `gradle/gradle-daemon-jvm.properties`; don't commit either.

## Architecture

### Module Structure
- **shared/** - Kotlin Multiplatform library with business logic
- **androidApp/** - Android application (Compose, Min SDK 26)
- **iosApp/** - iOS application (SwiftUI + shared framework)

### Shared Module Source Sets
```
shared/src/
├── commonMain/     # Cross-platform code (domain models, interfaces, database)
├── androidMain/    # Android implementations (Android SQLite driver, EncryptedSharedPreferences, Health Connect)
└── iosMain/        # iOS implementations (Native SQLite driver, Keychain settings, HealthKit)
```

### Key Patterns
- **expect/actual** for platform-specific implementations (see `Platform.kt`)
- **Clean Architecture**: domain models in `domain/model/`; repository interfaces in `data/repository/` (e.g. `BleRepository.kt`); the BLE implementation in `data/ble/`
- **Koin** for dependency injection
- **SQLDelight** for type-safe multiplatform database
- **Coroutines + Flow** for async operations and reactive streams

### Routine feed (personal builds)

Foreground entry imports new or changed GitHub routine CSV files through the existing CSV import path, overwriting matching routine names in place.
Android uses `routine.feed.repo`, `routine.feed.path`, and `routine.feed.token` in `local.properties`, with `ROUTINE_FEED_REPO`, `ROUTINE_FEED_PATH`, and `ROUTINE_FEED_TOKEN` environment fallbacks.
iOS uses `ROUTINE_FEED_REPO`, `ROUTINE_FEED_PATH`, and `ROUTINE_FEED_TOKEN` in the ignored `iosApp/PhoenixApp/Config/RoutineFeed.xcconfig`; copy the adjacent example.
The feed is compiled into every build and stays inert unless all three values are non-blank. tvOS always disables it.
The last processed SHA of each file path persists per profile; any change to a file, including a revert, re-imports it.
`RoutineFeedSync.status` keeps the last check time, routines updated, files rejected (invalid, too large or unmatched; reported until the file changes or leaves the feed) and error kind (offline/GitHub, rejected token or repo, other); Settings → My integrations shows it with Sync now. Status is device-wide, not per profile.

### Fitness hub push (personal builds)

After a workout is saved (`SyncTriggerManager.onWorkoutCompleted`) and on every foreground entry, `FitnessHubSync` POSTs a Strong-format CSV in lb, rendered in America/Los_Angeles, to `{host}/api/import/workouts?source=phoenix&unit=lb` with `Authorization: Bearer <import-only token>`.
Only whole Pacific days are sent: the last 7 days, or the full history until the first successful send per profile. The hub upserts by workout name + first set time, so re-sending is idempotent and doubles as the retry.
The exercise name sent is the name Phoenix recorded; nothing rewrites substitutions.
Android uses `fitness.hub.host` and `fitness.hub.token` in `local.properties` (env `FITNESS_HUB_HOST`, `FITNESS_HUB_TOKEN`); iOS uses the same names in the ignored `iosApp/PhoenixApp/Config/FitnessHub.xcconfig` (copy the adjacent example).
Both must be non-blank or the feature is inert; tvOS always disables it. Use the import-only hub token, never the full-access one.
Integrations → Fitness hub shows the last send, a failure line after two consecutive failures, and Resend 7 days / Resend all buttons.

### Traces (personal builds)

`data/telemetry` sends OpenTelemetry spans as OTLP/HTTP JSON (`OtlpHttpExporter`: batched every 5 s on `Dispatchers.Default`, dropped on failure, never retried). `Tracing.start` returns a span whether or not an exporter is installed, so instrumented code never checks.
iOS reads `OTEL_TRACES_ENDPOINT` from the ignored `iosApp/PhoenixApp/Config/Telemetry.xcconfig` (copy the adjacent example); blank means no traces. A bare `host:port` gets `http://` and `/v1/traces`. Info.plist allows plain HTTP to `*.ts.net` only, since tailnet traffic is already encrypted by WireGuard. Resource: `service.name=phoenix-ios`, `service.version`, `app.build`, `device.model.identifier`, `os.version`.
Each Phoenix workout is one trace whose ids derive from the workout id (`WorkoutTrace.context`): `phoenix.workout` (Set Ready to end, after any recovery), a `phoenix.set` child per `WorkoutState.Active` stretch, `apple_watch.workout` with every Apple Watch Connection Logs line as an event, and an `apple_watch.launch` child per launch attempt (HealthKit authorization, `startWatchApp` outcome with the NSError domain and code, WatchConnectivity companion state). Watch lines outside a workout become one-event `apple_watch.log` spans. `fitness_hub.push` covers each hub send. Query Tempo with `{resource.service.name="phoenix-ios"}`.

### Settings in the personal build
Settings opens with **My integrations** (`MyIntegrationsCard`): fitness hub, routine feed, Apple Health/Health Connect and, on iOS, the Apple Watch (`WatchCompanionStatusSource`, read from WatchConnectivity; Phoenix sends nothing over it, and WCSession allows one delegate per app, so route any future WatchConnectivity use through `IosWatchCompanionStatusSource`). Status copy lives in `MyIntegrationsStatus`.
The donate card, Phoenix Portal link and the Hevy/Liftosaur cards are removed from the UI only; their code paths are untouched. Two escape hatches stay: a Phoenix Portal row appears in My integrations only while `SyncTriggerManager.hasPersistentError` is set (tap clears it and opens the Link Account screen; `SettingsTab` keeps `onNavigateToLinkAccount` for this), and Integrations shows Disconnect for a Hevy/Liftosaur link that still exists. CSV import/export and Health settings stay on the Integrations screen.

### Apple Watch workout (iOS)
`iosApp/PhoenixApp/PhoenixWatch` is a watchOS app embedded in the iOS app, bundle ID `$(PHOENIX_APP_BUNDLE_ID).watchkitapp`.
Each Phoenix workout has an id from `PhoenixWorkoutLifecycle` (`WorkoutCoordinator.phoenixWorkout`). It begins when the user enters Set Ready, the workout screen or Just Lift (`EnhancedMainScreen` → `onEnteredWorkout`); entering a screen never cuts a recovery short. The engine calls `setActive` at each set start (starting a workout if none runs and ending any recovery); heart rate until the first set is the baseline (median of the last 60 s, `WorkoutSession.baselineHeartRateBpm`). `finish` (completion, routine complete, End Workout, Stop from Set Ready, leaving Just Lift) starts the 5-minute recovery cooldown and sends `Ended` only after it (`HrmWorkoutHeartRate`, 5.5 min, or when the user stops the cooldown); with no set it ends at once. `end` (reset, `clearLoadedRoutine`, `beginRoutineAbandonmentRuntimeCleanup`, a main tab with no set, Set Ready or loaded routine) ends a running workout at once and leaves a recovery alone; engine `cleanup` ends both. Add a call there for any new start or end path; nothing infers it from workout state.
On `Started(id)`, `AppleWatchWorkout` (iosMain) calls `startWatchApp` with the id in the configuration's `lapLength` (ids are below 2^24 so the value survives float conversion). The watch strips it, mirrors a strength `HKWorkoutSession` to the phone (retrying for about 30 s, and discarding the workout if mirroring never starts), and tags every message with the id. The phone retains each mirrored session from the handoff until it ends or disconnects. Timestamped HR goes into `HrmBleManager.onExternalHeartRate`; a connected strap takes precedence. Samples older than 10 s are dropped and the live value clears after 15 s without one.
`Ended(id)` sends `end(id)`. Any later message for an id that is not the current one gets `end(id)` again, so a lost end or a stale reconnect is ended without touching the current mirror. An end sent with no mirror is also sent to each new handoff or reconnect at once. The watch ignores `end` for other ids, ends and saves the running workout on a launch for a new id, stops itself after 3 h, and recovers its session after a crash (a recovered workout is always saved, never discarded).
The watch screen shows the set in focus: `WorkoutCoordinator.watchSetProgress` (commonMain `WatchSetProgress.kt`) projects coordinator state into a `WatchSetProgress` snapshot (the next set during a rest; countdowns as wall-clock deadlines, deduped within 1.5 s), and `WatchWorkoutTracker.setProgress` sends it as its own message (`set`, with `startedAtMs`) to the current mirror, again to each new or relaunched mirror and with every heartbeat. Its `v` is 1; add fields freely, and bump `v` only for a change an older watch would misread (the watch ignores a `set` with a `v` it does not know). Load is pre-formatted in the user's unit on the phone. With rep sounds enabled, the phone sends a separate `repCueAtMs` message for each warm-up and working rep at the same time as the rep cue. The watch plays one click for the newest cue within 1.5 s of its clock. Heartbeats and reconnects only resend the screen, so they never repeat the click. Rest and timed-set countdowns keep their own wrist taps. Simulator screenshots: launch the DEBUG watch app with `-PhoenixWatchPreview <screen>` (`WatchSetProgress.preview` in `SetProgress.swift`).
Apple Health: Phoenix always writes its own workout exactly as it does without a watch, and the watch always saves its own. Health may show both; that is intended (losing a workout is worse than a duplicate).
Override the bundle ID with `PHOENIX_APP_BUNDLE_ID`, never `PRODUCT_BUNDLE_IDENTIFIER`, which would also rename the watch app. Mirroring needs real devices: paired simulators launch the watch session but cannot exchange data.

### BLE Architecture
- Library: **Kable** (Kotlin Multiplatform), used from `commonMain` (`data/ble/KableBleConnectionManager.kt`). Android uses a vendored, patched Kable core in `third_party/kable-core-android-patched`.
- UUIDs and timeouts live in `util/BleConstants.kt`:
  - UART service `6e400001-b5a3-f393-e0a9-e50e24dcca9e`; the app **writes** commands to `6e400002-…` (`NUS_RX_CHAR_UUID_STRING`). No UART notify characteristic is used.
  - Telemetry arrives on the trainer's own characteristics: sample/monitor `90e991a6-…` (polled), reps `8308f2a6-…` (notify), mode `67d0dae0-…`, plus version, cable left/right, diagnostic and others listed there.
  - `CONNECTION_TIMEOUT_MS = 15000`, `SCAN_TIMEOUT_MS = 30000`, `GATT_OPERATION_TIMEOUT_MS = 5000`.
- Device-name filters (case-insensitive, `KableBleConnectionManager.kt`): the main scan accepts `Vee_`, `VIT` or `Phoenix`; scan-and-connect and the scan dedupe checks accept only `Vee_`/`VIT`.

### Database Schema
SQLDelight schema at `shared/src/commonMain/sqldelight/com/devil/phoenixproject/database/PhoenixDatabase.sq` (count the `CREATE TABLE` statements in that file) with migrations `migrations/1.sqm` … `N.sqm`. Core tables include `WorkoutSession`, `MetricSample`, `PersonalRecord`, `Exercise`, `Routine`/`RoutineExercise`. See "Schema changes" below before touching any of it.

### Domain Models
Located in `shared/src/commonMain/kotlin/com/devil/phoenixproject/domain/model/`:
- **Models.kt**: `WorkoutMode` (6 subtypes; Just Lift is the `isJustLift` flag, not a mode), `ConnectionState`, `WorkoutMetric`, `WorkoutSession`
- **Exercise.kt**: `Exercise`, `ExerciseCategory`, `ExerciseCableIntent` (muscle groups are plain strings; there is no `MuscleGroup` type)
- **Routine.kt**: `Routine`, `RoutineExercise`, `RoutineGroup`, `Superset`, `RoutineItem`, `WarmupSet`
- **Gamification.kt**, **RpgModels.kt**, **BiomechanicsModels.kt**, **TrainingCycleModels.kt**: gamification, RPG scoring, velocity zones, cycles

### Constants
`util/Constants.kt` contains:
- Weight limits, **per cable**: `MIN_WEIGHT_KG = 0`, `MAX_WEIGHT_PER_CABLE_KG = 110` (Trainer+ hardware ceiling). Live command ceilings are in `CommandLimits.kt` (V-Form 100 kg/cable, Trainer+ 110 kg/cable).
- Weight increment options: `[0.5, 1, 2.5, 5]` kg (`WEIGHT_INCREMENT_OPTIONS_KG`, default 0.5) and `[0.1, 0.5, 1, 2.5, 5]` lb
- `APP_VERSION` and one-rep max formulas (`OneRepMaxCalculator`: Brzycki, Epley, hybrid `estimate()`)

BLE timeouts are in `util/BleConstants.kt` (see above), not here.

## Tech Stack Versions
See `gradle/libs.versions.toml` (single source of truth; don't copy versions into docs). Android min SDK 26; iOS deployment target 15.0.

## Hardware Support
- **Phoenix V-Form Trainer** (VIT-200): 200 kg total = 100 kg per cable
- **Phoenix Trainer+**: 220 kg total = 110 kg per cable

## Schema changes
1. Add `shared/src/commonMain/sqldelight/com/devil/phoenixproject/database/migrations/N.sqm` (N = highest existing + 1). Keep it additive (API 26 SQLite 3.18: no `DROP COLUMN`, no `ON CONFLICT DO UPDATE`).
2. Mirror the change in `PhoenixDatabase.sq` so a fresh install matches an upgraded one.
3. Add the matching entries in `data/local/SchemaManifest.kt` (`manifestTables`, `manifestColumns` heal ops, `manifestIndexes`). iOS relies on this post-open heal.
4. Add entry `N` to `getMigrationStatements` in `data/local/MigrationStatements.kt` (the resilient-migration fallback replays it when `Schema.migrate` throws). Keep entries contiguous with the `.sqm` files and backfill any missing N.
5. Verify: `:shared:validateSchemaManifest` (runs automatically before codegen) and `:shared:testAndroidHostTest --tests '*SchemaParityTest*'`.

The schema version is derived from the migration files (highest `N.sqm` + 1). Do not assign `version` inside the SQLDelight database block in `shared/build.gradle.kts`; that property is not a schema version and sets the Gradle project version instead.

## Releasing
1. Bump the version with the `update-phoenix-version` skill (`.agents/skills/update-phoenix-version/`). It keeps Android `versionName`, `Constants.APP_VERSION`, and both iOS and tvOS `MARKETING_VERSION` values aligned.
2. Merge to `main`, then dispatch `.github/workflows/release-all.yml` from `main`. TV upload is included by default with the mobile uploads. Use `skip_tvos_testflight` for an intentional mobile-only run.
3. Among its gates, `release-all` refuses to run if Android, shared, iOS, and tvOS versions differ or the tag `v<version>` already exists (read the workflow for the current full set).
4. It creates the GitHub release `v<version>`, then calls `android-release-apk.yml`, `ios-release-ipa.yml`, `android-playstore.yml`, `ios-testflight.yml`, and `tvos-testflight.yml` (each can be skipped by an input). Mobile store uploads wait for the matching release asset unless that asset is explicitly skipped. TV runs source/version checks, simulator tests, signed archive/export, and upload with App Store Connect processing verification.
5. Required repo secrets, by group: release (`RELEASE_PAT`); Supabase (`SUPABASE_URL`, `SUPABASE_ANON_KEY`); Android signing (`ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`); Play (`GOOGLE_PLAY_SERVICE_ACCOUNT_JSON`); Apple signing (`BUILD_CERTIFICATE_BASE64`, `P12_PASSWORD`, `KEYCHAIN_PASSWORD`, `PROVISION_PROFILE_BASE64`, `PROVISIONING_PROFILE_NAME`, `TEAM_ID`); TV-only signing profile (`TVOS_PROVISION_PROFILE_BASE64`, `TVOS_PROVISIONING_PROFILE_NAME`); Watch app signing profile, for the embedded `<iOS bundle id>.watchkitapp` (`WATCH_PROVISION_PROFILE_BASE64`, `WATCH_PROVISIONING_PROFILE_NAME`; the iOS workflows fail without them); App Store Connect (`APPSTORE_API_KEY`, `APPSTORE_API_KEY_ID`, `APPSTORE_ISSUER_ID`, `APP_APPLE_ID`, `TESTFLIGHT_GROUP_NAME`).
6. Dispatch `.github/workflows/release-all-existing.yml` from `main` to ship fresh fixes under an existing GitHub release tag. It pins the dispatched main SHA for tests and all selected platforms, including TV, and checks that Android, shared, iOS, and tvOS marketing versions match the selected tag before testing or building. The tag stays unchanged; existing platform build-number logic supplies new builds. The summary records the source SHA, and TV checks it against the checkout and exported artifact.

### Pending release gates (reliability work, #832; mobile tag v1.0.3 shipped 2026-09-25)
`release-all` does not enforce these. Complete them, then delete this subsection, before dispatching the next release:
1. Deploy the portal first: the additive migration `20260920120000_sync_reliability_contract.sql`, both mobile sync Edge Functions and their portal callers, released together. Then verify the deployed contract with controlled accounts: component-safe writes, permanent workout deletion, exact acknowledgements, ownership transfer and event replay, and cycle rejection/nullable-field behaviour.
2. On macOS, build the release iOS framework and app and run the native startup/database tests with the production driver. Confirm foreign keys are enforced after migration and reopening.
3. On a V-Form and a Trainer+, verify manual and autoplay transitions, edited rack loads and counterweights, same-exercise and next-exercise transitions, idle/armed disconnect and recovery, and repeated timed warmups with the next exercise initially stationary.
4. During rollout, watch pending ownership/deletion operation counts, age and failures. Missing acknowledgements must stay pending: never treat them as success or rebind them to another account.
5. Echo achieved load (#1182): an Echo set with no measured load pushes the non-null `weightKg = 0` sentinel with `estimatedOneRepMaxKg = null`. Before this ships, deploy the portal guard: `buildExerciseProgressRows` must not write a 0 `max_weight_kg`/`estimated_1rm_kg`/`total_volume_kg` progress row for such an exercise, and session detail must render 0-weight Echo sets as "Load unavailable", not "0 kg".
6. Install a minified release APK (R8 keep rules were narrowed in #960; PR CI builds debug only) and verify on device: BLE connect and a workout, sync push/pull, backup export/import, settings persistence across restart, CSV import/export, and a Health Connect write.
7. Custom equipment (#1227): deploy the portal's `CUSTOM_EQUIPMENT` profile-preference section first (additive migration, `profilePreferenceContract.ts`, `mobile-sync-pull` and manifest emission; portal branch `enhancement/1227-custom-equipment`). Until it is deployed the portal rejects the section, so each device keeps its list local and dirty. Devices on 1.0.6 or older treat `U_` custom exercises as bodyweight if they edit them, so the release notes must tell users to update every device before editing those exercises.
8. Polar H10 (#1326): complete [the Polar device release checks](docs/qa/polar-h10-release.md) on Android and iOS with both trainers, including concurrent trainer reconnect and Polar discovery on iOS. Shared CoreBluetooth scan interference remains unverified until that device check passes. Release notes must state that Polar summaries and raw traces are local plus file backup only; portal sync does not restore them.

## Sync Architecture

### Key Sync Files
- `data/sync/SyncManager.kt` — Orchestrates push/pull operations with batching and partial success handling
- `data/sync/SyncTriggerManager.kt` — Debounces sync triggers, exponential backoff for transient errors
- `data/sync/PortalApiClient.kt` — HTTP client with error classification and token refresh
- `data/repository/SqlDelightSyncRepository.kt` — Merge strategies per entity type (INSERT OR IGNORE, upsert, LWW). Several "upserts" are `INSERT OR REPLACE` queries in `PhoenixDatabase.sq`; see the FK rule in Working Rules
- `data/sync/PortalSyncDtos.kt` — Wire-format DTOs (camelCase JSON, matches the Edge Functions), e.g. `PortalWorkoutSessionDto`, `PortalExerciseDto`
- `data/sync/PortalSyncAdapter.kt` / `PortalPullAdapter.kt` — Map local rows to push DTOs and pulled DTOs back to local rows
- `data/sync/ProfilePreferenceSyncCodec.kt`, `ProfilePreferenceSyncPlanner.kt`, `ProfilePreferenceSyncRepository.kt` — Per-profile preference sections sync
- `data/sync/SyncModels.kt` — Internal (non-wire) sync models: repository/merge entity DTOs (`WorkoutSessionSyncDto`, `PersonalRecordSyncDto`, `RoutineSyncDto`, … used by `mergeSessions` etc.), profile-preference internals, auth DTOs
- `data/sync/PortalTokenStorage.kt` — Auth token persistence

### Sync Trigger Patterns
- **`onWorkoutCompleted()`**: Always syncs immediately (bypasses throttle) since workout data is critical
- **`onAppForeground()`**: Respects throttle/backoff to avoid excessive sync attempts
- **`onConnectivityRestored()`**: Triggers immediate retry if sync was waiting for network

### Error Classification
```kotlin
enum class SyncErrorCategory {
    TRANSIENT,  // 5xx, timeout, 429 - retry with backoff
    PERMANENT,  // 400, 402, 403, 404, 413 - don't retry
    AUTH,       // 401 - trigger re-login
    NETWORK,    // UnknownHost, connection errors - wait for connectivity
}
```

### Batch Handling
- **SYNC_BATCH_SIZE = 50**: Sessions per batch to stay under Edge Function body limit (~1MB)
- **MAX_FULL_BATCH_RETRIES = 3**: Consecutive failures before requiring manual intervention
- Non-session data (routines, cycles, RPG, badges) included only in final batch

### Token Storage
- **iOS**: multiplatform-settings with Keychain backend (`KeychainSettings(service = "com.devil.phoenixproject.auth")`, `PlatformModule.ios.kt`) for access token, refresh token and expiry. Migrates from legacy NSUserDefaults on first access. No keychain-access-groups entitlement is needed (the entitlements file only has HealthKit keys).
- **Android**: `EncryptedSharedPreferences` backed by the Android Keystore (`PlatformModule.android.kt`).

### 1RM Estimate Parity (PARITY-CRITICAL)
- Two estimators, plus a third column — never relabel one as another:
  1. Hybrid rep-based 1RM — Brzycki `w*36/(37-reps)` for reps <= 10, Epley `w*(1+reps/30)` for reps > 10. Continuous at reps == 10. Single implementation: `OneRepMaxCalculator.estimate()` (`util/Constants.kt`). All hybrid estimates (UI display, PR storage, cycle reporting, portal DTO) route through it — never reimplement the formula.
  2. Velocity OLS (VBT) — `VelocityOneRepMaxEstimator` from BLE mean concentric velocity. Shipped separately as `PortalExerciseDto.velocityEstimatedOneRepMaxKg`. Must never overwrite the hybrid field.
  3. Max-weight PRs (`personal_records`) are a SEPARATE metric from either estimated 1RM.
- Portal sync (mobile contract): compute the hybrid estimate per exercise-session from **workingReps** (fallback `totalReps` if working is 0), per-cable kg, and still ship it as `PortalExerciseDto.estimatedOneRepMaxKg`. Portal store-verbatim of that field is **unverified** — do not assert the portal writes it unchanged or skips recompute. Client remains drop-resistant.
- The nullable, per-profile `ProfileExerciseBaseline` (manual 5/3/1 input, VBT assessment, or explicitly assigned legacy value) is the fallback scaling baseline for `% of PR` routines when no matching PersonalRecord exists (`ResolveRoutineWeightsUseCase`). `Exercise.one_rep_max_kg` is legacy migration input only.
- Saving a PersonalRecord never creates or updates a `ProfileExerciseBaseline`; PRs and user/assessment training baselines have separate ownership and lifecycles.
