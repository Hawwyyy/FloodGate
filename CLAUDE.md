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
- `deviceBindings`, `cvBindings`, `decisionBindings`, `alerts`, `events`, `userRoles/{uid}`, `deviceOwners/{id}` (one owner uid per device), `deviceRequests/{id}` (`{uid, email, requestedAt}`, written by a device on first boot)

The app writes only (all Home Owner only, except sign-up):

- `commands/pending`, through a transaction;
- `config`, `visionConfig` and `deviceIndex/{id}`;
- `deviceOwners/{id}` = own uid ("Add device to account", after checking the id is in `deviceIndex` and not someone else's), and its removal (Unlink);
- on approving a device request, one multi-path update: `deviceBindings/{id}` = request uid, `deviceIndex/{id}`, and the request deleted. Approval adds no owner;
- `userRoles/{uid}` = `viewer` for another account (Add a User, made on a secondary `FirebaseApp` so the Home Owner stays signed in, or link by UID), and its removal;
- `userRoles/{uid}` = `admin` for itself at sign-up. The rules allow it once and never for `@floodgate.local` accounts. If that write fails, the new Auth account is deleted.

Status, telemetry, vision, decision, acknowledgements, alerts, events, cv and decision bindings belong to the device, decision and CV identities. Never write them. `userDevices`, `signupOpen`, `adminClaimed`, invites and `pendingUsers` are not part of this contract.

- `model/`:
  - `FleetModels.kt` holds the contract types, with field names exactly as stored.
  - `ContractParser` parses values by hand (no reflection, so R8 can't break it). Missing fields become null and show as Unknown.
  - `FirebaseFleetRepository` owns every listener and every write. Each write reports the server's verdict, including PERMISSION_DENIED.
- `presenter/ConsoleRules.kt` holds the web dashboard's business rules and wording, verbatim: freshness, online state, the banner priority, the "What is happening" panel, agreement, device and gate hints, and the pending-slot transaction body. Change the wording only together with the web client. `ConfigRules` mirrors the server's validation ranges. `HomeRules` (Android only) derives Home's summary from them: the risk word (Safe/Watch/Warning/Critical/Offline), the trend over 10 min, the water level's share of the alarm line, and the one main gate command (none while the system is closing the gate or holding it shut).
- Timing constants: heartbeat fresh under 20 s; pending live under 30 s; vision stale over 10 s; a command's `issuedAt` is server time minus 500 ms and must land within 4.5 s.
- All times use server time: `System.currentTimeMillis()` plus `.info/serverTimeOffset`.
- Disk persistence is turned on in `FloodGateApplication`.
- Roles: two only. `admin` is shown as "Home Owner" (full authority); `viewer` is shown as "User" (read-only: no commands, settings, device linking or user management). A stored legacy `operator` parses as `viewer` and is never written. An account with no `userRoles` entry gets the "No access yet" screen; sign-up can't produce that.
- Ownership: every account, the Home Owner included, sees only `deviceIndex` entries whose `deviceOwners` value is its uid. The repository watches live device data, alerts and events for those only, and push messages for other floodgates are dropped. A new account starts with no devices.
- Keyboard: the app is edge to edge and the manifest sets no `windowSoftInputMode`, so Android pans the window. `DashboardScreen` switches to adjust-resize while it is shown, applies `imePadding()` and hides the tab bar while typing; the auth screens still rely on the pan. `KeyboardInsetsInstrumentedTest` guards this.
- In Compose 1.5, never `return@Column`, and never return early inside any inline layout lambda: it corrupts the slot table at runtime.
- `connectedDebugAndroidTest` uninstalls the app afterwards. To keep test screenshots under `files/`, install both APKs and run `adb shell am instrument -w -e class <Test> com.example.floodgate.test/androidx.test.runner.AndroidJUnitRunner`.

### `activity/`: the Activity feed and notifications

- **Storage:** `ActivityEvent` rows live in Room (`activity.db`), so the feed works offline. `ActivityRepository` is the only writer, and `ActivityViewModel` exposes the feed as a Flow to the Activity tab and the nav badge.
- **Sources, all read-only toward Firebase:**
  - the console's live `FleetData`, mirrored by `FleetDashboard` on each change and every 5 s;
  - `ActivitySyncWorker`, a WorkManager job every 15 min while the app is closed;
  - FCM data messages on topic `floodgate-activity`.
- **Ids:** every source maps through `ActivityEvents`, which builds deterministic ids (`alert:{incident}:{severity}`, `event:{key}`, `ack:{commandId}`, and so on). Rows are inserted with insert-ignore and announced at most once.
- **Scope:** the feed holds only floodgates linked to the account. Each ingest deletes rows (and cancels notifications) for any other `deviceId`; rows without one stay.
- **First sync:** the first complete sync is stored as history (read, not announced). Rows older than 1 h are never announced.
- **Derived events:** Home's risk entering or leaving Critical (skipped when an active critical server alert already covers it; offline keeps the last risk), water threshold, gate position, heartbeat (offline), sensor fault and command acks are derived on the phone by comparing with the `DeviceWatch` table. The first sighting of a gate only records it.
- **Notifications:**
  - `SystemNotifier` uses channels `critical`, `warnings` and `updates`, plus per-type switches in Settings (`ActivityPrefs`).
  - `ActivityPrefs` is a Preferences DataStore (`settings`), migrated from the old `activity` SharedPreferences.
- **Settings screen:** the main page holds only day-to-day rows (notification types, automatic close, buzzer, water unit, account, about), using one `SettingRow` pattern. Switches save instantly. Calibration, detection, users and roles, the user ID and "Clear saved activity" sit behind the Advanced row; those forms keep a Save button because they write a whole validated node to a live device. Sign out, turning automatic close off, and clearing activity each ask for confirmation first.
  - Notifications sharing an incident (or a gate plus type) update one notification with a count.
  - A tap goes to `MainActivity` (singleTop) and then `ActivityDeepLink`. A signed-in user skips the splash.
- **Push server:** the sender is `cloud/notifications` (Cloud Functions, not deployed; see its README). The app subscribes to the topic only while signed in with a role.
- **Tests:**
  - Use `TestActivity.repository()` (in-memory Room). Pass `askForNotifications = false` to keep the permission card out.
  - Debug builds have `SampleEventReceiver`: `adb shell am broadcast -n com.example.floodgate/.activity.SampleEventReceiver --es severity CRITICAL|WARNING|INFO`.
- **Versions:** Room 2.6.1, WorkManager 2.9.0 and KSP 1.9.0-1.0.13 were chosen to fit Kotlin 1.9 and compileSdk 34. Newer releases need Kotlin 2 or a higher compileSdk, so check before bumping them.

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
- Tokens live in `ui/theme/`: `Color.kt` (primary `#3B82F6` for selection/indicators, `FloodGatePrimaryStrong` `#2563EB` for filled buttons and primary text because `#3B82F6` fails AA with white; slate neutral ramp; danger red only for flood/incident states; amber/green only inside chips), `Spacing.kt` (`FloodGateSpacing` 4dp grid, `FloodGateRadius` chip/input 8, card 12, sheet 16, `FloodGateSize`), `Type.kt` (12/14/16/20/28sp only). Screens never use raw hex or off-grid dp. Legacy names (`FloodGateAction`, `FloodGateNeutral400`, …) are aliases onto the new palette. Every colour token is a `@Composable` getter on `LocalFloodGatePalette` (light and dark `FloodGatePalette`s), so read colours inside composition: capture them into locals before a `Canvas`, and use `FloodGateLightPalette` directly for system-drawn things such as notifications.
- Status is never colour alone: use `ToneChip` / `StatusIcon` (icon + label). Empty, loading and error states use `StateMessage` and `SkeletonCard` from `fleet/view/FleetUi.kt`. The signed-in console (`DashboardScreen`) follows the system dark setting through `FloodGateTheme(darkTheme)` and sets the bar icons to match. Splash, onboarding and auth sit on photos and stay light.
- Icons are Lucide only (`res/drawable/lucide_*.xml`, ISC licence in `assets/licenses/lucide.txt`), generated from `lucide-static` SVGs with `tools/lucide/svg2vector.py`. The `com.composables:icons-lucide` library needs Kotlin 2 and Compose 1.6+, so it is not used. Use icons only through `ui/components/AppIcons.kt`, which has one glyph per meaning, and `AppIcon`, which tints from `LocalContentColor`; set colour with `WithContentColor`. Sizes: 16dp inline with text, 20dp inside labelled buttons and the tab bar, 24dp for standalone, status and icon-only buttons (48dp target). The Google logo is the one multicolour brand asset. `tools/ConvertDashboardSvg.java` and the Figma SVGs in `design-assets/` belong to the retired dashboard drawables.
- All auth forms share `AuthValidator.validateEmail`, which checks against the IANA TLD snapshot in `EmailTopLevelDomains.kt`.

## Further docs

`FLOOD_BARRIER_SETUP.md` (hardware test checklist; its `floodgate01` data contract is the old one, replaced by the console contract above), `LED_CONTROL_SETUP.md` (gate registration, ESP32 wiring), `RECOVERY_SETUP.md` (password reset behavior).
