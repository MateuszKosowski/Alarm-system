# AlarmSystem na Androida

[**Pobierz demo APK**](https://github.com/MateuszKosowski/Alarm-system/releases/download/v0.2.0/AlarmSystem-demo-0.2.0.apk) · [Opis projektu](../README.md) · [Testy na telefonach](../docs/testy-urzadzen.md)

Wersja demonstracyjna działa na jednym urządzeniu. Wersja z serwerem wymaga własnego wdrożenia. Aplikacje mają osobne identyfikatory, dzięki czemu można je zainstalować obok siebie.

| Wariant | Identyfikator Androida | Zastosowanie |
| --- | --- | --- |
| `demo` (domyślny) | `pl.schoolalarm.mobile.demo` | Fikcyjna szkoła, dwa widoki tego samego alarmu i lokalna próba dźwięku. |
| `connected` | `pl.schoolalarm.mobile` | Dołączenie kodem QR, API przez HTTPS, rejestracja w Pushy i odbiór w tle. |

## Demo offline

Dotknij **Wybierz rolę → Nauczyciel**, potwierdź przykładowe dane i wybierz **Dołącz testowo**.
Po uruchomieniu symulacji przełącz widok na ucznia. Powrót do widoku nauczyciela umożliwia odwołanie alarmu.
Możesz też zacząć jako uczeń i zasymulować odbiór obu zdarzeń.

- Symulacja na ekranie jest cicha. **Otwórz ustawienia → Uruchom próbę alarmu** pozwala osobno sprawdzić powiadomienie, dźwięk i wibracje na tym telefonie. Próba wymaga potwierdzenia.
- Aplikacja zapamiętuje lokalnie dane z formularza. Użyj fikcyjnych danych. **Opuść szkołę** usuwa przypisanie. Zmiana widoku podczas symulacji nie zmienia zapisanej roli.
- Aby sprawdzić skaner, otwórz na komputerze [stronę z kodami demo](demo/index.html) z lokalnej kopii repozytorium. Kody są też dostępne osobno dla [nauczyciela](demo/teacher.svg) i [ucznia](demo/student.svg).

## Uruchomienie ze źródeł

Polecenia wykonaj w katalogu `mobile`. Projekt sprawdzono na Flutterze 3.47.7 z Dartem 3.13.5 i Android SDK 36. APK można instalować od Androida 7.0. Obsługa kanałów powiadomień wymaga Androida 8.0 lub nowszego.

```sh
flutter pub get
flutter devices
flutter run
```

Dla wersji serwerowej skopiuj [config/server.json](config/server.json) do `config/server.local.json` i zmień `API_BASE_URL` na własny adres HTTPS dostępny z telefonu, bez ścieżki i parametrów. Klucz Pushy pozostaje po stronie backendu.

```sh
flutter run --flavor connected --dart-define-from-file=config/server.local.json
```

## Weryfikacja i budowanie

```sh
flutter analyze
flutter test
flutter build apk --debug --flavor demo
```

Po pierwszej kompilacji uruchom w katalogu `android` testy JVM poleceniem `./gradlew :app:testDemoDebugUnitTest :app:testConnectedDebugUnitTest`. W PowerShell użyj `.\gradlew.bat`.

Podpisane wydanie demonstracyjne buduje się poleceniem `flutter build apk --release --flavor demo` po [konfiguracji klucza](../docs/stack-technologiczny.md#demo-offline). Bez prywatnego klucza ten wariant release pozostaje niepodpisany. Gotowy plik znajdziesz w `build/app/outputs/flutter-apk/app-demo-release.apk`.

Więcej o [ustawieniach kompilacji](../docs/konfiguracja-env.md#11-konfiguracja-fluttera) i [natywnej obsłudze alarmu](../docs/powiadomienia-android.md).
