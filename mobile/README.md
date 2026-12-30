# Bus Management System mobile client

Flutter driver companion for Android and iOS. Drivers sign in with Keycloak, open an assignment and start, resume or complete its trip. AppAuth opens the system browser and returns through `io.github.mohsammarraie.busmanagement.mobile:/oauth2redirect`. Access tokens stay in memory. An expired token returns the user to sign-in. Signing out clears the app session and the next sign-in prompts for credentials.

Preferences are available from the gear button before and after sign-in. Choose English, German, Arabic (RTL) or Device language, and Light, Dark or System appearance. Both choices are saved on the device and apply across sign-in and app restarts. The selected language is sent to Keycloak at sign-in. The browser manages its own appearance.

## App structure

- `lib/main.dart` creates the authentication and API clients and starts the app.
- `lib/app.dart` owns the in-memory session, theme and localization. It switches between sign-in and the driver screen.
- `lib/preferences/` holds local language and appearance settings and their screen.
- `lib/auth/` handles Keycloak sign-in and its loading, cancellation and retry states.
- `lib/driver/` handles the assignments API and screen. The screen owns pagination and errors. A 401 clears the app session and returns to sign-in. Future trip screens can share that session, and a passenger feature can reuse the sign-in screen.

## Local Android demo

Use Flutter 3.50.4, Android SDK 36, Java 21 for the Android build, a device or emulator with a browser, and `adb`. The backend still uses Java 25.

From the repository root, start the usual full stack and prepare a demo assignment.

```sh
docker compose up --build -d --wait --wait-timeout 240
sh scripts/seed-demo-routing.sh
python3 scripts/seed-demo-trip.py
```

A fresh realm imports the mobile client. Existing realms skip startup import. For an existing realm, import the `bus-management-mobile` client object from `infra/keycloak/bus-management-realm.json` in the Keycloak admin console. In its dedicated client scope, use **Scope → Assign role** to assign the existing `bus-management` client roles DRIVER and PASSENGER to the scope. Keep **Full scope allowed** off. These settings limit which existing role claims the mobile client can receive. Preserve the existing realm, browser client and users.

With Android debugging enabled, forward the gateway port so the phone, system browser and backend agree on the issuer address.

```sh
adb devices
adb reverse tcp:8082 tcp:8082
cd mobile
flutter pub get --enforce-lockfile
flutter run
```

Sign in with `demo-driver` and the local demo password. Open the seeded assignment and check its ordered stops. Start the trip, go back to the assignments, reopen it to resume, and complete it. Try `demo-passenger` and confirm driver access is denied. If using another loopback gateway port, reverse that port and pass `--dart-define=BMS_ORIGIN=http://localhost:<port>`. Set `BMS_ORIGIN` to an HTTPS origin for release builds. On Android, cleartext is limited to debug builds on localhost.

## iOS simulator build

Use Flutter 3.50.4 and Xcode with an iOS Simulator runtime. Select full Xcode as the active developer directory so Dart native build hooks can find the simulator SDK. From `mobile/`:

```sh
flutter pub get --enforce-lockfile
flutter build ios --simulator --debug --no-pub
```

The build outputs `build/ios/iphonesimulator/Runner.app`. To launch it through Flutter, boot an iOS simulator and pass its device ID from `flutter devices` to `flutter run -d <simulator-id>`. The iOS runner registers the same Keycloak callback as Android. Physical-device builds require Xcode signing and an HTTPS `BMS_ORIGIN` for release builds.

## API boundary

The public client requires authorization code with S256 PKCE. Spring accepts mobile access tokens for assignment list and detail, trip read, start and complete. It validates issuer, signature, expiry, audience, authorized party and DRIVER role. The Keycloak subject identifies the driver for ownership checks. Browser sessions keep their existing CSRF protection. Resume reads current trip state. After a failed request, reload to check the current status before trying an action again.

## Checks

```sh
flutter analyze
flutter test
flutter build apk --debug
```
