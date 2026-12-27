# AlarmSystem for Android

[**Download the demo APK**](https://github.com/MateuszKosowski/Alarm-system/releases/download/v0.2.0/AlarmSystem-demo-0.2.0.apk) · [Project overview](../README.md) · [Device test log (Polish)](../docs/testy-urzadzen.md)

Flutter provides the interface. Native Java code handles notification channels, vibration, audio playback and background delivery on Android. The two build variants have separate application IDs so they can be installed side by side.

| Variant | Android application ID | Features |
| --- | --- | --- |
| `demo` (default) | `pl.schoolalarm.mobile.demo` | Fictional school, two views of a single simulated drill and an optional local sound test. |
| `connected` | `pl.schoolalarm.mobile` | School-issued invitations, HTTPS API, Pushy registration and background delivery. Requires your own server. |

## Explore the offline demo

The app is in Polish. Choose **Wybierz rolę → Nauczyciel** (teacher), confirm the sample details and tap **Dołącz testowo** (join). Start a drill with **Symuluj alarm** and switch to the student view with **Zobacz jako uczeń**. Switch back to the teacher view to cancel. You can also start as **Uczeń** (student) and simulate receiving a drill and its cancellation.

- **Sound and vibration** are optional. Tap **Otwórz ustawienia → Uruchom próbę alarmu** and confirm the local test. The on-screen simulation itself is silent.
- **Local data** includes the selected role and the example teacher name, if applicable. Use fictional details. **Opuść szkołę** (leave school) clears the saved membership. Switching views during a drill leaves the saved role unchanged.
- **QR scanning** is optional. Open the [demo code page](demo/index.html) from a local checkout on another screen, or display the [teacher](demo/teacher.svg) or [student](demo/student.svg) code directly.

<details>
<summary>View the offline demo screens</summary>

<p align="center">
  <img src="../docs/screenshots/welcome.png" width="30%" alt="Offline demo with role selection and QR scanning">
  <img src="../docs/screenshots/student.png" width="30%" alt="Student view of a simulated drill">
  <img src="../docs/screenshots/cancelled.png" width="30%" alt="Teacher view after cancelling the simulated drill">
</p>

</details>

## Run from source

The project was tested with Flutter 3.47.7, Dart 3.13.5 and Android SDK 36. Installation requires Android 7.0 or later. Notification channel configuration requires Android 8.0 or later.

Run these commands from `mobile` with an emulator or USB debugging device available.

```sh
flutter pub get
flutter devices
flutter run
```

## Connect to your own backend

Copy [config/server.json](config/server.json) to `config/server.local.json` and replace `API_BASE_URL` with your own HTTPS origin, reachable from the phone and free of paths or query parameters. The original deployment is offline. Keep the Pushy secret API key on the server.

```sh
flutter run --flavor connected --dart-define-from-file=config/server.local.json
```

## Test and build

```sh
flutter analyze
flutter test
flutter build apk --debug --flavor demo
```

The first Android build prepares the Gradle wrapper. From `mobile/android`, run `./gradlew :app:testDemoDebugUnitTest :app:testConnectedDebugUnitTest`. On Windows use `.\gradlew.bat`.

For a signed release, create a private `android/demo-key.properties` file with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`. The keystore path is relative to `mobile/android` unless absolute. The connected variant uses a separate `android/key.properties`. Release builds remain unsigned if the corresponding file is absent.

```sh
flutter build apk --release --flavor demo
```

The output is `build/app/outputs/flutter-apk/app-demo-release.apk`. The [release workflow](../.github/workflows/demo.yml) uses a temporary test key on an Android emulator. The distribution key stays outside CI.

[Build configuration (Polish)](../docs/konfiguracja-env.md#11-konfiguracja-fluttera) · [Native notification handling (Polish)](../docs/powiadomienia-android.md)
