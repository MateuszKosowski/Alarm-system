# Docelowy przepływ AlarmSystem: szkoła, telefon i alarm

Stan porównania z kodem: **19.10.2026**.

**Aktualizacja 20.10.2026:** dokument poniżej zachowuje projekt i porównanie z kodem
z 19 października. W repozytorium wdrożono już część opisanych rozszerzeń:
rzeczywisty onboarding, odzyskiwanie prób, szkolny alarm testowy, odwołanie,
odbiór natywny i potwierdzenia. Aktualny zakres, ograniczenia i instrukcję wdrożenia
opisuje [integracja z serwerem](integracja-serwer.md). Oznaczenia „DO WDROŻENIA”
w historycznym porównaniu nie są bieżącą inwentaryzacją implementacji.

**Aktualizacja 21.10.2026:** mobilka synchronizuje stan po zdarzeniach, bez stałego
odpytywania API i odbiornika natywnego. Pushy przekazuje start, odwołanie oraz
cichą informację o zmianie dostępu; Android przekazuje zdarzenia do Fluttera.
Przy usunięciu szkoły lub urządzenia transakcja zapisuje niezależne, szyfrowane
zlecenia `mobile_state_outbox`. Migracja `V3` dodaje tę kolejkę do obecnej bazy bez
resetu. Szczegóły synchronizacji i ponowień opisuje
[integracja z serwerem](integracja-serwer.md), a publiczne parametry kompilacji
[instrukcja mobilki](../mobile/README.md).

Dokument opisuje docelowe działanie produkcyjnej wersji systemu. Punktem wyjścia
jest obecny backend, baza i działający test Pushy na Androidzie. Rozszerzenia
niezbędne do właściwych alarmów są oznaczone jako **DO WDROŻENIA**.
Zapisanie tego projektu nie zmienia kodu, migracji ani uzgodnionego zakresu pierwszej wersji.

Przyjęty model użytkownika pozostaje prosty: uczeń instaluje aplikację i skanuje QR;
nauczyciel dodatkowo podaje imię i nazwisko. Konta z hasłem i 2FA służą administratorom.

## 1. Cały przebieg w jednym miejscu

1. Właściciel systemu loguje się do panelu hasłem i kodem z Authenticatora.
2. Tworzy szkołę. W bazie powstaje `schools`.
3. Administrator generuje osobne zaproszenia ucznia i nauczyciela. QR zawiera losowy
   kod, a jego powiązanie ze szkołą i rolą znajduje się w `school_join_codes`.
4. Telefon skanuje QR. Aplikacja sprawdza zaproszenie przez API i pokazuje dane szkoły.
5. Uczeń dołącza; nauczyciel uzupełnia również imię i nazwisko.
6. Backend tworzy instalację `devices`, a dla nauczyciela także `persons`.
   Wydaje telefonowi prywatny token dostępu do naszego API.
7. Użytkownik konfiguruje uprawnienia i świadomie włącza odbiór Pushy.
   SDK na telefonie otrzymuje od Pushy osobny token do doręczania wiadomości.
8. Aplikacja, uwierzytelniona swoim tokenem API, zapisuje token Pushy w backendzie.
   Powstaje powiązanie `devices → push_endpoints → push_providers`.
9. Administrator szkoły zatwierdza możliwość uruchamiania alarmów przez nauczyciela.
10. Nauczyciel wybiera alarm i naciska przycisk w aplikacji lub widgecie.
11. Backend sprawdza jego bieżące uprawnienia, zapisuje historię oraz zadania wysyłki
    do instalacji należących do tej szkoły w jednej transakcji.
12. Po zatwierdzeniu transakcji worker wysyła wiadomości do Pushy z serwerowym kluczem.
13. Pushy dostarcza dane do odbiorników na telefonach. Nasz kod Androida sprawdza je,
    aktualizuje lokalny stan i uruchamia powiadomienie, dźwięk oraz wibracje.
14. Docelowe potwierdzenia aplikacji pozwalają backendowi rozróżnić przyjęcie przez
    Pushy, odbiór w aplikacji i przekazanie powiadomienia systemowi telefonu.
15. Odwołanie jest kolejnym zdarzeniem tego samego alarmu, z nowszą wersją stanu.

**„Każdy uczeń” oznacza tutaj wszystkie prawidłowo dołączone instalacje objęte
wysyłką.** Przy anonimowych uczniach znamy instalacje, a nie imienną listę dzieci.
Jedna osoba może mieć dwa telefony, a inna nie mieć działającej instalacji.
Przyjęcie wysyłki przez Pushy nie oznacza, że każdy człowiek zobaczył lub usłyszał alarm.

## 2. Kto z kim się komunikuje

```mermaid
flowchart LR
    Admin[Administrator w przeglądarce] -->|HTTPS, sesja i 2FA| Proxy[Proxy HTTPS Render]
    App[Aplikacja Flutter] -->|HTTPS, token instalacji| Proxy
    Proxy --> Backend[Spring Boot]
    Backend <--> DB[(PostgreSQL)]
    Backend -->|Zadania po commicie| Worker[Worker outbox]
    Worker -->|HTTPS, Secret API Key| Pushy[Pushy]
    Native[Natywny odbiornik Androida] <-->|Transport SDK Pushy| Pushy
    App <-->|MethodChannel| Native
    Native --> Signal[Powiadomienie, dźwięk, wibracje]
    Native -->|Docelowo: ACK przez HTTPS| Proxy
```

- **Flutter** odpowiada za ekrany, skanowanie QR, formularze, wywołania API i prezentację stanu.
- **Kod natywny Androida** odpowiada za odbiór w tle, ustawienia systemowe i sygnalizację.
- **Backend** rozstrzyga szkołę, rolę, uprawnienia, aktualny stan alarmu i listę odbiorców.
- **PostgreSQL** przechowuje trwały stan. Zamknięcie aplikacji lub restart backendu nie usuwa kolejki.
- **Pushy** zapewnia transport wiadomości na zarejestrowane telefony.
- **Render** przyjmuje publiczne HTTPS i przekazuje ruch do kontenera backendu.
  Backend łączy się z Render Postgres przez sieć prywatną; port Actuatora nie jest publikowany.

Diagram używa infrastruktury obecnego wdrożenia testowego. Render zarządza
[certyfikatami HTTPS](https://render.com/docs/tls); wymagania przyszłego środowiska
produkcyjnego opisuje [lista produkcyjna](produkcja-i-hosting.md).

Telefon wykonuje żądania do naszego API, ale nie utrzymuje własnego połączenia
z backendem jako jedynego mechanizmu pobudzenia w tle. Odbiór Pushy działa osobno
od otwartego ekranu Fluttera. Obecnie FCM i jego fallback są w tej integracji wyłączone.

## 3. Jakie dane są w bazie

### 3.1. Tabele istniejące

| Tabela | Co oznacza | Najważniejsze dane i powiązania |
| --- | --- | --- |
| `schools` | Szkoła | UUID, nazwa, czas utworzenia. |
| `platforms` | System telefonu | `ANDROID` i `IOS`; ich ID są naszymi identyfikatorami słownika. |
| `roles` | Rola instalacji | `STUDENT` i `TEACHER`. |
| `school_join_codes` | Zaproszenie do szkoły | Losowy kod, `school_id`, `role_id`, utworzenie i wygaśnięcie. |
| `persons` | Imienny profil nauczyciela | UUID, szkoła, imię i nazwisko. Uczeń nie wymaga takiego rekordu. |
| `devices` | Instalacja aplikacji przypisana do szkoły | Szkoła, platforma, rola, opcjonalna osoba i hash prywatnego tokenu API. |
| `push_providers` | Dostawca transportu | Nasze lokalne ID i nazwa; obecnie używany jest `PUSHY`. |
| `push_endpoints` | Trasa do telefonu | Instalacja, dostawca, token Pushy, czas utworzenia i `active`. |
| `alarm_categories` | Definicja rodzaju alarmu | ID, nazwa, komunikat i `threat_level` od 0 do 3. |
| `alarm_history` | Konkretne uruchomienie alarmu | Szkoła, kategoria, kopia komunikatu, autor, początek, wygaśnięcie i odwołanie. |
| `notification_outbox` | Zadanie wysyłki do konkretnego endpointu | Zdarzenie, treść, stan próby, terminy, dzierżawa, token blokady i wynik dostawcy. |
| `system_admin_mfa` | Drugie uwierzytelnienie właściciela | Zaszyfrowany sekret TOTP, czas włączenia i ostatni wykorzystany krok. |
| `flyway_schema_history` | Historia migracji | Wersje i wyniki zmian schematu. |

`provider_id` nie pochodzi z telefonu ani od Pushy. To klucz obcy do naszego słownika.
Zewnętrznym adresem doręczenia jest `push_endpoints.token`.

`devices` reprezentuje instalację, nie fizyczny sprzęt rozpoznany po MAC lub IP.
Powiązanie wygląda tak:

```text
schools
  └── devices
        ├── roles
        ├── platforms
        ├── persons                 [dla nauczyciela]
        └── push_endpoints
              └── push_providers
```

Jedna instalacja należy w tym modelu do jednej szkoły. Baza może przechowywać jej
starsze, nieaktywne trasy Pushy. Aktywna trasa jest ograniczona do jednej na parę
instalacja–dostawca.

Kategorie alarmów nie są automatycznie wypełniane przykładowymi wpisami.
Przed uruchomieniem właściwych alarmów trzeba przygotować zarządzanie kategoriami.
**Odwołanie jest zmianą stanu alarmu, a nie znaczeniem poziomu zagrożenia `1`.**

### 3.2. Rozszerzenia potrzebne w docelowym modelu

**DO WDROŻENIA.** Poniższe nazwy opisują projekt danych; nie są obecną migracją.

| Obszar | Potrzebne rozszerzenie |
| --- | --- |
| Administratorzy szkół | Konta przypisane do szkoły, hasła, MFA i zakres uprawnień; odrębne od instalacji `TEACHER`. |
| Zatwierdzanie nauczyciela | Osobne uprawnienie do zarządzania alarmami i audyt jego nadania/odebrania. Sama rola `TEACHER` nie wystarcza w przyjętym modelu docelowym. |
| Idempotencja alarmów | Trwały rejestr poleceń, np. `alarm_requests`, unikalny według instalacji, operacji i `requestId`; także hash treści żądania i powiązanie z alarmem. |
| Kolejność zdarzeń | Wersja stanu alarmu oraz osobne logiczne ID zdarzenia rozpoczęcia i odwołania. |
| Niezmienność historii | Kopia poziomu zagrożenia i nazwy kategorii, a w razie potrzeby historycznych danych autora oraz komunikatu odwołania. Dzisiaj kopiowany jest tylko komunikat rozpoczęcia. |
| Masowa wysyłka | Powiązanie wielu wierszy outbox z jednym logicznym zdarzeniem, aby wspólny payload można było wysłać partią. |
| Potwierdzenia | Np. `notification_receipts`: instalacja, logiczne zdarzenie, źródło `PUSH`/`SYNC`, etap i czas przyjęcia przez backend; osobno uprawnieni odbiorcy dopisani podczas synchronizacji. |
| Niezawodne dołączenie | Bezpieczne rozpoznanie ponowionego join i odzyskanie wyniku po utracie odpowiedzi. |
| Reinstalacja | Kontrolowane ponowne przypisanie trasy do nowej instalacji z zachowaniem historii. |

Aktualny schemat dopuszcza `START` i `CANCEL`, ale worker oraz natywny parser
obsługują obecnie wyłącznie `TEST` / `alarm_test`. Dopisanie wiersza `START`
do tabeli nie uruchomi dziś szkolnego alarmu.

## 4. Wszystkie tokeny, sekrety i identyfikatory

| Element | Kto go tworzy | Gdzie jest przechowywany | Do czego służy |
| --- | --- | --- | --- |
| Kod z QR | Nasz backend | Obecnie jawnie w `school_join_codes.code`; po skanie chwilowo w aplikacji | Uprawnia do utworzenia instalacji dla szkoły i roli przypisanych w bazie. |
| `apiToken` instalacji | Nasz backend | Telefon: bezpieczny magazyn; baza: tylko `devices.api_token_hash` | Uwierzytelnia kolejne żądania telefonu do naszego API. |
| Token Pushy telefonu | Pushy przez SDK | Prywatne dane SDK i `push_endpoints.token` w bazie | Wskazuje trasę doręczenia do instalacji w Pushy. |
| Prywatne poświadczenia SDK Pushy | Pushy/SDK | Prywatna pamięć aplikacji zarządzana przez SDK | Uwierzytelniają transport SDK; nie są kluczem do wysyłki dla całej aplikacji. |
| `PUSHY_SECRET_API_KEY` | Panel Pushy | Wyłącznie konfiguracja backendu | Uwierzytelnia backend przy zlecaniu wysyłek do Pushy. |
| Login i hasło administratora | Konfiguracja właściciela; docelowo także system kont szkół | Obecny właściciel: `.env`; konta szkół: docelowo hashe haseł w bazie | Dostęp do panelu administracyjnego. |
| Sekret TOTP | Konfiguracja MFA w naszym panelu | Authenticator oraz zaszyfrowany rekord w bazie | Generowanie i weryfikacja kodów 2FA. Nie jest tokenem API telefonu. |
| `ADMIN_MFA_ENCRYPTION_KEY` | Konfiguracja wdrożenia | Poza bazą, w sekretach backendu | Odszyfrowanie sekretów MFA. Potrzebny także przy odtwarzaniu kopii bazy. |
| Ciasteczko sesji administratora | Spring Security | Przeglądarka i sesja serwera | Utrzymuje zalogowanie panelu; API urządzeń go nie akceptuje. |
| Token CSRF formularza | Spring Security | Formularz/przeglądarka i powiązanie z sesją | Chroni operacje panelu przed wywołaniem z obcej strony. Nie zastępuje logowania i Bearera telefonu. |
| `requestId` | Klient przed wysłaniem operacji | Klient i docelowy rejestr żądań w bazie | Rozpoznaje ponowienie tego samego polecenia. To identyfikator, nie hasło. |
| `alarmId`, `eventId`, ID outbox | Backend | Baza oraz odpowiednie komunikaty | Łączą alarm, zmianę stanu i wysyłki. Same nie dają dostępu do API. |
| `lock_token` | Worker | Wiersz outbox i pamięć wykonującego workera | Pozwala zakończyć zadanie tylko temu wykonaniu, które nadal ma jego dzierżawę. |
| APNs Auth Key `.p8` | Konto Apple, dla przyszłego iOS | Bezpieczna konfiguracja dostawcy/serwera | Pozwala Pushy współpracować z APNs. Nie trafia do aplikacji ani Git. |

### 4.1. Prywatny token API telefonu

Obecny `apiToken` to **32 losowe bajty**, zakodowane jako 43 znaki Base64URL.
To nieprzezroczysty token typu Bearer; nie używamy tu JWT ani osobnego refresh tokenu.

Telefon wysyła go w nagłówku:

```http
Authorization: Bearer PRIVATE_DEVICE_TOKEN
```

Backend oblicza SHA-256, wyszukuje hash i odczytuje bieżącą instalację, szkołę oraz
rolę. Nie ufa roli zapisanej w JSON-ie klienta ani w jego lokalnym ekranie.
Wysoka losowość odróżnia ten sekret od hasła wybieranego przez człowieka.

Token daje dostęp osobie, która go posiada. HTTPS, bezpieczny magazyn telefonu,
redakcja logów i możliwość unieważnienia są częścią tego modelu.
Obecnie token nie ma terminu ważności ani API rotacji; `api_token_hash = NULL`
odbiera dostęp. Politykę rotacji trzeba wdrożyć razem z bezpiecznym odzyskiwaniem
po utracie odpowiedzi, a nie przez dopisanie automatycznego wygaśnięcia bez ścieżki odnowienia.

### 4.2. Dlaczego token Pushy jest czymś innym

Token Pushy jest adresem doręczenia. Nie uprawnia do uruchamiania alarmów w naszym
API, nie potwierdza tożsamości nauczyciela i nie jest adresem MAC ani stałym IP.
Pushy nie podejmuje decyzji o szkole i roli.

Nasz backend musi znać token w postaci umożliwiającej wysyłkę; sam hash tu nie wystarczy.
Dostęp do bazy i kopii zapasowych podlega ochronie, a panel ukrywa te wartości.
Samo posiadanie tokenu routingu nie jest kryptograficznym dowodem własności telefonu.

### 4.3. Klucz Pushy nie trafia na telefon

Telefon korzysta z SDK i własnych poświadczeń transportu. Wysyłkę przez HTTP API
zleca backend, używając `PUSHY_SECRET_API_KEY`. Oficjalne API wymaga tego sekretu
w parametrze `api_key`, więc pełny adres żądania musi być redagowany także w APM,
logach proxy i diagnostyce HTTP. [Pushy Send Notifications API](https://pushy.me/docs/api/send-notifications).

## 5. Utworzenie szkoły i zaproszenia

### 5.1. Panel właściciela i przyszły panel szkoły

Właściciel loguje się hasłem i potwierdza TOTP. Sesja panelu korzysta z ciasteczka
HttpOnly i SameSite; na publicznym serwerze także Secure. Formularze mają ochronę CSRF.
To odrębna ścieżka uwierzytelniania od tokenów aplikacji mobilnej.

Po utworzeniu szkoły backend zapisuje jej UUID, nazwę i czas utworzenia.
Sama szkoła nie ma jeszcze telefonów ani tras Pushy.

**DO WDROŻENIA:** konto administratora szkoły działa tylko w swojej szkole.
Właściciel systemu przypisuje mu szkołę. Każdy odczyt i zapis sprawdza ten zakres
po stronie serwera, także przy ręcznej zmianie ID w URL.

### 5.2. Wygenerowanie QR

Administrator wybiera szkołę i rolę, a backend:

1. Sprawdza uprawnienie administratora do wskazanej szkoły.
2. Generuje 32 losowe bajty i kod Base64URL.
3. Zapisuje `school_id`, `role_id`, kod, utworzenie i wygaśnięcie.
4. Renderuje kod jako QR.

Obecnie QR zawiera **sam kod**, nie URL backendu, ID szkoły, nazwisko ani rolę.
Po zeskanowaniu aplikacja nie może odczytać roli z samej losowej wartości.
Adres API pochodzi z konfiguracji aplikacji.

Zaproszenie jest wielokrotnego użytku: QR ucznia może posłużyć wielu uczniom.
Nowe kody mają domyślnie ważność `JOIN_CODE_TTL=24h`.
Wygaśnięcie kodu blokuje nowe dołączenia, ale nie odbiera dostępu osobom już dołączonym.
Kod nauczyciela pozostaje pod kontrolą szkoły.

## 6. Rejestracja nowej instalacji telefonu

### 6.1. Konfiguracja adresu i podgląd zaproszenia

**DO WDROŻENIA W MOBILCE:** jeden konfigurowany adres API dla danego środowiska.
Przykładowy adres produkcyjny w tym dokumencie to `https://alarm.example.com`.
To przykład, nie wybrana domena wdrożenia.

Adres nie jest zaszywany osobno w ekranach. Produkcyjne wydanie używa HTTPS;
lokalne ustawienia debug pozostają osobne. QR nie może przekierować aplikacji
na dowolny serwer i spowodować wysłania mu prywatnego tokenu.

**DO WDROŻENIA:** anonimowy, limitowany podgląd zaproszenia, np.
`POST /api/join-invitations/preview` z kodem w body. Backend zwraca nazwę szkoły,
rolę i wymagane pola. To propozycja nowego kontraktu, nie istniejący endpoint.

Podgląd nie rezerwuje roli i nie zastępuje walidacji join. Kod może wygasnąć
pomiędzy wyświetleniem formularza a wysłaniem żądania.

### 6.2. Formularz i właściwe dołączenie

Istniejący endpoint dla ucznia:

```http
POST /api/devices/join
Content-Type: application/json
```

```json
{
  "code": "INVITE_CODE_FROM_QR",
  "platform": "ANDROID"
}
```

Dla zaproszenia nauczyciela dochodzą `firstName` i `lastName`.
Checkbox potwierdzenia poprawności danych pozostaje stanem UI; nie wysyłamy
`dataConfirmed` i nie dodajemy takiego pola do bazy.

Backend sprawdza kod i termin, wyznacza szkołę oraz rolę z bazy i waliduje dane.
Imię i nazwisko są normalizowane do NFC, mają limit długości i dozwolony format.
Walidacja nazwiska potwierdza format, nie tożsamość człowieka.
Aktualne założenie to rejestracja nauczyciela w obecności administratora.

W jednej transakcji:

1. Dla nauczyciela powstaje `persons` przypisane do szkoły z zaproszenia.
2. Powstaje `devices` z właściwą szkołą, platformą, rolą i opcjonalnym `person_id`.
3. Backend tworzy prywatny `apiToken` i zapisuje jego hash.
4. Commit zatwierdza całość; błąd wycofuje oba rekordy.

`201 Created` zwraca dane instalacji i prywatny token. Przykłady oraz dokładną
walidację opisuje [obecny kontrakt API urządzeń](api-urzadzen.md).

Aplikacja od razu zapisuje token w magazynie chronionym mechanizmami systemu
telefonu. Zwykłe preferencje lub plik konfiguracyjny nie są miejscem na ten sekret.
Przy następnym uruchomieniu używa `GET /api/devices/me` i odtwarza **Twoją szkołę**.

### 6.3. Co jeśli zniknie odpowiedź `201`

Obecny join nie jest idempotentny. Automatyczne powtórzenie może utworzyć następną
instalację i następny profil nauczyciela, mimo że poprzedni zapis się udał.

**DO WDROŻENIA:** klient zapisuje identyfikator próby przed wysłaniem join.
Ponowienie tej samej próby musi odzyskać ten sam wynik. Sam publiczny UUID nie
może wystarczyć do odzyskania cudzego `apiToken`.

Bezpieczny wariant tego rozszerzenia wymaga dodatkowego, losowego sekretu odzyskania
znanego aplikacji i krótkotrwałej, szyfrowanej kopii odpowiedzi po stronie backendu.
Backend przechowuje hash sekretu odzyskania, weryfikuje zgodność próby i treści,
a cache odpowiedzi usuwa po potwierdzeniu zapisu tokenu lub upływie terminu.
Sekret odzyskania oraz klucz szyfrowania takiego cache byłyby dodatkowymi sekretami
nowego protokołu; nie istnieją w dzisiejszym API.
Po wygaśnięciu możliwości odzyskania potrzebna jest jawna procedura ponownego
dołączenia i posprzątania niedokończonej instalacji.

### 6.4. Uprawnienia i rejestracja Pushy

Po dołączeniu aplikacja pokazuje jeden widok konfiguracji:

- powiadomienia aplikacji;
- dostęp do ustawień „Nie przeszkadzać” i osobny wyjątek dla kanału alarmów;
- dźwięk, wibracje i rzeczywistą głośność alarmów;
- odbiór w tle i ustawienia baterii;
- lokalny oraz zdalny test.

Stan konfiguracji jest odczytywany automatycznie po wejściu do widoku i powrocie
z ustawień systemowych. Nie zapisujemy `setup_completed_at` jako substytutu tego odczytu.
Zielony stan ustawień i udany test lokalny nie dowodzą odebrania wiadomości przez internet.

Po świadomym włączeniu odbioru kod natywny wywołuje SDK Pushy. SDK uzyskuje token
telefonu i obsługuje własny transport. Flutter dostaje wynik przez `MethodChannel`.
Nasz serwerowy Secret API Key nie uczestniczy w tej operacji na telefonie.

Następnie mobilka zapisuje lokalnie identyfikator próby i rozpoczyna weryfikację:

```http
PUT /api/devices/me/push-endpoint
Authorization: Bearer PRIVATE_DEVICE_TOKEN
Content-Type: application/json
```

```json
{
  "token": "PUSHY_DEVICE_TOKEN",
  "requestId": "UUID_ZAPISANEJ_PROBY"
}
```

Backend nie aktywuje nowej trasy od razu. Wysyła cichą wiadomość techniczną z
jednorazowym sekretem. Odbiornik akceptuje ją tylko dla bieżącej lokalnej próby i
instalacji. Aplikacja potwierdza `{requestId,nonce}` na
`POST /api/devices/me/push-endpoint/confirm` z własnym Bearerem. Sekret nie trafia
w odpowiedzi inicjującej HTTP. Wiadomość nie jest alarmem i nie uruchamia sygnalizacji.

Dopiero poprawny dowód tworzy aktywny endpoint. Przy reinstalacji unieważnia też
zastąpioną instalację; zachowuje jej historię i dotychczasowych właścicieli wysyłek.
Szkoła i rola wynikają wyłącznie z nowego QR. Ponowne zgłoszenie już aktywnej trasy
przez tę samą instalację nie wymaga kolejnego dowodu. Procedurę, błędy, ponowienia
i parametry `.env` opisuje [automatyczna rejestracja Pushy](automatyczna-rejestracja-pushy.md).

### 6.5. Test i powrót do aplikacji

`POST /api/devices/me/push-tests` tworzy test wyłącznie na własny telefon.
Używa osobnego `requestId`; ponowienie tego samego identyfikatora zwraca to samo zadanie.
Backend generuje czasy testu i stały komunikat, zapisuje outbox, a po commicie budzi worker.

Obecnie taka ścieżka działa przez Postmana i została potwierdzona na telefonie.
Automatyczne wykonanie jej przez mobilkę pozostaje do podłączenia.
To samo dotyczy docelowej synchronizacji aktywnych alarmów po dołączeniu i po wznowieniu aplikacji.

```mermaid
sequenceDiagram
    actor User as Uczeń lub nauczyciel
    participant App as Aplikacja
    participant API as Backend
    participant DB as PostgreSQL
    participant SDK as SDK Pushy w telefonie
    participant Pushy
    User->>App: Skan QR
    App->>API: Podgląd zaproszenia (projekt)
    API->>DB: Kod, szkoła, rola, ważność
    API-->>App: Dane szkoły i wymagane pola
    App->>API: Join z kodem i danymi
    API->>DB: Transakcja: osoba, instalacja, hash tokenu
    DB-->>API: Commit
    API-->>App: Dane instalacji i apiToken
    App->>App: Bezpieczny zapis apiToken
    User->>App: Zgody i włączenie odbioru
    App->>SDK: Rejestracja Pushy
    SDK->>Pushy: Rejestracja transportu
    Pushy-->>SDK: Token telefonu
    SDK-->>App: Token routingu
    App->>API: PUT tokenu Pushy z Bearerem instalacji
    API->>DB: Powiązanie endpointu z instalacją
    API-->>App: Trasa zapisana
```

## 7. Kiedy nauczyciel może uruchomić alarm

**DO WDROŻENIA:** oddzielamy przynależność do roli `TEACHER` od uprawnienia
do uruchamiania i odwoływania alarmów. Administrator szkoły zatwierdza konkretną
instalację i jej powiązanie z nauczycielem. Zapisujemy, kto i kiedy nadał lub odebrał uprawnienie.

Obecne imię i nazwisko są deklaracją użytkownika. Dwa identyczne nazwiska nie
oznaczają automatycznie tej samej osoby. Obecny join tworzy nowy profil przy każdym
dołączeniu; uporządkowane powiązanie kolejnego telefonu tej samej osoby wymaga
kontrolowanej operacji administracyjnej.

Przy każdym poleceniu alarmowym backend sprawdza ponownie:

1. Czy Bearer wskazuje aktywną instalację.
2. Czy instalacja ma rolę `TEACHER` i wymagane dane osoby.
3. Czy ma aktualne uprawnienie do alarmów.
4. Do której szkoły należy teraz.
5. Czy kategoria lub wskazany alarm należą do dopuszczonego zakresu operacji.

Ukrycie przycisku przed uczniem jest tylko zachowaniem UI. Student wysyłający
ręczne żądanie musi dostać odmowę również na serwerze.
ID autora zapisujemy z uwierzytelnionej instalacji, nie z body żądania.

Historia pozwoli ustalić, jaka instalacja i jakie przypisane nazwisko uruchomiły alarm.
Nie jest to niezależny dowód, kto fizycznie trzymał odblokowany telefon.
IP nie jest taką tożsamością, a MAC nie służy w tym systemie do identyfikacji użytkownika.

## 8. Nauczyciel naciska alarm: docelowa obsługa backendu

### 8.1. Żądanie z aplikacji lub widgetu

**DO WDROŻENIA.** Proponowany kontrakt:

```http
POST /api/alarms
Authorization: Bearer PRIVATE_TEACHER_DEVICE_TOKEN
Content-Type: application/json
```

```json
{
  "requestId": "11111111-1111-4111-8111-111111111111",
  "categoryId": 3
}
```

Wartości są przykładowe. Kategoria musi rzeczywiście istnieć.
Backend bierze z niej komunikat i poziom; telefon nie wybiera listy odbiorców,
autora ani `schoolId`. Widget korzysta z tej samej autoryzacji i reguł co aplikacja.

Klient generuje `requestId` raz na świadomą operację. Po timeoutach i ponownych
próbach używa tego samego ID. Inne body pod tym samym ID daje konflikt.
Nowe ID przy każdym ponowieniu tworzyłoby różne polecenia.

Przycisk w UI nie wyświetla sukcesu wyłącznie dlatego, że został naciśnięty.
Pokazuje stan żądania i rozróżnia zapis alarmu, zlecenie wysyłki oraz potwierdzenia.

### 8.2. Jedna transakcja: alarm i odbiorcy

Po kontroli uprawnień backend wykonuje jedną transakcję:

1. Rozpoznaje ewentualne ponowienie polecenia.
2. Odczytuje kategorię i kopiuje treść oraz docelowe dane historyczne.
3. Tworzy `alarm_history`: szkoła, kategoria, komunikat, autor, początek i ważność.
4. Ustala logiczne ID zdarzenia rozpoczęcia oraz wersję stanu `1`.
5. Wybiera instalacje należące do tej samej szkoły, z ważnym dostępem i aktywnymi trasami.
6. Tworzy osobny wiersz outbox dla każdego wybranego endpointu.
7. Zapisuje wynik polecenia do rejestru idempotencji.
8. Zatwierdza całość.

W przyjętym modelu odbiorcami są uczniowie i nauczyciele tej szkoły. Każdy endpoint
jest liczony osobno; nie utożsamiamy liczby tras z liczbą osób.
Wyłączone zgody telefonu nie są powodem do cichego pominięcia znanej aktywnej trasy;
stan doręczenia pokaże, czego faktycznie udało się dokonać.

Nie powstaje alarm bez zadań wskutek błędu zapisu połowy odbiorców.
Rollback wycofuje historię, rejestr polecenia i outbox; zdarzenie uruchamiające wysyłkę nie jest wtedy wykonywane.

Jeśli szkoła faktycznie ma zero aktywnych tras, odpowiedź musi to jawnie pokazać.
Można zapisać alarm i zwrócić wynik z `queuedRecipients: 0` oraz ostrzeżeniem UI,
ale nie wolno komunikować „wszyscy zostali powiadomieni”.

Lista outbox jest zapisem odbiorców wybranych w chwili tworzenia zdarzenia.
Nowe dołączenia i opuszczenia w trakcie alarmu wymagają zasad opisanych w sekcji 12.

### 8.3. Wynik dla nauczyciela

Proponowana odpowiedź `202` zawiera `alarmId`, wersję stanu, ważność i liczbę
zakolejkowanych odbiorców. Ten sam wynik wraca przy ponowieniu rozpoznanego polecenia.

`202` oznacza przyjęcie operacji do dalszej obsługi. Nauczyciel może od razu zobaczyć
alarm zapisany na serwerze, podczas gdy wysyłki do telefonów dopiero trwają.
Utrata odpowiedzi nie oznacza automatycznie, że transakcja się nie wykonała.

## 9. Z kolejki do Pushy

### 9.1. Uruchomienie po zatwierdzeniu zapisu

Wykorzystujemy istniejący mechanizm: zdarzenie po commicie budzi dispatcher,
który planuje pracę na osobnym wątku. Żądanie nauczyciela nie wykonuje pętli HTTP
do wszystkich telefonów przed zwróceniem odpowiedzi.

Worker pobiera zadanie pod blokadą `SKIP LOCKED`, zwiększa licznik prób i zapisuje
`PROCESSING`, termin dzierżawy oraz `lock_token`. Zatwierdza tę krótką operację w bazie.
Połączenie HTTP z Pushy odbywa się poza transakcją blokującą rekordy.

Przed wysyłką ponownie sprawdza aktualność trasy i dostępu instalacji.
Docelowa obsługa `START/CANCEL` musi sprawdzić również szkołę odbiorcy, stan alarmu
i jego wersję. Stara wiadomość rozpoczęcia nie powinna być nadawana jako aktualna
po odwołaniu alarmu.

### 9.2. Osobny alarm, zdarzenie i zadanie wysyłki

Docelowo rozróżniamy trzy identyfikatory:

| Identyfikator | Przykładowe znaczenie |
| --- | --- |
| `alarmId` | Jeden alarm w szkole, wspólny dla rozpoczęcia i odwołania. |
| `eventId` | Jedna logiczna zmiana, np. rozpoczęcie w wersji 1. Ten sam ID u wszystkich odbiorców tej zmiany. |
| `outbox.id` | Jedno zadanie wysyłki tego zdarzenia do jednego endpointu. |

**Różnica względem dzisiejszego testu:** obecnie test na jeden telefon używa
`outbox.id` jako `event_id`. Dla masowych alarmów potrzebne są osobne logiczne ID
zdarzenia, np. zapisane jako `start_event_id` i `cancel_event_id` w historii
oraz powiązane z odbiorcami w outbox. To proponowane rozszerzenie schematu.

Ponowienie zachowuje event ID, wersję, treść i pierwotne terminy.
Nowa próba HTTP nie tworzy nowego alarmu ani nowej logicznej zmiany.

### 9.3. Wysłanie do całej szkoły

Obecny adapter testowy wysyła na jeden token i oczekuje przyjęcia dla jednego odbiorcy.
Dla setek lub tysięcy instalacji trzeba wdrożyć wysyłkę partiami albo ograniczoną
współbieżność. Sekwencyjne żądanie na każdy telefon mogłoby przekroczyć czas ważności.

W tym projekcie grupujemy zgodne zdarzenia w konfigurowane partie, zachowując
osobny wynik dla każdego endpointu. Wspólny `eventId` i payload pozwalają przekazać
listę tokenów w jednej wysyłce. Limity wielkości partii, współbieżności i czasu
muszą być mierzone i konfigurowane; bieżący `PUSH_OUTBOX_BATCH_SIZE` oznacza liczbę
zadań obsługiwanych w przebiegu testowego workera, nie gotowy rozmiar partii API Pushy.

Oficjalne API Pushy przyjmuje pojedynczy token lub listę w `to`, dane w `data`
oraz `time_to_live`. Wynik `info.devices` nie potwierdza doręczenia; błędne tokeny
z `info.failed` trzeba rozliczyć osobno. [Pushy Send Notifications API](https://pushy.me/docs/api/send-notifications).

Wyboru odbiorców dokonuje nasz backend na podstawie bazy. W tym modelu nie używamy
znanej nazwy topicu szkoły jako dowodu członkostwa. SDK pozwala na subskrypcje
topiców, więc sama ich nazwa nie zastępuje autoryzacji szkoły.
[Pushy Android SDK Reference](https://pushy.me/docs/sdk/android).

### 9.4. Wiadomość alarmowa

**DO WDROŻENIA.** Przykładowy docelowy payload `data`:

```json
{
  "type": "alarm_start",
  "event_id": "22222222-2222-4222-8222-222222222222",
  "alarm_id": "33333333-3333-4333-8333-333333333333",
  "school_id": "44444444-4444-4444-8444-444444444444",
  "revision": 1,
  "issued_at": 1800000000,
  "expires_at": 1800000120,
  "alarm_expires_at": 1800000900,
  "threat_level": 3,
  "message": "Uwaga zagrożenie — ukryj się"
}
```

To dane ilustracyjne, a nie wiadomość do wysłania. Czasy są całkowitymi sekundami
Unix w UTC. Rozdzielamy:

- `expires_at`: do kiedy wolno doręczyć i obsłużyć ten komunikat jako świeże zdarzenie;
- `alarm_expires_at`: do kiedy sam alarm pozostaje aktywny, o ile nie zostanie odwołany.

Terminy mogą być różne. Ważności prawdziwego alarmu nie bierzemy automatycznie
z obecnego testu 120 s. Backend wysyła do dostawcy pozostały TTL wiadomości,
a nie nowy pełny okres przy każdej próbie.

Payload jest samowystarczalny do pokazania ważnego alarmu. Obowiązkowe dodatkowe
pobranie treści z API przed uruchomieniem sygnału tworzyłoby kolejną zależność sieciową.
Późniejsza synchronizacja z API służy uzgodnieniu aktualnego stanu.

### 9.5. Wynik próby i ponowienia

Po poprawnym przyjęciu przez dostawcę backend zapisuje `ACCEPTED`, czas i ID Pushy.
Aktualizacja wymaga wciąż aktualnej dzierżawy i zgodnego `lock_token`.
Worker, który utracił blokadę, nie może nadpisać wyniku nowego wykonania.

Przy chwilowym błędzie zapisuje `next_attempt_at` i wraca do `PENDING`.
Dispatcher ustawia jednorazowy timer na najbliższy termin działania, uwzględniając
także wygaśnięcie i koniec dzierżawy. Pusta kolejka nie ma cyklicznego przeglądu.

```mermaid
stateDiagram-v2
    [*] --> PENDING: Commit zapisu
    PENDING --> PROCESSING: Pobranie i dzierżawa
    PROCESSING --> ACCEPTED: Przyjęcie przez Pushy
    PROCESSING --> PENDING: Chwilowy błąd, zapis terminu
    PROCESSING --> FAILED: Błąd trwały lub limit prób
    PROCESSING --> PENDING: Odzyskanie wygasłej dzierżawy
    PENDING --> EXPIRED: Koniec ważności
    PROCESSING --> EXPIRED: Koniec ważności
    PENDING --> SKIPPED: Wyłączona lub nieaktualna trasa
    PROCESSING --> SKIPPED: Ponowna kontrola przed wysyłką
```

Transport jest obsługiwany z możliwością powtórzeń. Gdy Pushy przyjęło wiadomość,
ale backend nie dostał odpowiedzi, nie potrafimy pewnie odróżnić tego od braku przyjęcia.
Ponowienie z tym samym event ID ogranicza skutki dzięki deduplikacji na telefonie.
Nie nazywamy tego gwarancją dokładnie jednego doręczenia.

## 10. Co dzieje się na telefonie ucznia

### 10.1. Odbiór w tle

Pushy dostarcza wiadomość do SDK. Nasz natywny odbiornik otrzymuje dane i nie musi
otwierać Fluttera ani Activity. Usługa działająca w tle oraz ustawienia baterii
pomagają utrzymać odbiór; nie omijają wszystkich ograniczeń systemu i producenta.
[Pushy: Doze i oszczędzanie energii](https://support.pushy.me/hc/en-us/articles/360043423332-How-can-I-send-notifications-to-Android-devices-in-Doze-power-saving-mode).

Obecnie nasz odbiornik przyjmuje wyłącznie `alarm_test`. Docelowe `alarm_start`
i `alarm_cancel`, wersje, szkoła i synchronizacja wymagają osobnej implementacji.

### 10.2. Walidacja zdarzenia

Docelowo kod natywny sprawdza przed sygnalizacją:

1. Obsługiwany typ, rozmiar i typy pól.
2. Format identyfikatorów i zgodność `school_id` z potwierdzoną lokalną przynależnością.
3. Całkowite czasy, dopuszczalny TTL i tolerancję różnicy zegarów.
4. Czy komunikat nie wygasł; dla rozpoczęcia także czy sam alarm nadal ma ważność.
5. Czy zdarzenie lub jego wersja nie zostały już obsłużone.
6. Czy nie ma nowszego lokalnego stanu tego samego alarmu.
7. Czy użytkownik nadal należy do szkoły i nie wyłączył odbioru.

Nieznany typ lub błędna wiadomość nie stają się alarmem. Diagnostyka zapisuje
bezpieczny kod przyczyny, bez sekretów i surowych danych. Identyfikator szkoły
jest kontrolą spójności; sam nie stanowi podpisu ani poświadczenia.

Minimalny opisany wariant ufa prawidłowemu transportowi Pushy, jego zabezpieczeniom
i serwerowemu kluczowi wysyłki. Dodatkowy podpis treści kluczem backendu wymaga
osobnego projektu zarządzania kluczami; obecna aplikacja go nie sprawdza.

### 10.3. Stan lokalny i sygnalizacja

Natywny odbiornik zapisuje stan alarmu i deduplikacji w trwałej pamięci.
Powiadomienie ma stabilne powiązanie z alarmem; aktualizacja widoku nie tworzy
za każdym razem nowego sygnału.

Następnie nasz `AlarmNotificationService` przekazuje powiadomienie Androidowi
i uruchamia dopuszczony dźwięk oraz wibracje. Treść pochodzi z backendu, a wybór
sposobu obsługi wynika z obsługiwanego typu i lokalnej konfiguracji, nie ze
zdalnego polecenia wykonania dowolnej funkcji telefonu.

Ostateczne zachowanie zależy od zgód, kanału, głośności i wyjątków „Nie przeszkadzać”.
Użytkownik może zmienić ustawienia kanału w systemie.
[Android: kanały powiadomień](https://developer.android.com/develop/ui/compose/notifications/channels).

Zamknięcie widoku i zablokowanie ekranu to inne stany niż **Wymuś zatrzymanie**.
Nie obiecujemy odbioru w wymuszonym stanie zatrzymania bez działania użytkownika.
[Android: stopped state](https://developer.android.com/about/versions/15/behavior-changes-all#stopped-state).

Obecny test zapisuje ID przed sygnalizacją. Chroni to przed powtórzeniem po restarcie,
ale crash pomiędzy zapisem a przekazaniem powiadomienia może przerwać wykonanie.
Docelowo rozróżniamy lokalne etapy odebrania i przekazania do systemu, aby świadomie
obsługiwać odzyskiwanie. Nadal nie jest to dowód dokładnie jednego dźwięku w każdych warunkach.

## 11. Jak wiemy, że powiadomienie dotarło

| Stan lub potwierdzenie | Co rzeczywiście wiemy |
| --- | --- |
| Żądanie nauczyciela `202` | Backend zapisał polecenie i wynikające z niego zadania. |
| Outbox `ACCEPTED` | Dostawca przyjął wysyłkę dla danej trasy. |
| Raport transportu Pushy | Dostawca ma informację o swoim etapie doręczenia, w granicach wspieranej platformy. |
| Aplikacyjne `RECEIVED` — projekt | Odbiornik aplikacji zgłosił przyjęcie prawidłowego zdarzenia. |
| Aplikacyjne `POSTED` — projekt | Kod aplikacji zgłosił przekazanie powiadomienia systemowi. |
| `USER_ACK` — opcjonalne rozszerzenie | Użytkownik świadomie nacisnął przycisk potwierdzenia. |

Nawet `POSTED` nie dowodzi, że telefon był słyszalny ani że uczeń przeczytał treść.
System raportuje zdarzenia techniczne. Potwierdzenie użytkownika też jest deklaracją,
nie pomiarem fizycznego bezpieczeństwa człowieka.

Pushy ma API statusu wysyłki dla części platform, ale jego raport nie zastępuje
naszych etapów aplikacyjnych ani potwierdzenia przez człowieka.
[Pushy Notification Status API](https://pushy.me/docs/api/notification-status).

**DO WDROŻENIA:** endpoint aplikacyjnych potwierdzeń, np.
`POST /api/devices/me/notification-receipts`, uwierzytelniony tokenem instalacji.

Przykładowe body projektu:

```json
{
  "eventId": "22222222-2222-4222-8222-222222222222",
  "source": "PUSH",
  "stage": "POSTED"
}
```

Backend ustala autora potwierdzenia z Bearera. Dla `PUSH` sprawdza, czy zdarzenie
było adresowane do tej instalacji. Dla `SYNC` wymaga zapisanego powiązania powstałego
przy autoryzowanej synchronizacji opisanej w sekcji 12.4. Samo podanie znanego
`eventId` nie uprawnia do dopisania potwierdzenia.
Powtórzenie kombinacji instalacja–zdarzenie–źródło–etap jest idempotentne.
Czas przyjęcia przez backend jest wiarygodniejszym punktem audytu niż dowolny czas z telefonu.

Potwierdzenie może wrócić **przed odpowiedzią HTTP Pushy do workera**.
Nie uzależniamy więc jego zapisu od wcześniejszego `ACCEPTED` w outbox.
Potwierdzenia przechowujemy osobno; późniejszy wynik próby nie może ich wymazać.

Gdy API jest niedostępne, telefon lokalnie kolejkuje ACK i ponawia z tym samym event ID.
Nie opóźnia z tego powodu sygnalizacji. Brak ACK może oznaczać brak odbioru,
ale również problem z drogą powrotną do API; w panelu to stan niepotwierdzony.

## 12. Odwołanie, ważność i synchronizacja

### 12.1. Odwołanie konkretnego alarmu

**DO WDROŻENIA.** Proponowany endpoint:

```http
POST /api/alarms/{alarmId}/cancel
Authorization: Bearer PRIVATE_TEACHER_DEVICE_TOKEN
```

Body zawiera `requestId`. Backend ponownie sprawdza rolę, uprawnienie i szkołę
oraz blokuje rekord alarmu na czas zmiany.

W jednej transakcji zapisuje `cancelled_at`, autora odwołania, nową wersję `2`,
logiczne ID odwołania, wynik polecenia i outbox `CANCEL`.
Oczekujące rozpoczęcia tego alarmu, których nie należy już wysyłać, przechodzą do `SKIPPED`.
Powtórzenie nie tworzy drugiego odwołania; aktualny stan pozostaje dostępny przez API.

Odbiorcy odwołania obejmują nadal uprawnione instalacje z wysyłki rozpoczęcia
oraz bieżących członków szkoły. Nie wysyłamy informacji osobie, która już z niej odeszła.
Kontrola przynależności jest wykonywana także przed rzeczywistym nadaniem.

Payload odwołania ma ten sam `alarm_id`, nowe `event_id`, `revision: 2`, typ
`alarm_cancel` i własną ważność komunikatu. Oryginalny termin alarmu nie jest przedłużany.
Odwołanie zarejestrowane po terminie rozpoczęcia nadal może stanowić oficjalne zamknięcie;
jego ważność transportowa nie może przez pomyłkę kończyć się w przeszłości.

### 12.2. Odwołanie dociera przed rozpoczęciem

Możliwe są opóźnienia i zmiana kolejności. Telefon, który najpierw otrzymał
`CANCEL` w wersji `2`, trwale zapisuje ten stan nawet wtedy, gdy nie znał rozpoczęcia.
Późniejsze `START` w wersji `1` nie może ponownie uruchomić alarmu.

Porównujemy wersje w obrębie `alarmId`, nie same godziny odebrania ani UUID.
UUID nie jest numerem kolejności. Synchronizacja HTTP podlega tym samym regułom:
spóźniona odpowiedź API nie nadpisuje nowszego odwołania już odebranego przez push.

Jeżeli szkoła ma kilka aktywnych alarmów, odwołanie jednego nie usuwa pozostałych.
Widget i ekran pokazują aktualną listę oraz najwyższy aktywny poziom zagrożenia.

### 12.3. Wygaśnięcie

Stan alarmu wynika z danych i czasu serwera:

```text
cancelled_at istnieje                       → odwołany
cancelled_at nie istnieje, expires_at > teraz → aktywny
cancelled_at nie istnieje, expires_at <= teraz → wygasły
```

Wygaśnięcie nie jest tym samym co oficjalne odwołanie. Telefon nie może opisywać
braku aktualnego alarmu jako zapewnienia, że sytuacja w szkole jest bezpieczna.
Termin może być lokalnie wyświetlony i odliczany, a API pozostaje źródłem aktualnego stanu.

### 12.4. Nowy członek i powrót po braku internetu

**DO WDROŻENIA:** odczyt aktualnych alarmów szkoły, np. `GET /api/alarms/active`.
Szkoła wynika z Bearera; klient nie dostaje historii cudzej szkoły przez zmianę parametru.

Aplikacja synchronizuje się po dołączeniu, uruchomieniu, odzyskaniu sieci i w innych
uzgodnionych momentach. Nowa instalacja może znaleźć alarm rozpoczęty przed jej dołączeniem,
którego nie obejmował pierwotny snapshot odbiorców.

Autoryzowana synchronizacja zapisuje trwałe powiązanie instalacja–zdarzenie
niezależnie od pierwotnego outbox. Umożliwia to późniejsze ACK ze źródłem `SYNC`
także nowemu członkowi. Nie dopisujemy fikcyjnej wysyłki Pushy i nie przedstawiamy
odczytu HTTP jako potwierdzenia doręczenia push. To dodatkowy element docelowego schematu.

Pierwszy odbiór aktualnego, nadal aktywnego alarmu w takiej instalacji
powinien być obsłużony jako bieżący alarm, z deduplikacją lokalną. Nie odświeżamy
terminu starej wiadomości Pushy. Zwykłe przeglądanie historii i odświeżanie znanego
stanu nie uruchamia za każdym razem syreny.

Synchronizacja musi przekazywać również nowsze stany zamkniętych alarmów, a nie
wyłącznie listę aktywnych. Odpowiedź może zawierać osobno aktywne alarmy oraz
odwołane lub wygasłe rekordy potrzebne do uzgodnienia lokalnego stanu.
Informacje o odwołaniu przechowujemy co najmniej tak długo, jak starszy komunikat
może jeszcze zostać uznany za ważny, z uwzględnieniem maksymalnego TTL i tolerancji zegara.
Dzięki temu zgubione `CANCEL` nie pozwala późniejszemu `START` odtworzyć alarmu
po synchronizacji. Każdy rekord nadal podlega porównaniu wersji; samo pominięcie
ID na liście aktywnych nie jest wystarczającym komunikatem odwołania.

## 13. Przepływ alarmu na diagramie

Poniższy diagram przedstawia **docelową obsługę prawdziwych alarmów**.

```mermaid
sequenceDiagram
    actor Teacher as Nauczyciel
    participant App as Aplikacja nauczyciela
    participant API as Backend
    participant DB as PostgreSQL
    participant Worker as Worker
    participant Pushy
    participant Phone as Telefon ucznia
    Teacher->>App: Uruchomienie wybranej kategorii
    App->>API: POST alarmu, Bearer, requestId
    API->>DB: Sprawdzenie aktualnej szkoły i uprawnień
    API->>DB: Jedna transakcja: historia, polecenie, outbox
    DB-->>API: Commit
    API-->>App: 202, alarmId i liczba odbiorców
    API->>Worker: Sygnał po commicie
    Worker->>DB: Pobranie zadań i dzierżawa
    Worker->>Pushy: Wysyłka z Secret API Key
    Pushy-->>Worker: Przyjęcie lub błąd
    Worker->>DB: Wynik dla każdego endpointu
    Pushy->>Phone: Dostarczenie danych przez SDK
    Phone->>Phone: Walidacja, wersja, zapis stanu
    Phone->>Phone: Powiadomienie, dźwięk i wibracje
    Phone->>API: ACK z tokenem własnej instalacji
    API->>DB: Odrębne potwierdzenie odbioru lub POSTED
    Note over Worker,Phone: Kolejność odpowiedzi Pushy i ACK może być inna
```

## 14. Błędy i reakcja systemu

Poniższa tabela łączy istniejące zachowania z docelowymi regułami.
Kody dla nowych endpointów są projektem; ich ostateczny kontrakt wymaga implementacji.

| Sytuacja | Reakcja backendu / telefonu | Co widzi użytkownik lub operator |
| --- | --- | --- |
| Nieznany lub wygasły QR | Odrzucenie join, brak instalacji. | Informacja o nieprawidłowym zaproszeniu i możliwość ponownego skanu. |
| Brak nazwiska dla nauczyciela | `400`, bez częściowego zapisu osoby/instalacji. | Wskazanie problemu w formularzu. |
| Kod wygasa po podglądzie | Join ponownie weryfikuje ważność i odmawia. | Potrzebne aktualne zaproszenie. |
| Utrata odpowiedzi join | Docelowo odzyskanie tej samej próby z dowodem posiadania sekretu odzyskania. | Stan rejestracji nie jest zgadywany; dziś automatyczne retry wymaga ostrożności. |
| Nieprawidłowy lub unieważniony Bearer | `401`. | Zablokowane operacje wymagające dostępu; jawna ścieżka ponownego dołączenia. |
| Uczeń lub niezatwierdzony nauczyciel uruchamia alarm | Docelowo `403`. | Brak uprawnienia; żaden outbox alarmowy nie powstaje. |
| Nauczyciel wskazuje alarm innej szkoły | Docelowo odmowa bez ujawniania danych obcej szkoły. | Brak dostępu do tego alarmu. |
| Podwójne wysłanie tego samego polecenia | Ten sam `requestId` i body zwracają zapisany wynik. | Jeden alarm i jeden zestaw zdarzeń. |
| Ten sam `requestId`, inne body | Konflikt, np. `409`. | Klient nie może przepisać znaczenia istniejącego polecenia. |
| Limiter wyczerpany | `429` i `Retry-After`. | Kontrolowane ponowienie. Dla alarmów potrzebne są osobne limity od testów. |
| Baza pada przed commitem | Transakcja się nie zatwierdza; nic nie jest wysyłane po rollbacku. | Brak potwierdzenia zapisu; klient ponawia ten sam request ID. |
| Backend pada po commicie | Historia i zadania pozostają w bazie. | Po starcie worker odzyskuje pracę z terminów i dzierżaw. |
| Błąd bazy w workerze | Jednorazowy timer odzyskiwania; stan zdrowia sygnalizuje problem. | Widoczna awaria obsługi wysyłek. |
| Pushy `429`, `5xx` lub problem transportu | Ograniczone ponowienia w granicach terminu wiadomości. | Zadania oczekują lub kończą się błędem; brak fałszywego potwierdzenia odbioru. |
| Błędny klucz Pushy | Trwały błąd autoryzacji dostawcy, bez ujawniania klucza. | Konieczna poprawa sekretu i reakcja operatora; nie nieskończona pętla retry. |
| Token Pushy odrzucony | Wynik trwały; docelowo kontrolowane wyłączenie trasy i ponowna rejestracja SDK. | Obecny test kończy się błędem; automatyczne wyłączenie wymaga dodania. |
| Pushy przyjęło wiadomość, odpowiedź zginęła | Ponowienie zachowuje ten sam event ID. | Telefon rozpoznaje duplikat, o ile pierwszy odbiór zapisał. |
| Telefon offline / wyłączony | Brak gwarancji doręczenia przed TTL. Po powrocie synchronizacja aktualnego stanu. | Stan niepotwierdzony lub wygasła wiadomość. |
| Cofnięte zgody / kanał bez dźwięku | Diagnostyka realnych ustawień, brak obietnicy sygnalizacji. | Wyraźna informacja o niegotowej konfiguracji. |
| Odebrano push, ale API dla ACK nie działa | Sygnalizacja lokalna i trwałe ponowienie ACK. | Serwer chwilowo nie ma potwierdzenia mimo możliwego odbioru. |
| `CANCEL` dociera przed `START` | Zapis nowszej wersji; stary START jest ignorowany. | Alarm nie uruchamia się ponownie po odwołaniu. |
| Worker zawiesza się lub timer nie działa | Healthcheck ze stanu pamięci przechodzi na `DOWN`; zapasowy scheduler pomaga przy odrzuceniu uruchomienia. | Nadzór serwera musi reagować; samo Docker `unhealthy` nie restartuje kontenera. |

Limity właściwych alarmów muszą uwzględniać wspólne szkolne Wi-Fi i oddzielną
obsługę odwołań. Pula wykorzystana przez testy lub wiele telefonów pod jednym IP
nie powinna przypadkowo odbierać szkole możliwości zarządzania realnym alarmem.

### 14.1. Token bucket, czyli stopniowe odnawianie limitu

Istniejące limitery używają mechanizmu **token bucket**. To licznik dozwolonych
operacji; jego „tokeny” nie są sekretami ani tokenami uwierzytelniania.
Każde żądanie zużywa jednostkę, a czas stopniowo uzupełnia pulę do jej pojemności.
Nie następuje wspólny reset wszystkich żądań na początku kolejnej minuty.

Przykładowo pojemność 6 i pełne odnowienie przez 60 sekund oznaczają średnio
jedną nową jednostkę co 10 sekund, z możliwością krótkiej serii przy pełnej puli.
To ilustracja algorytmu, nie proponowany limit prawdziwych alarmów.

Obecny push API ma oddzielne pule dla zapisu endpointu, testu i odczytu statusu,
sprawdzane dla instalacji oraz IP. Parametry pochodzą z `.env`, m.in.
`PUSH_API_ATTEMPT_WINDOW`, `PUSH_TEST_DEVICE_LIMIT` i `PUSH_TEST_IP_LIMIT`.
`429` z naszego API trzeba odróżnić od `429` otrzymanego przez worker od Pushy:
w pierwszym przypadku ponawia klient, w drugim trwałe zadanie obsługuje worker.

Za reverse proxy prawidłowe rozpoznanie IP wymaga zaufania wyłącznie do własnego
proxy. Dowolny nagłówek podany przez klienta nie może pozwolić ominąć limitu.
Przy kilku instancjach backendu lokalne pule trzeba zastąpić współdzielonym stanem.

## 15. Opuszczenie szkoły, utrata telefonu i reinstalacja

### 15.1. Opuszczenie szkoły

UI zachowuje potwierdzenie po 5 sekundach. **DO WDROŻENIA:** operacja backendowa
unieważnia token instalacji, wyłącza jej trasy i pomija niewysłane zadania w jednej transakcji.
Telefon zatrzymuje odbiór, usuwa lokalne przypisanie i bezpiecznie usuwa token API.

Obecne `DELETE /api/devices/me/push-endpoint` wyłącza tylko trasę Pushy.
Nie jest jeszcze kompletnym API opuszczania szkoły.

Gdy telefon jest offline, lokalne wyłączenie odbioru i zlecenie unieważnienia na
serwerze są różnymi stanami. UI nie może twierdzić, że serwer już wykonał operację.
Sposób ponowienia musi zachować potrzebne poświadczenie w bezpiecznym miejscu do
chwili wykonania lub przewidywać inną autoryzowaną ścieżkę administracyjną.

Nie kasujemy w ciemno `devices` lub `persons`, do których odwołuje się historia alarmu.
Zasady retencji i usuwania danych muszą zachować spójność audytu.
Wiadomość już przekazana dostawcy może dotrzeć po późniejszym wyłączeniu trasy;
dlatego telefon także sprawdza lokalną przynależność i stan odbioru.

### 15.2. Utrata telefonu i odebranie uprawnień

Administrator odbiera uprawnienie alarmowe i w razie potrzeby unieważnia dostęp
instalacji. Backend sprawdza bieżący stan przy następnych żądaniach.
Samo wygaśnięcie QR nie unieważnia prywatnego tokenu wcześniej dołączonego telefonu.

### 15.3. Reinstalacja i konflikt tokenu Pushy

Reinstalacja może usunąć token API, lokalne przypisanie, zgody i zapisane włączenie
odbioru. Aktualny token SDK zawsze trzeba odczytać ponownie; nie zakładamy, że po
reinstalacji musi być taki sam albo musi być inny.

Nowy join tworzy nową instalację. Gdy Pushy zwróci adres należący w naszej bazie
do starej instalacji, protokół cichej weryfikacji z sekcji 6.4 sprawdza odbiór na
nowej instalacji. Dopiero poprawne potwierdzenie kończy stary dostęp. Ręczne
narzędzie odzyskiwania zostało usunięte; brak dowodu pozostawia stare przypisanie
bez zmian, a aplikacja ponawia próbę po odzyskaniu połączenia.

Nie zmieniamy `device_id` starego endpointu: historyczne zadania pozostałyby wtedy
błędnie przypisane. Nowa instalacja otrzymuje nowy endpoint i własny dostęp.

## 16. Konfiguracja i wdrożenie na serwerze

| Obszar | Zasada |
| --- | --- |
| Adres API mobilki | Centralna konfiguracja środowiska; HTTPS w produkcji. |
| Sekrety | `.env` lub magazyn sekretów serwera, poza Git i APK. Publiczny `.env.example` ma tylko wzory. |
| Pushy | `PUSHY_SECRET_API_KEY` wyłącznie w backendzie; skończone timeouty, brak przekierowań i logowania pełnego adresu. |
| Baza | PostgreSQL w prywatnej sieci, trwały wolumen, kopie i sprawdzone odtworzenie. |
| Panel | Hasło, MFA, Secure cookies, CSRF i zakres szkoły dla administratora szkoły. |
| Kolejka | Jedna aktywna instancja obecnego backendu; zdarzenia po commicie, timery i nadzór. |
| Monitoring | Dostępność API, stan workera, zaległe zadania, błędy Pushy i brak potwierdzeń. |
| Czas | UTC w danych i synchronizacja zegarów; prezentacja według strefy użytkownika. |
| Android release | Własny chroniony klucz podpisujący; podpis i hasła poza repozytorium. |

Obecne ważne parametry workera znajdują się w `.env`:
`PUSH_OUTBOX_RECOVERY_BACKOFF`, `PUSH_OUTBOX_CONTENTION_BACKOFF`,
`PUSH_OUTBOX_STALL_TIMEOUT`, `PUSH_OUTBOX_QUERY_TIMEOUT`, `PUSH_OUTBOX_LEASE`,
`PUSH_OUTBOX_BATCH_SIZE`, `PUSH_OUTBOX_MAX_ATTEMPTS` i limity backoff.
Dokładne wartości oraz obsługę awarii opisuje [instrukcja backendu Pushy](pushy-backend.md).

Ważność prawdziwych alarmów, terminy ich komunikatów, masowe partie, współbieżność
i nowe limity API wymagają odrębnej konfiguracji. Nie rozrzucamy ich jako stałych
w kontrolerach i ekranach. Parametry wbudowane w aplikację muszą pozostać zgodne
z kontraktem backendu.

Kopie bazy trzeba odtwarzać razem z potrzebnymi kluczami szyfrowania.
Logi i narzędzia diagnostyczne nie powinny ujawniać Bearerów, kodów zaproszeń,
tokenów Pushy, klucza dostawcy ani sekretów MFA.

Przed użyciem kilku replik backendu potrzebne będzie współdzielone powiadamianie
o zadaniach i przejmowanie pracy po utracie instancji, a także współdzielone limity.
Obecne timery i token buckets są lokalne dla jednej instancji.
Ręczny INSERT w outbox nie emituje zdarzenia po commicie z serwisu aplikacji.

## 17. Jak dojdzie do tego iPhone

Model szkoły, ról i autoryzacji pozostaje ten sam. Transport oraz sygnalizacja są
inne: **backend → Pushy → APNs → iPhone**. Konfiguracja wymaga m.in. APNs Auth Key,
Key ID, Team ID, podpisów aplikacji i odpowiednich capabilities.
[Pushy: konfiguracja APNs](https://pushy.me/docs/ios/setup-apns-auth).

Zgodnie z wymaganiami pierwsza wersja iOS przewiduje Time Sensitive.
Nie przenosimy na iPhone założeń o androidowej usłudze w tle, wibracji ani dostępie
do „Nie przeszkadzać”. Omijanie wyciszenia przez Critical Alerts wymaga zgody Apple
na entitlement oraz zgody użytkownika; zwykłe powiadomienie tego nie zapewnia.
[Apple: Critical Alerts entitlement](https://developer.apple.com/documentation/bundleresources/entitlements/com.apple.developer.usernotifications.critical-alerts).

Ta część wymaga osobnej implementacji i testów na prawdziwym iPhonie.

## 18. Co działa, co trzeba dopisać i kiedy przepływ uznamy za gotowy

| Element | Stan obecny |
| --- | --- |
| Panel właściciela, szkoły, QR, podgląd bazy, hasło i TOTP | Działa. |
| API join ucznia i nauczyciela, prywatny token, odczyt instalacji | Działa w backendzie. |
| Rejestracja tokenu Pushy i test na własny telefon | Działa; przepływ przez Postmana potwierdzony na telefonie. |
| Outbox, retry, timery po commicie, odzyskiwanie i healthcheck | Działa dla testów w jednej instancji. |
| Skaner, lokalna ścieżka dołączenia, ustawienia i natywny odbiór `alarm_test` | Działa w mobilce. |
| Produkcyjne połączenie mobilki z API i bezpieczny zapis `apiToken` | Do wdrożenia. |
| Podgląd QR przez API i niezawodne odzyskanie join | Do wdrożenia. |
| Konta administratorów szkół i zatwierdzanie nauczycieli | Do wdrożenia. |
| Uruchamianie i odwoływanie prawdziwych alarmów | Do wdrożenia. |
| Masowy wybór odbiorców, partie, wersje i snapshoty zdarzeń | Do wdrożenia. |
| Odbiór `START/CANCEL`, synchronizacja, widgety i ACK | Do wdrożenia. |
| Serwer publiczny, domena, kopie, monitoring i wydanie Androida | Wymagają przygotowania i weryfikacji wdrożenia. |
| iOS/APNs i testy sygnalizacji na iPhonie | Osobny późniejszy etap. |

Kryteria gotowości obejmują co najmniej:

1. Świeża instalacja przechodzi QR → join → zapis tokenu → rejestrację Pushy automatycznie.
2. Uczeń i niezatwierdzony nauczyciel nie mogą uruchomić alarmu również przez ręczne HTTP.
3. Alarm szkoły A nie trafia do szkoły B; identyfikator szkoły z body nie zmienia uprawnień.
4. Historia i wszyscy wybrani odbiorcy powstają atomowo.
5. Ponowienie polecenia i wysyłki nie tworzy kolejnego alarmu ani nowszej wersji starej wiadomości.
6. Przerwanie procesu w różnych etapach nie gubi trwałego zadania; nie przedłuża jego ważności.
7. Pusta kolejka nie jest cyklicznie odpytywana; awarie uruchomienia i brak postępu są widoczne.
8. Opóźniony START nie przywraca odwołanego alarmu, także po restarcie telefonu.
9. Utrata internetu, brak zgód i wymuszone zatrzymanie nie są prezentowane jako potwierdzony odbiór.
10. Test dla rzeczywistej liczby instalacji w szkole potwierdza akceptowalny czas rozesłania.
11. Panel rozróżnia liczbę instalacji zakolejkowanych, przyjętych przez dostawcę i potwierdzonych przez aplikacje.
12. Opuszczenie szkoły, utrata telefonu, reinstalacja i odtworzenie kopii mają sprawdzone procedury.

## 19. Gdzie szukać implementacji i pozostałych ustaleń

- [Migracje bazy](../backend/src/main/resources/db/migration) — istniejące kolumny i ograniczenia.
- [DeviceService](../backend/src/main/java/pl/schoolalarm/backend/service/DeviceService.java) — obecny join.
- [DeviceApiTokenService](../backend/src/main/java/pl/schoolalarm/backend/security/DeviceApiTokenService.java) — prywatny token instalacji.
- [DevicePushService](../backend/src/main/java/pl/schoolalarm/backend/service/DevicePushService.java) — trasy Pushy i własne testy.
- [PushOutboxDispatcher](../backend/src/main/java/pl/schoolalarm/backend/service/PushOutboxDispatcher.java) — zdarzenia, timery i nadzór.
- [PushOutboxRepository](../backend/src/main/java/pl/schoolalarm/backend/repository/PushOutboxRepository.java) — trwałe zadania i dzierżawy.
- [PushyClient](../backend/src/main/java/pl/schoolalarm/backend/service/PushyClient.java) — obecna wysyłka `alarm_test`.
- [PushRuntime](../mobile/android/app/src/main/java/pl/schoolalarm/mobile/push/PushRuntime.java) — zgoda na odbiór i diagnostyka.
- [PushMessageReceiver](../mobile/android/app/src/main/java/pl/schoolalarm/mobile/push/PushMessageReceiver.java) — natywny odbiornik.
- [AlarmNotificationService](../mobile/android/app/src/main/java/pl/schoolalarm/mobile/notifications/AlarmNotificationService.java) — sygnalizacja Androida.
- [Wymagania](wymagania.md), [plan Androida i kont szkół](plan-android.md), [API urządzeń](api-urzadzen.md).
- [Przygotowanie produkcji](produkcja-i-hosting.md) i [wdrożenie](hosting-push-i-pierwsze-wdrozenie.md).
