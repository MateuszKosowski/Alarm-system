# AlarmSystem

[![CI](https://github.com/MateuszKosowski/Alarm-system/actions/workflows/ci.yml/badge.svg)](https://github.com/MateuszKosowski/Alarm-system/actions/workflows/ci.yml)
[![Android demo](https://img.shields.io/badge/Android-Download_APK-087F82?logo=android&logoColor=white)](https://github.com/MateuszKosowski/Alarm-system/releases/download/v0.2.0/AlarmSystem-demo-0.2.0.apk)

A school drill notification prototype built with **Java 25, Spring Boot, PostgreSQL and Flutter**. Teachers can start and cancel drills. Students receive updates on Android, including when their phones are locked. Administrators manage schools, QR invitations and devices through a web dashboard.

What happens if a cancellation reaches a phone **before** the alarm? The native Android receiver remembers the newer revision and ignores the late start message. The [delivery logic](#how-the-connected-system-works) also covers retries, server restarts and duplicate events.

**Project status** — Development has ended and the original server is offline. The Android demo runs entirely on one phone. The prototype is for test drills only and should never be used for real emergencies.

<p align="center">
  <img src="docs/screenshots/connected-welcome.png" width="32%" alt="Join a school by scanning a QR code or entering an invitation code">
  <img src="docs/screenshots/teacher-alarm.png" width="32%" alt="Teacher view showing an active drill, who started it and the option to cancel it">
  <img src="docs/screenshots/notification-settings.png" width="32%" alt="Android notification settings showing enabled alerts and alarm volume at 100%">
  <br>
  <em>Connected app with sample data · Join a school · Manage a drill as a teacher · Set up alerts</em>
</p>

## Try the Android demo

**[Download the signed APK](https://github.com/MateuszKosowski/Alarm-system/releases/download/v0.2.0/AlarmSystem-demo-0.2.0.apk)** · [Release notes and SHA-256](https://github.com/MateuszKosowski/Alarm-system/releases/tag/v0.2.0) · [Build from source](mobile/README.md)

The interface is in Polish. You can try both roles without an account, QR code or network connection.

1. Tap **Wybierz rolę → Nauczyciel** (choose the teacher role). Leave the example name in place, tick the confirmation box and tap **Dołącz testowo** (join the demo).
2. Tap **Symuluj alarm** (simulate a drill), then **Zobacz jako uczeń** (view as a student). Both screens share the same drill state.
3. Tap **Zobacz jako nauczyciel** to return to the teacher view, then **Odwołaj alarm** to cancel the drill.

The simulation is silent. You can test sound and vibration separately in settings. The release APK has no internet permission and cannot notify other phones.

## How the connected system works

An administrator creates a school and issues role-specific QR invitations. When a teacher starts a drill from the [school home screen](docs/screenshots/teacher-home.png), the backend checks their permissions, records the drill in PostgreSQL and queues notifications for Pushy. Phones also reconcile their state with the API over HTTPS.

| Failure scenario | How the system handles it |
| --- | --- |
| A cancellation arrives before the start message | The [Android receiver](mobile/android/app/src/main/java/pl/schoolalarm/mobile/push/SchoolAlarmMessage.java) compares revisions. Once it stores revision 2, a delayed revision 1 cannot restart the alarm. |
| A teacher loses connectivity after sending a command | The [alarm service](backend/src/main/java/pl/schoolalarm/backend/service/SchoolAlarmService.java) recognizes the request ID and returns the original result on retry. |
| The server stops before sending notifications | The alarm and outgoing messages share a database transaction. The [queue dispatcher](backend/src/main/java/pl/schoolalarm/backend/service/PushQueueDispatcher.java) resumes pending work from PostgreSQL after restart. |
| The Flutter screen is closed | A [native Android service](mobile/android/app/src/main/java/pl/schoolalarm/mobile/notifications/AlarmPlaybackService.java) handles short audio playback. Permissions, volume and device-specific background restrictions still apply. |

## Administration

The Thymeleaf dashboard supports two-factor authentication with TOTP. Administrators can review registered devices, alarm history and pending deliveries. This screenshot shows a local installation with synthetic data.

![Admin dashboard showing three schools, 126 devices and the delivery queue](docs/screenshots/dashboard.png)

## Run locally

### Android demo

With Flutter, the Android SDK and a phone or emulator available, start in the repository root.

```sh
cd mobile
flutter pub get
flutter run
```

### Backend and dashboard

Use Docker Compose v2 from the repository root. For a fresh installation, copy [`.env.example`](.env.example) to `.env`. Set unique values for `POSTGRES_PASSWORD` and `APP_PASSWORD`. Generate `ADMIN_MFA_ENCRYPTION_KEY` once with `openssl rand -base64 32`. Keep your existing key if you reuse a database.

```sh
docker compose up --build -d --wait
```

Flyway initializes the database. Open [localhost:8080/admin](http://localhost:8080/admin), sign in with `APP_USER` and `APP_PASSWORD`, and enroll an authenticator app. You can explore the dashboard without a Pushy key.

To send drills between phones, configure Pushy on the backend, expose the API over HTTPS and build the [connected Android variant](mobile/README.md#connect-to-your-own-backend).

## Testing

[Continuous integration](.github/workflows/ci.yml) runs Spring Boot tests against PostgreSQL 18, JavaScript tests for the dashboard, Flutter analysis and tests, and native JVM tests for both Android variants. A [separate release check](.github/workflows/demo.yml) installs a minified APK on an emulator and exercises the demo through a process restart.

The connected version was also tested on physical devices including a Pixel 9 Pro XL, Samsung Galaxy S23 and realme 12 Pro+. The [device test log](docs/testy-urzadzen.md) separates observed behavior from delivery acknowledgements. A successful delivery receipt alone cannot establish that someone heard an alarm.

## Technical documentation

The detailed engineering notes are in Polish.

[Scope and limitations](docs/wymagania.md) · [Data flow diagrams](docs/przeplywy-danych.md) · [Database schema](docs/baza-danych.md) · [Security](docs/bezpieczenstwo.md) · [Android notifications](docs/powiadomienia-android.md) · [Setup and local tests](docs/stack-technologiczny.md) · [Environment variables](docs/konfiguracja-env.md)
