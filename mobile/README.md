# Bus Management System mobile client

The Flutter app for Android and iOS in `mobile/` connects to the same Spring Boot and Keycloak services as the web app. Drivers can refresh assignments, view scheduled stops, start or resume a trip, share their location and complete the trip. Passengers can browse active trips and follow the bus on a live map. AppAuth opens the system browser and returns through `io.github.mohsammarraie.busmanagement.mobile:/oauth2redirect`. Access tokens stay in memory. An expired token returns the user to sign-in. Signing out clears the app session and the next sign-in prompts for credentials.

Preferences are available from the gear button before and after sign-in. Choose English, German, Arabic (RTL) or Device language, and Light, Dark or System appearance. Both choices are saved on the device and apply across sign-in and app restarts. The selected language is sent to Keycloak at sign-in. The browser manages its own appearance.

## App structure

- `lib/main.dart` creates the authentication and API clients and starts the app.
- `lib/app.dart` owns the in-memory session, theme and localization. It switches between sign-in and the driver or passenger screens.
- `lib/preferences/` holds local language and appearance settings and their screen.
- `lib/passenger/` lists active trips and polls for the selected trip’s latest position while its map is open. The driver and passenger lists share their paging controls.
- `lib/auth/` handles Keycloak sign-in and its loading, cancellation and retry states.
- `lib/driver/` handles assignments, trip details and lifecycle actions. Assigned trips show a status and put the active trip first. **Resume trip** opens its controls, and returning refreshes the list.
- `lib/driver/tracking/` handles location permission, captures fixes and manages sharing while the trip screen is visible.

## Local Android demo

Use Flutter 3.50.4, Android SDK 36, Java 21 for the Android build, a device or emulator with a browser, and `adb`. The backend still uses Java 25.

From the repository root, start the usual full stack and prepare a demo assignment.

```sh
docker compose up --build -d --wait --wait-timeout 240
sh scripts/seed-demo-routing.sh
python3 scripts/seed-demo-trip.py
```

After changing Spring Boot code, rebuild the backend used by the emulator with
`docker compose up --build -d --no-deps --wait backend`. Then refresh **Assigned trips** in the app.
Flutter hot reload rebuilds the mobile app only.

A fresh realm imports the mobile client. Existing realms skip startup import. For an existing realm, import the `bus-management-mobile` client object from `infra/keycloak/bus-management-realm.json` in the Keycloak admin console. In its dedicated client scope, use **Scope → Assign role** to assign the existing `bus-management` client roles DRIVER and PASSENGER to the scope. Keep **Full scope allowed** off. These settings limit which existing role claims the mobile client can receive. Preserve the existing realm, browser client and users.

With Android debugging enabled, forward the gateway port so the device, system browser and backend agree on the issuer address. Reapply the forward when the device reconnects or the emulator restarts. With multiple devices attached, use `adb -s <device-id> reverse tcp:8082 tcp:8082` and `flutter run -d <device-id>`.

```sh
adb devices
adb reverse tcp:8082 tcp:8082
cd mobile
flutter pub get --enforce-lockfile
flutter run
```

Sign in with `demo-driver` and `DEMO_USER_PASSWORD` from the root `.env`. Use the refresh button or pull down to load new assignments. Open the seeded trip, select **Start trip** or **Resume trip**, then **Share location**. On the emulator, send a synthetic point from **Extended Controls → Location**. Sign in as `demo-passenger` in a separate web browser session, open **Trips**, and select **View position**. On mobile, sign in as `demo-passenger`, refresh **Active trips**, and open **View bus location**. The map follows the bus until you pan or zoom. Tap **Center on bus** to resume following. Completing the trip hides its position and removes it from **Active trips** on refresh.


## iOS simulator build

Use Flutter 3.50.4 and Xcode with an iOS Simulator runtime. Select full Xcode as the active developer directory so Dart native build hooks can find the simulator SDK. From `mobile/`:

```sh
flutter pub get --enforce-lockfile
BYPASS_PERMISSION_LOCATION_ALWAYS=1 flutter build ios --simulator --debug --no-pub
```

The separate [Mobile iOS CI](../.github/workflows/mobile-ios-ci.yml) workflow runs this unsigned build. Its result is reported independently of the Android checks. The environment variable configures Geolocator’s Swift package for while-in-use location. The build outputs `build/ios/iphonesimulator/Runner.app`. To launch it through Flutter, boot an iOS simulator and pass its device ID from `flutter devices` to `BYPASS_PERMISSION_LOCATION_ALWAYS=1 flutter run -d <simulator-id>`. The iOS runner registers the same Keycloak callback as Android. Physical-device builds require Xcode signing and an HTTPS `BMS_ORIGIN` for release builds. The simulator can use the local gateway directly on `localhost`.

## Server origin

Debug builds default to `http://localhost:8082`. For another loopback port, update ADB forwarding if running on Android and pass `--dart-define=BMS_ORIGIN=http://localhost:<port>`. Set `BMS_ORIGIN` to the deployed gateway’s HTTPS origin for release builds or a deployed demo. The gateway must serve both `/api` and `/identity` under that origin.

## Location sharing

The app requests location access when the driver taps **Share location**. The trip screen shows the last successful upload time. Sharing stops when the app is backgrounded or the device locks, when the driver leaves the trip screen, when the trip ends, or when the session expires. The driver starts sharing again from the active trip after returning or signing in. See the [tracking behavior and screen-off design](../docs/live-tracking-api.md#flutter-driver).

## API boundary

The public client uses authorization code with S256 PKCE. Spring validates mobile access tokens before returning account roles from `GET /api/auth/mobile/me`. Drivers see assigned trips and take precedence on dual-role accounts. Passengers read active trips and their latest positions via the [live tracking API](../docs/live-tracking-api.md#flutter-passenger). Other accounts are prompted to sign in with a supported role.

Driver reads, lifecycle actions and [location publishing](../docs/live-tracking-api.md#flutter-driver) remain scoped to the driver’s own trips. Resume reads current trip state. After a failed request, reload to check the current status before trying an action again.

## Checks

From `mobile/`, run the shared Flutter checks and Android build from [Mobile CI](../.github/workflows/mobile-ci.yml):

```sh
flutter pub get --enforce-lockfile
dart format --output=none --set-exit-if-changed lib/api lib/app.dart lib/auth lib/driver lib/passenger lib/preferences lib/trips lib/main.dart test
flutter analyze --no-pub --fatal-infos
flutter test --no-pub
flutter build apk --debug --no-pub
```

The [Compose smoke test](../scripts/smoke-compose.py) checks mobile bearer uploads, passenger map reads and role restrictions with Keycloak and PostgreSQL. The Android 14 emulator check covered the browser callback and synthetic GPS updates on the passenger map. Physical-device testing over HTTPS is tracked in the [roadmap](../docs/next-steps.md).
