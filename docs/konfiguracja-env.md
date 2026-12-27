# Konfiguracja i katalog zmiennych ENV

Dokument obejmuje **84 klucze** z [.env.example](../.env.example), parametry
uruchomienia backendu i testów oraz publiczną konfigurację APK.
[Demo offline](stack-technologiczny.md#demo-offline) działa bez plików
`.env` i konfiguracji serwera. Dla wariantu `connected` zacznij od
[konfiguracji Fluttera](#11-konfiguracja-fluttera).

## Spis treści

1. [Kto czyta konfigurację i kiedy](#1-kto-czyta-konfigurację-i-kiedy)
2. [Compose, PostgreSQL i zasoby](#2-compose-postgresql-i-zasoby)
3. [Połączenie backendu z bazą](#3-połączenie-backendu-z-bazą)
4. [Panel, 2FA i zaproszenia](#4-panel-2fa-i-zaproszenia)
5. [Limity HTTP i napełnianie kubełków](#5-limity-http-i-napełnianie-kubełków)
6. [Pushy i wspólne granice wiadomości](#6-pushy-i-wspólne-granice-wiadomości)
7. [Dowód przypisania trasy Pushy](#7-dowód-przypisania-trasy-pushy)
8. [Alarm szkolny](#8-alarm-szkolny)
9. [Kolejki, dzierżawy i ponowienia](#9-kolejki-dzierżawy-i-ponowienia)
10. [Publiczne limity natywnego Androida](#10-publiczne-limity-natywnego-androida)
11. [Konfiguracja Fluttera](#11-konfiguracja-fluttera)
12. [Opcjonalne parametry Springa i hostingu](#12-opcjonalne-parametry-springa-i-hostingu)
13. [Osobne środowisko testów](#13-osobne-środowisko-testów)
14. [Spójność ustawień i stosowanie zmian](#14-spójność-ustawień-i-stosowanie-zmian)
15. [Źródła](#15-źródła)

## 1. Kto czyta konfigurację i kiedy

| Odbiorca | Wejście | Kiedy wartości zaczynają działać |
| --- | --- | --- |
| Docker Compose | Zmienne powłoki i plik `.env` używane do interpolacji `compose.yaml`. Powłoka ma pierwszeństwo przed `.env`. | Przy tworzeniu/odtwarzaniu kontenera i mapowania portów. Sam restart starego kontenera nie wczytuje nowego środowiska. |
| Backend Java / Spring Boot | Środowisko procesu, następnie wartości zastępcze z `application.properties`; wybrane wartości można nadpisać właściwościami Springa. | Przy uruchomieniu nowego procesu. Backend nie wczytuje sam pliku `.env` ani `.env.render`. |
| Gradle Androida | Dla zamkniętej listy publicznych limitów: środowisko procesu → główny `.env` → domyślna liczba w Gradle. | Podczas budowania APK; potrzebna ponowna kompilacja i instalacja. |
| Flutter / Dart | Dla wariantu `connected` użyj `--dart-define-from-file=config/server.local.json` lub jawnych `--dart-define`. | Podczas kompilacji. Zmiana pliku na komputerze nie zmienia zainstalowanego APK. |
| Testy integracyjne | Zmienne `TEST_DB_*` wskazane przez profil `test`. | Przy uruchomieniu testów, niezależnie od zwykłych `DB_*`. |

Compose przekazuje do backendu **jawnie wymienione** zmienne, nie cały plik `.env`.
Dodanie dowolnego klucza do `.env` nie oznacza, że trafi on do kontenera.
`.env.render` jest plikiem operatora, nie automatycznym źródłem konfiguracji
Springa. Na hostingu wartości trzeba ustawić jako środowisko usługi.

Wartości czasu typu `Duration` zapisuje się np. jako `250ms`, `5s`, `20m`, `12h`,
`1d`. Klucze kończące się `_SECONDS`, `_LIMIT`, `_CAPACITY`, `_ATTEMPTS` lub
`_SIZE` są liczbami całkowitymi, chyba że tabela mówi inaczej. Zakresy są domknięte.
Własne walidatory backendu odrzucają błędną konfigurację przy starcie, zamiast
po cichu przejść na domyślne wartości.

W pliku Compose zapis `${X:-wartość}` stosuje domyślną wartość również dla pustego
`X`; `${X:?komunikat}` zatrzymuje tworzenie środowiska przy braku/pustej wartości.
Nie należy zakładać identycznej obsługi pustego ciągu w Springu lub Gradle.

### Minimalny zestaw sekretów

- `POSTGRES_PASSWORD` — wymagany przez lokalny Compose.
- `APP_PASSWORD` — wymagany do uruchomienia konta panelu, co najmniej 12 znaków
  i najwyżej 72 bajty UTF-8.
- `ADMIN_MFA_ENCRYPTION_KEY` — wymagany, Base64 z dokładnie 32 losowych bajtów;
  musi pozostać zgodny z istniejącą bazą.
- `DB_PASSWORD` — dane dostępu właściwe dla zewnętrznej bazy; lokalnie Compose
  tworzy tę zmienną z `POSTGRES_PASSWORD`.
- `PUSHY_SECRET_API_KEY` — sekret opcjonalny dla startu backendu; brak wyłącza
  wysyłanie Pushy. Wymagany do zdalnych prób i alarmów.

Instrukcja bezpiecznego przygotowania środowiska i generowania klucza MFA:
[stack technologiczny](stack-technologiczny.md#uruchomienie-backendu-lokalnie).
Nie zastępować istniejącego klucza MFA nową losową wartością podczas zwykłego deployu.

## 2. Compose, PostgreSQL i zasoby

Poniższe klucze sterują lokalnym Compose. Nie są własnymi właściwościami Springa.

| Zmienna | Domyślnie / wymagalność | Jednostka i działanie |
| --- | --- | --- |
| `POSTGRES_DB` | `alarm`, opcjonalna | Nazwa inicjalizowanej bazy; Compose używa jej również w JDBC backendu. |
| `POSTGRES_USER` | `alarm`, opcjonalna | Użytkownik tworzony przez obraz PostgreSQL i login JDBC backendu. |
| `POSTGRES_PASSWORD` | Brak poprawnego hasła domyślnego; **sekret wymagany** | Hasło inicjalizacji PostgreSQL oraz źródło `DB_PASSWORD` backendu. Wzorzec zawiera znacznik do zmiany. |
| `POSTGRES_PORT` | `5432`, opcjonalna | Port hosta publikowany na `127.0.0.1`; nie zmienia portu `5432` między kontenerami. |
| `APP_BIND_ADDRESS` | `127.0.0.1`, opcjonalna | Interfejs **hosta** dla opublikowanego portu backendu; nie adres nasłuchu procesu Java wewnątrz kontenera. |
| `APP_PORT` | `8080`, opcjonalna | Port hosta mapowany na kontenerowe `8080`; nie jest aliasem `SERVER_PORT`. |
| `BACKEND_MEMORY_LIMIT` | `1g`, opcjonalna | Limit pamięci kontenera Compose, składnia rozmiaru Dockera. Nie ustawia limitu planu Render. |
| `BACKEND_JAVA_TOOL_OPTIONS` | `-XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError`, opcjonalna | Compose przekazuje tekst jako `JAVA_TOOL_OPTIONS` procesu Java. Błędna opcja JVM może uniemożliwić start. Nie umieszczać w niej sekretów. |

`POSTGRES_DB`, `POSTGRES_USER` i `POSTGRES_PASSWORD` obrazu inicjalizują **pusty**
katalog danych. Zmiana `.env` przy zachowanym wolumenie nie zmienia automatycznie
hasła istniejącej roli ani nazwy istniejącej bazy. Może za to zmienić dane JDBC
backendu i zerwać połączenie. Zmiany istniejącej bazy wymagają zaplanowanej operacji SQL.
Nie usuwać wolumenu jako domyślnego sposobu aktualizacji konfiguracji.

## 3. Połączenie backendu z bazą

Te wartości czyta proces Springa. Dla lokalnego Compose są złożone automatycznie
z `POSTGRES_*`; wpisanie osobnego `DB_URL` do `.env` nie zastąpi wyrażenia na stałe
zapisanego w `compose.yaml`.

| Zmienna | Domyślnie poza Compose | Walidacja / rola |
| --- | --- | --- |
| `DB_URL` | `jdbc:postgresql://localhost:5432/alarm` | URL JDBC PostgreSQL. Zewnętrzna baza wymaga właściwego hosta, nazwy i parametrów TLS; nie używać `postgres://...` jako URL JDBC. |
| `DB_USERNAME` | `alarm` | Użytkownik połączenia. Nie jest kontem panelu. |
| `DB_PASSWORD` | Pusty; **sekret** | Hasło użytkownika bazy. Pusta wartość nie jest bezpiecznym domyślnym hasłem; poprawność połączenia sprawdza sterownik/serwer PostgreSQL. |

Przykład Compose: `DB_URL=jdbc:postgresql://postgres:5432/<POSTGRES_DB>`.
`postgres` jest nazwą usługi w sieci Compose, a nie hostem osiągalnym z telefonu.
Opis schematu: [baza danych](baza-danych.md).

## 4. Panel, 2FA i zaproszenia

Wszystkie klucze z tej tabeli są konfiguracją **runtime backendu**.

| Zmienna | Domyślnie | Walidacja / działanie |
| --- | --- | --- |
| `APP_USER` | `developer` | Niepusty login konta `SYSTEM_ADMIN`, do 255 znaków. Zmiana loginu wpływa także na powiązanie konfiguracji MFA. |
| `APP_PASSWORD` | Brak poprawnego domyślnego; **sekret wymagany** | Niepuste, co najmniej 12 znaków i najwyżej 72 bajty UTF-8. Przy starcie kodowane BCrypt; nie jest hasłem mobilnego użytkownika. |
| `ADMIN_MFA_ENCRYPTION_KEY` | Brak; **sekret wymagany** | Base64 z 32 bajtów. Szyfruje sekret TOTP, oczekujące dowody Pushy i snapshoty adresów `state_changed`, z osobnymi domenami AAD. |
| `ADMIN_MFA_ISSUER` | `AlarmSystem` | Nazwa w aplikacji Authenticator: niepusta, do 100 znaków, bez `:` i znaków sterujących. |
| `ADMIN_MFA_ENROLLMENT_TTL` | `10m` | `1s..1h`; czas na zatwierdzenie konfiguracji Authenticatora. |
| `ADMIN_MFA_VERIFICATION_TTL` | `12h` | `1s..7d`; ważność potwierdzenia drugiego składnika. Krótszy czas bezczynności sesji nadal obowiązuje. |
| `ADMIN_SESSION_TIMEOUT` | `20m` | Czas bezczynności sesji servletowej, parsowany przez Spring Boot; projekt nie ma osobnego walidatora zakresu tej właściwości. |
| `ADMIN_COOKIE_SECURE` | `false` | Boolean. Lokalnie dopuszcza HTTP; dla publicznego HTTPS ustawić `true` i sprawdzić cookie za proxy. Nie włącza sam TLS serwera. |
| `ADMIN_DISPLAY_ZONE` | `Europe/Warsaw` | Poprawny `ZoneId`; strefa prezentacji dat w panelu, nie zmiana czasu przechowywania zdarzeń. |
| `APP_ADMIN_REFRESH_SECONDS` | `15` | Liczba sekund: `0` wyłącza cykliczne odświeżanie panelu; inaczej `5..300`. Nie jest interwałem pollingu aplikacji mobilnej. |
| `JOIN_CODE_TTL` | `24h` | Co najmniej `1s`; ważność **nowo generowanych** zaproszeń. Zmiana nie przepisuje `expires_at` wcześniej wydanych QR i nie unieważnia obecnych członkostw. |

2FA w tym projekcie to hasło i kod TOTP, a nie kod SMS ani powiadomienie Pushy.
Sekret szyfrowania nie jest kodem TOTP. Parametry sześciu cyfr, kroku 30 s,
okna ±1 i ochrony przed ponownym użyciem kodu są implementacją, nie osobnymi ENV.
Przebieg logowania i ograniczenia odzyskiwania: [bezpieczeństwo](bezpieczenstwo.md).

## 5. Limity HTTP i napełnianie kubełków

Wartości dotyczą pamięci **jednego procesu backendu** i są stosowane przy starcie.
`*_WINDOW` to czas odnowienia pełnej pojemności. Jeden token wraca co około
`window / capacity`, dokładnie po zaokrągleniu interwału w górę do nanosekundy.
Przeliczenie jest leniwe przy użyciu kubełka; nie działa osobny timer co sekundę.
`*_MAX_BUCKETS` ogranicza liczbę śledzonych kluczy, nie liczbę tokenów jednej osoby.

### Hasło, TOTP i publiczne dołączanie

| Zmienna | Domyślnie | Zakres / przeznaczenie |
| --- | --- | --- |
| `ADMIN_ATTEMPT_WINDOW` | `5m` | `1s..24h`; pełny okres odnowienia każdej puli prób administratora. |
| `ADMIN_ATTEMPT_MAX_BUCKETS` | `4096` | `3..1000000`; maksymalna liczba śledzonych kubełków administratora. |
| `ADMIN_PASSWORD_IP_LIMIT` | `20` | `1..1000000`; pojemność prób hasła dla IP. |
| `ADMIN_PASSWORD_PAIR_LIMIT` | `10` | `1..1000000`; pojemność dla pary IP + nazwa konta. |
| `ADMIN_PASSWORD_ACCOUNT_LIMIT` | `30` | `1..1000000`; pojemność dla nazwy konta. |
| `ADMIN_MFA_ATTEMPT_LIMIT` | `5` | `1..1000000`; pojemność prób kodu TOTP dla konta. |
| `DEVICE_JOIN_ATTEMPT_WINDOW` | `1m` | `1s..24h`; pełny okres odnowienia puli join i preview. |
| `DEVICE_JOIN_MAX_ATTEMPTS` | `60` | `1..1000000`; wspólna pojemność join + preview na IP. |
| `DEVICE_JOIN_ATTEMPT_MAX_BUCKETS` | `4096` | `1..1000000`; liczba śledzonych kubełków publicznego dołączania. |

### API odbiornika i alarmów

Wszystkie poniższe `*_LIMIT` mają zakres `1..1000000`. Pary `DEVICE/IP` to odrębne
budżety dla instalacji i adresu sieciowego; szkolne Wi-Fi współdzieli adres IP.

| Zmienna | Domyślnie | Działanie |
| --- | --- | --- |
| `PUSH_API_ATTEMPT_WINDOW` | `1m` | `1s..24h`; pełny okres odnowienia wszystkich poniższych pojemności HTTP. |
| `PUSH_API_MAX_BUCKETS` | `4096` | `2..1000000`; liczba śledzonych kluczy limitera API push/alarmów. |
| `PUSH_ENDPOINT_DEVICE_LIMIT` | `12` | Rejestracja, potwierdzanie i wyłączenie trasy — na instalację. |
| `PUSH_ENDPOINT_IP_LIMIT` | `120` | Te same operacje — na IP. |
| `PUSH_TEST_DEVICE_LIMIT` | `2` | Zlecanie własnego testu Pushy — na instalację. |
| `PUSH_TEST_IP_LIMIT` | `30` | Własny test Pushy — na IP. |
| `PUSH_STATUS_DEVICE_LIMIT` | `60` | Odczyt statusu własnego testu — na instalację. |
| `PUSH_STATUS_IP_LIMIT` | `300` | Odczyt statusu własnego testu — na IP. |
| `SCHOOL_STATUS_DEVICE_LIMIT` | `60` | Status szkoły i odczyt wyniku komendy — na instalację. |
| `SCHOOL_STATUS_IP_LIMIT` | `6000` | Te odczyty — na IP. |
| `SCHOOL_RECEIPT_DEVICE_LIMIT` | `120` | ACK odbioru/publikacji — na instalację. |
| `SCHOOL_RECEIPT_IP_LIMIT` | `12000` | ACK — na IP. |
| `SCHOOL_COMMAND_DEVICE_LIMIT` | `30` | Żądania komend szkolnych — na instalację. |
| `SCHOOL_COMMAND_IP_LIMIT` | `600` | Żądania komend szkolnych — na IP. |

Przykład: `ADMIN_MFA_ATTEMPT_LIMIT=5` i okno `5m` dają pojemność 5 oraz zwrot
jednego tokenu co 60 s. `PUSH_TEST_DEVICE_LIMIT=2` przy oknie `1m` daje jeden token
co 30 s. Po okresie bezczynności nie odkłada się więcej niż pojemność.
Restart procesu zeruje pamięć limiterów; trwałe budżety poniżej są odrębne.
Szczegóły rezerwacji, wyliczania oczekiwania i ochrony za proxy:
[bezpieczeństwo](bezpieczenstwo.md).

## 6. Pushy i wspólne granice wiadomości

| Zmienna | Domyślnie | Odbiorca, zakres i działanie |
| --- | --- | --- |
| `PUSHY_SECRET_API_KEY` | Pusty; **sekret opcjonalny** | Tylko backend. Pusty wyłącza wysyłanie. Po usunięciu skrajnych spacji: do 4096 znaków, bez znaków sterujących. Nigdy w APK ani `server.json`. |
| `PUSHY_CONNECT_TIMEOUT` | `5s` | Backend, `100ms..30s`; zestawienie połączenia HTTPS z dostawcą. |
| `PUSHY_REQUEST_TIMEOUT` | `10s` | Backend, `100ms..60s`; termin całego żądania/oczekiwania na odpowiedź Pushy. Powiązany z lease i nadzorem zastoju. |
| `PUSHY_TEST_TTL` | `120s` | Backend, całe sekundy `1..PUSH_TEST_MAX_TTL_SECONDS`; ważność indywidualnej próby odbioru. |
| `MOBILE_STATE_PUSH_TTL` | `5m` | Backend, całe sekundy `1..300`; okno dostawy cichej wskazówki zmiany dostępu. |
| `PUSH_TEST_MAX_TTL_SECONDS` | `300` | Backend **i build Androida**, `1..3600`; wspólna górna granica ważności wiadomości. Sama nie przedłuża istniejącego zdarzenia. |
| `PUSH_TEST_CLOCK_SKEW_SECONDS` | `30` | Backend **i build Androida**, `0..300`; dopuszczalny czas wystawienia wiadomości w przyszłości. Nie daje wiadomości dodatkowej ważności po `expires_at`. |
| `PUSH_TEST_MAX_MESSAGE_LENGTH` | `240` | Backend **i build Androida**; punkty Unicode komunikatu. Android `1..1000`, backend dodatkowo wymaga miejsca na cały stały komunikat testowy. |

Wspólne nazwy nie zapewniają automatycznej synchronizacji urządzeń z backendem.
Zmiana limitów po stronie serwera może wymagać przebudowania i rozesłania APK.
`MOBILE_STATE_PUSH_TTL` oraz transport START/CANCEL też muszą mieścić się
w rzeczywistych granicach przyjmowanych przez zainstalowany odbiornik.

## 7. Dowód przypisania trasy Pushy

Poniższe wartości są konfiguracją runtime backendu. Czasy muszą obejmować całe
sekundy. To mechanizm challenge, niezależny od HTTP rejestracji i od alarmowego audio.

| Zmienna | Domyślnie | Zakres / działanie |
| --- | --- | --- |
| `PUSH_BINDING_TTL` | `2m` | `30..600s`; ważność dowodu kontroli nad adresem Pushy. Nie może przekroczyć limitu challenge w używanym APK. |
| `PUSH_BINDING_RETRY_DELAY` | `5s` | `1..300s`; odstęp kolejnych wysyłek tego samego dowodu. |
| `PUSH_BINDING_MAX_ATTEMPTS` | `3` | `1..20`; maksymalna liczba wysyłek dowodu. Odbiór/potwierdzenie kończy ten proces. |
| `PUSH_BINDING_TOKEN_CAPACITY` | `3` | `1..100`; trwały budżet nowych prób dla adresu Pushy. |
| `PUSH_BINDING_TOKEN_REFILL` | `1m` | `1..86400s`; czas dodania **jednego** tokenu w bazie. Uzupełnienie liczy pełne przedziały, do pojemności. |
| `PUSH_BINDING_RETENTION` | `1d` | `1800..2592000s` (30 min..30 dni); minimalna retencja zakończonych prób i nieużywanych kubełków przy sprzątaniu. Nie jest terminem usunięcia całej historii aplikacji. |

Odbiornik ma osobny kompilowany `PUSH_BINDING_MAX_TTL_SECONDS`, opisany dalej.
Gdy `.env` zmienia tylko `PUSH_BINDING_TTL`, wcześniejsze APK nie otrzymuje nowej
granicy walidacji. Przebieg protokołu: [przepływy danych](przeplywy-danych.md).

## 8. Alarm szkolny

Runtime backendu; wszystkie czasy są całymi sekundami.

| Zmienna | Domyślnie | Zakres / działanie |
| --- | --- | --- |
| `SCHOOL_ALARM_TTL` | `10m` | `1s..24h`; ważność nowego aktywnego alarmu. Musi mieścić się w `SCHOOL_ALARM_MAX_TTL_SECONDS` używanego APK. |
| `SCHOOL_ALARM_DELIVERY_TTL` | `120s` | `1..300s`; okno dostarczania START. Odtwarzanie nie powinno zaczynać się po ważności alarmu. |
| `SCHOOL_ALARM_CANCEL_DELIVERY_TTL` | `120s` | `1..300s`; osobne okno dostarczania CANCEL. |
| `SCHOOL_ALARM_CANCELLED_DISPLAY_TTL` | `30m` | `1s..7d`; czas prezentacji odwołania od `cancelledAt`. Ukrycie widoku nie usuwa historii ani ochrony przed spóźnionym START. |
| `SCHOOL_ALARM_RECENT_LIMIT` | `20` | `1..100`; liczba ostatnich zamkniętych alarmów w statusie. Świeże znaczniki odwołań mają dodatkowe reguły ochrony przed replay. |
| `SCHOOL_ALARM_START_CAPACITY` | `3` | `1..100`; trwała pojemność logicznych komend START danej instalacji, niezależna od limitera HTTP. |
| `SCHOOL_ALARM_START_REFILL` | `1m` | `1..86400s`; czas odnowienia **jednej jednostki** budżetu START. |
| `SCHOOL_ALARM_CANCEL_CAPACITY` | `6` | `1..100`; odrębny trwały budżet logicznych komend CANCEL danej instalacji. |
| `SCHOOL_ALARM_CANCEL_REFILL` | `10s` | `1..86400s`; czas odnowienia **jednej jednostki** budżetu CANCEL. |
| `SCHOOL_ALARM_DELIVERY_CONCURRENCY` | `4` | `1..16`; liczba równoległych dostaw w fali workera. Nie jest wielkością transakcji ani liczbą telefonów szkoły. |

Budżety szkolne w bazie przechowują wartości zmiennoprzecinkowe: przy operacji
dodają `upływ czasu / refill`, do pojemności, a komenda wymaga całej jednostki.
Budżet challenge dodaje całe tokeny za pełne interwały. W obu przypadkach
`*_REFILL` oznacza czas **jednego tokenu**, a nie całego kubełka.
Przy pustym START o pojemności 3 i refill 1m pierwszy token wraca po minucie,
a pełna pula bez nowych operacji po trzech minutach. Stan przeżywa restart backendu.

## 9. Kolejki, dzierżawy i ponowienia

Runtime backendu. Ustawienia są wspólne dla dispatcherów, ale konkretne zadania
challenge mają własne `PUSH_BINDING_MAX_ATTEMPTS` i `PUSH_BINDING_RETRY_DELAY`.

| Zmienna | Domyślnie | Zakres / działanie |
| --- | --- | --- |
| `PUSH_OUTBOX_ENABLED` | `true` | Boolean; włączenie pracy trwałych kolejek. `false` nie usuwa już zapisanych zadań. |
| `PUSH_OUTBOX_RECOVERY_BACKOFF` | `5s` | `100ms..5m`; termin ponownego uruchomienia po błędzie kolejki/schedulera. Nie jest okresem odpytywania pustej kolejki. |
| `PUSH_OUTBOX_CONTENTION_BACKOFF` | `250ms` | `10ms..10s`; krótki powrót po konflikcie blokady istniejącego gotowego zadania. |
| `PUSH_OUTBOX_STALL_TIMEOUT` | `2m` | `5s..30m`; granica braku postępu nadzorowanego workera. Obowiązuje również warunek wspólny pod tabelą. |
| `PUSH_OUTBOX_QUERY_TIMEOUT` | `5s` | Całe sekundy `1..30`; timeout pojedynczego zapytania JDBC kolejki. |
| `PUSH_OUTBOX_LEASE` | `30s` | `5s..5m`; dzierżawa przejętego zadania. Musi mieć co najmniej 5 s zapasu nad żądaniem dostawcy. |
| `PUSH_OUTBOX_BATCH_SIZE` | `10` | `1..100`; maksymalna liczba obsługiwanych zadań w przebiegu. Dostawy przejmowane są falami, aby dzierżawa nie mijała w lokalnej kolejce oczekiwania. |
| `PUSH_OUTBOX_MAX_ATTEMPTS` | `5` | `1..20`; limit prób alarmowego outbox i wskazówek stanu. Nie zastępuje limitu challenge. |
| `PUSH_OUTBOX_INITIAL_BACKOFF` | `2s` | `1s..5m`; początkowy wykładniczy odstęp retry. |
| `PUSH_OUTBOX_MAX_BACKOFF` | `30s` | Od `INITIAL_BACKOFF` do `1h`; górna granica odstępu retry. |

Backend dodatkowo wymaga:

```text
PUSH_OUTBOX_LEASE >= PUSHY_REQUEST_TIMEOUT + 5s
PUSH_OUTBOX_STALL_TIMEOUT >= max(PUSHY_REQUEST_TIMEOUT, 4 * PUSH_OUTBOX_QUERY_TIMEOUT) + 5s
PUSH_OUTBOX_MAX_BACKOFF >= PUSH_OUTBOX_INITIAL_BACKOFF
```

Zwiększenie samego timeoutu dostawcy lub zapytania może zatem zatrzymać start
z niezgodną konfiguracją nadzoru. Retry nie przedłuża TTL zdarzenia. Po jego
wygaśnięciu zaległe zadanie nie staje się nowym alarmem. Pusta kolejka nie ma
cyklicznego timera; działanie opisują [przepływy danych](przeplywy-danych.md).

## 10. Publiczne limity natywnego Androida

Gradle kopiuje do `BuildConfig` dokładnie **11** publicznych liczb. Pierwsze trzy
są jednocześnie ustawieniami backendu z sekcji Pushy. Pozostałe nie są przekazywane
backendowi przez obecny Compose i nie zmieniają go po dodaniu do środowiska serwera.

| Zmienna | Domyślnie | Zakres builda / cel |
| --- | --- | --- |
| `PUSH_TEST_MAX_TTL_SECONDS` | `300` | `1..3600s`; maksymalna ważność wiadomości. |
| `PUSH_TEST_CLOCK_SKEW_SECONDS` | `30` | `0..300s`; tolerancja przyszłego czasu wystawienia. |
| `PUSH_TEST_MAX_MESSAGE_LENGTH` | `240` | `1..1000` punktów Unicode; limit treści. Backend ma dodatkową dolną granicę stałej wiadomości. |
| `PUSH_TEST_HISTORY_LIMIT` | `128` | `8..4096`; rozmiar historii identyfikatorów indywidualnych prób w odbiorniku. Nie jest retencją szkolnej historii SQL. |
| `PUSH_BINDING_MAX_TTL_SECONDS` | `600` | `30..600s`; granica ważności challenge akceptowana przez APK. |
| `SCHOOL_ALARM_MAX_TTL_SECONDS` | `86400` | `60..86400s`; granica ważności alarmu szkolnego w walidatorze telefonu. Nie przedłuża domyślnych 10 min backendu. |
| `NATIVE_API_CONNECT_TIMEOUT_SECONDS` | `15` | `1..120s`; zestawianie natywnego HTTPS, m.in. wysyłanie ACK. |
| `NATIVE_API_READ_TIMEOUT_SECONDS` | `30` | `1..120s`; czas odczytu natywnego HTTPS. Oddzielny od timeoutu Darta. |
| `NATIVE_RECEIPT_RETRY_SECONDS` | `30` | `10..3600s`; początkowy backoff JobScheduler kolejki ACK. |
| `NATIVE_RECEIPT_MAX_PENDING` | `256` | `8..2048`; maksymalna liczba oczekujących ACK w telefonie. |
| `NATIVE_RECEIPT_MAX_AGE_SECONDS` | `172800` | `300..604800s` (5 min..7 dni); maksymalny wiek wpisu natywnej kolejki ACK, domyślnie 2 dni. |

Wartość ze środowiska procesu Gradle ma pierwszeństwo przed publicznym wpisem
głównego `.env`. Pusty lub niepoprawny wpis nie jest domyślną liczbą: przerywa build.
Parser pliku usuwa skrajne spacje i cudzysłowy, ale nie jest pełnym interpreterem
powłoki ani interpolacji dotenv. Nie wpisywać do tych liczb wyrażeń `${...}`.
Pozostałe sekrety `.env` nie są kopiowane do `BuildConfig`.

Limity czasu playera 6000 ms i wakelock 8000 ms, nazwy kanałów, wzór wibracji,
plik dźwięku i typy usług są obecnie stałymi kodu, **nie kluczami ENV**.
Opis ich znaczenia: [powiadomienia Androida](powiadomienia-android.md).

## 11. Konfiguracja Fluttera

Wariant aplikacji wybiera opcja `--flavor`. Domyślny wariant `demo` działa
lokalnie, a `connected` korzysta z własnego backendu. Dla tego drugiego skopiuj
[szablon](../mobile/config/server.json) do `mobile/config/server.local.json`,
podmień adres serwera i uruchom poniższe polecenie w katalogu `mobile`.

```powershell
flutter run --flavor connected --dart-define-from-file=config/server.local.json
```

Poniższe **8 kluczy** to stałe Darta. Kompilator pobiera je z parametrów
budowania. Zmienne powłoki o tych samych nazwach nie są automatycznie
odczytywane przez `int.fromEnvironment`. Wartości są publiczne w APK.

| Klucz | Domyślnie w kodzie / wartość w publicznym pliku | Walidacja / efekt |
| --- | --- | --- |
| `API_BASE_URL` | Brak w kodzie. Szablon zawiera przykładowy adres `https://alarm.example.org`. | Wariant `connected` wymaga adresu HTTPS z hostem, bez loginu, zapytania, fragmentu i ścieżki poza `/`. |
| `API_TIMEOUT_SECONDS` | `90` / `90` | `5..180s`, poza zakresem błąd konfiguracji; timeout API Darta. |
| `API_SYNC_RETRY_BASE_SECONDS` | `2` / `2` | Kod ogranicza do `1..300s`; podstawa rosnących odstępów odzyskiwania. |
| `API_SYNC_RETRY_MAX_SECONDS` | `60` / `60` | Kod ogranicza do `1..1800s`; limit odstępu przed jitterem. Dłuższy serwerowy `Retry-After` ma pierwszeństwo. |
| `API_SYNC_RETRY_MAX_ATTEMPTS` | `6` / `6` | Kod ogranicza do `1..20`; budżet automatycznego odzyskiwania, nie liczba alarmów. |
| `API_SELF_TEST_CHECK_SECONDS` | `5` / `5` | Kod ogranicza do `2..60s`; sprawdzanie statusu tylko podczas rozpoczętego testu własnego telefonu, nie stały polling szkoły. |
| `API_SELF_TEST_TIMEOUT_SECONDS` | `120` / `120` | Kod ogranicza do `10..3600s`; termin zastępczy dla starego serwera bez `expiresAt`. Obecna odpowiedź serwera wyznacza właściwy termin. |
| `API_PUSH_RETRY_SECONDS` | `15` / `15` | Kod ogranicza do `2..300s`; retry konfiguracji odbioru. `Retry-After` odpowiedzi API ma pierwszeństwo. |

Nie wszystkie błędne wartości powodują przerwanie builda: konstruktory środowiskowe
Darta mają domyślne wartości, a kontroler ogranicza liczby przez `clamp`.
Dlatego należy sprawdzić rzeczywiste zachowanie, nie zakładać, że wpisanie `0`
wyłączy retry. Jitter odzyskiwania wynosi do 25%, niezależnie od nominalnego
`API_SYNC_RETRY_MAX_SECONDS`; nie jest osobnym kluczem konfiguracyjnym.

Zmiana origin wymaga nowego APK i nie może bezwarunkowo użyć zapisanej sesji
poprzedniego serwera. Adres z kodu QR nie nadpisuje `API_BASE_URL`.

## 12. Opcjonalne parametry Springa i hostingu

To standardowe właściwości frameworka/JVM, nie dodatkowy własny parser ENV.
Repozytorium nie dostarcza pełnego katalogu wszystkich opcji Springa, Tomcata,
Hikari i JVM. Poniżej parametry użyte w instrukcjach wdrożenia lub rozpoznane
po samych nazwach w lokalnej konfiguracji operatora; nie publikujemy jej wartości.
Mapowanie i pierwszeństwo opisuje [Spring Boot: konfiguracja zewnętrzna](https://docs.spring.io/spring-boot/reference/features/external-config.html).

| Zmienna | Właściwość / domyślny stan projektu | Cel i granica działania |
| --- | --- | --- |
| `SERVER_PORT` | `server.port`; domyślnie `8080` w Spring Boot 4.1.1 | Rzeczywisty port procesu Java. Na platformie ustawić port wymagany przez hosting. Zmiana nie aktualizuje automatycznie mapowania Compose `8080:8080`. |
| `SERVER_ADDRESS` | `server.address`; brak jawnego ustawienia w repo | Interfejs nasłuchu procesu. Ustawienie loopback wewnątrz kontenera może odciąć dostęp przez port hosta. To inna warstwa niż `APP_BIND_ADDRESS`. |
| `SERVER_FORWARD_HEADERS_STRATEGY` | `server.forward-headers-strategy`; repo nie wymusza wartości | W strategii `framework` interpretuje nagłówki przekazane przez proxy. Proxy musi je kontrolować; samo ustawienie nie zabezpiecza adresów IP limitera. |
| `SERVER_TOMCAT_THREADS_MAX` | `server.tomcat.threads.max`; metadane Spring Boot 4.1.1: `200` | Maksimum wątków obsługi Tomcata. Nie zmienia `SCHOOL_ALARM_DELIVERY_CONCURRENCY` ani rozmiaru puli bazy. |
| `SERVER_TOMCAT_THREADS_MIN_SPARE` | `server.tomcat.threads.min-spare`; metadane 4.1.1: `10` | Minimalna liczba utrzymywanych gotowych wątków Tomcata. Konfiguracja musi być spójna z maksymalną pulą. |
| `SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE` | `spring.datasource.hikari.maximum-pool-size`; brak jawnej wartości repo | Maksimum połączeń JDBC puli Hikari. Ograniczyć zgodnie z limitem serwera bazy i zmierzyć obciążenie; nie mylić z liczbą workerów HTTP. |
| `SPRING_DATASOURCE_HIKARI_MINIMUM_IDLE` | `spring.datasource.hikari.minimum-idle`; brak jawnej wartości repo | Minimalna liczba bezczynnych połączeń Hikari; spójna z maksimum puli. Brak wpisu nie oznacza automatycznie zera. |
| `SPRING_DATASOURCE_URL` | `spring.datasource.url` | Bezpośredni override właściwości, której wartość w pliku korzysta z `DB_URL`. Nie jest drugim serwerem bazy. |
| `SPRING_DATASOURCE_USERNAME` | `spring.datasource.username` | Bezpośredni override loginu z `DB_USERNAME`. Unikać jednoczesnych sprzecznych ustawień obu sposobów. |
| `SPRING_DATASOURCE_PASSWORD` | `spring.datasource.password`; **sekret** | Bezpośredni override hasła `DB_PASSWORD`, z tymi samymi zasadami ochrony. |
| `JAVA_TOOL_OPTIONS` | Odczytuje JVM; nie właściwość Springa | Opcje procesu Java. W Compose wynik `BACKEND_JAVA_TOOL_OPTIONS`; na hostingu ustawia się tę nazwę bezpośrednio. Błędne limity heap względem pamięci kontenera mogą powodować awarie. |

Metadane wskazane w tabeli sprawdzono w lokalnych artefaktach zależności
**4.1.1**, zgodnych z POM. Repo nie przypina własnych domyślnych ustawień
Hikari. Dla pozostałych opcji i nowych wersji trzeba sprawdzić właściwe metadane
i [katalog właściwości Spring Boot](https://docs.spring.io/spring-boot/appendix/application-properties/index.html),
zamiast traktować listę jako dowolne dozwolone strojenie produkcyjne.

Obecny `compose.yaml` nie przekazuje powyższych dodatkowych `SERVER_*` i
`SPRING_DATASOURCE_*` z głównego `.env`. Są skuteczne, gdy faktycznie stanowią
środowisko procesu — np. ustawione w usłudze hostingu lub świadomie przekazane
kontenerowi. `JAVA_TOOL_OPTIONS` jest już jawnie mapowane w Compose.

`PORT` ustawiany przez platformę nie ma własnego mapowania w `application.properties`.
Nie zakładać, że `APP_PORT` lub samo `EXPOSE` w Dockerfile wybiorą port Java.
Port management **8081**, ekspozycja tylko health, timeout łagodnego zamykania
Springa 20 s i okres zatrzymania Compose 30 s są zapisane w konfiguracji;
nie mają osobnych własnych kluczy z `.env.example`.

### Historyczne nazwy bez aktywnego odbiorcy

`APP_DOMAIN` i `ACME_EMAIL` występują jako nazwy w starszej lokalnej konfiguracji.
Obecne Compose, Dockerfile i kod aplikacji ich nie odczytują; nie ma aktualnej
konfiguracji Caddy/VPS korzystającej z nich. Same wpisy nie konfigurują domeny,
certyfikatu TLS ani Render. Nie przenosić ich do nowego wdrożenia jako wymaganych
zmiennych; zachowanie lub usunięcie prywatnych wartości należy do operatora.

## 13. Osobne środowisko testów

Profil `test` ma własne dane połączenia. Nie wolno kierować testów na bazę produkcyjną.

| Zmienna | Domyślnie | Rola |
| --- | --- | --- |
| `TEST_DB_URL` | `jdbc:postgresql://localhost:5432/alarm_test` | JDBC osobnej bazy integracyjnej. Sprawdzana jest rzeczywista nazwa bazy, z wydzielonym segmentem `test`, np. `alarm_test_review`. |
| `TEST_DB_USERNAME` | `alarm` | Użytkownik testowej bazy. |
| `TEST_DB_PASSWORD` | Pusty; **sekret środowiska testowego** | Hasło testowej bazy; nie jest aliasem produkcyjnego `DB_PASSWORD`. |

Profil dostarcza własne testowe konto administratora i deterministyczny klucz
kryptograficzny fixture; nie są one konfiguracją produkcyjną. Domyślnie wyłącza
outbox. Testy wymagające pracy kolejek włączają ją w swoim kontekście.
Przykład izolowanej bazy i polecenia testów: [stack technologiczny](stack-technologiczny.md#testy).

## 14. Spójność ustawień i stosowanie zmian

| Zmiana | Co jest potrzebne |
| --- | --- |
| Hasło panelu, MFA TTL, backendowe limity i adres bazy | Nowy proces backendu z nowym środowiskiem; sprawdzić połączenie i logowanie. |
| `.env` używany przez Compose | Odtworzenie kontenera, np. zwykłym `docker compose up -d` po zmianie rozpoznanej konfiguracji. Sam `docker compose restart` zachowuje stare ENV kontenera. |
| Publiczny limit w `BuildConfig` | Przebudowanie APK przy właściwym środowisku Gradle i instalacja aktualizacji. |
| `server.local.json` / `dart-define` | Wymagana nowa kompilacja wariantu `connected`. |
| Hasło / rola PostgreSQL przy istniejącym wolumenie | Zaplanowana zmiana w istniejącej bazie i zgodne dane klienta, nie samo przepisanie `POSTGRES_*`. |
| Klucz szyfrowania przy istniejącej bazie | Zachować właściwy klucz; rotacja wymaga osobnego procesu migracji szyfrogramów. |

Przed zmianą sprawdzić wspólne granice czasu backend/APK, timeouty lease/stall,
możliwości pamięci i puli bazy oraz podpis i numer wydania telefonu. Nowe TTL
obowiązuje nowe zlecenia, nie przedłuża historycznych zdarzeń. Zwiększenie limitu
nie daje gwarancji szybszego ani skuteczniejszego dostarczenia.

Nie publikować wyjścia `docker compose config`, `env`, `printenv`, całych preferencji
SDK lub zrzutu środowiska procesu: mogą zawierać sekrety. Do porównania konfiguracji
wystarczają nazwy kluczy i zredagowane wartości jawne.

## 15. Źródła

- [.env.example](../.env.example), [compose.yaml](../compose.yaml), [Dockerfile](../backend/Dockerfile)
  i [application.properties](../backend/src/main/resources/application.properties).
- [Klasy konfiguracji i walidatory](../backend/src/main/java/pl/schoolalarm/backend/config),
  [SecurityConfiguration](../backend/src/main/java/pl/schoolalarm/backend/config/SecurityConfiguration.java),
  [MfaSecretCipher](../backend/src/main/java/pl/schoolalarm/backend/security/MfaSecretCipher.java).
- [PushQueueDispatcher](../backend/src/main/java/pl/schoolalarm/backend/service/PushQueueDispatcher.java),
  [PushOutboxWorker](../backend/src/main/java/pl/schoolalarm/backend/service/PushOutboxWorker.java),
  [PushOutboxDispatcher](../backend/src/main/java/pl/schoolalarm/backend/service/PushOutboxDispatcher.java)
  i [PushBindingDispatcher](../backend/src/main/java/pl/schoolalarm/backend/service/PushBindingDispatcher.java).
- [TokenBucket](../backend/src/main/java/pl/schoolalarm/backend/security/TokenBucket.java),
  [SchoolAlarmRepository](../backend/src/main/java/pl/schoolalarm/backend/repository/SchoolAlarmRepository.java)
  i [PushBindingRepository](../backend/src/main/java/pl/schoolalarm/backend/repository/PushBindingRepository.java).
- [Android Gradle / allowlista BuildConfig](../mobile/android/app/build.gradle.kts),
  [server.json](../mobile/config/server.json), [ApiConfig](../mobile/lib/config/api_config.dart)
  i [ConnectedSchoolController](../mobile/lib/controller/connected_school_controller.dart).
- [Profil testowy](../backend/src/test/resources/application-test.properties)
  i [ochrona testowej bazy](../backend/src/test/java/pl/schoolalarm/backend/config/TestDatabaseConfiguration.java).
