# AlarmSystem

Backend w Java 25 i Spring Boot 4.1.1, budowany przez Maven Wrapper 3.9.16
i uruchamiany z PostgreSQL 18 przez Docker Compose.
Panel administratora całego systemu jest webową aplikacją Thymeleaf: pozwala tworzyć szkoły,
generować kody QR dołączenia i przeglądać rekordy bazy. W katalogu `mobile` jest pierwsza aplikacja
Flutter na Androida: skanowanie QR, ręczne wpisanie kodu, rejestrację ucznia lub nauczyciela
w API, chroniony token instalacji i domyślny ekran **Twoja szkoła**. Opuszczenie szkoły wymaga
potwierdzenia po 5 sekundach. Dostępna jest automatyczna ocena ustawień powiadomień i lokalne powiadomienie testowe
z dźwiękiem oraz wibracją, a także test odbioru Pushy przez internet.
Wszystkie zgody, sygnalizacja i praca w tle są dostępne we wspólnym widoku
**Powiadomienia i uprawnienia**, otwieranym przyciskiem **Otwórz ustawienia**.
Instrukcja konfiguracji i testu z aplikacji:
[test powiadomień na Androidzie](docs/pushy-test-android.md).
Aplikacja jest połączona z API. Ekran nauczyciela pozwala wysłać i odwołać szkolny
alarm testowy; uczeń widzi jego stan. Właściwe kategorie zagrożeń, widgety i iOS
pozostają kolejnymi etapami. [Integracja z serwerem i pierwsza próba](docs/integracja-serwer.md).

API pozwala już zarejestrować instalację telefonu kodem dołączenia i odczytać jej
szkołę oraz rolę. Nauczyciel podaje też imię i nazwisko;
osoba i instalacja są zapisywane w jednej transakcji. Przyjmujemy rejestrację nauczycieli
w obecności administratora. Kontrakt i przykłady opisuje [API urządzeń](docs/api-urzadzen.md).
Backend udostępnia również przypisanie tokenu Pushy, kolejkę testów na własny telefon
i odczyt stanu wysyłki. Konfigurację sekretu i test w Postmanie opisuje
[wysyłka Pushy z backendu](docs/pushy-backend.md).
Kolejkę budzą zdarzenia po commicie oraz jednorazowe timery. Pusta kolejka nie jest
cyklicznie odpytywana; restart i błędy uruchamiają odzyskiwanie, a healthcheck nadzoruje worker.

Nowe przypisanie Pushy wymaga automatycznego potwierdzenia odbioru cichej wiadomości
technicznej. Po reinstalacji aplikacja samodzielnie zastępuje starą instalację dopiero
po poprawnym dowodzie; historia pozostaje zachowana. Ręczne odzyskiwanie w panelu
zostało usunięte. [Przepływ, błędy i konfiguracja](docs/automatyczna-rejestracja-pushy.md).

Docelowy przebieg od utworzenia szkoły, przez QR i rejestrację telefonu,
po alarm nauczyciela i jego odbiór opisuje
[szczegółowy model produkcyjny](docs/docelowy-przeplyw-systemu.md).
Dokument rozróżnia działające elementy od planowanych rozszerzeń.

Historia migracji została uporządkowana do dwóch plików: `V1__create_schema.sql`
tworzy docelowy schemat, a `V2__seed_dictionaries.sql` zapisuje słowniki.
**Ta wersja wymaga pustej bazy.** Przed jej uruchomieniem trzeba zatrzymać backend
i zresetować każdą używaną bazę testową ze starą historią `V1`–`V15`, także na Renderze.
Pełne wyczyszczenie wraz z tabelami i historią Flyway opisuje
[instrukcja resetu bazy](docs/reset-bazy-render.md).

Pierwszy etap mobilny obejmuje Androida. Kolejność dalszych prac:
[plan Androida](docs/plan-android.md).

Wybór serwera, obecne limity żądań i lista przygotowania do publicznego wdrożenia:
[środowisko serwerowe i produkcja](docs/produkcja-i-hosting.md).
Wymagania push Android/iOS i kolejność integracji po wdrożeniu:
[hosting i wdrożenie krok po kroku](docs/hosting-push-i-pierwsze-wdrozenie.md).
Wybrany wariant bezpłatnych testów u jednego dostawcy — Render z bazą Postgres
ważną przez 30 dni — opisuje [porównanie darmowego hostingu](docs/darmowy-hosting-testowy.md).

Instrukcję uruchomienia aplikacji, podział kodu i przykładowe QR opisuje
[README aplikacji mobilnej](mobile/README.md). [Kody do lokalnych prób](mobile/demo/index.html)
można otworzyć w przeglądarce na komputerze i zeskanować telefonem.

## Struktura kodu

Pakiety w `pl.schoolalarm.backend` są podzielone według warstw:

- `controller` — obsługa API oraz stron panelu;
- `service` — logika aplikacji;
- `repository` — zapytania i zapis do bazy;
- `model` — modele danych;
- `dto` — formularze, żądania i odpowiedzi API oraz dane widoków;
- `config` — konfiguracja Spring Security i katalog tabel panelu;
- `security` — filtry, tokeny instalacji, sesja MFA, szyfrowanie i limity prób.

Testy odzwierciedlają ten sam podział pakietów.

## Uruchomienie lokalne

Wymagany jest Docker Desktop z kontenerami Linux albo Docker Engine z Docker Compose v2.
JDK i Maven na komputerze nie są potrzebne: obraz buduje projekt przez Maven Wrapper.
Polecenia wykonuj w głównym katalogu repozytorium.

Przygotuj konfigurację lokalną:

```powershell
.\scripts\initialize-local-env.ps1
```

Skrypt tworzy brakujący `.env` z losowymi hasłami i kluczem szyfrowania MFA.
Jeśli plik już istnieje, zachowuje jego wartości, hasła i klucz; dopisuje brakujące
ustawienia z `.env.example` oraz generuje brakujący `ADMIN_MFA_ENCRYPTION_KEY`.
Ponowne uruchomienie skryptu z kompletną konfiguracją zachowuje zawartość pliku.
Nie zastępuj istniejącego `.env` przykładem.
Plik jest pomijany przez Git i zawiera sekrety.
`POSTGRES_PASSWORD` służy bazie danych, a `APP_USER` i `APP_PASSWORD` logowaniu do panelu.

```powershell
docker compose up --build -d --wait
docker compose ps
```

Compose uruchamia usługi `backend` i `postgres`; obie powinny mieć status `healthy`.
Panel otworzysz pod adresem [http://localhost:8080/admin](http://localhost:8080/admin).
Zaloguj się wartościami `APP_USER` i `APP_PASSWORD` z `.env`, a następnie potwierdź
dostęp kodem z aplikacji Authenticator.

Domyślnie backend nasłuchuje na `127.0.0.1:8080`, a PostgreSQL na `127.0.0.1:5432`.
Porty można zmienić przez `APP_PORT` i `POSTGRES_PORT` w `.env`.
Sprawdzanie zdrowia korzysta z Actuator na wewnętrznym porcie `8081`, bez publikacji na hoście.
Budowanie obrazu pomija testy; zdrowy kontener nie zastępuje uruchomienia testów projektu.

## Panel i logowanie dwuskładnikowe

Przy pierwszym logowaniu panel pokaże lokalnie wygenerowany kod QR do połączenia
Google Authenticator, Microsoft Authenticator lub innej aplikacji obsługującej TOTP.
Zeskanuj QR i wpisz sześciocyfrowy kod. Dostęp do panelu zostanie przyznany dopiero
po potwierdzeniu konfiguracji. Kolejne logowania wymagają hasła i aktualnego kodu;
wylogowanie kończy sesję.

W panelu możesz utworzyć szkołę, wygenerować kod dołączenia oraz przeglądać dane systemu, w tym historię
migracji i konfigurację MFA. Listy mają paginację. Tokeny dostępu urządzeń, tokeny
push, klucz Authenticatora i tokeny blokad kolejki są ukryte w podglądzie.
Lista szkół i lista urządzeń umożliwiają usuwanie. Najpierw zobaczysz zakres operacji;
szkoła wymaga przepisania jej nazwy, a urządzenie — identyfikatora. Usunięcie szkoły
kasuje jej osoby, urządzenia, zaproszenia, historię alarmów i dane wysyłek w jednej
transakcji. Usunięcie pojedynczego urządzenia zachowuje historię alarmów szkoły.
Operacje nie kasują słowników, konfiguracji panelu ani danych pozostałych szkół.

Pojedynczy kod QR można usunąć z listy zaproszeń lub jego szczegółów po wpisaniu
`USUŃ` na ekranie potwierdzenia. Usunięcie blokuje nowe dołączenia również z zapisanej
lub wydrukowanej kopii QR. Zachowuje istniejące członkostwa, urządzenia, tokeny dostępu
i historię alarmów. Dołączenie zakończone przed usunięciem pozostaje ważne.

Po wykryciu utraty dostępu mobilka czyści sesję i alarmy, zamyka otwarte widoki oraz
wraca do dołączania przez QR. Usunięcie szkoły lub urządzenia zapisuje cichą wiadomość
Pushy, która uruchamia jednorazowe sprawdzenie dostępu. Stan jest sprawdzany też
przy uruchomieniu, powrocie z tła i odzyskaniu internetu, bez cyklicznego odpytywania
mobilki. Telefon offline albo zamknięta aplikacja wykryją zmianę przy
kolejnym połączeniu. Powiadomienia już przekazane dostawcy przed usunięciem mogą
być jeszcze w drodze; usunięcie nie jest ich wycofaniem z infrastruktury push.

Po wykonaniu akcji panel otwiera aktualny widok z odświeżonymi danymi i licznikami.
Zmiany z innych kart pobiera po powrocie do karty, odzyskaniu połączenia oraz
okresowo podczas jej wyświetlania. Aktualizuje też dostępne szkoły i role w formularzu
QR, zachowując nadal dostępny wybór. Nie nadpisuje wpisanych formularzy, zaznaczenia
ani podglądu potwierdzenia usuwania. Częstotliwość ustawia `APP_ADMIN_REFRESH_SECONDS`.
Panel jest przeznaczony dla właściciela całego systemu, a nie administratorów
poszczególnych szkół; nie uruchamia alarmów ani nie wysyła powiadomień.

`ADMIN_MFA_ENCRYPTION_KEY` to stały klucz szyfrowania sekretów Authenticatora:
32 losowe bajty zapisane jako Base64. Zachowaj jego bezpieczną kopię razem z kopią
bazy danych. Nie generuj nowego klucza przy każdym wdrożeniu — istniejącej konfiguracji
MFA nie da się odczytać innym kluczem.

## Kody dołączenia i QR

W sekcji **Kody dołączenia** wybierz szkołę i rolę (**Uczeń** lub **Nauczyciel**),
a następnie kliknij **Generuj QR**. Kod jest zapisany w bazie wraz ze szkołą, rolą
i terminem ważności. QR zawiera sam losowy kod; przypisanie do szkoły i roli pochodzi z bazy.
QR możesz wyświetlić oraz pobrać jako SVG.

Przy dołączeniu z kodem nauczyciela API wymaga `firstName` i `lastName`.
Powstaje profil w `persons` powiązany z instalacją przez `devices.person_id`; imię i nazwisko
są widoczne w podglądzie urządzeń. Uczeń dołącza bez danych osobowych.

Zaproszenie z rolą nauczyciela nada tę rolę przy dołączeniu przez API mobilne.
Administrator przekazuje taki kod osobom, którym chce nadać uprawnienia nauczyciela.
Zaproszenia są wielokrotnego użytku do upływu ważności. Wygaśnięcie kodu nie odbiera
dostępu wcześniej dołączonym urządzeniom. Aplikacja mobilna skanuje QR i dołącza do szkoły;
API można też sprawdzić ręcznie według [instrukcji](docs/api-urzadzen.md).

Domyślną ważność nowych kodów ustaw w `.env`:

```dotenv
JOIN_CODE_TTL=24h
```

Obsługiwane są okresy od jednej sekundy, np. `30m`, `24h` lub `7d`. Po zmianie ustawienia
uruchom `docker compose up -d --wait backend`, aby kontener otrzymał nową wartość.
Zmiana dotyczy kolejnych kodów; zapisane terminy ważności już wygenerowanych kodów pozostają stałe.

## Baza danych i IDE

Po otwarciu głównego folderu w IntelliJ podłącz `backend/pom.xml` przez
`Add as Maven Project`. W ustawieniach Maven wybierz `Use Maven Wrapper`, a jako JDK
wersję 25. Wrapper korzysta z Maven 3.9.16; wersja 3.10.0 powodowała błąd importu
`Guice/MissingImplementation: ArtifactHandlerManager`. Po zmianie wrappera kliknij
`Reload All Maven Projects`.

Jeśli lokalna Java na Windows odrzuca certyfikat repozytorium błędem `PKIX path building failed`,
utwórz `backend/.mvn/jvm.config` z opcją:

```text
-Djavax.net.ssl.trustStoreType=WINDOWS-ROOT
```

Maven będzie korzystać z certyfikatów zaufanych przez Windows. Ten plik jest lokalny,
pomijany przez Git i wyłączony z kontekstu budowania Dockera, ponieważ opcja dotyczy Windows.
W IntelliJ pozostaw pola `VM options for importer` i `Runner → VM Options` puste,
aby IDE odczytało ustawienia z tego pliku.

Do połączenia z PostgreSQL w IDE użyj hosta `localhost`, portu `POSTGRES_PORT`
oraz nazwy bazy, użytkownika i hasła z `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD`.
Adres JDBC przy domyślnych wartościach: `jdbc:postgresql://localhost:5432/alarm`.

Aby uruchomić backend z IDE, uruchom samą bazę:

```powershell
docker compose up -d --wait postgres
```

Spring uruchomiony w IDE nie wczytuje automatycznie pliku `.env`.
W konfiguracji uruchomienia ustaw:

- `DB_PASSWORD` — wartość `POSTGRES_PASSWORD`;
- `APP_USER` i `APP_PASSWORD` — te same dane administratora co w `.env`;
- `ADMIN_MFA_ENCRYPTION_KEY` — ten sam klucz co w `.env`.

Przy zmienionych parametrach bazy ustaw też `DB_URL` (pełny adres JDBC) i `DB_USERNAME`.
Jeśli kontener `backend` już działa, zatrzymaj go, aby zwolnić port aplikacji:

```powershell
docker compose stop backend
```

## Zatrzymywanie i diagnozowanie

```powershell
docker compose logs --tail=100 backend postgres
docker compose down
```

`down` zachowuje dane w wolumenie `postgres_data`, montowanym pod `/var/lib/postgresql`.
Zmiana `POSTGRES_PASSWORD` w `.env` nie zmienia hasła w już zainicjalizowanej bazie.
W takiej sytuacji zmień hasło użytkownika przez SQL i dopasuj `.env` albo wróć do poprzedniego hasła.
Przy konflikcie portów zmień odpowiedni port w `.env` i ponownie uruchom Compose.

**`docker compose down -v` usuwa wolumen i wszystkie dane bazy.**
Używaj go wyłącznie do świadomego wyzerowania zbędnej bazy lokalnej.

Aktualny zestaw początkowy to:

- `V1__create_schema.sql` — 19 tabel aplikacji, końcowe kolumny, ograniczenia i indeksy;
- `V2__seed_dictionaries.sql` — role, platformy, dostawca Pushy i kategoria alarmu testowego.
- `V3__mobile_state_outbox.sql` — niezależne zlecenia cichych powiadomień o zmianie
  stanu, które mogą zostać dostarczone również po usunięciu szkoły lub urządzenia.

Flyway tworzy ponadto własną tabelę `flyway_schema_history`. Nowa baza nie zawiera
szkół, urządzeń ani konfiguracji Authenticatora.

Migracje `V1` i `V2` pozostają niezmienne. Aktualizacja bazy mającej już ten zestaw
wykonuje tylko `V3`, zachowując istniejące dane. Poniższy reset jest przeznaczony
wyłącznie do świadomego wyzerowania zbędnej bazy lokalnej:

```powershell
docker compose down -v
docker compose up --build -d --wait
```

Reset usuwa szkoły, kody i konfigurację Authenticatora z bazy; logowanie wymaga ponownego
skonfigurowania 2FA. Plik `.env` pozostaje konfiguracją aplikacji.
Testowe środowisko Render wymaga osobnego [resetu schematu](docs/reset-bazy-render.md)
przy zatrzymanym backendzie. Nie uruchamiaj obecnych migracji przeciw bazie ze starą
historią `V1`–`V15` i nie używaj `repair`, aby ukryć niezgodność. Przejście z obecnych
`V1` i `V2` na `V3` nie wymaga resetu.

## Odzyskanie dostępu po utracie Authenticatora

Reset wykonuje właściciel serwera bezpośrednio w bazie. Najpierw zatrzymaj wszystkie
instancje backendu, aby zakończyć istniejące sesje. Dla domyślnych parametrów bazy:

```powershell
docker compose stop backend
docker compose exec postgres psql -U alarm -d alarm
```

W sesji SQL usuń konfigurację wyłącznie wskazanego administratora. Poniżej `developer`
zastąp dokładną wartością `APP_USER`; przy innych ustawieniach dopasuj też nazwę bazy
i użytkownika w poleceniu powyżej.

```sql
DELETE FROM system_admin_mfa WHERE username = 'developer';
\q
```

```powershell
docker compose start backend
```

Następne logowanie nadal wymaga hasła i ponownego skonfigurowania Authenticatora.
Nie usuwaj całej tabeli ani rekordów innych administratorów. Zmiana `APP_PASSWORD`
nie resetuje zapisanej konfiguracji MFA.

## Wdrożenie testowe na Render

Backend działa jako **Render Web Service / Docker / Free**, a PostgreSQL jako osobna
usługa **Render Postgres Free**, obie we Frankfurcie. Render buduje obraz z repozytorium:
Root Directory `backend`, Dockerfile Path `./Dockerfile`, Docker Build Context `.`.
`compose.yaml` służy do pracy lokalnej.

Render obsługuje publiczne HTTPS, przekierowanie z HTTP i odnawianie certyfikatów.
W zmiennych backendu ustaw `SERVER_PORT=10000`, `SERVER_ADDRESS=0.0.0.0`,
`SERVER_FORWARD_HEADERS_STRATEGY=framework` i `ADMIN_COOKIE_SECURE=true`.
Lokalnie przy HTTP pozostaw `ADMIN_COOKIE_SECURE=false`.
Panel nadal wymaga hasła i Authenticatora; ciasteczko sesji ma `HttpOnly` i `SameSite=Strict`.
[HTTPS na Render](https://render.com/docs/tls).

`DB_URL` wskazuje wewnętrzny host Render i dokładną wartość pola **Database**,
która może różnić się od nazwy usługi. Hasła i klucze wprowadź w **Environment**;
prywatne pliki `.env` i `.env.render` pozostają poza Git.
Wstępny platformowy Health Check Path to `/login`; Actuator działa osobno na porcie `8081`.
Szczegóły konfiguracji, ograniczenia Free i dalsze sprawdzenia opisuje
[hosting testowy](docs/darmowy-hosting-testowy.md).

## Konfiguracja działania

Ustawienia wdrożenia znajdują się w `.env`; dostępne zmienne i ich domyślne wartości
opisuje `.env.example`. Istniejący `.env` można uzupełniać pojedynczymi ustawieniami.
Przy braku nowych zmiennych aplikacja zachowuje dotychczasowe wartości domyślne.

| Zmienne | Znaczenie |
|---|---|
| `ADMIN_DISPLAY_ZONE` | Strefa czasowa dat w panelu, domyślnie `Europe/Warsaw`. |
| `APP_ADMIN_REFRESH_SECONDS` | Odświeżanie danych widocznego panelu: domyślnie `15`, zakres `5–300` sekund; `0` wyłącza okresowe odświeżanie. |
| `MOBILE_STATE_PUSH_TTL` | Ważność cichej informacji o zmianie danych lub dostępu: domyślnie `5m`, maksymalnie 300 sekund i nie więcej niż `PUSH_TEST_MAX_TTL_SECONDS`. |
| `ADMIN_SESSION_TIMEOUT` | Czas bezczynności sesji administratora, domyślnie `20m`. |
| `ADMIN_MFA_ISSUER` | Nazwa konta wystawcy w nowych kodach QR Authenticatora, domyślnie `AlarmSystem`. |
| `ADMIN_MFA_ENROLLMENT_TTL`, `ADMIN_MFA_VERIFICATION_TTL` | Ważność konfiguracji MFA (`10m`) i maksymalny czas od potwierdzenia MFA (`12h`). |
| `ADMIN_ATTEMPT_WINDOW`, `ADMIN_PASSWORD_IP_LIMIT`, `ADMIN_PASSWORD_PAIR_LIMIT`, `ADMIN_PASSWORD_ACCOUNT_LIMIT`, `ADMIN_MFA_ATTEMPT_LIMIT` | Token Bucket: czas pełnego uzupełnienia `5m`; pojemności dla IP, IP + konto, konta i MFA: `20`, `10`, `30`, `5` tokenów. Jeden token wraca odpowiednio co `15s`, `30s`, `10s`, `60s`. |
| `DEVICE_JOIN_ATTEMPT_WINDOW`, `DEVICE_JOIN_MAX_ATTEMPTS` | Token Bucket dołączania na IP: pojemność `60`, pełne uzupełnienie w `1m`, czyli jeden token co sekundę. |
| `ADMIN_ATTEMPT_MAX_BUCKETS`, `DEVICE_JOIN_ATTEMPT_MAX_BUCKETS` | Maksymalna liczba śledzonych kluczy limitera, domyślnie `4096`. |
| `BACKEND_MEMORY_LIMIT`, `BACKEND_JAVA_TOOL_OPTIONS` | Limit pamięci kontenera i opcje JVM. |
| `PUSH_BINDING_TTL`, `PUSH_BINDING_RETRY_DELAY`, `PUSH_BINDING_MAX_ATTEMPTS` | Ważność dowodu odbioru (`2m`), odstęp ponowień (`5s`) i limit wysyłek (`3`). |
| `PUSH_BINDING_TOKEN_CAPACITY`, `PUSH_BINDING_TOKEN_REFILL` | Trwały Token Bucket dla adresu Pushy: pojemność `3`, jeden token wraca co `1m`. |

Każda próba zużywa jeden token, a nowe wiadro zaczyna pełne. Tokeny wracają pojedynczo,
do ustalonej pojemności; pula nie resetuje się cyklicznie do pełna. Czas uzupełniania
jest wyliczany przy żądaniu z monotonicznego zegara, bez osobnego timera. Dla okresów
niepodzielnych przez pojemność odstęp jest zaokrąglany w górę do nanosekundy.
Pojemność pozwala na początkową serię żądań; tempo uzupełniania określa dalszą częstotliwość,
więc nie jest to sztywny limit liczby żądań w każdym przesuwającym się przedziale czasu.
Logowanie sprawdza wszystkie swoje wiadra atomowo; odmowa jednego nie zużywa tokenów pozostałych.
`Retry-After` jest zaokrąglonym w górę czasem do dostępności kolejnej próby, z uwzględnieniem
wszystkich ograniczeń. Aktywne wiadra nie są usuwane przy zapełnieniu rejestru;
miejsce zwalniają dopiero po pełnym uzupełnieniu tokenów.

Stan opisanych wyżej limiterów żądań jest przechowywany w pamięci każdej instancji backendu
i znika po jej restarcie. Wiele instancji wymaga wspólnego limitera, jeżeli limit ma obowiązywać
dla całego wdrożenia. Osobne wiadro prób weryfikacji tokena Pushy jest zapisywane w bazie
i zachowuje stan po restarcie; opisuje je [instrukcja rejestracji Pushy](docs/automatyczna-rejestracja-pushy.md).
Po zmianie ustawień uruchom `docker compose up -d --wait backend`.
Parametry protokołów i kryptografii, identyfikatory ról oraz katalog tabel pozostają stałymi kodu.

## Testy

Testy wymagają JDK 25. Testy integracyjne używają profilu `test` i zmiennych
`TEST_DB_URL`, `TEST_DB_USERNAME`, `TEST_DB_PASSWORD`. Domyślny adres to
`jdbc:postgresql://localhost:5432/alarm_test`; testy nie korzystają z `DB_URL` ani `DB_PASSWORD`.
Przed migracjami sprawdzają, czy nazwa bazy zawiera osobny człon `test`,
np. `alarm_test` lub `alarm_test_review` (oddzielony `_` albo `-`).

Przykład z osobnym, tymczasowym kontenerem PostgreSQL:

```powershell
docker run --detach --rm --name alarm-tests `
  -e POSTGRES_DB=alarm_test -e POSTGRES_USER=alarm_test `
  -e POSTGRES_PASSWORD=test-only-db-password `
  -p 127.0.0.1:55432:5432 postgres:18-alpine
docker exec alarm-tests pg_isready -U alarm_test -d alarm_test
```

Po uzyskaniu komunikatu `accepting connections` uruchom:

```powershell
$env:TEST_DB_URL = 'jdbc:postgresql://localhost:55432/alarm_test'
$env:TEST_DB_USERNAME = 'alarm_test'
$env:TEST_DB_PASSWORD = 'test-only-db-password'
Push-Location backend
try { .\mvnw.cmd -B -ntp test } finally { Pop-Location }
docker stop alarm-tests
```

Zatrzymanie tego kontenera usuwa jego testową bazę. Aby uruchomić tylko testy jednostkowe
bez PostgreSQL, użyj w katalogu `backend` polecenia
`.\mvnw.cmd -B -ntp '-Dtest=*Test' test`.

## Sprawdzanie sekretów przed publikacją

Po zainstalowaniu Gitleaks 8.30.1 lub nowszego sprawdź całą historię i przygotowane zmiany:

```powershell
gitleaks git . --log-opts="--all --full-history" --redact=100
gitleaks git . --staged --redact=100
```

Konfiguracja `.gitleaks.toml` zachowuje domyślne reguły skanera. Wyjątek obejmuje
wyłącznie konkretny, deterministyczny klucz MFA we wskazanych plikach testowych;
pozostałe wartości w tych plikach nadal podlegają skanowaniu. Lokalny `.env`,
klucze podpisu i prywatne dane dostępowe pozostają poza repozytorium.
