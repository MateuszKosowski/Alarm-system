# API urządzeń

**Uzupełnienie 20.10.2026:** dodano podgląd zaproszenia, odzyskiwalne próby join,
trwałe opuszczanie szkoły oraz API szkolnych alarmów testowych i potwierdzeń.
Nowe kontrakty oraz instrukcja aktualizacji znajdują się w
[integracji z serwerem](integracja-serwer.md). Poniższe przykłady join bez
`requestId` i `recoveryToken` zachowują kompatybilność, ale nie zapewniają idempotencji.

API służy do dołączania instalacji telefonu do szkoły oraz odczytywania jej przypisania.
Nie wymaga konta, loginu, hasła ani sesji panelu administratora. Panel generuje zaproszenie,
a QR zawiera sam losowy kod. Telefon wysyła ten kod do backendu.

Lokalny adres: `http://localhost:8080`. Serwer dostępny przez internet musi używać HTTPS.

## Dołączenie

`POST /api/devices/join`, nagłówek `Content-Type: application/json`:

Dla kodu ucznia:

```json
{
  "code": "KOD_Z_PANELU_LUB_QR",
  "platform": "ANDROID"
}
```

API przyjmuje `ANDROID` oraz `IOS`. Pierwsza aplikacja mobilna powstaje na Androida.
Szkoła i rola pochodzą wyłącznie z rekordu zaproszenia w bazie. Telefon ich nie wybiera.
Wybranie platformy nie potwierdza autentyczności urządzenia ani systemu operacyjnego.

Dla kodu nauczyciela to samo żądanie wymaga dodatkowo imienia i nazwiska:

```json
{
  "code": "KOD_NAUCZYCIELA_Z_PANELU_LUB_QR",
  "platform": "ANDROID",
  "firstName": "Jan",
  "lastName": "Kowalski"
}
```

W tym etapie rejestracja odbywa się w obecności administratora i opiera się na zaufaniu
do podanych danych. Formularz zbiera deklarowane imię i nazwisko; system nie weryfikuje
tożsamości. Zatwierdzanie instalacji w przyszłym panelu szkoły jest osobnym etapem.

Planowany formularz mobilny wymaga zaznaczenia checkboxa „Potwierdzam poprawność podanych
danych” przed kliknięciem „Dołącz”. To wyłącznie wymaganie UI; wartość checkboxa nie jest
przesyłana w żądaniu ani zapisywana na serwerze. API wymaga imienia i nazwiska niezależnie
od zastosowanego klienta.

Backend wymaga tych pól wyłącznie wtedy, gdy kod w bazie nadaje rolę `TEACHER`.
Wpisanie innej roli w JSON nie pozwala ominąć wymagań. Imię i nazwisko muszą być tekstem.
Nazwy są normalizowane do Unicode NFC,
zbędne spacje usuwane, a każde pole ma limit 100 znaków Unicode po normalizacji.
Dopuszczamy litery różnych alfabetów, znaki łączące, imiona i nazwiska złożone, łączniki
oraz apostrofy, np. `Anna Maria`, `Żółć-Kowalska`, `O'Neill`. Cyfry, markup oraz znaki
sterujące są odrzucane. Brak lub niepoprawne dane zwracają `400 INVALID_TEACHER_DETAILS`.
Niepoprawny typ JSON zwraca `400 INVALID_REQUEST`.

Udany join nauczyciela tworzy rekord `persons` oraz powiązany `devices.person_id` w jednej
transakcji. Osoba należy do szkoły wynikającej z zaproszenia. Błąd zapisu wycofuje obie operacje.
Imię i nazwisko nie są unikalnym identyfikatorem; każde dołączenie tworzy nowe ID osoby.
Nie łączymy automatycznie osób o takim samym nazwisku ani nie przyjmujemy istniejącego
`personId` od klienta. Join ucznia nie zapisuje danych osoby, nawet jeśli klient je prześle.

Odpowiedź `201 Created`:

```json
{
  "deviceId": "f37d9fc7-9598-4552-9a49-6ab553c540cf",
  "schoolId": "f23ab3de-d529-4d7c-9b93-49b9d44fffe9",
  "schoolName": "Szkoła testowa",
  "role": "STUDENT",
  "platform": "ANDROID",
  "createdAt": "2026-10-13T12:00:00Z",
  "apiToken": "PRYWATNY_TOKEN_Z_ODPOWIEDZI"
}
```

Odpowiedź nauczyciela zawiera dodatkowo pole `person`:

```json
{
  "personId": "d0b0d971-936b-4321-9b1c-7222bcdd84f0",
  "firstName": "Jan",
  "lastName": "Kowalski"
}
```

To zawartość `person`, nie osobna odpowiedź API. Dla ucznia pole `person` jest pomijane.

`apiToken` to 32 losowe bajty zakodowane jako Base64URL bez paddingu: 43 znaki.
Serwer zwraca go tylko w tej odpowiedzi; w `devices.api_token_hash` zapisuje hash SHA-256.
Aplikacja powinna od razu zapisać token w bezpiecznym magazynie telefonu i używać go
przy kolejnych żądaniach. Tokenu nie umieszczamy w URL ani w logach.

Każde udane żądanie dołączenia tworzy nowy rekord `devices`. Ponowne uruchomienie aplikacji
powinno korzystać z zapisanego tokenu i endpointu poniżej. Powtórzenie dołączenia po utracie
odpowiedzi może pozostawić dodatkowy rekord instalacji; rejestracja nie jest obecnie idempotentna.

Zaproszenia uczniów i nauczycieli są wielokrotnego użytku. Nowe kody mają ważność z
`JOIN_CODE_TTL`; wcześniejsze rekordy z pustym `expires_at` są bezterminowe. Wygaśnięcie
zaproszenia blokuje nowe dołączenia, ale nie unieważnia już wydanych tokenów instalacji.

## Dane bieżącej instalacji

`GET /api/devices/me`, nagłówek:

```http
Authorization: Bearer PRYWATNY_TOKEN_Z_ODPOWIEDZI
```

Odpowiedź `200 OK` ma pola `deviceId`, `schoolId`, `schoolName`, `role`, `platform`
i `createdAt`. Nie zawiera tokenu ani jego hash. Szkoła i rola są odczytywane z bazy
przy każdym żądaniu. Zmiana przypisania jest widoczna od następnego żądania.
Ustawienie `devices.api_token_hash = NULL` unieważnia dany token.
Dla nauczyciela odpowiedź zawiera również jego aktualne `person` w tym samym formacie
co przy dołączeniu. Odczyt dotyczy wyłącznie osoby powiązanej z uwierzytelnioną instalacją.

Token instalacji nie umożliwia logowania do panelu. Ciasteczko panelu oraz login i hasło
administratora nie uwierzytelniają żądań do API. API nie tworzy sesji i nie wymaga tokenu CSRF;
formularze panelu nadal go wymagają.

## Błędy

```json
{
  "code": "INVALID_JOIN_CODE",
  "message": "Kod dołączenia jest nieprawidłowy lub wygasł."
}
```

| HTTP | Przyczyna |
|---|---|
| 400 | Niepoprawny kod/platforma/JSON lub typ danych; dla nauczyciela także brak poprawnego imienia albo nazwiska |
| 401 | Nieznany lub wygasły kod; przy chronionych żądaniach brak, błędny lub unieważniony token instalacji |
| 403 | Brak uprawnienia do wskazanego zasobu API |
| 429 | Przekroczony limit prób dołączenia; nagłówek `Retry-After` określa czas oczekiwania w sekundach |
| 500 | Błąd serwera; odpowiedź nie ujawnia szczegółów bazy ani poświadczeń |

Dołączanie używa **Token Bucket** na adres IP i obejmuje także błędne żądania.
Domyślna pojemność to 60 tokenów; każda próba zużywa jeden, a co sekundę wraca jeden
token do maksymalnej pojemności. Po zużyciu puli nie trzeba czekać na reset całej minuty.
To pojemność początkowej serii i tempo uzupełniania, nie sztywny limit 60 żądań w każdym
minutowym przedziale. `Retry-After` wskazuje czas do kolejnej dostępnej próby,
zaokrąglony w górę do sekund (przy pustym domyślnym wiadrze zwykle `1`).

`DEVICE_JOIN_ATTEMPT_WINDOW` określa czas pełnego uzupełnienia puli, a
`DEVICE_JOIN_MAX_ATTEMPTS` jej pojemność. Nazwy zmiennych w `.env` pozostają bez zmian.
Stan wiadra jest w pamięci pojedynczego backendu i znika po restarcie. Telefony korzystające
ze wspólnego szkolnego Wi-Fi dzielą ten limit; masowe dołączanie wymaga uwzględnienia tego
przy wdrożeniu. Na Render backend odczytuje nagłówki proxy przez
`SERVER_FORWARD_HEADERS_STRATEGY=framework`; poprawność adresu klienta i odporność
limitera na podrobione nagłówki trzeba sprawdzić na tym wdrożeniu.

## Sprawdzenie w PowerShell

Uruchom Docker, zaloguj się do panelu i utwórz szkołę oraz kod dołączenia. Skopiuj kod
tekstowy z panelu. Poniższa próba doda rzeczywistą instalację do lokalnej bazy:

```powershell
$apiAddress = 'http://localhost:8080'
$joinCode = Read-Host 'Kod dołączenia z panelu'
$joinBody = @{ code = $joinCode; platform = 'ANDROID' } | ConvertTo-Json
$installation = Invoke-RestMethod -Method Post -Uri "$apiAddress/api/devices/join" `
    -ContentType 'application/json' -Body $joinBody
$installation | Select-Object deviceId, schoolName, role, platform

Invoke-RestMethod -Uri "$apiAddress/api/devices/me" `
    -Headers @{ Authorization = "Bearer $($installation.apiToken)" }
```

Ten przykład jest dla kodu ucznia. Dla kodu nauczyciela przed wysłaniem ustaw:

```powershell
$joinBody = @{
    code = $joinCode
    platform = 'ANDROID'
    firstName = 'Jan'
    lastName = 'Kowalski'
} | ConvertTo-Json
```

W panelu **Instalacje aplikacji** pojawi się rekord ze szkołą i rolą, a dla nauczyciela
również ID osoby, imię i nazwisko. Tabela **Osoby** pokazuje imienne profile oraz czas
rejestracji. Hash tokenu jest ukryty
w podglądzie. Na komputerze zachowaj `$installation` do dalszych prób; ponowne wywołanie
`POST` utworzy kolejną instalację. Token nie jest tokenem dostawcy push.
Rejestracja tokenu Pushy i wysyłka testu na własny telefon są dostępne przez:

- `PUT /api/devices/me/push-endpoint` — rozpoczęcie/wznowienie dowodu odbioru `{token,requestId}`;
- `POST /api/devices/me/push-endpoint/confirm` — potwierdzenie `{requestId,nonce}` odebranego przez Pushy;
- `DELETE /api/devices/me/push-endpoint` — wyłączenie trasy;
- `POST /api/devices/me/push-tests` — zakolejkowanie testu z `requestId`;
- `GET /api/devices/me/push-tests/{eventId}` — własny wynik wysyłki.

Wszystkie te operacje wymagają `Authorization: Bearer <apiToken>` i obecnie obsługują
Androida. Konfigurację, body żądań, błędy i test w Postmanie opisuje
[instrukcja backendu Pushy](pushy-backend.md). API prawdziwych alarmów jest kolejnym etapem.
