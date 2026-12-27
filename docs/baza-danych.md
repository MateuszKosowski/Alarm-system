# Baza danych: schemat, relacje i zasady zapisu

Stan kodu: **25 października 2026**. Źródłem są migracje i repozytoria SQL,
nie zrzut działającego środowiska. Świeża baza zawiera **20 tabel aplikacji**
oraz techniczną `flyway_schema_history`. Projekt używa PostgreSQL, lokalnie
w wersji 18, i jawnych zapytań `JdbcTemplate`.

Powiązanie danych z API i telefonem opisują [przepływy danych](przeplywy-danych.md),
zabezpieczenia — [bezpieczeństwo](bezpieczenstwo.md), a backup, uruchomienie
i operacje administracyjne — [stack technologiczny](stack-technologiczny.md).

## Spis treści

1. [Migracje i notacja](#migracje-i-notacja)
2. [Mapa tabel i relacji](#mapa-tabel-i-relacji)
3. [Szkoły, słowniki i członkostwa](#szkoły-słowniki-i-członkostwa)
4. [Adresy Pushy i potwierdzanie trasy](#adresy-pushy-i-potwierdzanie-trasy)
5. [Alarmy, polecenia i dostawy](#alarmy-polecenia-i-dostawy)
6. [Administrator i historia migracji](#administrator-i-historia-migracji)
7. [Transakcje, blokady i idempotencja](#transakcje-blokady-i-idempotencja)
8. [Usuwanie, retencja i dane wrażliwe](#usuwanie-retencja-i-dane-wrażliwe)
9. [Granice integralności schematu](#granice-integralności-schematu)
10. [Źródła implementacji](#źródła-implementacji)

## Migracje i notacja

| Migracja | Skutek |
| --- | --- |
| [V1__create_schema.sql](../backend/src/main/resources/db/migration/V1__create_schema.sql) | Tworzy 19 tabel aplikacji, ograniczenia i indeksy. |
| [V2__seed_dictionaries.sql](../backend/src/main/resources/db/migration/V2__seed_dictionaries.sql) | Wstawia platformy, role, dostawcę Pushy i kategorię `SCHOOL_TEST`. |
| [V3__mobile_state_outbox.sql](../backend/src/main/resources/db/migration/V3__mobile_state_outbox.sql) | Dodaje dwudziestą tabelę — trwałe ciche wskazówki zmiany dostępu. |

Baza z **obecnymi V1 i V2** otrzymuje V3 podczas zwykłego uruchomienia Flyway,
bez kasowania danych. Dawna testowa historia V1–V15 nie jest zgodna z nowym
plikiem początkowym: jej przejście wymagało resetu dedykowanej bazy testowej
albo osobno przygotowanej migracji danych. Nie usuwa się samej historii Flyway
i nie ukrywa rozbieżności przez `repair`/baseline. [Runbook](stack-technologiczny.md#świadomy-reset-osobnej-bazy-testowej)
zawiera warunki, kopię i jawne kroki resetu; nie jest on potrzebny do zwykłego
upgrade'u V1/V2 → V3.

W tabelach poniżej **NULL** oznacza dopuszczalność wartości `NULL`, a „—”
w kolumnie **Domyślnie** — brak jawnego `DEFAULT` w migracji. Przy nullable
kolumnie pominiętej w INSERT oznacza to zwykle `NULL`, a przy wymaganej —
konieczność podania wartości. PK wymusza `NOT NULL` także wtedy, gdy SQL
nie zapisuje go osobno. `UNIQUE` w PostgreSQL domyślnie dopuszcza wiele `NULL`.

`TIMESTAMPTZ` opisuje chwilę w czasie; backend mapuje ją na `Instant` i zwraca
czasy ISO 8601/UTC. Nie zapisuje osobnej strefy `Europe/Warsaw` w każdym rekordzie.
`CURRENT_TIMESTAMP` jest czasem początku transakcji, a `clock_timestamp()`
aktualnym czasem bazy. Różnica ma znaczenie dla dzierżaw i uzupełniania limitów.

FK bez wymienionej akcji usuwania ma domyślne `ON DELETE NO ACTION`.
Nie oznacza to automatycznego usunięcia dzieci. PK/UNIQUE tworzą własne indeksy;
opisy „indeksy dodatkowe” poniżej dotyczą indeksów jawnie dodanych w migracjach.
SQL `CHECK` odrzuca wynik `FALSE`, ale dopuszcza `TRUE` i `NULL` (UNKNOWN).
Sam warunek porównania nie zastępuje więc `NOT NULL`; istotny przykład dotyczy
`notification_outbox.alarm_revision`, opisany przy tej tabeli.

## Mapa tabel i relacji

| Obszar | Tabele |
| --- | --- |
| Szkoły i role | `schools`, `platforms`, `roles`, `school_join_codes`, `persons`, `devices` |
| Powtarzanie dołączenia | `membership_join_attempts` |
| Pushy | `push_providers`, `push_endpoints`, `push_binding_challenges`, `push_binding_rate_limits`, historyczne `membership_push_route_releases` |
| Alarmy i dostawy | `alarm_categories`, `alarm_history`, `notification_outbox`, `school_alarm_commands`, `school_alarm_rate_limits`, `notification_receipts` |
| Zmiana dostępu | `mobile_state_outbox` |
| Administrator | `system_admin_mfa` |
| Narzędzie migracji | `flyway_schema_history`, tworzone przez Flyway, poza liczbą 20 |

Poniższy diagram pokazuje **fizyczne FK**. Pole o nazwie `*_id` nie musi być FK.
Tabele bez relacji na diagramie mają niezależne klucze lub celowo przechowują
snapshoty, które muszą przetrwać usunięcie wskazywanych rekordów.

```mermaid
erDiagram
    schools ||--o{ school_join_codes : school_id
    roles ||--o{ school_join_codes : role_id
    schools ||--o{ persons : school_id
    schools ||--o{ devices : school_id
    platforms ||--o{ devices : platform_id
    roles ||--o{ devices : role_id
    persons o|--o{ devices : "person_id + school_id"
    devices ||--o| membership_join_attempts : device_id
    devices ||--o{ membership_push_route_releases : device_id
    devices ||--o{ push_endpoints : device_id
    push_providers ||--o{ push_endpoints : provider_id
    devices ||--o{ push_binding_challenges : device_id
    schools ||--o{ alarm_history : school_id
    alarm_categories ||--o{ alarm_history : alarm_category_id
    devices o|--o{ alarm_history : "autor startu / odwolania"
    alarm_history o|--o{ notification_outbox : alarm_history_id
    push_endpoints ||--o{ notification_outbox : push_endpoint_id
    devices ||--o{ school_alarm_commands : device_id
    alarm_history ||--o{ school_alarm_commands : alarm_id
    devices ||--o{ school_alarm_rate_limits : device_id
    devices ||--o{ notification_receipts : device_id
```

W `membership_join_attempts` dodatkowe `UNIQUE(device_id)` ogranicza relację
do najwyżej jednej próby na instalację. Szczegóły i wyjątki są poniżej.

## Szkoły, słowniki i członkostwa

### `schools`

Jedna szkoła jest granicą dostępu do członkostw i alarmów.

| Kolumna | Typ | NULL | Domyślnie | Znaczenie |
| --- | --- | --- | --- | --- |
| `id` | UUID | Nie | `gen_random_uuid()` | PK szkoły. |
| `name` | VARCHAR(255) | Nie | — | Nazwa do wyświetlania i potwierdzenia usunięcia. |
| `created_at` | TIMESTAMPTZ | Nie | `CURRENT_TIMESTAMP` | Utworzenie szkoły. |

CHECK `schools_name_not_blank`: `btrim(name) <> ''`. Nazwa nie jest unikalna;
to UUID identyfikuje szkołę. Brak dodatkowych indeksów poza PK.

### `platforms`

| Kolumna | Typ | NULL | Domyślnie | Znaczenie |
| --- | --- | --- | --- | --- |
| `id` | SMALLINT | Nie | — | PK słownika. |
| `code` | VARCHAR(32) | Nie | — | Kod platformy; UNIQUE i wartość niepusta po `btrim`. |

V2 zapisuje `1=ANDROID`, `2=IOS`. Obecność iOS w słowniku i możliwość join
nie oznaczają wdrożonego odbioru/sygnalizacji iOS. Brak dodatkowych indeksów.

### `roles`

| Kolumna | Typ | NULL | Domyślnie | Znaczenie |
| --- | --- | --- | --- | --- |
| `id` | SMALLINT | Nie | — | PK słownika. |
| `code` | VARCHAR(32) | Nie | — | Kod roli; UNIQUE i wartość niepusta po `btrim`. |

V2 zapisuje `1=STUDENT`, `2=TEACHER`. Identyfikator 2 jest również użyty
w CHECK nauczyciela w `devices`; nie należy dowolnie zmieniać tych ID.
Administrator systemowy z Spring Security nie jest trzecią rolą mobilną w tej tabeli.

### `school_join_codes`

| Kolumna | Typ | NULL | Domyślnie | Znaczenie |
| --- | --- | --- | --- | --- |
| `id` | UUID | Nie | `gen_random_uuid()` | PK zaproszenia. |
| `school_id` | UUID | Nie | — | FK → `schools.id`. |
| `role_id` | SMALLINT | Nie | `1` | FK → `roles.id`; rola przyznawana po dołączeniu. |
| `code` | VARCHAR(64) | Nie | — | Jawny kod zaproszenia, również treść QR. |
| `created_at` | TIMESTAMPTZ | Nie | `CURRENT_TIMESTAMP` | Wydanie zaproszenia. |
| `expires_at` | TIMESTAMPTZ | Tak | — | Koniec ważności; schemat dopuszcza zaproszenie bez terminu. |

`code` jest UNIQUE i niepusty po `btrim`. CHECK dopuszcza `expires_at=NULL`
albo termin późniejszy niż `created_at`. Serwis tworzy obecnie losowe kody
Base64URL i nadaje domyślnie 24 h; to reguła aplikacji, nie stała w kolumnie.
Indeks `school_join_codes_school_id_idx(school_id)` wspiera widoki/usuwanie szkoły.
Urządzenie nie przechowuje FK do zaproszenia: po udanym join wygaszenie/usunięcie
QR nie odbiera wydanego już członkostwa.

### `persons`

| Kolumna | Typ | NULL | Domyślnie | Znaczenie |
| --- | --- | --- | --- | --- |
| `id` | UUID | Nie | `gen_random_uuid()` | PK osoby. |
| `school_id` | UUID | Nie | — | FK → `schools.id`. |
| `first_name` | VARCHAR(100) | Nie | — | Imię nauczyciela. |
| `last_name` | VARCHAR(100) | Nie | — | Nazwisko nauczyciela. |
| `created_at` | TIMESTAMPTZ | Nie | `CURRENT_TIMESTAMP` | Utworzenie osoby. |

CHECK obu nazw: niepuste po `btrim`, bez znaków sterujących `[[:cntrl:]]`.
Backend dodatkowo normalizuje i ogranicza dopuszczalne znaki. UNIQUE `(id, school_id)`
jest celem złożonego FK w `devices`, zapewniając zgodność szkoły osoby i instalacji.
Nazwisko ani para imię/nazwisko nie są unikalne i nie służą do automatycznego
łączenia osób. Indeks `persons_school_id_idx(school_id)`.
Aktualny join ucznia nie tworzy `persons`; join nauczyciela tworzy osobę i urządzenie
w jednej transakcji. Schemat dopuszcza kilka urządzeń wskazujących jedną osobę.

### `devices`

To rekord instalacji z członkostwem, nie sprzętowy identyfikator telefonu.

| Kolumna | Typ | NULL | Domyślnie | Znaczenie |
| --- | --- | --- | --- | --- |
| `id` | UUID | Nie | `gen_random_uuid()` | PK instalacji; zwracane `deviceId`. |
| `school_id` | UUID | Nie | — | FK → `schools.id`; szkoła tej instalacji. |
| `platform_id` | SMALLINT | Nie | — | FK → `platforms.id`. |
| `role_id` | SMALLINT | Nie | `1` | FK → `roles.id`. |
| `person_id` | UUID | Tak | — | Część FK `(person_id, school_id)` → `persons(id, school_id)`. |
| `api_token_hash` | VARCHAR(64) | Tak | — | SHA-256 Bearera; `NULL` odbiera dostęp API. |
| `created_at` | TIMESTAMPTZ | Nie | `CURRENT_TIMESTAMP` | Rejestracja instalacji. |

CHECK `devices_teacher_person_required` wymaga osoby przy `role_id=2`.
Złożony FK nie pozwala wskazać osoby innej szkoły. Przy `person_id=NULL`
nie wymusza istnienia osoby. Hash jest UNIQUE i, gdy nie jest NULL, ma format
64 małych znaków hex (`^[0-9a-f]{64}$`); wiele unieważnionych urządzeń może mieć NULL.
Nie przechowuje się jawnego `apiToken`. Indeksy dodatkowe:
`devices_school_id_idx(school_id)`, `devices_person_id_idx(person_id)`.
Reinstalacja i ponowny join mogą utworzyć nowy rekord; nazwa/model telefonu
i token Pushy nie są kluczem PK instalacji.

### `membership_join_attempts`

Zapewnia odzyskanie wyniku join po utracie odpowiedzi HTTP.

| Kolumna | Typ | NULL | Domyślnie | Znaczenie |
| --- | --- | --- | --- | --- |
| `request_id` | UUID | Nie | — | PK próby klienta, globalnie unikalne w tej tabeli. |
| `recovery_token_hash` | VARCHAR(64) | Nie | — | SHA-256 sekretu odzyskania. |
| `request_hash` | VARCHAR(64) | Nie | — | Hash treści pierwotnego żądania. |
| `device_id` | UUID | Nie | — | UNIQUE i FK → `devices.id`. |
| `created_at` | TIMESTAMPTZ | Nie | `CURRENT_TIMESTAMP` | Zapis wyniku join. |

Oba hashe mają CHECK 64 małych znaków hex. Jedna instalacja może być wynikiem
najwyżej jednej zapisanej próby; starszy protokół join bez odzyskiwania nie tworzy
takiego rekordu. Nie ma kopii jawnego sekretu, Bearera, pełnego requestu ani
odpowiedzi JSON. Serwer odtwarza ten sam Bearer z udowodnionego sekretu klienta
i UUID, sprawdza hash body oraz nadal ważny dostęp. Nie ma osobnego TTL tej tabeli.

## Adresy Pushy i potwierdzanie trasy

### `push_providers`

| Kolumna | Typ | NULL | Domyślnie | Znaczenie |
| --- | --- | --- | --- | --- |
| `id` | SMALLINT | Nie | — | PK dostawcy. |
| `name` | VARCHAR(64) | Nie | — | UNIQUE i wartość niepusta po `btrim`. |

V2 zapisuje tylko `1=PUSHY`. Nie ma skonfigurowanego FCM/APNs przez sam fakt
istnienia ogólnego słownika dostawców.

### `push_endpoints`

| Kolumna | Typ | NULL | Domyślnie | Znaczenie |
| --- | --- | --- | --- | --- |
| `id` | UUID | Nie | `gen_random_uuid()` | PK konkretnej trasy. |
| `device_id` | UUID | Nie | — | FK → `devices.id`. |
| `provider_id` | SMALLINT | Nie | — | FK → `push_providers.id`. |
| `token` | TEXT | Nie | — | Jawny adres dostawcy, potrzebny do wysyłania. |
| `created_at` | TIMESTAMPTZ | Nie | `CURRENT_TIMESTAMP` | Utworzenie trasy. |
| `active` | BOOLEAN | Nie | `TRUE` | Trasa obecnie używana do nowych dostaw. |
| `released_for_reassignment` | BOOLEAN | Nie | `FALSE` | Historyczna trasa zwolniona do ponownego przypisania. |
| `binding_version` | UUID | Nie | `gen_random_uuid()` | Wersja stanu trasy sprawdzana podczas challenge. |

CHECK: token niepusty; `released_for_reassignment=true` wymaga `active=false`.
Wyłączenie/zwolnienie zmienia również `binding_version`, aby stary dowód
nie zatwierdził zmodyfikowanej trasy.

Indeksy dodatkowe:

- `push_endpoints_device_id_idx(device_id)`;
- unikalny `push_endpoints_active_device_provider_unique(device_id, provider_id)`
  **WHERE active** — najwyżej jedna aktywna trasa dostawcy na instalację;
- unikalny `push_endpoints_active_provider_token_unique(provider_id, token)`
  **WHERE active** — najwyżej jeden aktywny właściciel adresu u dostawcy;
- `ix_push_endpoints_binding_lookup(provider_id, token, created_at DESC, id DESC)`.

Nieaktywnych rekordów tego samego tokenu może być wiele. Token Pushy jest adresem,
nie Bearerem API; jego znajomość bez challenge nie daje prawa przejęcia trasy.

### `push_binding_challenges`

Łączy dowód odbioru i ograniczoną kolejkę wysyłki cichego challenge.

| Kolumna | Typ | NULL | Domyślnie | Znaczenie |
| --- | --- | --- | --- | --- |
| `id` | UUID | Nie | `gen_random_uuid()` | PK zadania/dowodu. |
| `device_id` | UUID | Nie | — | FK → `devices.id`, **ON DELETE CASCADE**. |
| `request_id` | UUID | Nie | — | Identyfikator próby tej instalacji. |
| `token` | VARCHAR(512) | Nie | — | Adres Pushy proponowany do przypisania. |
| `token_hash` | CHAR(64) | Nie | — | Hash adresu, klucz limitu i blokady. |
| `expected_endpoint_id` | UUID | Tak | — | Oczekiwana poprzednia trasa; **bez FK**. |
| `expected_endpoint_version` | UUID | Tak | — | Oczekiwana wersja poprzedniej trasy; bez FK. |
| `expected_owner_id` | UUID | Tak | — | Oczekiwany poprzedni właściciel; **bez FK**. |
| `nonce_hash` | CHAR(64) | Nie | — | Hash dowodu do sprawdzenia potwierdzenia. |
| `encrypted_nonce` | TEXT | Tak | — | AES-GCM nonce do ponownej wysyłki, usuwany po zakończeniu. |
| `created_at` | TIMESTAMPTZ | Nie | — | Początek próby ustalony przez backend. |
| `expires_at` | TIMESTAMPTZ | Nie | — | Koniec ważności dowodu. |
| `status` | VARCHAR(16) | Nie | `'PENDING'` | `PENDING`, `CONFIRMED`, `EXPIRED`, `REJECTED`. |
| `confirmed_endpoint_id` | UUID | Tak | — | Wynik potwierdzenia; **bez FK**. |
| `attempt_count` | INTEGER | Nie | `0` | Liczba przejęć do wysyłki. |
| `next_attempt_at` | TIMESTAMPTZ | Nie | `clock_timestamp()` | Termin kolejnej próby wysłania. |
| `locked_until` | TIMESTAMPTZ | Tak | — | Koniec dzierżawy workera. |
| `lock_token` | UUID | Tak | — | Token konkretnego przejęcia zadania. |
| `last_error` | VARCHAR(64) | Tak | — | Kontrolowany kod ostatniego wyniku dostawcy/obsługi. |
| `delivery_finished` | BOOLEAN | Nie | `FALSE` | Czy zakończono wysyłki; nie oznacza samo w sobie potwierdzonego właściciela. |

UNIQUE `(device_id, request_id)`. CHECK: `expires_at > created_at`, liczba prób ≥0,
trzy `expected_*` występują razem albo wszystkie są NULL; `PENDING` wymaga
`encrypted_nonce`, a `CONFIRMED` — `confirmed_endpoint_id`. Para
`locked_until/lock_token` jest razem NULL albo razem nie-NULL, a blokada może
istnieć tylko dla `PENDING`. W przeciwieństwie do głównego outbox nie ma tu
osobnego statusu `PROCESSING`: przetwarzanie opisuje dzierżawa.

Indeksy `ix_push_binding_pending(next_attempt_at, expires_at)` i
`ix_push_binding_token(token_hash)` są częściowe, **WHERE status='PENDING'**.
`CHAR(64)` ma stałą długość, lecz nie ma w tej tabeli SQL CHECK formatu hex;
format zapewnia serwis. Powodzenie HTTP do Pushy może ustawić `delivery_finished`
przy nadal `PENDING`: dopiero prawidłowy powrót nonce z telefonu zmienia status
na `CONFIRMED`. Wyczerpanie dostaw nie oznacza automatycznie odebrania dowodu.

### `push_binding_rate_limits`

Trwałe wiadro tokenów dla **adresu Pushy**, wspólne dla prób z różnych instalacji.

| Kolumna | Typ | NULL | Domyślnie | Znaczenie |
| --- | --- | --- | --- | --- |
| `token_hash` | CHAR(64) | Nie | — | PK: hash adresu Pushy. Nie jest FK. |
| `available_tokens` | INTEGER | Nie | — | Pozostałe całe jednostki budżetu; CHECK ≥0. |
| `refilled_at` | TIMESTAMPTZ | Nie | — | Kotwica naliczania uzupełnień. |
| `updated_at` | TIMESTAMPTZ | Nie | `clock_timestamp()` | Ostatnie zużycie budżetu; używane przy sprzątaniu. |

Nowy wpis dostaje pojemność z konfiguracji, domyślnie 3. Każdy pełny interwał
`PUSH_BINDING_TOKEN_REFILL` (domyślnie 1 min) dodaje **jedną** jednostkę, do
pojemności. Repozytorium używa `floor`, zachowuje niedokończoną część interwału,
a po osiągnięciu pełnej pojemności przesuwa kotwicę do bieżącego czasu.
To nie jest reset całego limitu co minutę ani ciągłe pole ułamkowe jak niżej
w limitach szkolnych. SQL nie ogranicza górnej pojemności; robi to repozytorium.
Brak FK i indeksów dodatkowych.

### `membership_push_route_releases`

Zachowana tabela audytu **historycznego ręcznego zwalniania tras**. Obecne
automatyczne przejęcie po challenge nie oznacza istnienia takiej akcji w panelu.

| Kolumna | Typ | NULL | Domyślnie | Znaczenie |
| --- | --- | --- | --- | --- |
| `id` | UUID | Nie | `gen_random_uuid()` | PK rekordu audytu. |
| `device_id` | UUID | Nie | — | FK → `devices.id`. |
| `administrator_username` | VARCHAR(255) | Nie | — | Nazwa wykonującego administratora; nie FK do kont. |
| `created_at` | TIMESTAMPTZ | Nie | `CURRENT_TIMESTAMP` | Moment historycznej operacji. |

CHECK niepustej nazwy administratora. Indeks
`membership_push_route_releases_device_idx(device_id, created_at)`.
Ta tabela nie jest ogólnym logiem wszystkich operacji administracyjnych.

## Alarmy, polecenia i dostawy

### `alarm_categories`

| Kolumna | Typ | NULL | Domyślnie | Znaczenie |
| --- | --- | --- | --- | --- |
| `id` | SMALLINT | Nie | — | PK kategorii. |
| `name` | VARCHAR(64) | Nie | — | UNIQUE, niepusta nazwa. |
| `message` | TEXT | Nie | — | Niepusty komunikat kopiowany do alarmu. |
| `threat_level` | SMALLINT | Nie | — | CHECK zakresu 0–3. |
| `system_code` | VARCHAR(32) | Tak | — | UNIQUE, kod do wyszukania kategorii systemowej. |

V2 zawiera **jeden** rekord: `id=1`, `system_code=SCHOOL_TEST`,
`name=Alarm testowy (system 1)`, `message=Alarm testowy — to tylko próba.`,
`threat_level=0`. Słownik nie ma obecnie wdrożonego zestawu rzeczywistych zagrożeń.
CHECK nazwy i wiadomości wymaga niepustej wartości po `btrim`; `system_code`
nie ma dodatkowego CHECK niepustości. Brak dodatkowych indeksów poza PK/UNIQUE.

### `alarm_history`

Rekord logicznego alarmu, wspólny dla wszystkich odbiorców szkoły.

| Kolumna | Typ | NULL | Domyślnie | Znaczenie |
| --- | --- | --- | --- | --- |
| `id` | UUID | Nie | `gen_random_uuid()` | PK alarmu; `alarmId` API. |
| `school_id` | UUID | Nie | — | FK → `schools.id`. |
| `alarm_category_id` | SMALLINT | Nie | — | FK → `alarm_categories.id`. |
| `message` | TEXT | Nie | — | Snapshot komunikatu, niezależny od późniejszych zmian słownika. |
| `triggered_by_device_id` | UUID | Tak | — | FK → `devices.id`, **ON DELETE SET NULL**. |
| `started_at` | TIMESTAMPTZ | Nie | `CURRENT_TIMESTAMP` | Początek alarmu. |
| `expires_at` | TIMESTAMPTZ | Nie | — | Koniec ważności samego alarmu. |
| `cancelled_at` | TIMESTAMPTZ | Tak | — | Moment odwołania. |
| `cancelled_by_device_id` | UUID | Tak | — | FK → `devices.id`, **ON DELETE SET NULL**. |
| `start_event_id` | UUID | Nie | `gen_random_uuid()` | UNIQUE: logiczne zdarzenie START. |
| `cancel_event_id` | UUID | Tak | — | UNIQUE: osobne zdarzenie CANCEL. |
| `revision` | INTEGER | Nie | `1` | 1 — start bez odwołania; 2 — odwołanie. |
| `triggered_by_name` | VARCHAR(201) | Tak | — | Snapshot imienia i nazwiska autora. |

CHECK: niepusta wiadomość, `expires_at > started_at`, odwołanie nie wcześniej
niż start, brak autora odwołania bez daty odwołania. Spójność rewizji wymaga:

- `revision=1`, `cancelled_at=NULL`, `cancel_event_id=NULL`; albo
- `revision=2`, `cancelled_at` i `cancel_event_id` nie-NULL.

Autor odwołania może zostać NULL po usunięciu urządzenia. Nie ma fizycznej
kolumny `status`: zapytanie wylicza **CANCELLED**, gdy jest `cancelled_at`,
inaczej **EXPIRED**, gdy minął `expires_at`, a w przeciwnym razie **ACTIVE**.
Wygaśnięcie nie tworzy rewizji 3 ani osobnego zdarzenia odwołania.

Indeksy dodatkowe:

- `alarm_history_school_started_at_idx(school_id, started_at DESC)`;
- `alarm_history_triggered_by_device_idx(triggered_by_device_id)`
  WHERE autor nie-NULL;
- `alarm_history_cancelled_by_device_idx(cancelled_by_device_id)`
  WHERE autor nie-NULL.

`start_event_id` i `cancel_event_id` są unikalne każde w swojej kolumnie;
schemat nie ma jednego wspólnego unikalnego indeksu wszystkich rodzajów zdarzeń.
Regułę najwyżej jednego aktywnego testu w szkole egzekwuje serwis pod blokadą szkoły,
nie częściowy UNIQUE na tej tabeli.

### `notification_outbox`

Jedno zadanie wysyłki do **jednej konkretnej trasy**. Zawiera własne testy telefonu
oraz START/CANCEL alarmu szkolnego, nie ACK i nie ciche wskazówki usunięcia.

| Kolumna | Typ | NULL | Domyślnie | Znaczenie |
| --- | --- | --- | --- | --- |
| `id` | UUID | Nie | `gen_random_uuid()` | PK dostawy; dla TEST również publiczne `eventId`. |
| `alarm_history_id` | UUID | Tak | — | FK → `alarm_history.id`; tylko START/CANCEL. |
| `push_endpoint_id` | UUID | Nie | — | FK → `push_endpoints.id`; odbiorca zadania. |
| `event_type` | VARCHAR(16) | Nie | — | `START`, `CANCEL`, `TEST`. |
| `message` | TEXT | Nie | — | Snapshot wysyłanego komunikatu. |
| `status` | VARCHAR(16) | Nie | `'PENDING'` | Stan kolejki, opisany poniżej. |
| `attempt_count` | INTEGER | Nie | `0` | Liczba przejęć do dostawy. |
| `next_attempt_at` | TIMESTAMPTZ | Nie | `CURRENT_TIMESTAMP` | Najwcześniejsza kolejna próba. |
| `locked_until` | TIMESTAMPTZ | Tak | — | Koniec dzierżawy wykonania. |
| `lock_token` | UUID | Tak | — | Token konkretnego wykonania, chroniący przed starym wynikiem HTTP. |
| `accepted_at` | TIMESTAMPTZ | Tak | — | Moment przyjęcia przez Pushy, nie odsłuchu. |
| `last_error` | TEXT | Tak | — | Kod kontrolowanego błędu; typ SQL nie narzuca listy wartości. |
| `created_at` | TIMESTAMPTZ | Nie | `CURRENT_TIMESTAMP` | Pierwotny moment zlecenia. |
| `expires_at` | TIMESTAMPTZ | Nie | — | Koniec okna doręczenia; inny niż ważność alarmu. |
| `request_id` | UUID | Tak | — | Idempotencja własnego TEST; nie START/CANCEL. |
| `provider_message_id` | VARCHAR(128) | Tak | — | Identyfikator odpowiedzi Pushy. |
| `event_id` | UUID | Tak | — | Logiczny START/CANCEL współdzielony przez dostawy; bez FK. |
| `alarm_revision` | INTEGER | Tak | — | Rewizja logicznego alarmu, dla START 1, CANCEL 2. |

Dozwolone statusy: `PENDING`, `PROCESSING`, `ACCEPTED`, `FAILED`, `EXPIRED`,
`SKIPPED`. `ACCEPTED` znaczy przyjęcie przez dostawcę, nie odbiór na telefonie.
`SKIPPED` opisuje utratę aktualności, np. odwołany START lub wyłączoną trasę.

CHECK pilnuje niepustej wiadomości, prób ≥0 i `expires_at > created_at`.
Tylko `PROCESSING` ma oba pola dzierżawy; poza nim oba są NULL.
Tylko `ACCEPTED` ma `accepted_at`, nie wcześniejsze niż `created_at`.
Prawidłowe kombinacje zapisywane przez backend są następujące:

| Typ | `alarm_history_id` | `request_id` | `event_id` | `alarm_revision` |
| --- | --- | --- | --- | --- |
| TEST | NULL | Wymagane | NULL | NULL |
| START | Wymagane | NULL | Wymagane | 1 |
| CANCEL | Wymagane | NULL | Wymagane | 2 |

CHECK wymusza rodzaj źródła i obecność `event_id`, ale ma słabszą ochronę
`alarm_revision` dla START/CANCEL: kolumna dopuszcza NULL, a porównanie
`alarm_revision = 1` lub `= 2` daje wtedy UNKNOWN, które PostgreSQL akceptuje.
Bezpośredni INSERT z pozostałymi poprawnymi polami i rewizją NULL może więc
przejść ten CHECK. Repozytorium zapisuje odpowiednio 1 lub 2; nie oznacza to
dodatkowego `NOT NULL` w obecnym schemacie. Dla TEST CHECK wymaga rewizji NULL.

UNIQUE `(alarm_history_id, push_endpoint_id, event_type)` zapobiega podwójnej
szkolnej dostawie danego rodzaju na tę trasę. Dla TEST NULL nie wystarcza;
osobny unikalny indeks częściowy
`notification_outbox_test_request_unique(push_endpoint_id, request_id)`
WHERE `event_type='TEST'` zabezpiecza próby własne. Serwis dodatkowo wyszukuje
wcześniejszy test dla instalacji również po zmianie trasy.

Pozostałe indeksy:

- `notification_outbox_pending_idx(next_attempt_at, created_at)`
  WHERE `status='PENDING'`;
- `notification_outbox_processing_idx(locked_until)` WHERE `status='PROCESSING'`;
- `notification_outbox_endpoint_id_idx(push_endpoint_id)`;
- `notification_outbox_event_id_idx(event_id)`.

### `school_alarm_commands`

Trwały wynik komendy nauczyciela, odrębny od bieżącego stanu alarmu i każdej dostawy.

| Kolumna | Typ | NULL | Domyślnie | Znaczenie |
| --- | --- | --- | --- | --- |
| `device_id` | UUID | Nie | — | Część PK i FK → `devices.id`. |
| `request_id` | UUID | Nie | — | Część PK; UUID polecenia klienta. |
| `action` | VARCHAR(8) | Nie | — | CHECK `START` lub `CANCEL`. |
| `alarm_id` | UUID | Nie | — | FK → `alarm_history.id`. |
| `event_id` | UUID | Nie | — | Zdarzenie wynikowe; **bez FK**. |
| `status` | VARCHAR(16) | Nie | — | Snapshot wyniku `ACTIVE` lub `CANCELLED`. |
| `revision` | INTEGER | Nie | — | CHECK 1 lub 2. |
| `queued_recipients` | INTEGER | Nie | — | Liczba zapisanych adresatów, CHECK ≥0. |
| `expires_at` | TIMESTAMPTZ | Nie | — | Termin zwrócony w wyniku komendy. |
| `created_at` | TIMESTAMPTZ | Nie | `CURRENT_TIMESTAMP` | Zapis wyniku. |

PK `(device_id, request_id)` oznacza wspólny zakres UUID dla START i CANCEL
tej instalacji. Ponowienie tej samej komendy zwraca zapisany wynik, a użycie UUID
do innej komendy daje konflikt. Własny test Pushy jest w osobnym zakresie outbox.
`status=ACTIVE` w dawnej odpowiedzi START nie zmienia się tylko dlatego, że alarm
później odwołano lub wygasł. Aktualny stan bierze się z `alarm_history`.
SQL dopuszcza niezależnie wartości `action/status/revision`; ich zgodne kombinacje
i zgodność szkoły instalacji z alarmem sprawdza serwis. Brak indeksów dodatkowych.

### `school_alarm_rate_limits`

Trwałe limity logicznych komend — osobne wiadro START i CANCEL dla instalacji.

| Kolumna | Typ | NULL | Domyślnie | Znaczenie |
| --- | --- | --- | --- | --- |
| `device_id` | UUID | Nie | — | Część PK i FK → `devices.id`. |
| `action` | VARCHAR(8) | Nie | — | Część PK, CHECK `START` lub `CANCEL`. |
| `tokens` | DOUBLE PRECISION | Nie | — | Pozostały budżet, również ułamkowy; CHECK ≥0. |
| `refilled_at` | TIMESTAMPTZ | Nie | — | Czas ostatniego zapisanego naliczenia. |

PK `(device_id, action)`. Brak indeksów dodatkowych. Repozytorium oblicza
`min(capacity, tokens + max(0, elapsed_seconds) / refill_seconds)`, a po zaakceptowaniu
komendy zapisuje wynik minus 1 i bieżący czas bazy. Domyślnie START ma pojemność 3
i **jedną** nową jednostkę na minutę, CANCEL pojemność 6 i jedną na 10 sekund.
Nowy wpis startuje pełny. To uzupełnianie ciągłe, nie reset całego wiadra co minutę.
Przy braku jednostki zwracany czas oczekiwania jest zaokrąglany w górę.

Pojemność i szybkość wynikają z konfiguracji, nie kolumn tabeli; CHECK nie ogranicza
górnego stanu do skonfigurowanej pojemności. Limity HTTP działają oddzielnie,
w pamięci procesu — nie są w tej tabeli. Szczegóły: [bezpieczeństwo](bezpieczenstwo.md).

### `notification_receipts`

Idempotentne potwierdzenia etapów szkolnej sygnalizacji z telefonu.

| Kolumna | Typ | NULL | Domyślnie | Znaczenie |
| --- | --- | --- | --- | --- |
| `device_id` | UUID | Nie | — | Część PK i FK → `devices.id`. |
| `event_id` | UUID | Nie | — | Część PK, zdarzenie; **bez FK**. |
| `source` | VARCHAR(8) | Nie | — | Część PK, CHECK `PUSH` lub `SYNC`. |
| `stage` | VARCHAR(16) | Nie | — | Część PK, CHECK `RECEIVED` lub `POSTED`. |
| `received_at` | TIMESTAMPTZ | Nie | `CURRENT_TIMESTAMP` | Czas przyjęcia ACK przez backend, nie zegar telefonu. |

PK `(device_id, event_id, source, stage)` pozwala oddzielnie zapisać oba etapy
oraz źródła. Ponowne INSERT używa `ON CONFLICT DO NOTHING`, więc nie przesuwa
pierwszego czasu. Indeks `notification_receipts_event_id_idx(event_id)`.
Serwis weryfikuje uprawnienie do wskazanego zdarzenia: PUSH przez dostawę tej
instalacji, SYNC również przez historię jej szkoły. Sam UUID nie jest zgodą.
Własny `alarm_test` obecnego klienta nie wysyła tych szkolnych ACK.
`POSTED` oznacza przekazanie powiadomienia Androidowi; nie potwierdza banera,
odsłuchu ani reakcji człowieka. Nie ma kolumny „usłyszał”.

### `mobile_state_outbox`

Osobna kolejka cichego `state_changed`, dodana w V3. Zachowuje adres do wysyłki
także po usunięciu urządzenia lub szkoły. **Nie ma żadnego FK** — celowo.

| Kolumna | Typ | NULL | Domyślnie | Znaczenie |
| --- | --- | --- | --- | --- |
| `id` | UUID | Nie | — | PK i `event_id` wskazówki, nadawane przez serwis. |
| `device_id` | UUID | Nie | — | Snapshot zakresu instalacji; bez FK. |
| `school_id` | UUID | Nie | — | Snapshot zakresu szkoły; bez FK. |
| `encrypted_token` | TEXT | Tak | — | Zaszyfrowany adres Pushy, tylko do zakończenia dostawy. |
| `created_at` | TIMESTAMPTZ | Nie | — | Początek ważności wskazówki. |
| `expires_at` | TIMESTAMPTZ | Nie | — | Koniec okna dostawy. |
| `status` | VARCHAR(16) | Nie | `'PENDING'` | `PENDING`, `PROCESSING`, `ACCEPTED`, `FAILED`, `EXPIRED`. |
| `attempt_count` | INTEGER | Nie | `0` | Liczba przejęć do wysyłki; CHECK ≥0. |
| `next_attempt_at` | TIMESTAMPTZ | Nie | `CURRENT_TIMESTAMP` | Termin ponowienia. |
| `locked_until` | TIMESTAMPTZ | Tak | — | Koniec dzierżawy. |
| `lock_token` | UUID | Tak | — | Token konkretnego wykonania. |
| `last_error` | VARCHAR(64) | Tak | — | Kod błędu/wyniku. |

CHECK: termin końcowy po początku; przy `PENDING/PROCESSING` szyfrogram
jest wymagany i zaczyna się od `v1:`, a w każdym stanie końcowym musi być NULL.
Tylko `PROCESSING` ma oba pola dzierżawy; poza nim są NULL.
Brak `SKIPPED`: utrata rekordu instalacji nie unieważnia celu tej wskazówki.
Indeksy częściowe:
`mobile_state_outbox_pending_idx(next_attempt_at, created_at)` WHERE `PENDING`,
`mobile_state_outbox_processing_idx(locked_until)` WHERE `PROCESSING`.

Wskazówka nie jest poleceniem bezwarunkowego wylogowania. Po jej odebraniu telefon
sprawdza dostęp przez uwierzytelnione API. Zakończenie zadania usuwa adres
z `encrypted_token`, ale nie kasuje automatycznie całego wiersza historii.

## Administrator i historia migracji

### `system_admin_mfa`

Trwały drugi składnik konta systemowego, oddzielony od uczniów/nauczycieli.

| Kolumna | Typ | NULL | Domyślnie | Znaczenie |
| --- | --- | --- | --- | --- |
| `username` | VARCHAR(255) | Nie | — | PK, zgodne z nazwą konfigurowanego konta panelu. |
| `encrypted_secret` | TEXT | Nie | — | Szyfrogram sekretu TOTP, nie jawny sekret ani hash. |
| `enabled_at` | TIMESTAMPTZ | Nie | `CURRENT_TIMESTAMP` | Włączenie drugiego składnika. |
| `last_used_step` | BIGINT | Nie | — | Ostatni przyjęty krok TOTP; zabezpieczenie przed powtórzeniem kodu. |

CHECK niepustej nazwy i szyfrogramu oraz `last_used_step >= 0`.
Brak dodatkowych indeksów/FK. Konto hasłowe jest konfigurowane przez środowisko,
nie przez osobną tabelę użytkowników. Sesje przeglądarki również nie są tutaj.
Pierwszy enrollment używa `ON CONFLICT DO NOTHING`. Kolejny poprawny kod
jest przyjmowany atomowym UPDATE tylko gdy pasują nazwa i szyfrogram, a nowy krok
jest większy od `last_used_step`.

Sekret TOTP jest szyfrowany AES-GCM kluczem `ADMIN_MFA_ENCRYPTION_KEY` spoza bazy.
Ta sama nazwa klucza wdrożenia jest używana także przez oddzielne, domenowane
protokoły szyfrowania nonce i cichych tras. Backup bez właściwej wersji klucza
nie przywraca działania tych danych. [Opis 2FA](bezpieczenstwo.md).

### `flyway_schema_history`

Tabela techniczna jest tworzona przez Flyway, a nie przez V1. Poniższy układ
sprawdzono w lokalnych źródłach adaptera PostgreSQL **Flyway 12.4.0**;
wersję zarządza Spring Boot. Po aktualizacji Flyway nie należy zakładać,
że ten opis zastępuje układ faktycznie użytego adaptera.

| Kolumna | Typ | NULL | Domyślnie | Znaczenie |
| --- | --- | --- | --- | --- |
| `installed_rank` | INTEGER | Nie | — | PK, kolejność zastosowania wpisów. |
| `version` | VARCHAR(50) | Tak | — | Wersja migracji; NULL m.in. dla niektórych rodzajów wpisów technicznych. |
| `description` | VARCHAR(200) | Nie | — | Opis migracji. |
| `type` | VARCHAR(20) | Nie | — | Typ migracji/wpisu Flyway. |
| `script` | VARCHAR(1000) | Nie | — | Nazwa zastosowanego skryptu. |
| `checksum` | INTEGER | Tak | — | Suma kontrolna, gdy dany rodzaj migracji ją ma. |
| `installed_by` | VARCHAR(100) | Nie | — | Użytkownik bazy wykonujący migrację. |
| `installed_on` | TIMESTAMP | Nie | `now()` | Czas zastosowania; tutaj **bez strefy czasowej**. |
| `execution_time` | INTEGER | Nie | — | Czas wykonania w milisekundach. |
| `success` | BOOLEAN | Nie | — | Wynik zastosowania. |

PK `flyway_schema_history_pk(installed_rank)` i indeks
`flyway_schema_history_s_idx(success)`. Brak FK do tabel aplikacji.
W zwykłej świeżej bazie mają być udane wersje 1, 2, 3; wpisów nie edytuje się
ręcznie, aby wymusić pozorną zgodność zmienionego SQL. Walidacja checksum
jest częścią ochrony migracji. Schemat zmienia się kolejnymi plikami V4+,
zamiast przepisywania już zastosowanej V1.

## Transakcje, blokady i idempotencja

| Operacja | Wspólny zapis i zabezpieczenie |
| --- | --- |
| Join nauczyciela | Osoba, instalacja i opcjonalny wynik próby join w jednej transakcji. Blokada transakcyjna `pg_advisory_xact_lock` dla `requestId` zapobiega dwóm instalacjom z tego samego retry. Szkoła i zaproszenie są chronione przed równoczesnym usunięciem. |
| START | Blokada szkoły i aktywnego urządzenia nauczyciela, kontrola istniejącego wyniku komendy, aktywnego testu i budżetu; wspólny commit alarmu, dostaw i wyniku komendy. |
| CANCEL | Te same zasady zakresu, zmiana rewizji alarmu, unieważnienie oczekujących/przetwarzanych START, nowe dostawy CANCEL i zapis wyniku komendy w jednej transakcji. |
| Własny TEST | Blokada aktywnej instalacji i sprawdzenie wyniku `requestId`; zadanie dla aktualnej trasy bez tworzenia szkolnego alarmu. |
| Challenge / potwierdzenie trasy | Blokada transakcyjna hash-adresu Pushy, potem szkół i instalacji w ustalonej kolejności; kontrola aktualnego właściciela/wersji i dowodu, zmiana tras i dostępu atomowo. |
| Przejęcie zadania | `FOR UPDATE ... SKIP LOCKED`, status/dzierżawa, losowy `lock_token` i zwiększenie prób; krótka transakcja. Wywołanie HTTPS dostawcy poza nią. |
| Zakończenie dostawy | Warunkowy UPDATE tylko przy nadal odpowiednim statusie, pasującym tokenie i ważnej dzierżawie. Obca/stara odpowiedź HTTP nie potwierdza nowego przejęcia. |
| ACK | PK i `ON CONFLICT DO NOTHING`; weryfikacja dostępu przed zapisem. |
| TOTP | Warunkowy UPDATE kroku; równoczesne użycia tego samego kodu nie przechodzą dwukrotnie. |
| Usuwanie | Jawna kolejność kasowania dzieci pod blokadami szkoła → instalacje. Snapshoty cichej wskazówki zapisane przed kasowaniem w tej samej transakcji. |

Stan `PROCESSING` i `locked_until` są mechanizmem odzyskiwania po restarcie,
nie długą blokadą SQL trzymaną przez czas HTTP. Retry zachowuje logiczny event
i pierwotne czasy; nie tworzy nowego alarmu i nie wydłuża TTL.
Sam `lock_token` nie jest sekretem użytkownika ani potwierdzeniem odebrania push.

Budzenie kolejki następuje po commicie, więc worker nie próbuje wysłać rekordu,
który potem wycofano. Pusta kolejka nie jest stale odpytywana, a rekordy `next_attempt_at`,
`locked_until` i `expires_at` wyznaczają jednorazowe timery. Ręczny INSERT SQL
nie emituje zdarzenia aplikacji; ta architektura zakłada obecnie jedną aktywną
instancję backendu. [Szczegóły outbox](przeplywy-danych.md#6-outbox-dostawca-i-odzyskiwanie).

UUID komendy START/CANCEL jest unikalny w zakresie instalacji, UUID próby join
globalnie w tabeli prób, a UUID challenge w parze z instalacją. To odrębne zakresy.
`alarmId`, logiczne `eventId`, UUID zadania outbox, `requestId` i `lock_token`
pełnią różne role; nie powinny być używane zamiennie.

## Usuwanie, retencja i dane wrażliwe

### Opuszczenie szkoły a fizyczne usunięcie

**Leave** nie kasuje od razu wiersza urządzenia: ustawia `api_token_hash=NULL`,
wyłącza jego aktywne trasy ze zmianą wersji, odrzuca oczekujące challenge
i pomija niewysłane/przetwarzane dostawy. Historyczne alarmy i polecenia pozostają.

**Usunięcie instalacji w panelu** jawnie usuwa jej ACK, komendy, limity szkolne,
próby join, historyczne zwolnienia tras, outbox i endpointy, następnie urządzenie.
Challenge kasuje FK `ON DELETE CASCADE`. Osoba jest usuwana tylko, gdy nie wskazuje
jej już żadne inne urządzenie. Historia szkolnych alarmów zostaje, FK autorów
zmieniają się na NULL. Tekst `triggered_by_name` nie jest przez to automatycznie wymazywany.

**Usunięcie szkoły** usuwa jej członkostwa, osoby, zaproszenia, alarmy i powiązane
komendy/dostawy/ACK w ustalonej kolejności. Pozostałe szkoły i słowniki zostają.
Nie jest to jedno `DELETE schools` z automatycznym `CASCADE` na wszystkich relacjach.
`mobile_state_outbox` celowo przetrwa tę operację, aby wysłać wskazówkę.
Niezależny limit po hashu tokenu Pushy też nie ma FK do szkoły i jest sprzątany
według własnych zasad. Usunięcie samego zaproszenia nie zmienia urządzeń.

### Co jest automatycznie sprzątane

| Dane | Obecne zachowanie |
| --- | --- |
| Challenge | Po potwierdzeniu/odrzuceniu/wygaśnięciu usuwany jest `encrypted_nonce`. Zakończone wpisy są usuwane partiami, gdy ich `created_at` jest starsze od `PUSH_BINDING_RETENTION`, domyślnie 1 dnia. To nie jest dzień od momentu zakończenia. |
| Wiadra adresów Pushy | Sprzątanie nieużywanych wpisów po `updated_at`, z okresem co najmniej `max(retention, tokenRefill × tokenCapacity)`. Domyślnie co najmniej 1 dzień. |
| Ciche wskazówki | W każdym stanie końcowym znika szyfrogram adresu. Brak automatycznego usuwania wszystkich zakończonych wierszy w tym repozytorium. |
| Główny outbox | Rekord zmienia status przy końcu TTL, limicie prób, nieaktualnej trasie itp. Nie ma ogólnego automatycznego purge całej historii dostaw. |
| Alarmy, polecenia, ACK, join i MFA | Nie mają ogólnego TTL usuwającego historię. Obowiązują operacje domenowe/usuwanie i przyszła polityka retencji. |
| QR | `expires_at` blokuje nowe dołączenie; samo wygaśnięcie nie oznacza fizycznego DELETE ani odebrania wydanego dostępu. |

Sprzątanie challenge odbywa się przy pracy/odzyskiwaniu kolejki i starcie,
w ograniczonych partiach; nie jest osobnym stałym zegarem kasującym rekord
dokładnie po upływie retencji. Limit `recentLimit` API i czas wyświetlania
„Alarm odwołany” ograniczają wynik/prezentację, nie retencję fizycznych tabel.

### Ochrona danych i granice zapisu

| Zapisane w bazie | Czego to nie oznacza |
| --- | --- |
| Hash Bearera i sekretu odzyskania | Baza nie przechowuje jawnego Bearera ani sekretu join. Hash nie zastępuje jednak ochrony samej bazy. |
| Jawny kod QR i token Pushy | Są potrzebne do ponownego pokazania zaproszenia/wysyłki. Nie wolno nazywać całej bazy magazynem samych hashy. |
| Szyfrogram TOTP, nonce i cichej trasy | Klucz jest poza bazą; kopia wymaga ochrony i zachowania właściwego klucza osobno. |
| Imię/nazwisko nauczyciela oraz snapshot autora alarmu | Brak danych osoby ucznia nie czyni identyfikatorów instalacji i historii całkowicie anonimowymi. |
| Status dostawcy i ACK | Nie ma dowodu odsłuchu ani reakcji człowieka. |

W bazie nie ma stanu suwaków Androida, pełnej historii odsłuchów testera,
zdalnego odczytu wszystkich zgód OEM, hasła użytkownika telefonu, wszystkich
sesji przeglądarki ani limitów HTTP procesu. Diagnostyka `remoteAudio` pozostaje
wynikiem telefonu, nie rekordem w `notification_receipts`.
Secret API Key Pushy i klucz szyfrowania MFA należą do środowiska backendu,
nie do tych tabel. Panel maskuje wrażliwe kolumny; nie zmienia to ich zawartości
w kopii PostgreSQL. Retencja, dostęp do backupów i dane u Pushy wymagają osobnej
procedury operatora opisanej w [bezpieczeństwie](bezpieczenstwo.md).

## Granice integralności schematu

Migracje chronią PK, FK i wskazane CHECK, lecz nie stanowią całej logiki domeny:

- zgodność szkoły osoby i urządzenia jest FK; zgodność szkoły autora alarmu
  i alarmu sprawdza serwis, bo FK autora nie zawiera `school_id`;
- tylko nauczyciel może START/CANCEL według autoryzacji aplikacji; SQL nie ma
  reguły sprawdzającej rolę każdej operacji bezpośrednio w `alarm_history`;
- jeden aktywny test szkoły i poprawne kombinacje komendy są warunkami transakcji,
  nie kompletem dodatkowych UNIQUE/CHECK;
- `notification_outbox.event_id`, `school_alarm_commands.event_id` i
  `notification_receipts.event_id` są powiązaniami logicznymi, bez FK do zdarzeń;
- nullable `notification_outbox.alarm_revision` może przejść CHECK jako UNKNOWN
  dla START/CANCEL; backend zapisuje właściwą rewizję, lecz sam SQL nie zabrania NULL;
- `expected_*` i `confirmed_endpoint_id` challenge przechowują oczekiwany/wynikowy
  snapshot bez FK, dzięki czemu stare dowody można porównać z aktualnym stanem;
- brak FK `mobile_state_outbox` jest potrzebny do zawiadomienia po usunięciu;
  nie powinno się go dodawać bez przeprojektowania tego przepływu;
- formatu hashy challenge/limitu Pushy, maksymalnej pojemności wiader,
  limitu długości komunikatu push i pełnej normalizacji nazw pilnuje kod;
- TTL wiadomości, ważność alarmu, ważność challenge, dzierżawa i retencja
  to różne terminy, mimo że wszystkie są datami/czasami.

Bezpośredni zapis SQL może ominąć część tych reguł i nie obudzić workera.
Nowe operacje należy projektować razem z transakcjami, indeksami, autoryzacją
i emisją zdarzenia po commicie, a nowe zmiany schematu dodawać migracją.

## Źródła implementacji

- [Migracje V1–V3](../backend/src/main/resources/db/migration),
  [POM i zależność Flyway](../backend/pom.xml),
  [konfiguracja Spring/Flyway](../backend/src/main/resources/application.properties).
- [DeviceRepository](../backend/src/main/java/pl/schoolalarm/backend/repository/DeviceRepository.java),
  [PersonRepository](../backend/src/main/java/pl/schoolalarm/backend/repository/PersonRepository.java),
  [MembershipJoinRepository](../backend/src/main/java/pl/schoolalarm/backend/repository/MembershipJoinRepository.java),
  [MembershipJoinRecovery](../backend/src/main/java/pl/schoolalarm/backend/service/MembershipJoinRecovery.java).
- [SchoolAlarmRepository](../backend/src/main/java/pl/schoolalarm/backend/repository/SchoolAlarmRepository.java),
  [SchoolAlarmService](../backend/src/main/java/pl/schoolalarm/backend/service/SchoolAlarmService.java),
  [PushOutboxRepository](../backend/src/main/java/pl/schoolalarm/backend/repository/PushOutboxRepository.java).
- [PushEndpointRepository](../backend/src/main/java/pl/schoolalarm/backend/repository/PushEndpointRepository.java),
  [PushBindingRepository](../backend/src/main/java/pl/schoolalarm/backend/repository/PushBindingRepository.java),
  [MobileStatePushRepository](../backend/src/main/java/pl/schoolalarm/backend/repository/MobileStatePushRepository.java).
- [MfaRepository](../backend/src/main/java/pl/schoolalarm/backend/repository/MfaRepository.java),
  [MfaService](../backend/src/main/java/pl/schoolalarm/backend/service/MfaService.java),
  [AdminDeletionRepository](../backend/src/main/java/pl/schoolalarm/backend/repository/AdminDeletionRepository.java),
  [AdminDeletionService](../backend/src/main/java/pl/schoolalarm/backend/service/AdminDeletionService.java).
