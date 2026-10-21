# Pushy: wysyłka testu z backendu

**Aktualizacja 21.10.2026:** nowe przypisanie tokenu wymaga automatycznej weryfikacji
odbioru na telefonie. [Kontrakt i reinstalacja](automatyczna-rejestracja-pushy.md).
Worker obsługuje również szkolny alarm testowy
`alarm_start` i jego `alarm_cancel`, z ograniczoną współbieżnością i odrębnymi
potwierdzeniami odbioru, a także ciche `state_changed` po zmianach dostępu.
Poniższa instrukcja dotyczy próby na własny telefon.
Szkolne API i uruchomienie mobilki opisuje
[integracja z serwerem](integracja-serwer.md).

Backend potrafi zapisać token Pushy dla uwierzytelnionej instalacji Androida,
zakolejkować test na jej telefon i odczytać stan wysyłki. Telefon odbiera ten sam
format `alarm_test`, który działa już przy wysyłaniu z panelu Pushy.

Nie potrzebujesz VPS: lokalny backend łączy się z Pushy przez wychodzące HTTPS.
Telefon nie musi łączyć się z Twoim `localhost`, żeby odebrać wiadomość od Pushy.
Aplikacja mobilna wykonuje rejestrację i test automatycznie. Poniższe przykłady API
służą diagnostyce; samo utworzenie instalacji w Postmanie nie loguje tej instalacji
na telefonie i nie pozwala przypisać dowolnego skopiowanego tokenu Pushy.

## 1. Uzupełnij klucz i uruchom backend

W panelu Pushy otwórz **AlarmSystem → API Authentication → Secret API Key**.
Wklej wartość wyłącznie do lokalnego pliku `.env`:

```dotenv
PUSHY_SECRET_API_KEY=tu-wklej-klucz-z-panelu
```

Pozostałe ustawienia są już uzupełnione. `.env` jest ignorowany przez Git.
Nie umieszczaj sekretu w aplikacji mobilnej, parametrach kompilacji, repozytorium
ani zrzutach ekranu. Publiczny `.env.example` zawiera puste pole.

Z katalogu projektu uruchom:

```powershell
docker compose up -d --build backend
```

Compose przekazuje klucz tylko kontenerowi backendu. Zmiana `.env` wymaga ponownego
utworzenia tego kontenera; samo `docker compose restart` nie wczyta nowej wartości.
Sama zmiana klucza nie wymaga resetu bazy. Obecna wersja kodu ma jednak nowy zestaw
początkowy `V1__create_schema.sql` i `V2__seed_dictionaries.sql`: przejście ze starej
historii `V1`–`V15` wymaga wcześniejszego resetu testowej bazy przy zatrzymanym
backendzie. Procedurę opisuje [reset bazy](reset-bazy-render.md). Po resecie trzeba
ponownie skonfigurować Authenticatora, utworzyć szkołę i dołączyć telefonem.

Aktualizacja bazy mającej już obecne `V1` i `V2` dodaje wyłącznie
`V3__mobile_state_outbox.sql`, bez resetu i bez utraty danych. Trwała kolejka
`mobile_state_outbox` przechowuje szyfrowany adres dostarczenia cichej informacji
`state_changed` również po usunięciu urządzenia lub szkoły. Worker usuwa szyfrogram
po zakończeniu zadania. Ważność określa `MOBILE_STATE_PUSH_TTL` (domyślnie `5m`,
maksymalnie 300 sekund i nie więcej niż `PUSH_TEST_MAX_TTL_SECONDS`). Nie potrzeba
nowych sekretów; stosowane są istniejący klucz szyfrowania i klucz API Pushy.

Jeśli port 8080 zajmuje inny projekt, ustaw wolny `APP_PORT` w `.env` i użyj go
w dalszych adresach. Panel administratora i API mają ten sam port.

## 2. Przygotuj instalację w API

W panelu administratora utwórz szkołę i kod dołączenia. W Postmanie wykonaj
`POST http://localhost:8080/api/devices/join`, z body **raw → JSON**:

```json
{"code":"kod-z-panelu","platform":"ANDROID"}
```

Kod nauczyciela wymaga dodatkowo `firstName` i `lastName`, zgodnie z
[kontraktem dołączenia](api-urzadzen.md). Zachowaj `apiToken` z odpowiedzi.
Nie ponawiaj dołączenia przy każdej wysyłce: tworzy ono nową instalację.

Dla dalszych żądań ustaw w Postmanie **Authorization → Bearer Token** na ten
`apiToken`. To prywatny token naszej instalacji, inny niż token Pushy i Secret API Key.

## 3. Potwierdź odbiór Pushy w aplikacji

Zalecany test: dołącz telefonem przez QR, włącz odbiór w ustawieniach aplikacji
i pozostaw ją otwartą do zakończenia weryfikacji. Mobilka sama zapisuje próbę,
otrzymuje cichą wiadomość i potwierdza ją z Bearerem swojej instalacji.

Rozpoczęcie protokołu to `PUT http://localhost:8080/api/devices/me/push-endpoint`:

```json
{"token":"token-Pushy-z-telefonu","requestId":"{{$guid}}"}
```

Dla nowego przypisania odpowiedź ma `active:false`, `status:PENDING`, `requestId`,
`expiresAt` i `retryAfterSeconds`. Samo przyjęcie żądania nie włącza trasy.
Przed wysłaniem aplikacja musi zapisać tę samą próbę również w odbiorniku natywnym.
Backend przekazuje jednorazowy sekret wyłącznie przez Pushy; nie zwraca go Postmanowi.
Mobilka następnie wykonuje `POST /api/devices/me/push-endpoint/confirm` z
`{requestId,nonce}`. Dopiero `active:true`, `status:ACTIVE` potwierdza powiązanie.
W diagnostyce ponowienie używa tego samego konkretnego UUID, nie kolejnego `{{$guid}}`.

Jeśli token należał do starej instalacji, poprawny dowód kończy jej dostęp i tworzy
nową trasę, zachowując historię. Szkoła i rola pochodzą z aktualnego QR. Bez dowodu
stara instalacja nie traci dostępu. Szczegóły: [automatyczna rejestracja](automatyczna-rejestracja-pushy.md).

## 4. Wyślij test

Uwaga: ten krok uruchomi dźwięk, wibracje i powiadomienie na przypisanym telefonie,
zależnie od jego ustawień. Możesz wcześniej zamknąć aplikację i zablokować ekran.

Wyślij `POST http://localhost:8080/api/devices/me/push-tests`:

```json
{"requestId":"{{$guid}}"}
```

Postman zastąpi `{{$guid}}` nowym UUID. Odpowiedź `202` zawiera:

```json
{
  "eventId":"identyfikator-zadania",
  "status":"PENDING",
  "createdAt":"czas-utworzenia",
  "expiresAt":"czas-wygasniecia",
  "attemptCount":0,
  "errorCode":null
}
```

Komunikat jest ustalany przez backend: **Alarm testowy — to tylko próba.**
Test obejmuje wyłącznie telefon bieżącej instalacji, niezależnie od roli.
Nie jest alarmem całej szkoły i nie tworzy sztucznej kategorii alarmów.

Przy ponawianiu tego samego żądania po błędzie sieci zachowaj **ten sam** konkretny
`requestId`: backend zwróci istniejące zadanie, także po rotacji tokenu. Dynamiczne
`{{$guid}}` generuje kolejny test przy każdym wysłaniu — używaj go do nowych prób.

## 5. Odczytaj wynik

Wyślij `GET http://localhost:8080/api/devices/me/push-tests/{eventId}`, nadal z
tokenem tej samej instalacji. Inne instalacje otrzymają `404`.

| Stan | Znaczenie |
| --- | --- |
| `PENDING` | Zadanie czeka na pierwszą lub kolejną próbę. |
| `PROCESSING` | Worker wykonuje próbę wysłania. |
| `ACCEPTED` | Pushy potwierdziło przyjęcie dla jednego odbiorcy. |
| `FAILED` | Trwały błąd lub wykorzystany limit prób. |
| `EXPIRED` | Wiadomość straciła ważność. |
| `SKIPPED` | Trasa została wyłączona lub instalacja utraciła dostęp. |

`ACCEPTED` nie potwierdza odebrania przez telefon ani usłyszenia alarmu. To wynik
przyjęcia przez dostawcę. Faktyczny odbiór sprawdzasz na telefonie. Mobilka wysyła również potwierdzenia
odbioru i wyświetlenia; szkolny alarm testowy oraz odwołanie opisuje [integracja](integracja-serwer.md).

`errorCode` to bezpieczna klasyfikacja, np. `AUTHENTICATION_FAILED`,
`INVALID_RECIPIENT`, `RATE_LIMITED`, `PROVIDER_UNAVAILABLE` lub `TRANSPORT_ERROR`.
Nie zawiera kluczy, tokenów ani surowej odpowiedzi dostawcy. Przy błędnym kluczu
popraw `.env`, odtwórz kontener i utwórz nowy test z nowym `requestId`.

Wyrejestrowanie: `DELETE /api/devices/me/push-endpoint` zwraca `204` i wyłącza
trasę. Nie usuwa historycznych wyników. Wysyłka już przekazana dostawcy może
dotrzeć mimo późniejszego wyłączenia.

## Konfiguracja i zabezpieczenia

Wszystkie parametry operacyjne są w `.env` / `.env.example`:

- `PUSHY_*`: sekret, czas połączenia i odpowiedzi, ważność testu (domyślnie 120 s).
- `PUSH_OUTBOX_*`: włącznik workera, dzierżawa zadania, wielkość partii,
  maksymalna liczba prób, odstępy ponowień oraz ustawienia odzyskiwania i nadzoru.
  Nie ma już `PUSH_OUTBOX_POLL_INTERVAL` ani cyklicznego przeglądu kolejki.
- `PUSH_API_*`, `PUSH_ENDPOINT_*`, `PUSH_TEST_*_LIMIT`, `PUSH_STATUS_*`:
  limity token bucket na instalację i IP. Tokeny wracają stopniowo.
- `PUSH_TEST_MAX_TTL_SECONDS`, `PUSH_TEST_CLOCK_SKEW_SECONDS`,
  `PUSH_TEST_MAX_MESSAGE_LENGTH`: zgodna polityka walidacji backendu i Androida.
  Zmiana ustawień wbudowanych w APK wymaga także przebudowania aplikacji mobilnej.

Domyślnie jedna instalacja może zakolejkować dwa nowe żądania testu w początkowej
puli, a następnie odzyskuje jeden token co 30 s. Ponowienia żądań HTTP także
zużywają limit; odpowiedź `429` zawiera `Retry-After`. Limity są lokalne dla
instancji backendu; wdrożenie kilku replik wymaga limitera współdzielonego.

HTTP do Pushy ma przypięty adres HTTPS, nie podąża za przekierowaniami, ma limit
czasu i rozmiaru odpowiedzi. Błędy sieci, `429` oraz `5xx` mogą być ponawiane z
rosnącym odstępem, do limitu prób i ważności wiadomości. Stałe UUID oraz czasy
zdarzenia pozwalają odbiornikowi Androida odrzucać duplikaty. Kolejka korzysta
z blokad `SKIP LOCKED`, dzierżawy i tokenu blokady, żeby nie przejąć zadania
przed końcem jego blokady i odzyskać je po przerwaniu procesu.

## Worker uruchamiany zdarzeniami

| Sytuacja | Działanie |
| --- | --- |
| Nowe zlecenie | Zapis w transakcji, a po commicie sygnał natychmiastowego uruchomienia workera. |
| Ponowienie nieukończonego żądania | Ten sam rekord i dodatkowy sygnał, bez tworzenia kolejnego alarmu. |
| Chwilowy błąd wysyłki | Termin ponowienia zapisany w bazie i jednorazowy timer. |
| Restart backendu | Jeden przebieg odzyskiwania i odtworzenie timerów z bazy. |
| Niedostępna baza lub błąd workera | Timer odzyskiwania; po udanym przebiegu powrót do zwykłych terminów zadań. |
| Pusta kolejka | Brak timera i brak kolejnych zapytań do kolejki. |

Dispatcher trzyma najwyżej jeden oczekujący timer dla najbliższego terminu.
Uwzględnia `next_attempt_at`, koniec dzierżawy `PROCESSING` i wygaśnięcie wiadomości.
Opóźnienie wylicza względem zegara PostgreSQL. Sygnał nowego zapisu odebrany podczas
pracy workera wymusza kolejny przebieg, także gdy poprzedni właśnie stwierdził pustą kolejkę.
HTTP Pushy i odczyty kolejki wykonują się na osobnym wątku, po zatwierdzeniu zapisu.
Rollback nie uruchamia wysyłki.

Dodatkowe ustawienia w `.env`:

- `PUSH_OUTBOX_RECOVERY_BACKOFF=5s`: przerwa przed odzyskaniem po błędzie;
  używana również przez zapasowy scheduler, gdy główny odrzuci uruchomienie.
- `PUSH_OUTBOX_CONTENTION_BACKOFF=250ms`: krótka przerwa tylko wtedy, gdy w bazie
  istnieje już zadanie wymagające działania, ale nie udało się go pobrać, np. przez blokadę.
- `PUSH_OUTBOX_QUERY_TIMEOUT=5s`: limit pojedynczego zapytania JDBC tej kolejki,
  całkowita liczba sekund od 1 do 30.
- `PUSH_OUTBOX_STALL_TIMEOUT=2m`: dozwolony brak postępu workera lub spóźnienie timera.
  Musi uwzględniać dłuższy z limitów: żądanie HTTP lub cztery zapytania odzyskiwania,
  oraz 5 s zapasu. Konfiguracja jest sprawdzana przy starcie.

Healthcheck obejmuje stan dispatchera: odrzucony timer, błędy odzyskiwania oraz
brak postępu oznaczają `DOWN`. Ten nadzór korzysta tylko ze stanu w pamięci;
nie odczytuje kolejki. Główny scheduler ma niezależny scheduler zapasowy.
Jeśli oba odrzucą uruchomienie, backend zapisuje bezpieczny błąd i zgłasza `DOWN`;
zadanie pozostaje w bazie. Wymagany jest restart lub ponowienie sygnału po usunięciu awarii.

Sam stan `unhealthy` w Dockerze nie powoduje automatycznego restartu kontenera.
Nadzór serwera powinien alarmować o tym stanie. Po usunięciu przyczyny można wykonać
`docker compose restart backend`; start odtworzy pracę z zachowanych rekordów.

Ten model zakłada jedną aktywną instancję backendu i zapisy kolejki przez API.
Ręczne dopisanie wiersza SQL nie emituje zdarzenia. Przed uruchomieniem wielu instancji
trzeba dodać współdzielone powiadamianie i mechanizm przejmowania pracy po utracie instancji.

Pusty klucz wyłącza wysyłkę, a nowy test zwraca `503 PUSH_NOT_CONFIGURED`.
Nie włączaj logowania treści żądań ani `jdk.httpclient.HttpClient.log`: oficjalne
API Pushy wymaga klucza w parametrze adresu. Dostęp publiczny do naszego API
wymaga HTTPS; lokalne HTTP służy do prób na komputerze.

Podstawa integracji: [oficjalne Send Notifications API Pushy](https://pushy.me/docs/api/send-notifications).
