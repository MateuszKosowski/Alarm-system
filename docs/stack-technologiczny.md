# Stack technologiczny, uruchomienie i utrzymanie

**[Demo na Androidzie](#budowanie-i-instalacja-androida)** działa na jednym
telefonie bez konta, serwera i Pushy. Dawne wdrożenie testowe już nie działa.
Do sprawdzenia panelu i API wystarczy [lokalny backend](#uruchomienie-backendu-lokalnie).
Wymiana alarmów między telefonami wymaga też HTTPS i konfiguracji Pushy.

## Składniki systemu

| Składnik | Obecna implementacja |
|---|---|
| Backend | Java, Spring Boot, REST JSON dla telefonu i serwerowo renderowany panel administratora. Jeden proces realizuje API, panel i dispatchery kolejek. |
| Panel WWW | Thymeleaf, HTML, własne CSS oraz JavaScript; bez osobnej aplikacji React/Angular i bez osobnego serwera frontendowego. |
| Baza | PostgreSQL; schemat i słowniki Flyway. Repozytoria aplikacji używają `JdbcTemplate` i jawnego SQL. Starter JPA jest obecny w POM, ale nie oznacza, że repozytoria są implementowane przez Spring Data JPA. |
| Telefon | Flutter/Dart dla UI i sterowania przepływem; natywny Java Android dla Pushy, odbioru w tle, powiadomień, wibracji, dźwięku, ustawień i chronionej sesji. |
| Push | Backend wysyła HTTPS do `https://api.pushy.me/push`; natywny SDK Pushy odbiera przez własne połączenie MQTT. Integracja FCM jest wyłączona. |
| Środowisko lokalne | Docker Compose: backend i PostgreSQL z trwałym wolumenem. Flutter i Android SDK działają na stanowisku programisty. |
| Historyczne środowisko testowe | Render Web Service z obrazu Docker i osobny Render Postgres we Frankfurcie. Po wygaśnięciu bazy wdrożenie jest niedostępne. |

Flutter nie odpowiada za odtwarzanie alarmu przy zamkniętym ekranie aplikacji.
Natywne mosty `MethodChannel` i `EventChannel` łączą go z Androidem. Kod iOS,
widgety i rzeczywiste kategorie zagrożeń nie są wdrożonymi elementami stacku.

## Wersje i zależności

| Element | Wersja / źródło | Znaczenie |
|---|---|---|
| Java backendu | **25**, [POM](../backend/pom.xml) | JDK 25 do lokalnego budowania/testów, JRE 25 w obrazie runtime. |
| Spring Boot | **4.1.1**, parent POM | Zarządza wersjami Spring, sterownika PostgreSQL, Flyway i pozostałych zależności bez własnego numeru w POM. |
| Maven | **3.9.16**, [wrapper](../backend/.mvn/wrapper/maven-wrapper.properties) | Wrapper **3.3.4**, wariant `only-script`; globalny Maven nie jest wymagany. |
| ZXing | **3.5.3**, POM | Lokalne generowanie kodów QR zaproszeń i TOTP. |
| Obrazy Java | `eclipse-temurin:25-jdk-jammy` / `25-jre-jammy` | Budowanie / runtime; tagi nie są przypięte digestem. |
| PostgreSQL lokalny | **18**, obraz `postgres:18-alpine` | Tag ruchomy w obrębie wydania; serwer zarządzany należy sprawdzić osobno. |
| Aplikacja | **0.2.0+7**, [pubspec](../mobile/pubspec.yaml) | Wersję 0.1.0+6 opisuje [historia testów na telefonach](testy-urzadzen.md). |
| Dart | **`^3.13.5`** w pubspec | Zakres `>=3.13.5 <4.0.0`, nie przypięty SDK. |
| Flutter | Lokalne środowisko **3.47.7 stable**, Dart **3.13.5** | `pubspec.lock` wymaga Fluttera **`>=3.44.0`**. Wybrane SDK musi też spełniać wymaganie wersji Darta. |
| `mobile_scanner` | Deklaracja `^7.4.2`, lock **7.4.2** | Kamera/CameraX i ML Kit; model skanera jest dołączony do APK. |
| `shared_preferences` | Deklaracja `^2.5.6`, lock **2.5.6** | Lokalne dane demonstracyjne/przypisanie; nie magazyn tokenów API aktywnej sesji. |
| `shared_preferences_android` | **2.4.28** | Wariant oparty na kanałach platformowych. Przy zmianie wersji sprawdź odczyt danych po instalacji i ponownym uruchomieniu APK w trybie release. |
| `unorm_dart` | Deklaracja `^0.3.3`, lock **0.3.3** | Normalizacja Unicode NFC zgodna z backendem. |
| `flutter_localizations` | Z wybranego Flutter SDK | Polskie komunikaty komponentów. |
| `flutter_lints` | Deklaracja `^6.0.0`, lock **6.0.0** | Analiza statyczna; `flutter_test` pochodzi z SDK. |
| Android Gradle Plugin | **9.1.0**, [settings](../mobile/android/settings.gradle.kts) | Budowanie modułu Androida. |
| Kotlin plugin | **2.4.0**, settings | Narzędzie i zależności pluginów; kod natywnej integracji aplikacji jest w Javie. |
| Gradle | **9.3.1**, [wrapper](../mobile/android/gradle/wrapper/gradle-wrapper.properties) | Dystrybucja `all`. |
| Java modułu Android | Source/target **17**, JVM target **17** | Niezależne od wymagania Java 25 backendu. JDK uruchamiający Gradle musi być zgodny z użytym AGP/Gradle. |
| Pushy Android SDK | **1.0.129**, [app Gradle](../mobile/android/app/build.gradle.kts) | `me.pushy:sdk`; natywne MQTT, bez Firebase Messaging. |
| JUnit modułu Android | **4.13.2** | Lokalne testy JVM. Backend używa zestawów testowych zarządzanych przez Spring Boot. |

W [pubspec.lock](../mobile/pubspec.lock) są rozwiązane także zależności przechodnie.
Wersje zależności zarządzanych przez Spring Boot wynikają z jego BOM; aktualizacja
parenta może zmienić wiele bibliotek naraz. W repozytorium nie ma odrębnego lockfile
Mavena ani przypięcia obrazów Docker po digestach.

### Wersje Android SDK

`compileSdk`, `targetSdk`, `minSdk` oraz NDK są pobierane z wybranego Flutter SDK
przez `flutter.*` w app Gradle, nie wpisane na stałe w tym repozytorium. Na
stanowisku użytym do tych buildów wartości to:

- `compileSdk = 36`, `targetSdk = 36`;
- `minSdk = 24`, czyli Android 7.0 dla instalacji;
- NDK **28.2.13676358**.

Obsługa natywnej konfiguracji kanałów alarmowych sprawdza API **26+**. Możliwość
zainstalowania APK na API 24/25 nie jest deklaracją pełnego działania alarmów.
Po zmianie Flutter SDK trzeba ponownie sprawdzić wartości oraz urządzenia.
Android 16/17 z raportów telefonów to wersje testowanych systemów, nie target SDK.

W [gradle.properties](../mobile/android/gradle.properties) wyłączono
`kotlin.incremental`, aby uniknąć błędu kompilacji wtyczek na Windows, gdy projekt
i pamięć podręczna Pub znajdują się na różnych dyskach. Hot reload Darta działa nadal.
Są też jawne flagi `android.newDsl=false` i `android.builtInKotlin=false`.

### Zależności backendu

POM zawiera startery Spring Boot dla MVC, Thymeleaf, Security, Validation,
Actuator, Data JPA i Flyway; dodatkowo adapter Flyway PostgreSQL i sterownik
PostgreSQL. Klient Pushy używa wbudowanego `java.net.http.HttpClient`, bez osobnej
biblioteki backendowej Pushy. Serializacja jest realizowana przez Jackson
zarządzany przez Spring Boot. Nie ma osobnego brokera RabbitMQ/Kafka, Redisa ani
zewnętrznego serwera kolejek: outbox jest w PostgreSQL.

Testy backendu korzystają ze starterów testowych MVC, Security, Validation,
Data JPA i Flyway. Integracyjne wymagają prawdziwego PostgreSQL; obecna konfiguracja
nie uruchamia Testcontainers automatycznie. JavaScript panelu ma testy przez
wbudowany `node:test`; nie wymaga npm ani bundlera.

## Organizacja repozytorium

| Ścieżka | Zawartość |
|---|---|
| `backend/src/main/java/pl/schoolalarm/backend/controller` | REST i kontrolery panelu. |
| `backend/src/main/java/pl/schoolalarm/backend/service` | Logika członkostwa, Pushy, alarmów, MFA i dispatcherów. |
| `backend/src/main/java/pl/schoolalarm/backend/repository` | SQL, transakcje i mapowanie danych. |
| `backend/src/main/java/pl/schoolalarm/backend/model`, `dto` | Modele, formularze oraz kontrakty API. |
| `backend/src/main/java/pl/schoolalarm/backend/security`, `config` | Tokeny, filtry, limity, TOTP, szyfrowanie i ustawienia. |
| `backend/src/main/resources/templates`, `static` | Thymeleaf i własne zasoby panelu. |
| `backend/src/main/resources/db/migration` | Migracje Flyway. |
| `mobile/lib/controller`, `service`, `repository` | Sterowanie UI, API, sesja, mosty Androida i źródła danych. |
| `mobile/lib/model`, `screens`, `widgets`, `config` | Modele, interfejs, motyw i publiczna konfiguracja. Flutterowe „widgets” w tym katalogu to elementy UI, nie widgety systemowego ekranu głównego. |
| `mobile/android/app/src/main/java/pl/schoolalarm/mobile` | `MainActivity`, `push`, `notifications`, `session`. |
| `backend/src/test`, `mobile/test`, `mobile/android/app/src/test` | Testy backendu/panelu, Fluttera i natywnego Androida. |
| `docs` | Dokumenty funkcjonalne i techniczne, w tym osobny katalog ENV i schemat bazy; punkt wejścia w README. |

## Uruchomienie backendu lokalnie

Wystarczy Docker Desktop z kontenerami Linux albo Docker Engine z Compose v2.
Budowanie kontenera nie wymaga lokalnego JDK ani Mavena. Polecenia poniżej zakładają
PowerShell i główny katalog repozytorium.

Jeśli `.env` nie istnieje, skopiuj przykład; **zachowaj istniejący plik i jego
klucz MFA**, jeżeli baza już była używana:

```powershell
if (!(Test-Path -LiteralPath .env)) { Copy-Item -LiteralPath .env.example -Destination .env }
```

Ustaw prywatnie w `.env` co najmniej `POSTGRES_PASSWORD`, `APP_PASSWORD` i
`ADMIN_MFA_ENCRYPTION_KEY`; przykładowe `change-me-local` nie jest docelowym hasłem.
`APP_USER`/`APP_PASSWORD` służą panelowi, a dane `POSTGRES_*` bazie.
Klucz MFA ma być Base64 z 32 kryptograficznie losowych bajtów. Można wygenerować go
jednorazowo w lokalnej konsoli i wkleić do `.env`:

```powershell
$AlarmMfaBytes = New-Object byte[] 32
$AlarmMfaRandom = [System.Security.Cryptography.RandomNumberGenerator]::Create()
try { $AlarmMfaRandom.GetBytes($AlarmMfaBytes) } finally { $AlarmMfaRandom.Dispose() }
[Convert]::ToBase64String($AlarmMfaBytes)
```

Zachowaj sekrety lokalnie. Po zapisaniu `.env` uruchom usługi.

```powershell
docker compose up --build -d --wait
docker compose ps
```

Otwórz `http://localhost:8080/admin`, zaloguj się danymi panelu i skonfiguruj TOTP.
Kody QR MFA są generowane lokalnie. Przy istniejącej konfiguracji wymagany jest
aktualny kod Authenticatora. Utrzymuj stały `ADMIN_MFA_ENCRYPTION_KEY` razem z bazą;
zmiana klucza nie odszyfruje istniejącej konfiguracji.

Domyślnie publikowane są `127.0.0.1:8080` i `127.0.0.1:5432`. `APP_PORT`,
`APP_BIND_ADDRESS` i `POSTGRES_PORT` zmieniają mapowanie lokalne. Management na
8081 jest wewnętrzny. Samo `docker compose down` zachowuje nazwany wolumen
`postgres_data`; usunięcie wolumenu niszczy bazę i nie jest zwykłym restartem.

Compose czeka na zdrową bazę, ma `restart: unless-stopped`, backendowy limit
pamięci domyślnie 1 GB i czas łagodnego zatrzymania 30 sekund. Wolumen PostgreSQL 18
jest pod `/var/lib/postgresql`. Dockerfile buduje JAR przez Maven Wrapper, uruchamia
JRE jako użytkownik `alarm` bez roota i ma healthcheck Actuator.
Budowanie obrazu używa **`-DskipTests`**; zdrowy kontener nie zastępuje testów.

### IDE i lokalny Maven

W IntelliJ dodaj `backend/pom.xml` jako projekt Maven, wybierz Wrapper i JDK 25.
Wrapper 3.9.16 zastąpił używaną wcześniej wersję 3.10.0, która powodowała błąd
importu `Guice/MissingImplementation: ArtifactHandlerManager`.

Jeśli lokalna Java na Windows zgłasza `PKIX path building failed`, lokalny,
ignorowany `backend/.mvn/jvm.config` może zawierać
`-Djavax.net.ssl.trustStoreType=WINDOWS-ROOT`. Używa zaufanych certyfikatów Windows;
nie wyłącza sprawdzania TLS. Plik jest wyłączony z kontekstu Dockera. Nie dopisuj
tej opcji do konfiguracji Linuxa. W IDE pozostaw osobne opcje VM importera/runnera
puste, jeśli mają korzystać z tego pliku.

## Konfiguracja i granice sekretów

Kompletny katalog wszystkich zmiennych projektu, ich zakresy walidacji, jednostki
i moment wczytania opisuje [konfiguracja ENV](konfiguracja-env.md). Poniżej pozostaje
skrót potrzebny do uruchomienia i utrzymania systemu.

Źródła pełnych nazw i wartości domyślnych to [.env.example](../.env.example),
[Compose](../compose.yaml), [application.properties](../backend/src/main/resources/application.properties)
i klasy `*Properties` w backendzie. Poniższa tabela grupuje ustawienia; nie jest
kopią lokalnego `.env` ani odczytem sekretów wdrożenia.

| Grupa | Ustawienia i uwagi |
|---|---|
| PostgreSQL | Lokalnie `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD`, `POSTGRES_PORT`; backend dostaje `DB_URL` JDBC, `DB_USERNAME`, `DB_PASSWORD`. Sam Spring uruchamiany poza Compose nie czyta automatycznie głównego `.env`. |
| Panel | `APP_USER`, `APP_PASSWORD`, stały `ADMIN_MFA_ENCRYPTION_KEY`; `ADMIN_COOKIE_SECURE=true` dla HTTPS; sesja 20m, weryfikacja MFA 12h, konfiguracja MFA 10m. Strefa widoku `Europe/Warsaw`, odświeżanie panelu 15s. |
| Pushy | `PUSHY_SECRET_API_KEY` tylko na backendzie; brak wartości wyłącza wysyłkę. Connect 5s, żądanie 10s, próba pojedynczego telefonu 120s. Zmiana zmiennych wymaga odtworzenia procesu/kontenera. |
| Powiązanie tokenu | `PUSH_BINDING_*`: wyzwanie 2m, retry 5s, do 3 prób; własny budżet i retencja. |
| Outbox | `PUSH_OUTBOX_*`: włączenie, batch, retry/backoff, dzierżawa, timeout zapytania i nadzór zastoju. Domyślnie batch 10, lease 30s, do 5 prób, retry 2–30s, recovery 5s. |
| Alarm szkolny | `SCHOOL_ALARM_*`: ważność 10m, dostarczanie start/odwołanie po 120s, widok odwołania 30m, ostatnie 20, współbieżność 4. Start i odwołanie mają odrębne budżety. |
| Limity API | `ADMIN_*_LIMIT`, `DEVICE_JOIN_*`, `PUSH_*_LIMIT`, `SCHOOL_*_LIMIT` i okna; limity żądań w pamięci jednej instancji. Dokładne progi i ograniczenia opisuje bezpieczeństwo. |
| Cicha synchronizacja | `MOBILE_STATE_PUSH_TTL`, domyślnie 5m. To wskazówka do odczytu API, nie polecenie bezwarunkowego wylogowania. |
| Zasoby Compose | `BACKEND_MEMORY_LIMIT`, `BACKEND_JAVA_TOOL_OPTIONS`; druga zmienna jest mapowana na `JAVA_TOOL_OPTIONS`. Nazwy te same nie konfigurują zasobów Render. |

### Publiczna konfiguracja Fluttera

[mobile/config/server.json](../mobile/config/server.json) to szablon konfiguracji
dla własnego backendu. Wszystkie wartości mogą być odczytane z APK.

| Klucz | Wartość w pliku / cel |
|---|---|
| `API_BASE_URL` | Zastąp przykładowe `https://alarm.example.org` własnym adresem HTTPS bez ścieżki, hasła i parametrów. |
| `API_TIMEOUT_SECONDS` | 90 sekund na odpowiedź serwera. |
| `API_SYNC_RETRY_BASE_SECONDS` / `MAX_SECONDS` / `MAX_ATTEMPTS` | 2 / 60 / 6; ograniczone ponowienia synchronizacji. Pełne klucze to `API_SYNC_RETRY_MAX_SECONDS` i `API_SYNC_RETRY_MAX_ATTEMPTS`. |
| `API_SELF_TEST_CHECK_SECONDS` | 5; sprawdzanie wyniku tylko podczas własnej próby odbioru. |
| `API_SELF_TEST_TIMEOUT_SECONDS` | 120; fallback dla starej odpowiedzi bez `expiresAt`; obecny backend określa termin. |
| `API_PUSH_RETRY_SECONDS` | 15; retry rejestracji odbioru, z respektowaniem terminu backendu. |

Adres serwera nie pochodzi z QR. Sesja jest związana z originem, a przekierowania
HTTP są odrzucane. Telefon korzysta z HTTPS także wtedy, gdy backend lokalnie jest
dostępny przez HTTP; do prób telefonu potrzeba odpowiednio wystawionego HTTPS.
Samo podłączenie USB nie tworzy takiej konfiguracji sieciowej.

Wybrane **publiczne limity** z allowlisty w app Gradle trafiają też do `BuildConfig`:
ważność, długość i historia prób; maksymalna ważność wyzwania/alarmu; timeouty
natywnego API i granice kolejki potwierdzeń. Źródło to zmienne procesu, potem główny
`.env`, potem wartość domyślna, z walidacją zakresów. Cały `.env`, sekret Pushy,
hasła i klucz MFA nie są kopiowane do APK. Limity klienta/backendu muszą pozostawać
zgodne; zbyt długi TTL po stronie serwera może być odrzucony przez telefon.

## Budowanie i instalacja Androida

Potrzebne są zgodne Flutter SDK, Android SDK z narzędziami i licencjami oraz JDK
obsługiwany przez AGP/Gradle. Polecenia wykonaj w katalogu `mobile`.

### Demo offline

Uruchom aplikację na emulatorze lub telefonie z włączonym debugowaniem USB.
Przy wielu urządzeniach dodaj do `flutter run` opcję `-d ID_URZADZENIA`,
podstawiając identyfikator z `flutter devices`.

```powershell
flutter pub get
flutter analyze
flutter devices
flutter run
```

Domyślny wariant `demo` pozwala wybrać rolę ucznia lub nauczyciela
i prześledzić symulację alarmu oraz odwołania. Aby przetestować skaner,
otwórz na komputerze lokalny plik [mobile/demo/index.html](../mobile/demo/index.html)
i zeskanuj jeden z przykładowych kodów. W ustawieniach aplikacji dostępna jest
też lokalna próba dźwięku.

Do ręcznej instalacji bez debugowania USB możesz zbudować APK w trybie `debug`.

```powershell
flutter build apk --debug --flavor demo
```

Wynikiem jest `mobile/build/app/outputs/flutter-apk/app-demo-debug.apk`.
Dla wersji `release` skonfiguruj prywatny plik `mobile/android/demo-key.properties`
z polami `storeFile`, `storePassword`, `keyAlias`, `keyPassword` wskazującymi na
klucz demonstracyjny. Bez tego pliku powstanie niepodpisane APK.

```powershell
flutter build apk --release --flavor demo
```

Wynikiem jest `mobile/build/app/outputs/flutter-apk/app-demo-release.apk`.
Identyfikator `pl.schoolalarm.mobile.demo` pozwala zainstalować demo obok
wersji połączonej z serwerem.

### Własny backend

Przy pierwszej konfiguracji utwórz lokalną kopię szablonu.

```powershell
if (!(Test-Path config/server.local.json)) { Copy-Item config/server.json config/server.local.json }
```

W `config/server.local.json` ustaw `API_BASE_URL` na adres HTTPS widoczny
z telefonu. Adres `localhost` na telefonie wskazuje sam telefon. Wariant
`connected` zachowuje tryb sieciowy również przy utracie połączenia z serwerem.

```powershell
flutter run --flavor connected --dart-define-from-file=config/server.local.json
```

Podpisanie `app-connected-release.apk` wymaga prywatnego
`mobile/android/key.properties` z `storeFile`, `storePassword`, `keyAlias`,
`keyPassword` i właściwego keystore.

```powershell
flutter build apk --release --flavor connected --dart-define-from-file=config/server.local.json
```

Bez klucza wydanie `connected` pozostaje niepodpisane.
Release włącza R8 i usuwanie zasobów. [Reguły ProGuard](../mobile/android/app/proguard-rules.pro)
zachowują elementy Pushy używane przez refleksję, usuwają logowanie SDK i wyciszają
tylko konkretne brakujące klasy opcjonalnego adaptera Firebase. Debug może logować
token rejestracji, dlatego logi wymagają ostrożnego udostępniania. Do aktualizacji
istniejącej instalacji potrzebne są zgodny podpis i właściwy versionCode.

## Testy

### Backend i panel

Lokalnie wymagane JDK 25. Z katalogu `backend` testy jednostkowe można uruchomić:

```powershell
.\mvnw.cmd -B -ntp '-Dtest=*Test' test
```

Pełne `test` obejmuje również integrację z osobnym PostgreSQL. Konfiguracja testów
czyta **`TEST_DB_URL`, `TEST_DB_USERNAME`, `TEST_DB_PASSWORD`**, nie produkcyjne
`DB_*`. Domyślny adres to `jdbc:postgresql://localhost:5432/alarm_test`.
Przed migracjami sprawdzana jest nazwa rzeczywistej bazy: musi zawierać wydzielony
segment `test`, np. `alarm_test` lub `alarm_test_review`.

Przykładowa izolowana baza testowa z głównego katalogu repozytorium:

```powershell
docker run --detach --rm --name alarm-tests `
  -e POSTGRES_DB=alarm_test -e POSTGRES_USER=alarm_test `
  -e POSTGRES_PASSWORD=test-only-db-password `
  -p 127.0.0.1:55432:5432 postgres:18-alpine
docker exec alarm-tests pg_isready -U alarm_test -d alarm_test
```

Kontynuuj po gotowości bazy; w razie potrzeby ponów `pg_isready`.

```powershell
$env:TEST_DB_URL = 'jdbc:postgresql://localhost:55432/alarm_test'
$env:TEST_DB_USERNAME = 'alarm_test'
$env:TEST_DB_PASSWORD = 'test-only-db-password'
Push-Location backend
try { .\mvnw.cmd -B -ntp test } finally { Pop-Location }
docker stop alarm-tests
```

`--rm` usuwa ten tymczasowy kontener i jego bazę po zatrzymaniu. Nie używaj do testów
produkcyjnej bazy. Testy nie potrzebują prawdziwego sekretu Pushy: klient dostawcy
ma lokalny punkt testowy. JavaScript panelu sprawdzisz z katalogu głównego przez:

```powershell
node --test backend/src/test/js/panel.test.cjs
```

Potrzebne jest wydanie Node.js z obsługą `node:test`.

### Flutter i natywny Android

W katalogu `mobile` pobierz zależności i uruchom testy Fluttera.

```powershell
flutter pub get
flutter analyze
flutter test
```

W świeżej kopii repozytorium wykonaj też `flutter build apk --debug --flavor demo`
w katalogu `mobile`. Flutter przygotuje lokalną konfigurację Androida i skrypty
Gradle. Następnie w katalogu `mobile/android` uruchom natywne testy JVM.

```powershell
.\gradlew.bat :app:testDemoDebugUnitTest :app:testConnectedDebugUnitTest
```

Testy obejmują przepływy ról, QR, sesję, walidację, utratę sieci, uprawnienia,
rewizje, wiadomości, deduplikację oraz reguły odtwarzania i wibracji. Dźwięk, baner,
dialogi systemowe i zachowanie OEM trzeba sprawdzić fizycznie według
[historii i macierzy prób](testy-urzadzen.md).

### Kontrola wersji demonstracyjnej

W GitHub Actions wybierz [Demo APK](../.github/workflows/demo.yml) i uruchom zadanie ręcznie.
Na emulatorze Androida test instaluje kopię wydania podpisaną jednorazowym kluczem.
[Skrypt](../mobile/tool/demo_smoke.py) sprawdza pierwsze uruchomienie, obie
perspektywy alarmu, odwołanie i przywrócenie szkoły po zatrzymaniu procesu.
Zrzuty ekranu oraz niepodpisany plik do wydania trafiają do artefaktów zadania.
Prywatny klucz wydania pozostaje poza GitHub Actions.

## Schemat PostgreSQL i migracje

Pełny [opis bazy danych](baza-danych.md) zawiera diagram relacji, wszystkie tabele
i kolumny, klucze, ograniczenia, indeksy oraz zasady transakcji i przechowywania danych.

Źródłem schematu jest [katalog migracji](../backend/src/main/resources/db/migration):

1. `V1__create_schema.sql` — 19 tabel aplikacji z ograniczeniami i indeksami.
2. `V2__seed_dictionaries.sql` — role, platformy, Pushy i kategoria `SCHOOL_TEST`.
3. `V3__mobile_state_outbox.sql` — kolejka cichych wskazówek zmiany stanu.

Po świeżej instalacji są **20 tabel aplikacji i `flyway_schema_history`**. Nie są
automatycznie tworzone przykładowe szkoły ani członkostwa. JPA ma `ddl-auto=validate`,
a `open-in-view=false`; nie służy do samoczynnego przebudowywania schematu.

Wcześniejszą historię `V1`–`V15` zastąpiono uporządkowaną podstawą. Taka **stara
baza testowa** wymagała świadomego resetu albo osobno opracowanego przeniesienia.
Nie należy usuwać samej tabeli historii, robić `repair` lub baseline, aby ukryć
niezgodne checksumy. **Baza z obecnymi V1 i V2 wymaga tylko zwykłego uruchomienia
V3 — bez resetu.** Dalsze zmiany mają być nowymi migracjami, bez przepisywania
już zastosowanych plików.

### Backup i odtworzenie

Przed migracją lub operacją destrukcyjną wykonaj i sprawdź kopię. Do PostgreSQL 18
używaj klienta `pg_dump`/`pg_restore` w odpowiedniej wersji. Zachowaj osobno stały
klucz MFA, sekrety wdrożenia i klucz podpisywania APK. Kopia bazy zawiera dane oraz
sekrety i nie powinna trafiać do repozytorium.

Dla zarządzanej bazy przygotuj z jej panelu zewnętrzny host, dokładną nazwę Database
i użytkownika. Wewnętrzny host służy backendowi u dostawcy. Przykład z monitem
hasła, bez hasła w historii poleceń:

```powershell
$AlarmBackupHost = Read-Host 'Zewnetrzny hostname bazy'
$AlarmBackupDatabase = Read-Host 'Dokladna nazwa bazy'
$AlarmBackupUser = Read-Host 'Uzytkownik bazy'
$env:PGSSLMODE = 'require'
$AlarmBackupDirectory = Join-Path ([Environment]::GetFolderPath('MyDocuments')) 'AlarmSystem-backups'
New-Item -ItemType Directory -Path $AlarmBackupDirectory -Force | Out-Null
$AlarmBackupFile = Join-Path $AlarmBackupDirectory ('alarm-' + (Get-Date -Format 'yyyyMMdd-HHmmss') + '.dump')
pg_dump -h $AlarmBackupHost -p 5432 -U $AlarmBackupUser -d $AlarmBackupDatabase -W --format=custom --no-owner --no-acl --file=$AlarmBackupFile
```

Sprawdź `$LASTEXITCODE`: kontynuuj tylko po `0`. Potem `pg_restore --list
$AlarmBackupFile` sprawdza czytelność, ale pełnym testem jest odtworzenie do osobnej
pustej bazy, start pasującej wersji backendu z pasującym kluczem MFA, logowanie
i sprawdzenie danych. Odtwarzanie wykonuj przez `pg_restore --no-owner --no-acl`
ze wskazaniem docelowej bazy; nie nadpisuj działającej bazy w ramach próby.
Po zakończeniu, jeśli zmienna nie była wcześniej potrzebna, usuń
`Remove-Item Env:PGSSLMODE`.

### Świadomy reset osobnej bazy testowej

Ta procedura zachowuje usługę PostgreSQL i jej hasło, ale **trwale usuwa szkoły,
osoby, urządzenia, QR, alarmy, powiązania Pushy, potwierdzenia, kolejki, TOTP i
historię Flyway**. Nie jest aktualizacją zachowującą dane ani procedurą produkcyjną.
Nie stosuj jej do bazy współdzielonej z innymi aplikacjami: `CASCADE` może usuwać
zależności poza schematem. Nie zmienia panelu dostawcy Pushy.

1. Wyłącz auto-deploy i zatrzymaj **wszystkie** backendy/workery używające tej bazy.
   Na Render użyj zawieszenia Web Service i poczekaj na zatrzymanie. Uśpienie
   usługi oraz tryb maintenance nie stanowią dowodu, że worker jest zatrzymany.
2. Wykonaj kopię i sprawdź jej odtworzenie. Zapamiętaj odpowiadającą jej wersję
   backendu; stary dump nie staje się zgodny z nową podstawą migracji przez reset.
3. Połącz `psql -X -h HOST -U USER -d DATABASE -W` jako właściwy właściciel,
   z wymaganym TLS. W **psql**, nie PowerShellu, sprawdź cel:

```sql
\conninfo
SELECT current_database(), current_user;
SELECT nspname, pg_get_userbyid(nspowner) AS owner
FROM pg_namespace WHERE nspname = 'public';
\dt public.*
```

4. Dopiero po zgodności hosta, bazy, właściciela, kopii i zatrzymanych procesów
   wykonaj blok. **`COMMIT` zatwierdza trwałe usunięcie danych.**

```sql
\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout = '5s';
DROP SCHEMA public CASCADE;
CREATE SCHEMA public AUTHORIZATION CURRENT_USER;
REVOKE ALL ON SCHEMA public FROM PUBLIC;
COMMIT;
```

Po błędzie nie traktuj operacji jako ukończonej; jeśli transakcja pozostaje otwarta,
wykonaj `ROLLBACK`. Nie dodawaj `GRANT ALL ... TO PUBLIC`. Przy osobnej roli runtime
przywróć tylko potrzebne uprawnienia.

5. Sprawdź brak tabel i historii, zakończ sesję:

```sql
SELECT to_regclass('public.flyway_schema_history');
SELECT tablename FROM pg_tables WHERE schemaname = 'public';
\q
```

Pierwszy wynik ma być `NULL`, drugi — bez wierszy. Uruchom backend z właściwym
zestawem V1/V2/V3, nie stary obraz z V1–V15. Flyway powinien dojść do wersji 3.
Przy resecie istniejącej usługi dane `DB_*` pozostają te same. Skonfiguruj TOTP
ponownie, utwórz szkołę/zaproszenia i dołącz telefony; stare tokeny i QR nie działają.
Aktualna aplikacja po potwierdzeniu utraty dostępu wróci do dołączania.

Usunięcie i utworzenie całej usługi bazy jest inną operacją: wymaga zmiany
`DB_URL`, `DB_USERNAME`, `DB_PASSWORD`; kopię trzeba wykonać przed usunięciem.

## Wdrożenie testowe i eksploatacja

W październiku 2026 r. panel z MFA i backend działały w Render Web Service Free
z bazą Render Postgres Free we Frankfurcie. Baza wygasła. Poniższe parametry
opisują ten historyczny wariant i mogą pomóc przy własnym wdrożeniu.

- Osobny PostgreSQL w tym samym regionie i backend Docker: Root Directory
  `backend`, Dockerfile `./Dockerfile`, Build Context `.`. Compose jest lokalny.
- `DB_URL` jest JDBC, np. `jdbc:postgresql://HOST:5432/BAZA?sslmode=require`,
  nie `postgres://...`. Nazwa pochodzi z pola Database. Parametry TLS muszą być
  zgodne z certyfikatami usługi; nie wyłączaj walidacji, aby ukryć błędy połączenia.
- Ustaw wszystkie wymagane sekrety, `ADMIN_COOKIE_SECURE=true`, port aplikacji
  właściwy dla platformy (w notatkach `SERVER_PORT=10000`) i, po sprawdzeniu proxy,
  `SERVER_FORWARD_HEADERS_STRATEGY=framework`. Port management 8081 ma pozostać
  niepubliczny. Adresy klienta używane przez limitery trzeba zweryfikować za proxy.
- Na Render konfiguruj bezpośrednio `JAVA_TOOL_OPTIONS`; przykładowy historyczny
  punkt startowy dla małej instancji to `-Xms64m -Xmx256m -XX:+ExitOnOutOfMemoryError`
  i pula Hikari 3–5. To parametry do pomiarów, nie potwierdzenie wystarczającej pamięci.
- Platformowy healthcheck `/login` na porcie aplikacji sprawdza dostępność panelu.
  Nie jest równoważny Actuatorowi 8081, zdrowiu workera ani całej drodze push.

Darmowy lub usypiany backend może mieć cold start, a plan bazy — ograniczoną
ważność i brak wystarczających kopii. Historyczna konfiguracja Render Free wymagała
eksportu przed końcem okresu bazy. Aktualne limity trzeba sprawdzić na koncie;
nie przenosić tego środowiska bez oceny do prawdziwych alarmów. Sam zapis zadania
w PostgreSQL nie wybudza uśpionego backendu. Brak pollingu pustego outbox nie oznacza
braku wszystkich zapytań bazy: działają np. healthcheck i obsługa połączeń.

### Kontrole przed szerszym pilotażem

1. Wykonać testy przed budowaniem obrazu, oznaczyć wdrożony commit/obraz, sprawdzić
   migracje i mieć plan wycofania zgodny ze schematem bazy.
2. Włączyć MFA konta dostawcy, ograniczyć zewnętrzny dostęp do PostgreSQL,
   sprawdzić proxy, cookies, limity dla wspólnego szkolnego Wi-Fi oraz reguły TLS.
3. Zapewnić automatyczne chronione kopie poza usługą bazy, retencję, alarm błędu
   kopii i udane odtworzenie. Oddzielić konto runtime bazy od właściciela/migratora
   tam, gdzie wymaga tego docelowe wdrożenie.
4. Monitorować błędy i czas API, pamięć/dysk, liczbę i wiek zadań, odrzucone
   wysyłki/tokeny, potwierdzenia telefonów, zastoje workera i backupy. Healthcheck
   bez zewnętrznego alertu nie powiadamia operatora.
5. Sprawdzić kontrolowany restart, odzyskanie dzierżaw i zaległych zadań, wybudzenie,
   zmianę sieci/LTE oraz pełny start i odwołanie na telefonie. Osobno mierzyć czas
   dostawcy i rzeczywisty odbiór, nie tylko `202` z API.
6. Zmierzyć równoczesny alarm dla docelowej liczby urządzeń. Limity części API są
   lokalne dla pojedynczego procesu; skalowanie wymaga przeglądu limitów,
   sesji panelu i współdzielenia pracy, nie tylko zwiększenia liczby replik.
7. Ustalić docelowe wymagania dostępności i czas odtworzenia, odpowiedzialność
   operatora oraz alternatywny kanał alarmowania. Obecny pojedynczy backend i baza
   nie zapewniają redundancji. Ocenić też warunki Pushy oraz wymogi sklepów.

Szczegóły zabezpieczeń i otwarte kwestie są w [bezpieczeństwie](bezpieczenstwo.md),
zakres produktu w [wymaganiach](wymagania.md), a kontrakty i semantyka kolejek w
[przepływach danych](przeplywy-danych.md). Odtwarzacz, usługi i stałe powiadomienie
telefonu opisuje [mechanizm Androida](powiadomienia-android.md).
