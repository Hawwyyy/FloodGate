# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

FloodGate is a single-module (`:app`), single-Activity Kotlin/Jetpack Compose Android app for monitoring and controlling an ESP32 flood barrier through Firebase (Auth, Realtime Database, App Check).

## Commands

Gradle needs JDK 17. `JAVA_HOME` may be unset in the shell and the system JDKs are newer, so point it at Android Studio's bundled runtime:

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"

./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest                      # JVM unit tests
./gradlew :app:testDebugUnitTest --tests 'com.example.floodgate.BarrierPresenterTest'
./gradlew :app:connectedDebugAndroidTest              # UI tests; needs emulator/device
./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.example.floodgate.DashboardInstrumentedTest
./gradlew :app:lintDebug

# Full verification
./gradlew :app:assembleDebug :app:assembleRelease :app:testDebugUnitTest :app:assembleDebugAndroidTest

adb shell pm clear com.example.floodgate              # reset onboarding and local session
```

For a single test method, use `--tests '...BarrierPresenterTest.methodName'` (JVM) or `class=...DashboardInstrumentedTest#methodName` (instrumented).

Do not set `org.gradle.java.home` in the repo's `gradle.properties`; it is machine-specific.

## Architecture

### Navigation

There is no navigation library. State is hoisted in composables with `rememberSaveable`:

`MainActivity` → `StartupFlow` (splash → onboarding → app) → `FloodGateAuthApp` (sign in / sign up / recovery / signed in) → `DashboardScreen`.

The signed-in destination is named `SUCCESS`; the name is kept for saved-state compatibility.

### `fleet/`: the live floodgate console (MVP)

The signed-in app is `DashboardScreen` → `FleetDashboard`, with four tabs (Home, Floodgates, Activity, Settings). Water and Camera are detail screens opened from Home. It is a client of the backend contract shared with the web dashboard:

- `deviceIndex/{id}` and `devices/{id}/{status,telemetry/latest,telemetry/history,vision,decision,commands/pending,commands/acknowledgements/{commandId},config,visionConfig}`
- `deviceBindings`, `cvBindings`, `decisionBindings`, `alerts`, `events`, `userRoles/{uid}`, `signupOpen`

The app writes only:

- `commands/pending`, through a transaction;
- `config`, `visionConfig`, `deviceIndex/{id}` and `userRoles` (admin only);
- `userRoles/{uid}` at sign-up, which needs `signupOpen` to be true.

Status, telemetry, vision, decision, acknowledgements, alerts, events and bindings belong to the device, decision and CV identities. Never write them.

- `model/`:
  - `FleetModels.kt` holds the contract types, with field names exactly as stored.
  - `ContractParser` parses values by hand (no reflection, so R8 can't break it). Missing fields become null and show as Unknown.
  - `FirebaseFleetRepository` owns every listener and every write. Each write reports the server's verdict, including PERMISSION_DENIED.
- `presenter/ConsoleRules.kt` holds the web dashboard's business rules and wording, verbatim: freshness, online state, the banner priority, the "What is happening" panel, agreement, device and gate hints, and the pending-slot transaction body. Change the wording only together with the web client. `ConfigRules` mirrors the server's validation ranges.
- Timing constants: heartbeat fresh under 20 s; pending live under 30 s; vision stale over 10 s; a command's `issuedAt` is server time minus 500 ms and must land within 4.5 s.
- All times use server time: `System.currentTimeMillis()` plus `.info/serverTimeOffset`.
- Disk persistence is turned on in `FloodGateApplication`.
- Roles: an account with no `userRoles` entry gets a block screen. Viewers have read-only access. Operators can also send commands. Admins can also edit config, visionConfig and deviceIndex, and manage roles.
- Keyboard: the app is edge to edge and the manifest sets no `windowSoftInputMode`, so Android pans the window. `DashboardScreen` switches to adjust-resize while it is shown, applies `imePadding()` and hides the tab bar while typing; the auth screens still rely on the pan. `KeyboardInsetsInstrumentedTest` guards this.
- In Compose 1.5, never `return@Column`, and never return early inside any inline layout lambda: it corrupts the slot table at runtime.
- `connectedDebugAndroidTest` uninstalls the app afterwards. To keep test screenshots under `files/`, install both APKs and run `adb shell am instrument -w -e class <Test> com.example.floodgate.test/androidx.test.runner.AndroidJUnitRunner`.

`ledcontrol/` (the LED demo gates at `/eldroid/...`, firmware in `firmware/ExternalLed/`) is still compiled, but no screen opens it any more.

### Testability

Screens take repositories as parameters with Firebase defaults (e.g. `FloodGateAuthApp(repository, recoveryModel, fleetRepository)`). UI tests use `FakeFleetRepository` in `androidTest`. Both unit and instrumented tests inject fakes and must not touch real accounts, send reset emails, or command real devices. Presenters take injected timers and clocks.

### App Check

`installRecoveryAppCheck()` has separate implementations in `src/debug` (debug provider) and `src/release` (Play Integrity). Despite the name, it applies to the whole app.

## Firebase caution

`database.rules.json` is out of date. It does not include the console contract (`devices`, `deviceIndex`, `userRoles`, `alerts`, `events`, bindings), which exists only in the live rules (project `floodgate-c7bb3`). Running `firebase deploy --only database`, as the README suggests, would overwrite the live rules and break the console. Merge changes into the live rules instead.

`firebase.emulators.json` configures a local database emulator.

## Inactive and legacy code

- `archive/otp/` and `functions/` are an abandoned OTP password-reset experiment: not compiled, called or deployed. Password reset uses Firebase email links.
- `BarrierCard`, `WaterLevelCard` and `SystemStatusCard` in `DashboardScreen.kt` show static sample data and are used only by onboarding.
- `design-assets/dashboard/README.md` and parts of `LED_CONTROL_SETUP.md` describe the dashboard as demo data; that predates the live barrier integration.

## Design conventions

- All screens must work at 320×640dp and with 1.5× font scale; instrumented tests check this.
- Tokens live in `ui/theme/`: `Color.kt` (primary `#3B82F6` for selection/indicators, `FloodGatePrimaryStrong` `#2563EB` for filled buttons and primary text because `#3B82F6` fails AA with white; slate neutral ramp; danger red only for flood/incident states; amber/green only inside chips), `Spacing.kt` (`FloodGateSpacing` 4dp grid, `FloodGateRadius` chip/input 8, card 12, sheet 16, `FloodGateSize`), `Type.kt` (12/14/16/20/28sp only). Screens never use raw hex or off-grid dp. Legacy names (`FloodGateAction`, `FloodGateNeutral400`, …) are aliases onto the new palette.
- Status is never colour alone: use `ToneChip` / `StatusIcon` (icon + label). Empty, loading and error states use `StateMessage` and `SkeletonCard` from `fleet/view/FleetUi.kt`. Light theme only.
- Icons are Lucide only (`res/drawable/lucide_*.xml`, ISC licence in `assets/licenses/lucide.txt`), generated from `lucide-static` SVGs with `tools/lucide/svg2vector.py`. The `com.composables:icons-lucide` library needs Kotlin 2 and Compose 1.6+, so it is not used. Use icons only through `ui/components/AppIcons.kt`, which has one glyph per meaning, and `AppIcon`, which tints from `LocalContentColor`; set colour with `WithContentColor`. Sizes: 16dp inline with text, 20dp inside labelled buttons and the tab bar, 24dp for standalone, status and icon-only buttons (48dp target). The Google logo is the one multicolour brand asset. `tools/ConvertDashboardSvg.java` and the Figma SVGs in `design-assets/` belong to the retired dashboard drawables.
- All auth forms share `AuthValidator.validateEmail`, which checks against the IANA TLD snapshot in `EmailTopLevelDomains.kt`.

## Further docs

`FLOOD_BARRIER_SETUP.md` (hardware test checklist; its `floodgate01` data contract is the old one, replaced by the console contract above), `LED_CONTROL_SETUP.md` (gate registration, ESP32 wiring), `RECOVERY_SETUP.md` (password reset behavior).
