# Przepływy danych: panel, backend, Pushy i telefon

Dokument opisuje wariant `connected` z [własnym backendem](stack-technologiczny.md#własny-backend).
W [wersji demonstracyjnej](stack-technologiczny.md#demo-offline) wybór roli, alarm
i odwołanie odbywają się na jednym urządzeniu, bez połączenia z API i Pushy.

Wyniki dla konkretnych APK znajdziesz w [historii testów urządzeń](testy-urzadzen.md).
Oddzielne dokumenty opisują [mechanizm powiadomień Androida](powiadomienia-android.md)
i [bezpieczeństwo](bezpieczenstwo.md).

Nauczyciel może uruchomić **szkolny alarm testowy** i go odwołać. Dostępne są także lokalna próba oraz zdalny test wyłącznie własnego telefonu. Słownik zawiera jedną kategorię `SCHOOL_TEST`.

## 1. Uczestnicy i źródła prawdy

| Uczestnik | Odpowiedzialność i dane |
| --- | --- |
| Administrator systemu / przeglądarka | Logowanie hasłem i TOTP, tworzenie szkół i zaproszeń, przegląd danych, kontrolowane usuwanie. Panel nie wysyła szkolnych alarmów. |
| Backend Spring Boot | Uwierzytelnianie, szkoła i rola instalacji, stan alarmu, odbiorcy, ważność, idempotencja, trwała kolejka, wyniki dostawcy i ACK. |
| PostgreSQL | Trwałe źródło prawdy dla dostępu, alarmów, poleceń i zleceń. Restart backendu nie usuwa zapisanej kolejki. |
| Pushy | Przenosi dane backend → konkretna instalacja. Przyjęcie przez Pushy nie jest dowodem dostarczenia ani usłyszenia. |
| Android / Java | Odbiór bez uruchamiania Fluttera, walidacja i kolejność zdarzeń, magazyn poświadczeń, powiadomienie, dźwięk, wibracje, kolejka ACK. |
| Flutter / Dart | Skanowanie, onboarding, formularze, świadome polecenia użytkownika, synchronizacja HTTPS, prezentacja stanu i konfiguracja telefonu. |
| Użytkownik telefonu | Nadaje zgody i ocenia fizyczny wynik próby. Sam odczyt ustawień nie potwierdza słyszalności. |

```mermaid
flowchart LR
    Admin[Administrator w przeglądarce] -->|HTTPS, sesja + CSRF + MFA| API[Backend: panel i API]
    UI[Flutter] -->|HTTPS, Bearer instalacji| API
    API <--> DB[(PostgreSQL)]
    API -->|Po commicie: outbox, HTTPS + sekret serwera| Pushy[Pushy]
    Pushy -->|Połączenie SDK bez FCM| Native[Android / Java]
    Native --> Notice[Powiadomienie + sygnał alarmowy]
    Native -->|Zdarzenia natywne| UI
    Native -->|HTTPS: ACK, Bearer instalacji| API
```

Adres API jest ustalany przy kompilacji na podstawie `API_BASE_URL` z [konfiguracji Fluttera](konfiguracja-env.md#11-konfiguracja-fluttera). QR nie może zmienić tego adresu. Backend odczytuje szkołę i rolę z bazy. Telefon przechowuje kopię stanu do pracy bez sieci i uwzględnia lokalne ustawienia głośności oraz zgody użytkownika.

## 2. Założenie szkoły i wydanie QR

1. `POST /login` sprawdza konto `SYSTEM_ADMIN` z konfiguracji serwera. Po haśle użytkownik trafia do `/mfa`, jeszcze bez dostępu do panelu.
2. Pierwsze MFA pokazuje lokalnie wygenerowany QR Authenticatora; poprawny kod zapisuje szyfrowany sekret w bazie. Następne logowania weryfikują TOTP. Potwierdzenie zmienia ID sesji.
3. `POST /admin/schools` zapisuje szkołę. `POST /admin/join-codes` przyjmuje `schoolId` i `roleId`, sprawdza ich istnienie i dopuszczoną rolę.
4. Backend generuje 32 losowe bajty, koduje je do 43 znaków Base64URL i zapisuje zaproszenie. Nowe kody wygasają domyślnie po `JOIN_CODE_TTL=24h`.
5. Strona `/admin/join-codes/{id}` pokazuje kod i QR, a `GET /admin/join-codes/{id}/qr.svg` umożliwia pobranie SVG z `Cache-Control: no-store`.

QR zawiera **sam kod zaproszenia**. Jest wielokrotnego użytku. Nauczyciel powinien otrzymać QR w kontrolowanych warunkach: znajomość ważnego kodu nauczyciela wystarcza do uzyskania tej roli w obecnym modelu. Wygaśnięcie lub usunięcie zaproszenia blokuje przyszłe dołączenia, nie odbiera wcześniej wydanego dostępu.

Panel aktualizuje widoczne dane przez pobranie HTML z tego samego adresu: po odzyskaniu sieci, fokusu i widoczności oraz domyślnie co 15 s. Nie odświeża ukrytej strony i nie uruchamia równoległych pobrań. Rozpoznaje przekierowanie do logowania/MFA i wyświetla informację o zakończonej sesji. Ten mechanizm jest oddzielny od synchronizacji mobilnej.

## 3. Dołączenie instalacji i bezpieczne odzyskanie odpowiedzi

```mermaid
sequenceDiagram
    participant U as Użytkownik / Flutter
    participant N as Magazyn natywny
    participant B as Backend
    participant D as PostgreSQL
    U->>B: POST /api/join-invitations/preview {code}
    B->>D: Sprawdź zaproszenie, szkołę, rolę i ważność
    B-->>U: schoolId, schoolName, role, expiresAt
    U->>N: Zapisz requestId, recoveryToken i treść żądania
    U->>B: POST /api/devices/join
    B->>D: Zapisz instalację, próbę i ewentualne dane nauczyciela w jednej transakcji
    D-->>B: Commit
    B-->>U: 201 + przypisanie + apiToken
    U->>N: Zapisz sesję i członkostwo, usuń zakończoną próbę
    U->>B: GET /api/devices/me + GET /api/alarms/status
    Note over U,B: Po utracie odpowiedzi 201 ponów identyczną próbę z tym samym sekretem
```

Publiczny podgląd nie tworzy instalacji. Po nim uczeń potwierdza szkołę; nauczyciel podaje imię i nazwisko. Backend normalizuje pola nauczyciela do NFC, porządkuje spacje i dopuszcza do 100 punktów Unicode na pole, z literami, znakami łączącymi, spacją, apostrofem i łącznikiem. Nie weryfikuje tożsamości osoby. Dane nauczyciela i instalacja powstają w jednej transakcji. Uczeń nie tworzy rekordu `persons`, nawet po przesłaniu imienia i nazwiska.

Aktualny klient zapisuje przed pierwszym żądaniem losowy UUID `requestId`, 256-bitowy `recoveryToken` oraz dokładne body. Oba pola odzyskania muszą występować razem. Backend wyprowadza 43-znakowy `apiToken` przez domenowane SHA-256 z UUID i sekretu; przechowuje wyłącznie hash Bearera, hash sekretu odzyskania i hash body. Nie potrzebuje jawnej ani szyfrowanej kopii całej odpowiedzi.

Powtórzenie identycznej próby zwraca tę samą instalację i Bearera, również po późniejszym wygaśnięciu QR. Sam UUID nie pozwala odzyskać Bearera. Zmienione body lub sekret powodują `409 JOIN_ATTEMPT_CONFLICT`; unieważniony dostęp — `409 JOIN_ATTEMPT_REVOKED`. Ponowienie nie przywraca odebranego dostępu. Starszy join bez `requestId` i `recoveryToken` jest nadal akceptowany, ale każde udane wywołanie tworzy nową instalację i nie zapewnia tej idempotencji.

Sesja i dane potrzebne natywnemu odbiornikowi są zapisywane przez most Flutter → Java w AES-GCM z kluczem Android Keystore. Członkostwo obejmuje urządzenie, szkołę, API origin, Bearera i generację poświadczeń. Przed odtworzeniem sprawdzane są zgodność origin oraz znaczniki odebranego dostępu; stary cache demonstracyjny nie stanowi uwierzytelnionej sesji.

## 4. Włączenie odbioru i przypisanie adresu Pushy

Uzyskanie tokenu SDK i przypisanie go do instalacji w backendzie są osobnymi etapami. SDK zna adres telefonu, a backend musi dodatkowo sprawdzić, że aktualna instalacja rzeczywiście odbiera pod tym adresem.

```mermaid
sequenceDiagram
    participant F as Flutter
    participant N as Android / SDK Pushy
    participant B as Backend
    participant P as Pushy
    F->>N: Wywołaj register() po włączeniu odbioru
    N-->>F: Token Pushy
    F->>N: Trwale zapisz próbę requestId + token + bieżącą tożsamość
    F->>B: PUT /api/devices/me/push-endpoint {token, requestId} + Bearer
    B-->>F: PENDING, expiresAt, retryAfterSeconds
    B->>P: Po zatwierdzeniu transakcji wyślij push_binding_challenge z nonce
    P->>N: Cicha wiadomość dla tej próby i urządzenia
    N->>N: Sprawdź zakres i TTL, zapisz zaszyfrowany dowód
    N-->>F: Zdarzenie + dowód odebrania
    F->>B: POST /api/devices/me/push-endpoint/confirm {requestId, nonce}
    B->>B: W transakcji sprawdź dowód, dostęp, wersję i właściciela trasy
    B-->>F: ACTIVE, active=true
```

Sekret `nonce` trafia wyłącznie przez Pushy; odpowiedź HTTP inicjowania go nie zawiera. Wiadomość techniczna nie uruchamia powiadomienia, dźwięku ani wibracji. Odbiornik porównuje ją z próbą zapisaną **przed** żądaniem, jej tokenem Pushy i aktualną generacją członkostwa. Aktywna aplikacja wysyła potwierdzenie z Bearerem tej instalacji. Należy pozostawić aplikację otwartą do zakończenia konfiguracji; zapisany dowód i próba przeżywają restart procesu.

Domyślne parametry: próba ważna `2m`, odstęp wysyłki `5s`, maksymalnie `3` wysyłki tego samego dowodu. Trwałe wiadro dla adresu Pushy ma pojemność `3`, odnawia jedną jednostkę co `1m`. Zakończone próby i nieużywane wiadra mają minimalną retencję `1d`; sprzątanie odbywa się przy pracy kolejki i starcie. To parametry `PUSH_BINDING_*`, niezależne od limitów HTTP.

**Zmiana tokenu lub reinstalacja:** dopóki nowa instalacja B nie potwierdzi wiadomości, wcześniejsza instalacja A zachowuje dostęp i trasę. Po dowodzie backend atomowo unieważnia A, wyłącza i zwalnia jej adresy oraz zakłada nowy endpoint B. Historia nie jest przepisywana. Szkoła, osoba i rola B wynikają z jej własnego QR, a nie z poprzedniego właściciela tokenu. Blokada adresu, oczekiwany właściciel i wersja endpointu chronią równoczesne próby. Ręczny mechanizm odzyskiwania trasy w panelu nie jest już dostępny.

Zgłoszenie już aktywnej trasy przez jej aktualnego właściciela zwraca `ACTIVE` bez nowej wiadomości. Nowe przypisanie bez `requestId` jest odrzucane jako `409 PUSH_VERIFICATION_REQUIRED`. Wyłączenie odbioru usuwa lokalny dowód, zatrzymuje odbiornik i odtwarzacz, a klient kończy `DELETE /api/devices/me/push-endpoint`; zachowuje dane potrzebne do dokończenia synchronizacji po braku sieci.

## 5. Trzy próby i polecenie odwołania

| Działanie w aplikacji | Droga danych | Skutek |
| --- | --- | --- |
| Lokalna próba alarmu | Flutter → natywny most → `AlarmNotificationService` | Wyłącznie ten telefon. Bez backendu i Pushy; sprawdza ustawienia oraz sygnalizację. |
| Sprawdzenie odbioru ze szkoły na własnym telefonie | `POST /api/devices/me/push-tests` → outbox → Pushy `alarm_test` | Tylko aktywny endpoint bieżącej instalacji, niezależnie od roli. Nie zmienia szkolnego stanu alarmu. |
| Nauczyciel: „Wyślij alarm testowy” | `POST /api/alarms/test` → historia + polecenie + outbox → `alarm_start` | Wszyscy kwalifikujący się odbiorcy tej szkoły, również nauczyciele. |
| Nauczyciel: „Odwołaj alarm” | `POST /api/alarms/{alarmId}/cancel` → rewizja 2 + outbox → `alarm_cancel` | Zmiana stanu wskazanego alarmu tej szkoły i sygnał odwołania. |

Własny zdalny test oraz komendy START/CANCEL otrzymują `requestId` zapisany na telefonie przed HTTP. Backend zwraca istniejący wynik po identycznym ponowieniu. Komendy START/CANCEL mają wspólny zakres identyfikatorów danej instalacji: użycie UUID komendy do innej operacji daje `409 REQUEST_ID_CONFLICT`. Własny test Pushy ma osobny zakres i jest wyszukiwany dla urządzenia, także po zmianie endpointu; nie ma globalnego konfliktu UUID między testem własnym i komendami szkolnymi. Nowy UUID oznacza **nową próbę**, a nie ponowienie poprzedniej.

Nauczyciel potwierdza wysłanie testu do szkoły w UI. Backend ponownie sprawdza aktywną instalację i rolę `TEACHER`, blokuje szkołę oraz instalację, a następnie w jednej transakcji:

1. rozstrzyga istniejący wynik `requestId`, aktualny alarm i osobne trwałe limity START/CANCEL;
2. zapisuje `alarm_history`, logiczny `eventId`, rewizję i ważność;
3. wybiera aktywne trasy Android/Pushy uczniów i nauczycieli tej szkoły z nadal ważnym Bearerem;
4. tworzy osobny wiersz outbox na endpoint oraz zapisuje wynik polecenia;
5. po commicie emituje sygnał budzący worker.

W szkole może trwać jeden szkolny test. Drugi START daje `409 ALARM_ALREADY_ACTIVE`. START wymaga skonfigurowanego Pushy. CANCEL jest trwale zapisywany także wtedy, gdy konfiguracja dostawcy jest chwilowo niedostępna; wygasłego alarmu nie można odwołać (`409 ALARM_EXPIRED`). Ponowne odwołanie już odwołanego alarmu zwraca jego wynik. CANCEL natychmiast oznacza oczekujące i przetwarzane START jako `SKIPPED` i unieważnia ich dzierżawy; nie potrafi wycofać HTTP, które dotarło już do Pushy.

`202 Accepted` oznacza zapis operacji, nie zakończenie rozsyłania. `queuedRecipients: 0` oznacza brak aktywnych adresatów i powoduje ostrzeżenie w aplikacji. Backend nie używa topiców ani listy odbiorców przesłanej przez klienta. Obecnie wysyła osobne żądanie Pushy dla każdego endpointu, ze współbieżnością domyślnie `4`.

## 6. Outbox, dostawca i odzyskiwanie

`notification_outbox` przechowuje własne próby, START i CANCEL. `mobile_state_outbox` przechowuje ciche wskazówki zmiany dostępu. Oddzielna trwała kolejka challenge obsługuje weryfikację trasy. Wysyłka odbywa się poza transakcją żądania i poza krótką transakcją przejęcia zadania.

```mermaid
stateDiagram-v2
    [*] --> PENDING: Commit zlecenia
    PENDING --> PROCESSING: SKIP LOCKED + dzierżawa + lock_token
    PROCESSING --> ACCEPTED: Poprawna odpowiedź Pushy
    PROCESSING --> PENDING: Błąd przejściowy / odzyskanie dzierżawy
    PROCESSING --> FAILED: Błąd trwały / limit prób
    PENDING --> EXPIRED: Koniec TTL
    PROCESSING --> EXPIRED: Koniec TTL
    PENDING --> SKIPPED: Nieaktualna trasa / dostęp / START
    PROCESSING --> SKIPPED: Nieaktualna trasa / dostęp / START
```

Worker przejmuje zadania przez `FOR UPDATE ... SKIP LOCKED`, nadaje losowy `lock_token`, zwiększa liczbę prób i ustawia `locked_until`. Bezpośrednio przed HTTP ponownie sprawdza aktualny dostęp, trasę, ważność i dopuszczalność START. Zakończenie wymaga tej samej, nadal ważnej dzierżawy; stara odpowiedź nie może nadpisać wyniku nowego wykonania. Zadania są przejmowane falami, więc nie czekają w kolejce lokalnej za poprzednią falą podczas biegu dzierżawy.

Pushy otrzymuje `POST https://api.pushy.me/push`, pojedyncze `to`, obiekt `data` i `time_to_live` równy **pozostałej** ważności wiadomości. Sekret wysyłki jest wyłącznie na serwerze. Klient nie podąża za przekierowaniami, ogranicza połączenie do `5s`, całe żądanie do `10s` i odpowiedź do `16 KiB`; poprawny wynik musi potwierdzić dokładnie jednego odbiorcę. Dane `data` nie mogą przekroczyć `4096` bajtów.

Transport, `429`, `5xx` i niektóre niepoprawne odpowiedzi dostawcy mogą być ponawiane. Błędna autoryzacja, odrzucenie payloadu lub nieważny adres to błędy trwałe. Próby zachowują `eventId`, rewizję i pierwotne czasy; nie przedłużają TTL. Utrata odpowiedzi po przyjęciu przez dostawcę może spowodować ponowne dostarczenie, dlatego telefon deduplikuje zdarzenia. Nie ma gwarancji „dokładnie raz”.

| Konfiguracja kolejki | Domyślnie |
| --- | --- |
| `PUSH_OUTBOX_ENABLED` | `true` |
| `PUSH_OUTBOX_LEASE` / `BATCH_SIZE` / `MAX_ATTEMPTS` | `30s` / `10` / `5` |
| `PUSH_OUTBOX_INITIAL_BACKOFF` / `MAX_BACKOFF` | `2s` / `30s` |
| `PUSH_OUTBOX_RECOVERY_BACKOFF` / `CONTENTION_BACKOFF` | `5s` / `250ms` |
| `PUSH_OUTBOX_QUERY_TIMEOUT` / `STALL_TIMEOUT` | `5s` / `2m` |

Nie ma okresowego odpytywania pustego outbox. Sygnał po commicie budzi dispatcher; najwyżej jeden jednorazowy timer czeka na najbliższy termin próby, wygaśnięcia lub końca dzierżawy, obliczony względem zegara PostgreSQL. Nowy sygnał podczas pracy wymusza następny przebieg. Start backendu odtwarza pracę z bazy; błąd bazy/workera uruchamia timer odzyskiwania. Konflikt blokady gotowego zadania używa krótszej przerwy. Pusta kolejka nie ma timera.

Healthcheck dispatchera obserwuje postęp i opóźnione/odrzucone timery bez odczytu bazy. Awaria uruchamia niezależny scheduler zapasowy; odrzucenie przez oba oznacza `DOWN` i zachowane zadanie do odzyskania po usunięciu przyczyny/restartowaniu. Sam `unhealthy` kontenera nie jest automatyczną naprawą.

Model zdarzeń zakłada **jedną aktywną instancję backendu**, a zapisy kolejki przez API. Ręczny INSERT nie emituje zdarzenia. Wiele replik wymaga wspólnego budzenia/przejmowania pracy i uzgodnionych limiterów. Sen hostingu zatrzymuje timery; nie jest zastępstwem stale działającego serwera.

## 7. Format danych Pushy

Pola w `data` używają `snake_case`; HTTPS API używa `camelCase`. Czasy push to całkowite sekundy Unix UTC, a odpowiedzi API mają daty ISO 8601. Telefon odrzuca zły typ pola, nieznany typ wiadomości, niepoprawny UUID, niezgodny zakres, rewizję, przeterminowanie i zbyt daleki czas przyszły. Dodatkowe metadane transportu nie sterują zachowaniem.

| `type` | Wymagane dane poza `type` | Efekt |
| --- | --- | --- |
| `alarm_test` | `event_id`, `issued_at`, `expires_at`, `message` | Własny test odbiornika; lokalna deduplikacja po `event_id`. |
| `alarm_start` | Jak wyżej + `alarm_id`, `school_id`, `revision: 1`, `alarm_expires_at` | Stan ACTIVE własnej szkoły. |
| `alarm_cancel` | Jak START, `revision: 2`, nowe `event_id` | Stan CANCELLED tego samego alarmu. |
| `push_binding_challenge` | `request_id`, `device_id`, `nonce`, `issued_at`, `expires_at` | Wyłącznie dowód bieżącej lokalnej próby przypisania trasy. |
| `state_changed` | `event_id`, `device_id`, `school_id`, `issued_at`, `expires_at` | Wyłącznie wskazówka uwierzytelnionej synchronizacji. |

Domyślne granice wspólnej walidacji to TTL wiadomości do `300s`, tolerancja przyszłego czasu `30s` i komunikat do `240` punktów Unicode, bez znaków sterujących. Wiadomość START/CANCEL ma domyślnie `120s` na doręczenie, a sam alarm `10m` ważności. Android ma osobną górną granicę ważności alarmu `86400s` i challenge `600s`; zmiana publicznych limitów wbudowanych w APK wymaga jego przebudowania. Ważność alarmu i ważność jego transportu są różnymi terminami.

## 8. Odbiór i sygnalizacja na Androidzie

`PushApplication` konfiguruje SDK, a własna `PushConnectionService` utrzymuje świadomie włączony odbiór jako foreground service. FCM jest wyłączone. Odbiornik `PushMessageReceiver` działa bez Activity i silnika Fluttera. Rozpoznaje ciche komunikaty sterujące przed ścieżką alarmu; błędny komunikat techniczny nigdy nie wpada w alarmowy fallback.

Dla szkolnego alarmu Java sprawdza lokalne członkostwo, włączony odbiór i zgodność `school_id`. Stan jest zapisywany w chronionym magazynie przed sygnalizacją. Zdarzenie rewizji 2 nie może zostać cofnięte późnym START rewizji 1. Zachowane znaczniki odwołań obejmują okres, w którym stary START mógłby jeszcze przejść walidację TTL. Lokalna flaga zakończonego powiadomienia zapobiega ponownemu odtwarzaniu na każdej synchronizacji; awaria przed jej zapisem pozostawia możliwość ponowienia.

`AlarmNotificationService` obsługuje lokalną próbę, własny push test, szkolny START i CANCEL. Przy ustawieniach pozwalających na odtwarzacz rozdziela obraz powiadomienia od dźwięku: Android wyświetla powiadomienie, a skończona `AlarmPlaybackService` odtwarza sygnał z atrybutem `USAGE_ALARM`. Wibracje i wybór właściciela dźwięku respektują zgody kanałów. Tędy rozwiązano różnice wyciszania powiadomień między producentami. Szczegóły kanałów, wyłączników, fallbacków, audio focus i sprzątania są w [dokumencie Androida](powiadomienia-android.md).

CANCEL usuwa/zastępuje powiadomienie poprzedniego alarmu i zatrzymuje jego kolejkujący się lub grający dźwięk przed sygnałem odwołania. Wygaśnięcie usuwa sygnalizację bez przedstawiania go jako odwołania przez człowieka. Wyłączenie odbioru lub zakończenie członkostwa zatrzymuje wszystkie związane odtwarzania. Lokalna próba pozostaje możliwa bez aktywacji Pushy.

Zwykłe usunięcie aplikacji z listy ostatnich aplikacji nie jest systemowym „Wymuś zatrzymanie”. Boot/package-replaced próbuje wznowić wcześniej włączony odbiór; start w tle może być ograniczony i nie jest raportowany jako działający bez potwierdzenia. Użytkownik, Android, oszczędzanie energii lub brak sieci mogą przerwać odbiór. Nie ma obietnicy działania po wymuszonym zatrzymaniu.

## 9. Potwierdzenia i znaczenie statusów

| Sygnał | Co rzeczywiście potwierdza |
| --- | --- |
| HTTP `202` | Backend zapisał operację i jej kolejkę. |
| Outbox `ACCEPTED` | Dostawca przyjął wysyłkę dla jednego adresata. |
| ACK `RECEIVED` | Natywna logika odebrała/przetworzyła zdarzenie lub uwierzytelniony snapshot. |
| ACK `POSTED` | Natywna logika przekazała powiadomienie Androidowi. |
| Lokalny audio `playing` / `completed` | Odtwarzacz rozpoczął/zakończył odtwarzanie według API. |
| Relacja użytkownika | Sygnał był słyszalny, telefon wibrował, pokazano baner. |

Żaden techniczny status nie dowodzi reakcji człowieka ani fizycznej słyszalności.

Szkolne START/CANCEL i synchronizacja zapisują ACK `{eventId, source, stage}`. `source` to `PUSH` albo `SYNC`, a `stage` — `RECEIVED` albo `POSTED`. Backend ustala czas przyjęcia i zapisuje idempotentny rekord. `PUSH` wymaga, aby zdarzenie należało do wysyłki tej instalacji; `SYNC` może też potwierdzić zdarzenie z historii jej szkoły. Samo znane UUID nie wystarcza.

`NotificationReceiptJobService` zapisuje ACK w szyfrowanej kolejce, używa trwałego JobScheduler wymagającego sieci i wysyła HTTPS z Bearerem. Powiadomienie nie czeka na drogę powrotną. Domyślnie kolejka mieści `256` wpisów, usuwa dane starsze niż `172800s` i używa wykładniczego backoff od `30s`. Stałe błędy żądania kończą wpis; chwilowe błędy go ponawiają. `401` bieżącej generacji unieważnia lokalny dostęp; spóźniona odpowiedź poprzedniej generacji nie może wylogować nowej instalacji.

Własny `alarm_test` zapisuje odbiór i wynik lokalnie; nie używa tej ścieżki backendowych ACK szkolnych. Flutter porównuje odebrane `lastReceivedEventId` z identyfikatorem własnego testu i przez ograniczony czas odczytuje `GET /push-tests/{eventId}`. Odczyt jest domyślnie co `5s`, najwyżej w oknie `120s`, z obsługą błędów i `Retry-After`. Nie jest stałym pollingiem stanu szkoły.

## 10. Synchronizacja, offline, zegary i utrata odpowiedzi

Synchronizację uruchamia start/odtworzenie sesji, powrót z tła, odzyskanie zweryfikowanej sieci, zdarzenie natywne Pushy, operacja użytkownika i ręczne odświeżenie. Żądania zbiegające się w czasie są scalane; kliknięcie podczas trwającego odświeżenia zostaje uwzględnione, także po jego błędzie. Wszystkie ponowienia nadal respektują serwerowe `Retry-After`.

Klient pobiera `GET /api/devices/me`, rozstrzyga zapisane wyniki poleceń przez `GET /api/alarms/commands/{requestId}`, a następnie pobiera `GET /api/alarms/status`. Sprawdza szkołę i urządzenie oraz scala rewizje, aby opóźnione HTTP nie cofnęło nowszego push. Uwierzytelnione stany trafiają też do Java jako `SYNC`: nowy odbiorca lub telefon wracający z offline może odzyskać nadal ważny alarm. Historyczne odwołanie pobrane przez SYNC pozostaje ciche, ale zatrzymuje związany dźwięk i zachowuje ochronę przed starym START.

Brak sieci zachowuje ostatnią znaną szkołę i stan, pokazuje brak aktualnego potwierdzenia oraz blokuje niepotwierdzone komendy. Domyślne ponowienia błędów transportowych, `5xx` i `429`: do `6` prób, od `2s` do `60s`, z jitterem do `25%` i uwzględnieniem dłuższego `Retry-After`. Timery sieciowe Fluttera są wstrzymywane przy tle lub braku sieci i przywracane po odpowiednim zdarzeniu. Zdrowa, bezczynna sesja nie odpytuje stale API.

Po niepewnym wyniku START/CANCEL klient zachowuje UUID. Wznowienie sprawdza wynik przez GET. Brak wyniku nie daje zgody na samoczynne powtórzenie starego START: jego ponowienie wymaga świadomego działania nauczyciela. Join i leave mają osobne, trwale zapisane oczekujące operacje i mogą być kontynuowane.

`serverTime` ze statusu jest punktem odniesienia dla ważności i prezentacji. Java zapisuje czas serwera wraz z `elapsedRealtime` i licznikiem uruchomień telefonu. W tym samym uruchomieniu zmiana zegara ściennego nie przesuwa tej kotwicy; po restarcie kotwica jest nieważna, a do kolejnej synchronizacji używany jest zegar systemowy. Flutter zachowuje offset i czas ostatniej synchronizacji. Duży błąd zegara przed synchronizacją nadal może wpłynąć na walidację/HTTPS.

Odczyt statusu zawiera aktywne alarmy, ostatnie zamknięte oraz świeże znaczniki odwołań potrzebne przeciw spóźnionym wiadomościom. Domyślne `recentLimit=20` nie obcina tych świeżych znaczników. „Alarm odwołany” jest prezentowany przez `cancelledDisplaySeconds` (domyślnie `1800`) od `cancelledAt`, również gdy ekran pozostaje otwarty. Po czasie wraca „Brak alarmu”; historia nadal ma CANCELLED. Wygaśnięcie aktywnego alarmu również kończy jego prezentację. Brak aktualnego połączenia jest widoczny obok ostatniego znanego stanu.

## 11. Opuszczenie szkoły i odebranie dostępu

**Leave w telefonie:** po potwierdzeniu UI i odliczeniu aplikacja trwale zapisuje `pendingLeave`, usuwa członkostwo natywne, zatrzymuje powiadomienia i dźwięk, następnie wykonuje `DELETE /api/devices/me`. Backend unieważnia hash Bearera, trasy i oczekujące challenge, pomija niewysłane/przetwarzane zadania i zachowuje historię. Po sukcesie albo `401` klient usuwa sesję. Przy braku sieci chronione poświadczenie zostaje wyłącznie do dokończenia leave; odebrane lokalnie członkostwo nie jest w tym czasie przywracane.

**Usunięcie w panelu:** administrator widzi zakres danych i wpisuje dokładną nazwę szkoły, UUID urządzenia albo `USUŃ` dla zaproszenia. Backend blokuje szkołę/urządzenia i w tej samej transakcji:

- przed usunięciem szkoły lub instalacji zapisuje ciche `state_changed` dla aktywnych tras;
- usuwa wybrane powiązane dane; przy usunięciu urządzenia zachowuje historię alarmów szkoły, z wyzerowanymi referencjami do instalacji;
- po commicie budzi kolejki. Usunięcie samego QR pozostawia członkostwa bez zmian.

`mobile_state_outbox` nie ma FK do usuwanych rekordów: zawiera zaszyfrowany snapshot adresu i identyfikatory potrzebne do ograniczenia wskazówki. Adres znika po zakończeniu zadania. Domyślne TTL to `5m`, nie więcej niż wspólna granica `300s`. Wiadomość nie zawiera decyzji „wyloguj”: odbiornik sprawdza urządzenie, szkołę, generację i TTL, zapisuje hint i powiadamia Fluttera. Aktualna/później wznowiona aplikacja sprawdza HTTPS. Brak hintu zostanie wykryty przy kolejnej zwykłej synchronizacji. `401` z aktualnego uwierzytelnionego żądania usuwa dostęp; lokalny znacznik blokuje przywrócenie go przez spóźniony zapis Fluttera.

## 12. Kontrakt HTTP w jednym miejscu

Wszystkie ścieżki dotyczą stałego origin. JSON ma `Content-Type: application/json`. Oprócz dwóch publicznych endpointów wymagany jest pojedynczy nagłówek `Authorization: Bearer <apiToken>`; sesja panelu nie uwierzytelnia API.

| Metoda i ścieżka | Body / wynik |
| --- | --- |
| `POST /api/join-invitations/preview` | Publiczne `{code}` → `schoolId, schoolName, role, expiresAt`. |
| `POST /api/devices/join` | Publiczne `{code, platform, firstName?, lastName?, requestId?, recoveryToken?}` → `201`, `deviceId, schoolId, schoolName, role, platform, createdAt, apiToken, person?`. Para odzyskania występuje razem. |
| `GET /api/devices/me` | Te same dane przypisania bez `apiToken`; opcjonalne `person` ma `personId, firstName, lastName`. |
| `DELETE /api/devices/me` | Bez body → `204`, trwałe zakończenie dostępu. |
| `PUT /api/devices/me/push-endpoint` | `{token, requestId}` → `provider, active, status, requestId, expiresAt, retryAfterSeconds`. |
| `POST /api/devices/me/push-endpoint/confirm` | `{requestId, nonce}` → ten sam format, po sukcesie `ACTIVE`. |
| `DELETE /api/devices/me/push-endpoint` | Bez body → `204`, wyłączenie trasy bez leave. |
| `POST /api/devices/me/push-tests` | `{requestId}` → `202`, `eventId, status, createdAt, expiresAt, attemptCount, errorCode`, nagłówek `Location`. |
| `GET /api/devices/me/push-tests/{eventId}` | Ten sam wynik, wyłącznie własny test. |
| `GET /api/alarms/status` | `serverTime, alarms, canManageAlarms, cancelledDisplaySeconds`. Alarm zawiera `alarmId, schoolId, eventId, revision, status, message, startedAt, expiresAt, cancelledAt, triggeredByName`. |
| `POST /api/alarms/test` | `{requestId}` → `202`, `alarmId, eventId, status, revision, queuedRecipients, expiresAt`. |
| `POST /api/alarms/{alarmId}/cancel` | `{requestId}` → `202`, ten sam format polecenia. |
| `GET /api/alarms/commands/{requestId}` | Zapisany wynik własnego polecenia, bez ponownej wysyłki. |
| `POST /api/devices/me/notification-receipts` | `{eventId, source: PUSH\|SYNC, stage: RECEIVED\|POSTED}` → `204`. |

UUID w ścieżkach push/alarmów i tekstowych DTO są kanoniczne, małymi literami. `apiToken`, `nonce` i `recoveryToken` mają 43 znaki Base64URL; zgłaszany token Pushy — od 16 do 512 znaków `[A-Za-z0-9_-]`. `platform` przy join dopuszcza `ANDROID` i `IOS`, lecz rejestracja push i własne testy są dziś dostępne dla Androida.

Błędy API mają `{code, message}`. Najważniejsze: `400` niepoprawne dane, `401` nieważne zaproszenie lub brak/błędny/odebrany Bearer, `403` brak roli nauczyciela, `404` brak zdarzenia/polecenia w dozwolonym zakresie, `409` konflikt, `410` wygasły challenge, `422` nieobsługiwana platforma, `429` z `Retry-After`, `503 PUSH_NOT_CONFIGURED`, `500` ogólny błąd serwera. Klient mapuje je na własne komunikaty i nie pokazuje surowych odpowiedzi dostawcy.

## 13. Gdzie sprawdzić implementację

Model przechowywania danych opisuje osobno [schemat bazy](baza-danych.md), a wszystkie
parametry czasu, pojemności i limitów — [katalog konfiguracji ENV](konfiguracja-env.md).

- [Kontrolery HTTP](../backend/src/main/java/pl/schoolalarm/backend/controller), [DTO](../backend/src/main/java/pl/schoolalarm/backend/dto), [schemat V1](../backend/src/main/resources/db/migration/V1__create_schema.sql) i [V3](../backend/src/main/resources/db/migration/V3__mobile_state_outbox.sql).
- [DeviceService](../backend/src/main/java/pl/schoolalarm/backend/service/DeviceService.java), [MembershipJoinRecovery](../backend/src/main/java/pl/schoolalarm/backend/service/MembershipJoinRecovery.java), [SchoolJoinCodeService](../backend/src/main/java/pl/schoolalarm/backend/service/SchoolJoinCodeService.java).
- [PushBindingService](../backend/src/main/java/pl/schoolalarm/backend/service/PushBindingService.java), [PushBindingWorker](../backend/src/main/java/pl/schoolalarm/backend/service/PushBindingWorker.java), [PushBindingRepository](../backend/src/main/java/pl/schoolalarm/backend/repository/PushBindingRepository.java).
- [SchoolAlarmService](../backend/src/main/java/pl/schoolalarm/backend/service/SchoolAlarmService.java), [SchoolAlarmRepository](../backend/src/main/java/pl/schoolalarm/backend/repository/SchoolAlarmRepository.java), [DevicePushService](../backend/src/main/java/pl/schoolalarm/backend/service/DevicePushService.java).
- [PushOutboxDispatcher](../backend/src/main/java/pl/schoolalarm/backend/service/PushOutboxDispatcher.java), [worker](../backend/src/main/java/pl/schoolalarm/backend/service/PushOutboxWorker.java), [repozytorium](../backend/src/main/java/pl/schoolalarm/backend/repository/PushOutboxRepository.java), [PushyClient](../backend/src/main/java/pl/schoolalarm/backend/service/PushyClient.java).
- [MobileStatePushService](../backend/src/main/java/pl/schoolalarm/backend/service/MobileStatePushService.java), [AdminDeletionService](../backend/src/main/java/pl/schoolalarm/backend/service/AdminDeletionService.java).
- [ConnectedSchoolController](../mobile/lib/controller/connected_school_controller.dart), [SchoolApi](../mobile/lib/service/school_api.dart), [SessionStore](../mobile/lib/service/session_store.dart), [panel.js](../backend/src/main/resources/static/admin/static/panel.js).
- [PushMessageReceiver](../mobile/android/app/src/main/java/pl/schoolalarm/mobile/push/PushMessageReceiver.java), [PushRuntime](../mobile/android/app/src/main/java/pl/schoolalarm/mobile/push/PushRuntime.java), [SchoolAlarmRuntime](../mobile/android/app/src/main/java/pl/schoolalarm/mobile/push/SchoolAlarmRuntime.java), [NotificationReceiptJobService](../mobile/android/app/src/main/java/pl/schoolalarm/mobile/push/NotificationReceiptJobService.java).
