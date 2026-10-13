# Stack technologiczny aplikacji alarmowej

Pierwsza wersja powstaje na Androida i będzie testowana na telefonie właściciela projektu.
Proponowany interfejs mobilny: Flutter. iOS wraca do zakresu po uruchomieniu Androida.
Kolejność prac i kryteria gotowości opisuje [plan Androida](plan-android.md).

Gotowe są panel administratora całego systemu, tworzenie szkół, generowanie zaproszeń QR z rolą i ważnością, podgląd tabel,
migracje PostgreSQL, API dołączania instalacji i Docker z nakładką HTTPS. Aplikacja,
API alarmów i wysyłka push pozostają do wdrożenia. Poniżej opisano stos obecny oraz planowany dla kolejnych etapów.

## Backend

| Element | Wybór |
|---|---|
| Język i runtime | Java 25 LTS, Eclipse Temurin |
| Framework | Spring Boot 4.1.1 |
| Budowanie | Maven Wrapper 3.9.16 |
| API | REST/JSON; [kontrakt urządzeń](api-urzadzen.md), OpenAPI planowane |
| Uwierzytelnianie i role | Spring Security |
| Dane | PostgreSQL 18; obecne repozytoria korzystają z Spring JDBC |
| Migracje | Flyway |
| Panel właściciela systemu | Spring MVC + Thymeleaf + własny CSS; hasło i TOTP |
| Panel administratora szkoły | Planowany dostęp ograniczony do własnej szkoły |
| Wysyłka powiadomień | Osobne adaptery APNs oraz zatwierdzonego kanału Android |

Spring Boot 4.x obsługuje Java 25: [wymagania Spring Boot](https://docs.spring.io/spring-boot/system-requirements.html).
Panel działa w tej samej aplikacji Java; nie wymaga osobnej aplikacji SPA ani serwera frontendu.

## Android

- Aplikacja: **Flutter + Dart**, Flutter SDK, Android Studio i Android SDK.
- Proponowane minimum produktu: Android 10+; target SDK zgodny z wymaganiami Google Play przy publikacji.
- Jedna aplikacja z ekranami dostosowanymi do uprawnień ucznia i nauczyciela.
- Widgety: natywne **AppWidgetProvider + RemoteViews**, akcje przez PendingIntent;
  integracja z Flutterem przez kod platformy. Natywna część Androida może korzystać z Javy.
- Powiadomienia: NotificationCompat, kanał o wysokiej ważności, własny dźwięk i wibracja.
- Konfiguracja: wymagane uprawnienia, sprawdzenie ustawień kanału, zdalne powiadomienie testowe i potwierdzenie użytkownika.
- QR: skaner w aplikacji Flutter; alternatywnie ręczne wpisanie kodu szkoły.
- HTTP: klient REST/JSON w Flutterze; lokalny ostatni status w prywatnym magazynie aplikacji.
- Poświadczenia zabezpieczone kluczami z Android Keystore.
- Kanał push: adapter FCM **wyłącznie po rozstrzygnięciu dopuszczalności zastosowania**.

Dokumentacja: [widgety Android](https://developer.android.com/develop/ui/views/appwidgets/overview),
[kanały powiadomień](https://developer.android.com/develop/ui/views/notifications/channels),
[przygotowanie Fluttera na Androida](https://docs.flutter.dev/platform-integration/android/setup).

## iOS — kolejny etap

- Wspólny interfejs i logika we Flutterze; natywne rozszerzenia i widgety w **Swift**,
  budowane z Xcode na Macu.
- Proponowane minimum: **iOS 17**, aby wykorzystać interaktywne widgety.
- Widgety: **WidgetKit + App Intents** do uruchamiania i odwoływania alarmu.
- Powiadomienia: **UserNotifications + bezpośrednie APNs**, poziom Time Sensitive.
- Serwer łączy się z APNs przez HTTP/2 i uwierzytelnia kluczem Apple `.p8`.
- **Notification Service Extension** przetwarza payload i zapisuje ostatni status, gdy system ją uruchomi.
- **App Groups** współdzielą stan między aplikacją, rozszerzeniem i widgetami.
- URLSession do API; Keychain do poświadczeń, z odpowiednią grupą dostępu dla rozszerzeń.
- QR: AVFoundation; konfiguracja i zdalny test z potwierdzeniem użytkownika.
- Zgody i test nadają status „gotowe do alarmów”; przy odmowie zgody pozostają dostępne historia i ręczny odczyt stanu, zgodnie z [Apple Review 4.5.4](https://developer.apple.com/app-store/review/guidelines/#apple-sites-and-services).
- Opcjonalnie na **iOS 26+**: WidgetKit Push Notifications jako dodatkowy mechanizm odświeżania.
- Mac z Xcode, fizyczny iPhone i konto Apple Developer do podpisywania oraz konfiguracji APNs.

Widgety pokazują ostatni znany stan, godzinę zdarzenia i ostatniej aktualizacji.
Odświeżanie przez system, rozszerzenie i timeline może być opóźnione; widget nie potwierdza aktualnego bezpieczeństwa.
Time Sensitive respektuje ustawienia Focus, wyciszenia, głośności i wibracji; Critical Alerts oraz AlarmKit pozostają rozszerzeniem poza V1.
Źródła: [WidgetKit](https://developer.apple.com/documentation/widgetkit),
[push do widgetów](https://developer.apple.com/documentation/widgetkit/updating-widgets-with-widgetkit-push-notifications).

## Architektura i zabezpieczenia

- **Monolit modularny**: szkoły, członkostwo, uprawnienia, urządzenia, alarmy, historia, wysyłka.
- PostgreSQL przechowuje bieżący stan i historię; zapis alarmu oraz zadania wysyłki w jednej transakcji (**outbox**).
- Worker przetwarza outbox: ograniczona współbieżność, ponowienia, wygaszanie zadań i obsługa nieważnych identyfikatorów urządzeń.
- Payload zawiera `eventId`, `alarmId`, `revision`, `startedAt`, `cancelledAt`, `expiresAt`; klient odrzuca starsze wersje stanu.
- Wygaśnięcie ważności jest odrębnym stanem od odwołania i nie oznacza potwierdzenia bezpieczeństwa.
- Start i odwołanie są idempotentne; widget nauczyciela pokazuje potwierdzenie dopiero po odpowiedzi API.
- Odbiorcy wynikają z przypisania urządzenia do szkoły w bazie; uprawnienia sprawdza serwer przy każdej akcji.
- Administrator wybiera szkołę i rolę zaproszenia QR. Przy dołączeniu API odczytuje rolę
  z zaproszenia w bazie; użytkownik telefonu nie podaje jej samodzielnie.
- Join nauczyciela wymaga imienia i nazwiska; profil `persons`
  oraz `devices.person_id` powstają w jednej transakcji. Rejestracja odbywa się na zaufanie
  w obecności administratora; formalne zatwierdzanie przez panel szkoły jest kolejnym etapem.
- Panel: hasło i TOTP, sesja, bezpieczne cookies, CSRF; mobile: prywatny token instalacji,
  którego hash przechowuje `devices.api_token_hash`.
- Uczeń może używać pseudonimowego konta instalacji; bez nazwiska, PESEL, lokalizacji czy książki kontaktów.
- Logi audytowe obejmują nadanie ról, uruchomienie i odwołanie; nie zapisują poświadczeń ani pełnych tokenów push.
- Testy: JUnit + Testcontainers dla uprawnień i stanu alarmu oraz testy powiadomień/widgetów na fizycznych telefonach obu platform.

## Docker i propozycja serwera

- Lokalnie: **Docker Compose** z usługami `backend` i `postgres`; nakładka serwerowa dodaje `caddy`.
- **Caddy** obsługuje HTTPS i odnawianie certyfikatów; dostęp z zewnątrz tylko przez HTTPS.
- Serwer testowy: jedna VM Linux **w Polsce**, ze stałym adresem HTTPS.
  Dostawcę, warunki próby, koszt i domenę wybieramy przy zadaniu wdrożenia.
- Rozmiar VM dobieramy do testów; konfigurację produkcyjną weryfikujemy obciążeniem.
- PostgreSQL w prywatnej sieci Compose, trwały wolumen; backup bazy poza VM i sprawdzona procedura odtworzenia.
- Monitoring dostępności API, błędów wysyłki, wieku outbox i wykonania backupów; Spring Boot Actuator.
- Sekrety dostarczane poza repozytorium; obrazy i wdrożenia automatyzowane przez CI.
- Jedna VM i lokalna baza stanowią pojedynczy punkt awarii. Większe wdrożenie wymaga redundancji i osobnego projektu utrzymania.
- Hosting jest propozycją do potwierdzenia warunków danego zastosowania; dokument nie zamawia ani nie konfiguruje płatnych zasobów.

## Warunek wyboru produkcyjnego push

APNs jest proponowanym kanałem technicznym dla iOS; dostarczenie i wykonanie rozszerzeń zależą od systemu.
Na Androidzie standardowy FCM nie może być bezwarunkowo przyjęty dla opisanych alarmów zagrożenia:
Google wprost wyklucza emergency alerts i zastosowania, których awaria może prowadzić do obrażeń lub śmierci.
Przed rzeczywistym użyciem trzeba uzyskać odpowiednie warunki dopuszczające zastosowanie albo wybrać zgodne rozwiązanie i zweryfikować je na urządzeniach.
Bez rozwiązania tego warunku produkcyjny kanał Android pozostaje otwartą decyzją.
Źródło: [FCM — Life critical use cases](https://firebase.google.com/docs/cloud-messaging/customize-messages/setting-message-priority#life_critical_use_cases).
