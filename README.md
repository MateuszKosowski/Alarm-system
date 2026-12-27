# AlarmSystem

[![CI](https://github.com/MateuszKosowski/Alarm-system/actions/workflows/ci.yml/badge.svg)](https://github.com/MateuszKosowski/Alarm-system/actions/workflows/ci.yml)
[![Demo APK](https://img.shields.io/badge/Android-pobierz_APK-087F82?logo=android&logoColor=white)](https://github.com/MateuszKosowski/Alarm-system/releases/download/v0.2.0/AlarmSystem-demo-0.2.0.apk)

Nauczyciel ogłasza próbny alarm, a uczeń może odebrać go na zablokowanym telefonie. Co się stanie, jeśli sieć dostarczy odwołanie **przed** samym alarmem? Aplikacja zapamięta odwołanie i zignoruje spóźniony sygnał.

AlarmSystem to prototyp szkolnego systemu powiadomień. Łączy aplikację **Flutter**, natywny odbiornik **Android** oraz panel i API w **Javie 25 i Spring Boot**. Projekt zakończył się na etapie alarmów testowych. Dawne wdrożenie jest wyłączone. **Demo działa bez serwera**, na jednym telefonie.

<p align="center">
  <img src="docs/screenshots/welcome.png" width="30%" alt="Ekran startowy z wyborem roli bez kodu QR">
  <img src="docs/screenshots/student.png" width="30%" alt="Widok ucznia podczas alarmu testowego">
  <img src="docs/screenshots/cancelled.png" width="30%" alt="Widok nauczyciela po odwołaniu alarmu">
</p>

## Wypróbuj na Androidzie

**[Pobierz podpisane APK](https://github.com/MateuszKosowski/Alarm-system/releases/download/v0.2.0/AlarmSystem-demo-0.2.0.apk)** · [Wydanie 0.2.0 i suma kontrolna](https://github.com/MateuszKosowski/Alarm-system/releases/tag/v0.2.0) · [Uruchom ze źródeł](mobile/README.md)

1. Otwórz **Wybierz rolę → Nauczyciel**, potwierdź przykładowe dane i wybierz **Dołącz testowo**.
2. Dotknij **Symuluj alarm**, a potem **Zobacz jako uczeń**. Oba widoki pokazują stan tej samej próby.
3. Wróć do widoku nauczyciela i wybierz **Odwołaj alarm**.

Symulacja jest cicha. W ustawieniach można osobno uruchomić próbę dźwięku i wibracji. Wydanie demonstracyjne nie ma uprawnienia do internetu i nie wysyła wiadomości na inne telefony. Projekt nie jest przeznaczony do zgłaszania rzeczywistych zagrożeń.

## Jak działa pełna wersja

Administrator tworzy szkołę i zaproszenia QR w panelu. Rola wynika z zaproszenia. Backend sprawdza uprawnienia nauczyciela, zapisuje alarm w PostgreSQL i zleca wysyłkę przez Pushy. Telefon synchronizuje stan przez HTTPS.

| Problem | Rozwiązanie w kodzie |
| --- | --- |
| Odwołanie dociera jako pierwsze | [Odbiornik Androida](mobile/android/app/src/main/java/pl/schoolalarm/mobile/push/SchoolAlarmMessage.java) porównuje numery rewizji. Po odwołaniu zapisanym jako rewizja 2 spóźniona rewizja 1 nie uruchomi sygnału. |
| Telefon traci połączenie po wysłaniu polecenia | [Serwis alarmów](backend/src/main/java/pl/schoolalarm/backend/service/SchoolAlarmService.java) rozpoznaje ponowione żądanie po identyfikatorze i zwraca poprzedni wynik. |
| Backend zatrzymuje się przed wysyłką | Stan alarmu i zlecenia wysyłki trafiają do jednej transakcji. Po restarcie [mechanizm obsługi kolejki](backend/src/main/java/pl/schoolalarm/backend/service/PushQueueDispatcher.java) wznawia pracę z PostgreSQL. |
| Ekran jest zablokowany | [Natywna usługa Androida](mobile/android/app/src/main/java/pl/schoolalarm/mobile/notifications/AlarmPlaybackService.java) obsługuje krótki sygnał niezależnie od interfejsu Fluttera. Działanie zależy od uprawnień, ustawień i producenta telefonu. |

[Diagramy przepływu danych](docs/przeplywy-danych.md) · [Schemat bazy i migracje](docs/baza-danych.md) · [Bezpieczeństwo](docs/bezpieczenstwo.md) · [Powiadomienia na Androidzie](docs/powiadomienia-android.md)

## Panel administratora

Panel w Thymeleaf pozwala zarządzać szkołami, zaproszeniami i urządzeniami oraz sprawdzać historię alarmów i kolejkę powiadomień. Logowanie wymaga hasła i kodu TOTP. Poniżej widok lokalnej instalacji z fikcyjnymi danymi.

![Panel administratora prezentujący trzy szkoły, 126 urządzeń i kolejkę powiadomień](docs/screenshots/dashboard.png)

## Uruchomienie lokalne

**Demo ze źródeł** wymaga Flutter SDK, Android SDK oraz emulatora lub telefonu. Zacznij w katalogu głównym repozytorium.

```sh
cd mobile
flutter pub get
flutter run
```

**Panel i API** uruchomisz przez Docker Compose v2. Przygotuj `.env` według [instrukcji konfiguracji](docs/stack-technologiczny.md#uruchomienie-backendu-lokalnie), w tym własne hasła i klucz MFA. Polecenie wykonaj w katalogu głównym repozytorium.

```sh
docker compose up --build -d --wait
```

Panel będzie dostępny pod adresem [localhost:8080/admin](http://localhost:8080/admin). Flyway utworzy schemat w nowej bazie. Aby wymieniać alarmy między urządzeniami, udostępnij telefonom API przez HTTPS, skonfiguruj Pushy i zbuduj [wariant aplikacji `connected`](mobile/README.md#uruchomienie-ze-źródeł).

## Testy i ograniczenia

[GitHub Actions](.github/workflows/ci.yml) uruchamia testy Spring Boot z PostgreSQL 18, testy JavaScript panelu, analizę i testy Fluttera oraz testy JVM obu wariantów Androida. [Osobny przepływ wydania](.github/workflows/demo.yml) instaluje APK na emulatorze i sprawdza cały scenariusz demo.

Wersję serwerową testowano m.in. na telefonach Pixel 9 Pro XL, Samsung Galaxy S23 i realme 12 Pro+. [Dziennik prób](docs/testy-urzadzen.md) rozróżnia wyniki zaobserwowane na urządzeniach od potwierdzeń technicznych. Sam zapis o wysłaniu powiadomienia nie dowodzi, że ktoś usłyszał alarm.

[Zakres projektu](docs/wymagania.md) · [Wersje narzędzi i testy lokalne](docs/stack-technologiczny.md#testy) · [Zmienne środowiskowe](docs/konfiguracja-env.md)
