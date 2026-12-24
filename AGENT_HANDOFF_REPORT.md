# Nirapod Family Lite — AI Agent Handoff & Engineering Report

> **Last Updated:** 2026-12-23  
> **Purpose:** Concise, accurate reference documenting **what** exists, **where** it lives, **why** decisions were made, and **how** features and fixes were implemented—so future AI agents can extend, debug, or deploy this project safely without redoing discovery or breaking invariants.

---

## 1. Executive Summary & Project Identity

**Nirapod Family Lite** is a minimalist Android parental-safety ecosystem backed by a self-hosted **Node.js Fastify + SQLite (WAL) + coturn** server. It consists of three parts inside this repository:

| Component | Gradle / Directory | Application ID / Runtime | Namespace / Entry | Purpose |
| --- | --- | --- | --- | --- |
| **Parent App** | `:app` (`/app`) | `com.aistudio.nirapodfamily.kxmpzq` | `com.example` (`MainActivity`) | Consumer-ready parent dashboard, live map, WebRTC receiver, Guard/PIN controls, notifications feed, trial & license activation |
| **Child Companion** | `:child` (`/child`) | `com.aistudio.nirapodchild.mzvqkr` | `com.example.child` (`MainActivity`) | Minimalist paired device app with PIN-locked settings, Device Admin anti-uninstall guard, live notification forwarding, GPS reporting, WebRTC sender |
| **Backend Server** | `/vps-server` | Node.js Fastify 5 + SQLite WAL + coturn | `src/server.js` | Auth/JWT refresh, device pairing, 3-day trial & license keys, WebSocket signaling (`/ws/signal`), HMAC TURN credentials, location & notification retention |

- **Default Backend Hostname:** `https://141.229.76.79.nip.io` (public hostname only; **no credentials are stored in this repository**).
- **Android SDK Levels:** `minSdk = 24` (Android 7.0+), `targetSdk = 37`, `compileSdk = 37`.
- **Visual Theme:** **Elevated Forest Sage** & warm alabaster layered depth Material 3 (harmonized across `:app` and `:child`), local bundled fonts (`Plus Jakarta Sans` & `DM Sans`), adaptive `NavigationBar`/`NavigationRail`, `enableEdgeToEdge()`, minimum `48.dp` touch targets.
- **Platform Sync:** `metadata.json` and `settings.gradle.kts` (`rootProject.name`) both use `"Nirapod Family Lite"`.

---

## 2. Repository & Architecture Map

```text
/ (workspace root)
├── settings.gradle.kts          # Includes :app and :child; rootProject.name = "Nirapod Family Lite"
├── metadata.json                # AI Studio platform identity (MUST preserve MAJOR_CAPABILITY_SERVER_SIDE_GEMINI_API)
├── app/                         # Parent App (:app) — previewed in AI Studio Android Sandbox
│   └── src/main/
│       ├── res/
│       │   ├── drawable/        # Launcher mark + onboarding/empty/guard illustrations
│       │   ├── font/            # Bundled plus_jakarta_sans.ttf & dm_sans.ttf
│       │   ├── values/          # strings.xml, colors, themes
│       │   └── xml/             # data_extraction_rules.xml (excludes prefs & DB from backup/transfer)
│       └── java/com/example/
│           ├── MainActivity.kt
│           ├── NirapodApplication.kt
│           ├── core/util/       # Formatters.kt, QrCodeHelper.kt
│           ├── data/
│           │   ├── local/       # AppDatabase.kt (Room), PreferencesStore.kt, TokenCrypto.kt
│           │   ├── model/       # Models.kt
│           │   ├── remote/      # VpsApiModels.kt, VpsApiService.kt, SignalingClient.kt
│           │   ├── repository/  # NirapodRepository.kt
│           │   └── webrtc/      # WebRtcSessionManager.kt (receive-only + getStats audio level)
│           └── ui/
│               ├── components/  # CommonComponents.kt, ElevatedWidgets.kt (arc gauges, picker, PIN pad)
│               ├── screens/     # AuthOnboardingScreen, HomeDashboardScreen, PairingSheet,
│               │                # LiveSessionScreen, LiveMapScreen, GuardScreen, AccountLicenseScreen
│               ├── theme/       # Color.kt, Type.kt, Shapes.kt, Theme.kt (ambientSageBackdrop)
│               └── viewmodel/   # MainViewModel.kt
├── child/                       # Child Companion (:child) — standalone APK (build/export in Android Studio)
│   └── src/main/
│       ├── res/
│       │   ├── drawable/        # Child launcher mark (separate from Parent)
│       │   ├── font/            # Copied bundled fonts
│       │   ├── values/          # Child strings, colors, themes
│       │   └── xml/             # device_admin_policies.xml
│       └── java/com/example/child/
│           ├── ChildApplication.kt
│           ├── MainActivity.kt
│           ├── data/            # ChildPreferences.kt, ChildApiService.kt, ChildSignalingClient.kt
│           ├── receiver/        # NirapodDeviceAdminReceiver.kt, BootReceiver.kt
│           ├── service/         # ChildProtectionService.kt, ChildNotificationListener.kt
│           ├── webrtc/          # WebRtcSenderManager.kt
│           └── ui/              # ChildViewModel.kt, ChildScreens.kt, ChildPinKeypad.kt, QrScannerView.kt, theme/
└── vps-server/                  # Custom Ubuntu VPS Backend
    ├── package.json
    ├── .env.example             # Runtime secrets live ONLY in server .env (never commit)
    ├── README.md
    ├── src/
    │   ├── config.js
    │   ├── db.js                # SQLite WAL schema + retention cleanup
    │   ├── security.js          # scrypt hashing, HS256 JWT + timingSafeEqual, HMAC coturn creds
    │   ├── server.js            # Fastify REST API + /ws/signal WebSocket relay
    │   └── cli/license-cli.js   # CLI to generate / list / revoke license keys
    └── deploy/
        ├── setup-ubuntu.sh
        ├── nginx-nirapod.conf
        ├── nirapod-api.service
        └── turnserver.conf.template
```

---

## 3. What Was Built, Why, How & Where (Recent Polish, Declutter & Bug-Fix Passes)

### A. Consumer-Grade UI Decluttering & Jargon Removal
- **Why:** Earlier builds exposed developer VPS setup commands, firewall port tables, raw server URLs on the primary login/pairing screens, technical jargon (`VPS`, `WebRTC`, `P2P`, `TLS`, `Opus Mono`, `socket`, `heartbeat`), and large banners after pairing. End users expect a calm, trustworthy consumer app.
- **What & Where:**
  - Removed `VpsSetupGuideCard` / `GuideRow` from `app/src/main/java/com/example/ui/components/CommonComponents.kt`, `AuthOnboardingScreen.kt`, and `AccountLicenseScreen.kt`, plus deleted unused `label_vps_setup_guide` and `action_toggle_torch` strings in `app/src/main/res/values/strings.xml`.
  - Moved the **Server URL** and **Test Connection** controls on both `app/.../ui/screens/AuthOnboardingScreen.kt` and `child/.../ui/ChildScreens.kt` (`PairingScreen`) out of the primary flow into a subtle footer **Server settings** link that opens an `AlertDialog`. Both apps auto-connect to `DEFAULT_VPS_URL` silently.
  - Simplified `AccountLicenseScreen.kt` profile server line to `"Private family server"` + latency ms, tightened video quality segmented labels to fit on one line, and renamed `"Battery & Bandwidth Saver"` to `"Battery & Data Saver"`.
  - Hid the decorative `img_guard_shield` banner in `app/.../ui/screens/GuardScreen.kt` once a child device is paired so Device Admin status, Anti-Uninstall switch, PIN management, Emergency Unlock, and Live Notifications sit immediately above the fold.
  - Replaced all remaining technical copy across `MainViewModel.kt`, `NirapodRepository.kt`, `WebRtcSessionManager.kt`, `PairingSheet.kt`, `LiveSessionScreen.kt`, `LiveMapScreen.kt`, `strings.xml`, `ChildViewModel.kt`, and `ChildScreens.kt`.
  - Replaced the duplicate `VolumeUp` icon in `LiveSessionScreen.kt` Audio mode with `Icons.Outlined.SpeakerPhone` / `Icons.Outlined.PhoneInTalk` so Mute and Speaker controls are visually distinct.

### B. Parent App (`:app`) Functional Bug Fixes
| Bug | Where | Root Cause | Fix |
| --- | --- | --- | --- |
| Map range filter (`Today` / `Last 24h`) didn't reliably re-query Room | `MainViewModel.kt` | `locationHistory` only observed `_selectedDeviceId` via `flatMapLatest`, ignoring `_historyRange` emissions | Switched to `combine(_selectedDeviceId, _historyRange)` before `flatMapLatest` |
| Initial notifications & location history not loaded on auto-select | `MainViewModel.kt` | `refreshNotifications` & `refreshLocationHistory` only ran inside `selectDevice()`, not when the first device auto-selected | Added a collector on `_selectedDeviceId` that fetches both whenever a device becomes active (removed redundant `distinctUntilChanged()` on `StateFlow` to fix Kotlin deprecation error) |
| Speakerphone toggle was a visual no-op | `MainViewModel.kt` | `toggleSpeakerRoute()` only flipped a boolean | Wired real `AudioManager` routing (`setCommunicationDevice`/`clearCommunicationDevice` on API 31+, `isSpeakerphoneOn` on API 24–30) and reset to `MODE_NORMAL` in `stopLiveSession()` and `onCleared()` |
| Remote Torch button did nothing | `LiveSessionScreen.kt`, `MainViewModel.kt` | Child WebRTC `CameraVideoCapturer` holds the camera and ignores `"toggle_torch"` | Removed the dead-end Torch button and state so every visible control works reliably |
| Expired pairing code still allowed Copy / Share | `PairingSheet.kt` | Copy and Share buttons stayed enabled when `remainingSeconds == 0` with no regenerate button | Swapped action row to a primary **Generate New Code** button once expired |
| Live audio waveform stayed flat | `WebRtcSessionManager.kt`, `MainViewModel.kt` | Child never emitted `"audio.level"` signaling events | Polled `PeerConnection.getStats()` every `220ms` on the Parent receiver for `inbound-rtp` audio `audioLevel` (`sqrt` perceptual scaling) and fed it into `audioLevels` |
| Low-battery & guard alert switches did nothing | `MainViewModel.kt` | Settings booleans (`notifyBatteryLow`, `notifyGuardChange`) were saved to DataStore but never read | Wired them inside the `SignalEvent.DeviceStatus` collector to emit alerts when battery drops to `1..20%` (discharging) or when Device Admin is turned off |
| Stale devices remained after server/other-device unpair | `AppDatabase.kt`, `NirapodRepository.kt` | `refreshDevices()` only called `upsertAll()` | Added `DeviceDao.deleteNotIn(activeIds)` and pruned removed rows (or called `clearAll()` when empty) |
| Map camera snapped back on every recomposition | `LiveMapScreen.kt` | `map.controller.setCenter(currentPoint)` ran unconditionally in `AndroidView.update` | Guarded centering with `lastCenteredKey` (`deviceId:lat:lng`) so panning/zooming and filter switching stay put |
| Missing Maps app crash & hardcoded hex colors | `LiveMapScreen.kt` | Raw `startActivity(ACTION_VIEW)` and `#3D6B57` string literals | Wrapped launch in `runCatching` with snackbar feedback and derived overlay colors from `MaterialTheme.colorScheme.primary.toArgb()` |
| License key field stayed filled after activation | `AccountLicenseScreen.kt` | `keyInput` was never cleared on success | Added `LaunchedEffect` clearing `keyInput` only when activation succeeds without error |

### C. Child App (`:child`) Functional Bug Fixes
| Bug | Where | Root Cause | Fix |
| --- | --- | --- | --- |
| GPS interval displayed `"Every 0 min"` for `15 sec` mode | `ChildScreens.kt` | Integer division `locationIntervalSec / 60` | Added `formatIntervalLabel()` displaying `"Every 15 sec"`, `"Every 2 min"`, `"Every 5 min"`, etc. |
| QR scan dropped custom device label | `ChildScreens.kt`, `child/MainActivity.kt` | `onOpenQrScanner` passed no label and hardcoded `Build.MODEL` | Passed typed `deviceName` into `pendingDeviceName` and forwarded it to `parseQrAndClaim()` |
| Accidental 1-tap unpair | `ChildScreens.kt` | `Unpair Device` executed immediately | Added confirmation `AlertDialog` before calling `onUnpair()` |
| Android 10+ background location step missing | `ChildScreens.kt`, `child/MainActivity.kt` | Only requested foreground location permissions | Added `backgroundLocationGranted` tracking and two-step `"Upgrade"` prompt for `ACCESS_BACKGROUND_LOCATION` |
| Single-use screen-share token showed stale `"Enabled"` state | `ChildProtectionService.kt`, `ChildScreens.kt` | `app.mediaProjectionData` was never cleared after session end | Cleared `app.mediaProjectionData = null` on `"stop"` and `onEnded` for screen mode; added Android 14+ single-use note |
| Policy drifted after temporary disconnects | `ChildProtectionService.kt` | `/api/v1/child/policy` was never re-fetched on reconnect | Added `policySyncJob` watching `signaling.isConnected` `false -> true` to sync `antiUninstallEnabled` and `locationIntervalSec` |
| Live quality changes ignored mid-session | `WebRtcSenderManager.kt`, `ChildProtectionService.kt` | `"quality"` command only updated `pendingQuality` | Added `WebRtcSenderManager.updateQuality()` calling `videoCapturer.changeCaptureFormat(width, height, fps)` |
| Camera failure silently fell back to audio-only & duplicate `onEnded` | `WebRtcSenderManager.kt` | Missing `else` branch on `createCameraCapturer()`, unguarded callback, no `stop()` in `MediaProjection.Callback.onStop()` | Guarded `notifyEnded` with `AtomicBoolean`, failed cleanly when camera is unavailable, and called `stop()` on projection stop |
| Server URL update didn't reconnect live socket | `ChildViewModel.kt` | `testVpsHealth()` updated DataStore URL without reconnecting signaling | Reconnected `app.signaling` with stored device token if paired and URL changed |
| Broad notification privacy & scope leak | `ChildNotificationListener.kt` | Limited OTP keyword list; coroutine scope never cancelled | Added `"passcode"`, `"pin code"`, `"login code"`, `"2fa"`, `"password"` redaction and cancelled `scope` in `onDestroy()` |

### D. Boilerplate Removal & Deprecation Fixes
- **Deleted unused starter templates:**
  - `app/src/test/java/com/example/ExampleUnitTest.kt`
  - `app/src/test/java/com/example/ExampleRobolectricTest.kt`
  - `app/src/androidTest/java/com/example/ExampleInstrumentedTest.kt`
- **Cleaned backup rules:** Replaced leftover `TODO` template comments in `app/src/main/res/xml/data_extraction_rules.xml` with explicit exclusions for `sharedpref` and `database` domains (keeps encrypted tokens and local caches out of cloud backup/transfer).
- **Fixed compiler deprecations:**
  - `Icons.Outlined.ScreenShare` -> `Icons.AutoMirrored.Outlined.ScreenShare` (`HomeDashboardScreen.kt`, `ChildScreens.kt`).
  - `androidx.compose.ui.platform.LocalLifecycleOwner` -> `androidx.lifecycle.compose.LocalLifecycleOwner` (`QrScannerView.kt`).
  - `ImageAnalysis.Builder.setTargetResolution` -> `ResolutionSelector` + `ResolutionStrategy` (`QrScannerView.kt`).
  - `LocationListener.onStatusChanged` annotated with `@Suppress("OVERRIDE_DEPRECATION")` (`ChildProtectionService.kt`) rather than deleted, keeping Android 7.0–9 (API 24–28) safe from `AbstractMethodError`.

---

## 4. Key Contracts & Data Flows

- **REST Base:** `https://<server>/api/v1` (HTTPS enforced; `http://` rejected by `Formatters.normalizeVpsUrl` and `ChildViewModel.normalizeHttpsUrl`).
- **Parent Auth:** JWT access + refresh tokens encrypted with Android Keystore AES/GCM (`TokenCrypto.kt`). Refresh serialized via `Mutex` in `NirapodRepository.kt`.
- **Child Auth:** Per-device token returned from `POST /api/v1/pairing/claim`, encrypted via `ChildTokenCrypto` in `ChildPreferences.kt`.
- **WebSocket Signaling:** `wss://<server>/ws/signal?token=<jwt_or_device_token>`
  - Parent -> Child: `stream.request`, `webrtc.offer`, `webrtc.ice`, `stream.command` (`stop`, `switch_camera`, `quality`), `location.ping`, `location.interval`.
  - Child -> Parent: `webrtc.answer`, `webrtc.ice`, `stream.ended`, `audio.level` (optional; Parent now also reads real levels directly via `getStats()`).
  - Server -> Parent: `device.paired`, `device.status`, `location.update`, `notification.new`.
- **VPS Backend Data:** SQLite WAL tables (`users`, `refresh_tokens`, `devices`, `pairing_codes`, `emergency_unlock_codes`, `location_points`, `license_keys`, `child_notifications`). License keys are managed via `vps-server/src/cli/license-cli.js`.

---

## 5. Environment Constraints & Hard Invariants (Do Not Violate)

1. **AI Studio Android Sandbox Scope:** The streaming preview emulator only installs and launches `:app` (**Nirapod Family Lite** Parent app). `:child` (**Nirapod Child**) is compiled alongside `:app` by `compile_applet`, and must be run/exported as its own APK from Android Studio (or `./gradlew :child:assembleDebug`).
2. **Preserve Platform & Signing Configs:**
   - Do **NOT** modify `debug.keystore`, `debug.keystore.base64`, `signingConfigs`, or `buildTypes` signing assignments.
   - Do **NOT** remove `MAJOR_CAPABILITY_SERVER_SIDE_GEMINI_API` from `metadata.json`.
   - Do **NOT** change existing `namespace`, `applicationId`, `compileSdk`, `targetSdk`, or `minSdk`.
   - Do **NOT** create or modify `local.properties`.
3. **Security Hygiene:**
   - Plaintext VPS root and Virtualizor control panel passwords were shared in earlier conversation history—**never** copy, embed, or reference them in any file. Recommend the user rotate those credentials and keep runtime secrets strictly in server-side `/vps-server/.env`.
4. **Verification Command:** Use `compile_applet` after Android changes (it compiles both `:app` and `:child`). No emulator/ADB is available in this container; do not add Espresso/instrumented tests.

---

### E. Elevated Forest Sage UI & UX Upgrade (Parent & Child)
- **Harmonized Theme & Depth:** Both modules now share the Forest Sage primary (`#32604D`), warm alabaster mist backdrop (`#F6F7F2`), complete 5-step light/dark `surfaceContainer*` tiers, `ambientSageBackdrop()` / `ambientChildBackdrop()` radial warmth, refined `Shapes`, and soft elevated hairline card rims.
- **New UX Primitives & Interactions:**
  - `BatteryArcGauge` & `SignalArcGauge` (`ElevatedWidgets.kt`) — spring-animated Compose `Canvas` radial gauges inside each Home device card with charging pulse and merged accessibility semantics.
  - `DeviceSwitcherPill` & `DeviceQuickPickerSheet` — quick-switch bottom sheet across Home, Map, and Guard.
  - `GuardPinKeypadSheet` / `AnimatedPinKeypad` (`ElevatedWidgets.kt`) and `ChildAnimatedPinKeypad` (`ChildPinKeypad.kt`) — custom `3×4` animated numeric keypads with spring dots and horizontal shake on wrong/mismatched PINs.
  - Guard Notification Search & App Filter Chips (`GuardScreen.kt`) — reactive `derivedStateOf` search + scrollable `FilterChip` row with empty-filter recovery.
  - Shimmer loading skeleton (`HomeLoadingSkeleton`), pulsing shield ring (`MinimalHomeScreen`), `AnimatedContent` state transitions, and consistent platform haptic helpers (`rememberNirapodHaptics()`, `rememberChildHaptics()`).

### F. VPS Backend Deployment Hardening
- Updated default VPS domain/IP across `vps-server/src/config.js`, `vps-server/.env.example`, `vps-server/README.md`, `vps-server/deploy/nginx-nirapod.conf`, `vps-server/deploy/setup-ubuntu.sh`, `MainViewModel.kt`, and `ChildPreferences.kt` to `141.229.76.79.nip.io` (`141.229.76.79`).
- `setup-ubuntu.sh` now bootstraps an HTTP-only Nginx vhost for Let's Encrypt webroot challenges and stages TLS certs into `/etc/coturn/certs/` with a Certbot renewal deploy hook so `turnserver` can read them safely.

---

## 6. Verification Status & Recommended Next Steps

- **Last Verified Build:** `compile_applet` verified for both `:app` and `:child` on 2026-12-23; `vps-server` JS & deploy script syntax verified via `node --check` and `bash -n`.
- **Verified Cleanliness:** Zero leftover user-facing developer/protocol jargon across Parent and Child UI strings.
- **Good Next Steps for Future Agents:**
  1. Deploy `/vps-server` on the Ubuntu server via `sudo bash deploy/setup-ubuntu.sh 141.229.76.79.nip.io 141.229.76.79 <email>` (after rotating VPS/panel passwords) and generate an initial test license key with `npm run license:generate`.
  2. Export & sideload `:child` APK on a physical Android device to test real end-to-end WebRTC screen/camera/audio, `MediaProjection` single-use re-consent on Android 14+, Device Admin uninstall guard, and Notification Listener filtering.
  3. Consider adding Robolectric JVM unit tests for `Formatters`, `ChildViewModel.normalizeHttpsUrl`, `MainViewModel`'s `combine(_selectedDeviceId, _historyRange)` filter, and `formatIntervalLabel` if business logic grows.
