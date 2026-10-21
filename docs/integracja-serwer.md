# Integracja aplikacji Android z serwerem

Stan kodu: **21.10.2026**. Publiczna konfiguracja telefonu wskazuje
`https://school-alarm-backend.onrender.com`. Zmiany opisane poniżej są przygotowane
w repozytorium; wymagają wdrożenia tej wersji backendu i instalacji nowego APK.

## Co robi aplikacja

1. Skanuje kod QR wygenerowany w panelu. QR zawiera sam losowy kod, bez adresu API.
2. Pobiera z serwera szkołę i rolę. Nauczyciel podaje także imię oraz nazwisko.
3. Dołącza do szkoły i zapisuje poświadczenia w magazynie szyfrowanym AES-GCM;
   klucz pozostaje w Android Keystore. Zwykły cache wcześniejszej demonstracji
   nie jest traktowany jako uwierzytelniona instalacja.
4. Po uruchomieniu odtwarza przypisanie przez API. Brak internetu zachowuje ostatnie
   dane, ale ekran pokazuje brak aktualnego potwierdzenia z serwera.
5. Po świadomym włączeniu odbioru przypisuje token Pushy do swojej instalacji.
6. W ustawieniach można sprawdzić lokalną sygnalizację i osobno wysłać z serwera
   próbę na własny telefon. Odbiór jest powiązany z identyfikatorem tej próby.
7. Nauczyciel na ekranie głównym ma **Wyślij alarm testowy** i **Odwołaj alarm**.
   Rozpoczęcie wymaga potwierdzenia, ponieważ może uruchomić dźwięk i wibracje
   na wszystkich dołączonych telefonach szkoły.
8. Uczeń widzi **Brak alarmu**, **Alarm testowy** albo **Alarm odwołany**.
   Po czasie `SCHOOL_ALARM_CANCELLED_DISPLAY_TTL` od odwołania kafelek wraca do
   **Brak alarmu**. Zmienia się tylko prezentacja; historia i synchronizacja odwołania
   pozostają zachowane. Wygaśnięcie aktywnego alarmu również przywraca **Brak alarmu**.
   Bez sieci widok korzysta z ostatniego znanego stanu i zapamiętanego czasu prezentacji.
9. Opuszczenie szkoły zachowuje potwierdzenie po pięciu sekundach. Serwer unieważnia
   token API i wyłącza trasy. Przy braku internetu aplikacja wyłącza lokalny odbiór
   i zachowuje chronione dane potrzebne do dokończenia operacji.

Widgety i iOS nie należą do tej zmiany. Szkolny przycisk dotyczy jednoznacznie
**alarmu testowego**; nie uruchamia dowolnej kategorii rzeczywistego zagrożenia.

## Wdrożenie backendu na Render

1. Przed aktualizacją wyeksportuj bazę i zachowaj odpowiadający jej
   `ADMIN_MFA_ENCRYPTION_KEY` w bezpiecznym miejscu. Nie wklejaj sekretów do czatu.
2. Obecny zestaw migracji to `V1__create_schema.sql`, `V2__seed_dictionaries.sql`
   oraz `V3__mobile_state_outbox.sql`. Baza z obecnymi `V1` i `V2` aktualizuje się
   automatycznie przez `V3`, bez resetu i bez utraty danych.
   **Przejście z dawnej historii `V1`–`V15` wymaga resetu testowej bazy przy
   zatrzymanym backendzie** według [instrukcji resetu](reset-bazy-render.md).
   Dopiero na pustej bazie uruchom obraz z nowym zestawem. Nie uruchamiaj starego
   obrazu po resecie i nie używaj `repair` do omijania niezgodności historii.
3. Zachowaj dotychczasowe sekrety bazy, panelu, MFA oraz `PUSHY_SECRET_API_KEY`.
   Nowa funkcjonalność nie wymaga nowego klucza konta Pushy.
4. Parametry publiczne opisuje `.env.example`; w Render ustawiasz je w
   **Environment**. Wartości domyślne pozwalają zacząć testy bez przepisywania całej tabeli.
5. Sprawdź start i dwie zakończone migracje Flyway (wersja końcowa `2`). Po resecie
   skonfiguruj ponownie 2FA, utwórz szkołę i QR; telefony muszą ponownie dołączyć.
   Dopiero potem sprawdzaj aplikację zależną od nowych endpointów.

| Parametr | Domyślnie | Znaczenie |
| --- | --- | --- |
| `SCHOOL_ALARM_TTL` | `10m` | Ważność szkolnego alarmu testowego. |
| `SCHOOL_ALARM_DELIVERY_TTL` | `120s` | Ważność wiadomości rozpoczęcia. |
| `SCHOOL_ALARM_CANCEL_DELIVERY_TTL` | `120s` | Osobna ważność odwołania. |
| `SCHOOL_ALARM_CANCELLED_DISPLAY_TTL` | `30m` | Czas wyświetlania „Alarm odwołany”, liczony od `cancelledAt`; pełne sekundy od `1s` do `7d`. Po tym czasie kafelek pokazuje „Brak alarmu”. |
| `SCHOOL_ALARM_RECENT_LIMIT` | `20` | Liczba ostatnich zamkniętych alarmów; świeże odwołania potrzebne do synchronizacji nie są obcinane tym limitem. |
| `SCHOOL_ALARM_START_CAPACITY` / `START_REFILL` | `3` / `1m` | Pojemność puli rozpoczęć oraz czas odnowienia jednej jednostki. |
| `SCHOOL_ALARM_CANCEL_CAPACITY` / `CANCEL_REFILL` | `6` / `10s` | Oddzielna pula odwołań i czas odnowienia jednej jednostki. |
| `SCHOOL_ALARM_DELIVERY_CONCURRENCY` | `4` | Maksymalna liczba równoczesnych wysyłek HTTP. |

Odczyt stanu, potwierdzenia i komendy mają dodatkowo osobne limity żądań na
instalację i IP: `SCHOOL_STATUS_*`, `SCHOOL_RECEIPT_*`, `SCHOOL_COMMAND_*`.
Wspólny okres odnowienia tych pul to `PUSH_API_ATTEMPT_WINDOW`.
Limity adresów IP uwzględniają współdzielony adres szkolnego Wi-Fi.
Poprawność adresu klienta za proxy Render trzeba sprawdzić we wdrożeniu.

Render Free może usypiać backend. Mobilka czeka domyślnie do 90 sekund i pozwala
ponowić operację bez tworzenia duplikatów. Podczas uśpienia serwera jego timery
nie wykonują wysyłek. To środowisko testów integracji; rzeczywiste użycie alarmowe
wymaga stale działającego backendu, trwałej bazy, kopii i monitorowania.

## Instalacja i sprawdzenie telefonu

W katalogu `mobile`:

```powershell
flutter run -d 129733e8 --dart-define-from-file=config/server.json
```

Albo przygotuj APK:

```powershell
flutter build apk --debug --dart-define-from-file=config/server.json
```

Wynik: `mobile/build/app/outputs/flutter-apk/app-debug.apk`.
Publiczny adres znajduje się wyłącznie w `mobile/config/server.json`;
zmiana środowiska wymaga zmiany konfiguracji kompilacji. Nie wpisuj tam sekretów.
Wersja release wymaga własnego, prywatnego klucza podpisującego.

Pierwsza próba:

1. Utwórz w panelu szkołę oraz zaproszenia ucznia i nauczyciela.
2. Dołącz telefon jako uczeń, skonfiguruj uprawnienia i włącz odbiór w tle.
3. Wykonaj z aplikacji test połączenia z serwerem na ten telefon.
4. Drugą instalację — np. emulator — dołącz jako nauczyciel z imieniem i nazwiskiem.
5. Nauczyciel wysyła szkolny alarm testowy. Uczeń otrzymuje powiadomienie i widzi alarm.
6. Nauczyciel odwołuje alarm. Uczeń otrzymuje odwołanie, stan zostaje zaktualizowany.
7. Powtórz przy zablokowanym ekranie ucznia, przez LTE, po restarcie aplikacji
   oraz po wyłączeniu i przywróceniu internetu.
8. Sprawdź drugą szkołę: jej instalacja nie może otrzymać tej wysyłki ani odwołać alarmu pierwszej.

Nie wysyłaj próby do istniejącej szkoły z innymi osobami bez uzgodnienia testu.
Testy automatyczne używają oddzielnej bazy i atrap dostawcy; nie wysyłają Pushy na prawdziwe telefony.

## Nowe endpointy i znaczenie wyników

Wszystkie operacje chronione używają `Authorization: Bearer API_TOKEN_INSTALACJI`.
Serwer rozstrzyga szkołę i rolę według tokenu; klient nie podaje odbiorców.

| Metoda i ścieżka | Zastosowanie |
| --- | --- |
| `POST /api/join-invitations/preview` | Publiczny podgląd `{code}` bez utworzenia instalacji. |
| `POST /api/devices/join` | Join z kodem, platformą i ewentualnymi danymi nauczyciela; opcjonalna odzyskiwalna próba opisana niżej. |
| `GET /api/devices/me` | Aktualne przypisanie instalacji. |
| `DELETE /api/devices/me` | Trwałe opuszczenie szkoły i unieważnienie Bearera. |
| `PUT /api/devices/me/push-endpoint` | Rozpoczęcie lub wznowienie weryfikacji `{token,requestId}`. |
| `POST /api/devices/me/push-endpoint/confirm` | Automatyczne potwierdzenie `{requestId,nonce}` odebrane przez Pushy. |
| `DELETE /api/devices/me/push-endpoint` | Wyłączenie samej trasy, bez opuszczenia szkoły. |
| `POST /api/devices/me/push-tests` | Próba wyłącznie na własny telefon. |
| `GET /api/devices/me/push-tests/{eventId}` | Wynik własnej wysyłki testowej. |
| `GET /api/alarms/status` | Aktualne i ostatnie zamknięte alarmy szkoły, czas serwera, uprawnienie do komend oraz `cancelledDisplaySeconds` z konfiguracji backendu. |
| `POST /api/alarms/test` | Nauczyciel tworzy szkolny alarm testowy, body `{requestId}`. |
| `POST /api/alarms/{alarmId}/cancel` | Nauczyciel odwołuje alarm swojej szkoły, body `{requestId}`. |
| `GET /api/alarms/commands/{requestId}` | Odczyt wyniku własnej komendy po utracie odpowiedzi, bez ponowienia wysyłki. |
| `POST /api/devices/me/notification-receipts` | Idempotentne potwierdzenie `{eventId,source,stage}`. |

W jednej szkole może trwać jeden szkolny alarm testowy. Inny START podczas jego
trwania zwraca `409 ALARM_ALREADY_ACTIVE`. Odwołanie wymaga roli nauczyciela
tej samej szkoły. W tej wersji wygasłego alarmu testowego nie można odwołać.

Odpowiedź statusu zawiera `serverTime`, `alarms`, `canManageAlarms` i całkowite
`cancelledDisplaySeconds` (domyślnie `1800`). Aplikacja wylicza koniec prezentacji
odwołania jako `cancelledAt + cancelledDisplaySeconds`, korzystając z czasu serwera.
Po osiągnięciu tej granicy pokazuje **Brak alarmu**, także gdy widok pozostaje otwarty.
Nie zmienia to `CANCELLED` w historii i nie usuwa rekordów synchronizacji: starsze
odwołanie nadal chroni przed ponownym uruchomieniem opóźnionego START.
W Render zmień tę wartość w **Environment**; lokalnie w `.env` i odtwórz kontener
backendu, aby wczytał konfigurację. Nie wymaga to nowej migracji bazy.

Mobilka synchronizuje stan po zdarzeniach: uruchomieniu, powrocie z tła, odzyskaniu
internetu, nowym push oraz własnej operacji użytkownika. Nie wykonuje zdrowego
pollingu co 15 sekund. Odbiornik natywny przekazuje zdarzenia do aktywnego widoku;
nieudane synchronizacje mają ograniczone ponowienia. Parametry tych ponowień
znajdują się w publicznym `mobile/config/server.json`, a nie w sekretach backendu.

Przy usunięciu szkoły lub urządzenia backend zapisuje w tej samej transakcji
`state_changed` do `mobile_state_outbox`. Kolejka nie ma kluczy obcych do usuwanych
rekordów; adres dostarczenia jest szyfrowany kluczem MFA z odrębnym kontekstem
i kasowany po zakończeniu wysyłki. Odbiornik sprawdza szkołę, urządzenie i ważność
wiadomości. Sam push nie unieważnia sesji: uruchamia uwierzytelnione sprawdzenie API.
`MOBILE_STATE_PUSH_TTL` ma domyślnie `5m` i musi mieścić się w limicie
`PUSH_TEST_MAX_TTL_SECONDS` (maksymalnie 300 sekund). Używane są dotychczasowe
sekrety MFA i Pushy oraz mechanizm wysyłki po commicie z jednorazowymi ponowieniami.

`202` potwierdza zapis operacji. `ACCEPTED` potwierdza przyjęcie wysyłki przez Pushy.
`RECEIVED` pochodzi z odbiornika, a `POSTED` potwierdza przekazanie powiadomienia
Androidowi. Żaden z tych etapów nie dowodzi, że człowiek usłyszał sygnał.
Źródła `PUSH` i `SYNC` odróżniają transport od odczytu stanu przez HTTPS.
Potwierdzenia są zapisywane niezależnie od wyniku HTTP dostawcy.

Brak aktywnych tras daje `queuedRecipients: 0` i ostrzeżenie w aplikacji;
nie jest przedstawiany jako powiadomienie wszystkich uczniów.

## Utrata odpowiedzi i bezpieczeństwo

Przed pierwszym join aplikacja trwale zapisuje `requestId`, losowy 256-bitowy
`recoveryToken` oraz dokładne body. Ponowienia używają tych samych wartości.
Backend wyprowadza Bearera z domenowanego SHA-256 tych danych; zapisuje wyłącznie
hash Bearera, hash sekretu odzyskania i hash treści próby. Nie potrzebuje szyfrowanej
kopii odpowiedzi ani dodatkowego sekretu wdrożenia. Sam UUID próby nie pozwala
odzyskać tokenu. Po zapisaniu odpowiedzi w bezpiecznym magazynie sekret próby jest usuwany.

Powtórzenie udanej próby działa również po wygaśnięciu QR, ale nie przywraca
unieważnionej instalacji. Niezgodna próba daje konflikt. Dziedziczone wywołania
join bez mechanizmu odzyskania pozostają kompatybilne, lecz nie są idempotentne.

Polecenia alarmowe również mają trwały `requestId`. Odczyt ich wyniku jest
bezpieczną operacją GET. Aplikacja nie uruchamia automatycznie dawnego START po
wznowieniu; niepotwierdzone ponowienie wymaga świadomej akcji nauczyciela.

## Reinstalacja i odzyskanie trasy Pushy

Token Pushy jest adresem doręczenia, nie dowodem własności telefonu.
Nowa instalacja automatycznie potwierdza odbiór krótkiej, cichej wiadomości Pushy.
Sekret nie jest zwracany w odpowiedzi HTTP. Potwierdzenie wymaga Bearera nowej
instalacji i zgodności z próbą zapisaną na telefonie przed jej rozpoczęciem.
Do tego czasu stare przypisanie działa bez zmian. Po poprawnym dowodzie backend
unieważnia starą instalację i zakłada nowy endpoint; historia nie jest przepisywana.
Ręczne odzyskiwanie w panelu zostało usunięte. Szczegóły i parametry `.env` opisuje
[automatyczna rejestracja Pushy](automatyczna-rejestracja-pushy.md).

W tej wersji nauczyciele nadal rejestrują się na zaufanie w obecności administratora.
Rola `TEACHER` daje możliwość szkolnego testu. Osobne zatwierdzanie uprawnień
i konta administratorów poszczególnych szkół pozostają do wdrożenia przed rozszerzeniem
tego modelu na rzeczywiste alarmy i produkcyjną obsługę wielu szkół.
