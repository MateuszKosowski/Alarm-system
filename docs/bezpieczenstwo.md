# Bezpieczeństwo frontendu, backendu i telefonu

Poniższy opis zabezpieczeń i ograniczeń dotyczy panelu, API i wariantu `connected`.
Wariant [demo offline](stack-technologiczny.md#demo-offline) ma osobny
identyfikator aplikacji i symuluje role na urządzeniu bez sesji serwera.
Rola i dane przykładowego nauczyciela trafiają do
[lokalnych preferencji](../mobile/lib/repository/shared_preferences_membership_repository.dart).
Użyj fikcyjnych danych. Przycisk „Opuść szkołę” usuwa zapisane przypisanie.
[Manifest wydania demonstracyjnego](../mobile/android/app/src/demoRelease/AndroidManifest.xml)
usuwa uprawnienie `INTERNET`. Odbiorniki Pushy są zadeklarowane w
[wariancie z serwerem](../mobile/android/app/src/connected/AndroidManifest.xml).

[Przepływy danych](przeplywy-danych.md) opisują kolejność operacji i kontrakt API, [powiadomienia Androida](powiadomienia-android.md) — zasady sygnalizacji, a [stack technologiczny](stack-technologiczny.md) — uruchomienie, hosting i obsługę migracji. Pełne nazwy i znaczenie zmiennych są w [katalogu ENV](konfiguracja-env.md), a tabele, relacje i ograniczenia — w [schemacie bazy danych](baza-danych.md).

## 1. Model zaufania

Backend jest źródłem prawdy o szkole, roli, dostępie i alarmie. Telefon jest klientem: ukryty przycisk, checkbox lub poprawna deklaracja `platform` nie zastępują autoryzacji serwera. Instalacja ma prywatnego Bearera; nie ma konta użytkownika ani hasła mobilnego. Panel administratora korzysta z innego mechanizmu — sesji przeglądarki, hasła i TOTP.

```mermaid
flowchart TB
    Browser[Przeglądarka administratora] -->|Sesja + CSRF + MFA| Admin[Panel /admin]
    Phone[Instalacja telefonu] -->|Bearera wydano po ważnym QR| API[API /api]
    Admin --> Auth[Backend: autoryzacja i zakres szkoły]
    API --> Auth
    Auth --> DB[(Baza: stan i poświadczenia)]
    Auth -->|Sekret serwerowy| Provider[Pushy]
    Provider -->|Transport zaufanego dostawcy| Native[Odbiornik natywny]
    Native --> Validate[Walidacja zakresu, TTL, rewizji i zgód]
    Validate --> Signal[Powiadomienie i sygnał]
```

Najważniejsze granice:

- ważny QR przyznaje rolę z bazy, nie potwierdza tożsamości osoby;
- Bearer przyznaje dostęp temu, kto go posiada; token Pushy jest adresem, nie dowodem własności;
- Pushy i jego klucz wysyłki są częścią zaufanej drogi alarmowej. Payload alarmu nie ma dodatkowego podpisu aplikacyjnego backendu;
- HTTPS i kontrole lokalne chronią zwykłe scenariusze, ale aplikacja nie zapewnia odporności na przejęty/rootowany system ani złośliwie zmodyfikowany proces;
- wynik HTTP, ACK i status odtwarzacza nie potwierdzają, że człowiek usłyszał alarm.

Obecny produkt obsługuje szkolny **test**, nie stanowi potwierdzonego systemu rzeczywistych alarmów zagrożenia. Ograniczenia dostępności, zgody i działanie urządzeń wymagają dalszej walidacji opisanej w [wymaganiach](wymagania.md) i [testach urządzeń](testy-urzadzen.md).

## 2. Rozdzielenie panelu i API

Spring Security ma dwie uporządkowane konfiguracje:

| Obszar | Reguły |
| --- | --- |
| `@Order(1)`, `/api/**` | Stateless; brak sesji i zapisywania kontekstu, brak formularza logowania, Basic, remember-me i logout. CSRF wyłączone w tym obszarze. Dwa publiczne POST: podgląd zaproszenia i join. Pozostałe jawnie wymienione trasy wymagają `DeviceRecord`; reszta jest zabroniona. |
| `@Order(2)`, pozostałe ścieżki | Publiczne logowanie, statyczne zasoby, strona błędu i health. `/mfa` wymaga `SYSTEM_ADMIN`. `/`, `/admin` i `/admin/**` wymagają tej roli i aktualnego potwierdzenia MFA. Pozostałe ścieżki są zabronione. Formularze zachowują CSRF. |

API akceptuje pojedynczy nagłówek `Authorization: Bearer <token>`. Niepoprawny format, kilka nagłówków, nieznany lub unieważniony token dają `401`, JSON i `WWW-Authenticate: Bearer`. Filtr oblicza SHA-256 i odczytuje aktywną instalację wraz ze szkołą, rolą oraz osobą. Dozwolone role mobilne to `STUDENT` i `TEACHER`; nauczyciel musi mieć osobę należącą do tej samej szkoły. Ciasteczko administratora i Basic nie uwierzytelniają API. Bearer mobilny nie daje dostępu do panelu.

Wyłączenie CSRF w API wynika z jawnego Bearera w nagłówku, niezależnego od automatycznie wysyłanych cookies. Panel mutuje stan przez formularze POST z CSRF; kontroler API nie jest furtką do administracji. Repozytorium nie konfiguruje publicznego dostępu CORS dla dowolnych origin.

## 3. 2FA/MFA: hasło, Authenticator i sesja administratora

Panel ma **uwierzytelnianie dwuskładnikowe (2FA)**: hasło oraz kod TOTP
z aplikacji Authenticator. W kodzie i nazwach zmiennych stosowane jest szersze
określenie **MFA**. Nie jest to kod SMS ani kod wysyłany przez Pushy. Dotyczy
administratora panelu; telefon ucznia/nauczyciela uwierzytelnia się Bearerem
instalacji i nie ma osobnego ekranu logowania 2FA.

### Przebieg pierwszej konfiguracji i kolejnych logowań

1. Administrator podaje hasło na `/login`. Poprawne hasło prowadzi do `/mfa`;
   samo zalogowanie hasłem nadal nie otwiera danych `/admin`.
2. Gdy konto nie ma zapisanego MFA, backend tworzy sekret i przechowuje oczekującą
   konfigurację w sesji, domyślnie przez 10 minut. Pokazuje QR i sekret do ręcznego
   wpisania do Authenticatora; QR powstaje lokalnie, bez zewnętrznego serwisu QR.
3. Dopiero poprawny kod zatwierdza konfigurację w bazie. Jej pierwszy krok TOTP
   jest od razu oznaczony jako wykorzystany. Wygasła konfiguracja wymaga nowego QR.
4. Przy następnym logowaniu backend wymaga kodu dla już zapisanego sekretu,
   sprawdza limit prób oraz blokadę ponownego użycia kroku TOTP.
5. Po sukcesie zmienia ID sesji i zapisuje czas potwierdzenia MFA. Po utracie
   ważności tego potwierdzenia wymaga ponownego kodu; po wygaśnięciu całej sesji
   trzeba ponownie podać także hasło.

Przed zatwierdzeniem sekret jest związany z kontem i sesją przeglądarki;
konkurujące próby konfiguracji nie zastępują istniejącego wpisu `system_admin_mfa`.
Zmiana `ADMIN_MFA_ISSUER` zmienia opis nowo generowanego QR, nie przenosi istniejącej
konfiguracji do innego telefonu. Zmienne TTL i klucz szyfrowania opisuje
[katalog ENV](konfiguracja-env.md).

### Hasło, ochrona TOTP i ważność sesji

Jest jedno konfigurowane konto systemowe `APP_USER` / `APP_PASSWORD`, tworzone w pamięci przy starcie. Domyślny login `developer` nie stanowi sekretu. Backend odmawia startu przy pustym loginie, loginie ponad 255 znaków albo haśle krótszym niż 12 znaków, pustym lub dłuższym niż 72 bajty UTF-8. Hasło jest kodowane BCrypt z kosztem `12`; pierwotne hasło nadal musi być chronione jako sekret wdrożenia.

Po poprawnym haśle dostęp do danych panelu pozostaje zamknięty do TOTP. Pierwsze uruchomienie bez rekordu MFA pozwala po haśle zarejestrować Authenticator; należy przeprowadzić ten etap w kontrolowanych warunkach. Sama znajomość hasła przed zakończeniem pierwszego enrollmentu pozwalałaby zarejestrować drugi składnik.

TOTP używa 20-bajtowego losowego sekretu, HMAC-SHA1, sześciu cyfr i kroku 30 s. Akceptowane jest okno bieżącego kroku ±1; baza atomowo zapisuje ostatnio użyty krok, aby nie użyć go ponownie, również przy równoczesnych żądaniach. Sekret jest szyfrowany AES-256-GCM z losowym IV 12 bajtów, tagiem 128 bitów i AAD zawierającym nazwę użytkownika oraz domenę protokołu. Kopiowanie szyfrogramu pod inne konto nie daje poprawnego sekretu.

`ADMIN_MFA_ENCRYPTION_KEY` musi być Base64 z dokładnie 32 bajtów. Jest wymagany także przez szyfrowanie dowodów Pushy i adresów cichych powiadomień, z odrębnymi domenami AAD. Backend odmawia startu przy złym formacie. Klucz nie znajduje się w bazie; **kopię bazy trzeba zachować razem z bezpiecznie przechowywaną, odpowiadającą jej wersją klucza**, przechowywanymi osobno.

Domyślny czas enrollmentu to `10m`, ważność potwierdzenia MFA `12h`, a bezczynność sesji `20m`. Krótsze ograniczenie sesji nadal obowiązuje. Po MFA zmienia się ID sesji. Wylogowanie unieważnia sesję, uwierzytelnienie i cookie `ALARM_ADMIN_SESSION`; remember-me i Basic są wyłączone. Restart backendu kończy sesje utrzymywane w pamięci.

Cookie ma `HttpOnly`, `SameSite=Strict`, a identyfikator sesji jest przesyłany tylko przez cookie. `ADMIN_COOKIE_SECURE` jest domyślnie `false` dla lokalnego HTTP; publiczne HTTPS wymaga ustawienia `true` i sprawdzenia rzeczywistego nagłówka `Set-Cookie` za proxy. Nie ma wdrożonego interfejsu rotacji MFA, kodów odzyskania ani samodzielnego resetowania hasła. Utrata Authenticatora wymaga kontrolowanej procedury operatora; reset całej bazy nie jest zwykłym sposobem odzyskiwania konta.

Ochrona przed ponownym użyciem kodu jest trwała: warunkowy `UPDATE` zwiększa
`last_used_step` tylko, gdy nowy krok jest większy od zapisanego i szyfrogram
sekretu nadal pasuje. Dwa równoczesne żądania z tym samym krokiem nie zalogują się
oba. Potrzebny jest zgodny czas serwera i Authenticatora; tolerancja ±1 kroku nie
oznacza, że wykorzystany kod wolno ponowić. Domyślny limit pięciu prób MFA na konto
odnawia jedną próbę co minutę, niezależnie od upływu 30-sekundowych kodów TOTP.

Zmiana hasła nie zastępuje odzyskania drugiego składnika. Utrata klucza
`ADMIN_MFA_ENCRYPTION_KEY` to dodatkowo utrata możliwości odszyfrowania sekretu
w bazie; bez odpowiedniej kopii klucza sam dump nie odtworzy działającego MFA.
Procedury kopii i reakcji operatora opisuje sekcja 12.

## 4. Frontend panelu i walidacja danych

Panel renderuje Thymeleaf po stronie serwera. Dane nazw szkół, osób, komunikatów i tabel trafiają do `th:text` z escapowaniem HTML. `th:utext` jest użyte dla SVG generowanego przez własne serwisy QR; nie należy przekazywać tam dowolnego HTML użytkownika. Formularz QR ogranicza bindowane pola do `schoolId` i `roleId`.

Konfiguracja panelu dodaje CSP:

```text
default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' data:;
font-src 'self'; connect-src 'self'; frame-ancestors 'none';
form-action 'self'; base-uri 'none'; object-src 'none'
```

Obowiązuje też `Referrer-Policy: no-referrer` i standardowe nagłówki Spring Security. Zasoby JS/CSS są lokalne. Skrypt odświeżania pobiera ten sam origin z credentials `same-origin`, sprawdza końcowy origin, ścieżkę i typ HTML, rozpoznaje stronę logowania/MFA oraz porzuca odpowiedź po nawigacji. Nie przechowuje hasła ani Bearera telefonu w localStorage. Kontrola UI poprawia obsługę, a każda operacja nadal przechodzi pełną politykę serwera.

SQL przyjmuje wartości przez parametry JDBC. Dynamiczne nazwy tabel, kolumn i sortowanie panelu pochodzą ze stałego `AdminTableCatalog`, nie bezpośrednio z parametru URL; nieznany slug daje `404`. Pola wrażliwe są zastępowane wartością „Ukryte” już w SELECT panelu: m.in. hash API, token Pushy, zaszyfrowany sekret MFA, trasy `state_changed` i tokeny blokad. Kody dołączenia są celowo widoczne uprawnionemu administratorowi.

Backend waliduje body i jego typy, UUID, role, platformę, długość tokenów oraz dane osoby niezależnie od Fluttera. Imię i nazwisko nauczyciela mają po normalizacji limit 100 punktów Unicode; znaki sterujące, cyfry i markup są odrzucane. Utworzenie osoby i instalacji jest transakcyjne, z powiązaniem osoby do tej samej szkoły. Wpisane nazwisko nie jest dowodem tożsamości ani kluczem do automatycznego łączenia osób.

## 5. Zaproszenia, Bearery i zakres uprawnień

| Dane | Przechowywanie i uprawnienie |
| --- | --- |
| Kod QR | 32 losowe bajty w Base64URL; jawny w `school_join_codes`, bo panel musi ponownie go wyświetlić. Jest poświadczeniem dołączenia do określonej szkoły/roli, domyślnie przez 24 h. |
| `apiToken` | 43 znaki Base64URL; telefon posiada wartość jawną w szyfrowanej sesji. Baza ma tylko SHA-256. Uprawnia do bieżącego zakresu instalacji. |
| `requestId` | Identyfikator idempotencji, nie sekret i nie dowód uprawnienia. |
| `recoveryToken` join | Losowe 256 bitów zapisane na telefonie przed join; baza ma hash. Z UUID pozwala odzyskać ten sam wynik wyłącznie tej próby. |
| Token Pushy | Adres doręczenia; backend musi znać go w postaci umożliwiającej wysłanie. Baza `push_endpoints.token` nie jest magazynem samych hashy. |
| `nonce` challenge | Losowe 256 bitów; baza ma hash do weryfikacji i szyfrogram do ograniczonej ponownej wysyłki. Wartość jawna wraca z telefonu dopiero po dostarczeniu przez Pushy. |
| `PUSHY_SECRET_API_KEY` | Sekret serwera, pozwalający zlecać wiadomości dostawcy. Nie trafia do APK, QR ani odpowiedzi API. |

Bearer join bez odzyskiwania jest losowy. W aktualnym protokole odzyskiwania jest wyprowadzany przez domenowane SHA-256 z losowego sekretu klienta i UUID. Sam hash w bazie ani sam UUID nie odtwarzają poświadczenia. Zgodność sekretu i body porównywana jest stałoczasowo. Retry join po wygaśnięciu QR może zwrócić wcześniej utworzoną instalację, ale nie wskrzesza instalacji unieważnionej.

`apiToken` nie ma obecnie terminu ważności ani endpointu rotacji. `api_token_hash = NULL`, leave, kontrolowane odebranie dostępu lub usunięcie urządzenia uniemożliwiają kolejne żądania. Nie należy wprowadzać wygasania bez sprawdzonego mechanizmu odnowienia i odzyskiwania.

QR ucznia i nauczyciela są wielokrotnego użytku; wygaśnięcie ogranicza nowe rejestracje, a nie istniejące sesje. Wygenerowanego QR nauczyciela nie należy publicznie rozpowszechniać. Obecnie rejestracja nauczyciela opiera się na zaufaniu i obecności administratora. Nie ma osobnego zatwierdzania roli, dowodu zatrudnienia ani szkolnych kont administracyjnych. Osoba, która zdobędzie ważny kod nauczyciela, może uzyskać możliwość szkolnego testu.

Backend ustala odbiorców sam: aktywne urządzenia i trasy własnej szkoły. START/CANCEL wymagają ponownego sprawdzenia `TEACHER` i dostępu pod blokadą, a CANCEL szuka alarmu w tej samej szkole. Wyniki własnych komend i testów są powiązane z instalacją. ACK `PUSH` wymaga przynależności do jej wysyłki; `SYNC` może dotyczyć historii jej szkoły. UUID innej szkoły nie nadaje uprawnienia. Są to kontrole backendu, niezależne od `canManageAlarms` wyświetlonego w UI.

## 6. Dowód odbioru Pushy i przeciwdziałanie przejęciu trasy

Nowego adresu Pushy nie można przypisać przez samo skopiowanie tokenu. Aktualna instalacja musi najpierw zapisać lokalną próbę, uwierzytelnić jej inicjowanie Bearerem, odebrać cichy challenge i zwrócić właściwy `nonce` z tym samym Bearerem. Odpowiedź inicjowania nie ujawnia `nonce`. Kod natywny sprawdza request, token, urządzenie, origin, generację i ważność. Zły/nieaktualny komunikat sterujący jest ignorowany bez alarmu.

Backend blokuje adres, sprawdza oczekiwanego właściciela i `binding_version`, aktualny dostęp oraz hash sekretu. Potwierdzenie jest transakcyjne i idempotentne. Dopiero dowód nowej instalacji może unieważnić starego właściciela; nieudane zgłoszenie nie zabiera mu dostępu. Nowa instalacja nie dziedziczy starej roli, osoby ani szkoły. Stary lokalny dowód po wyłączeniu odbioru, zmianie tokenu albo sesji nie może zatwierdzić nowej próby.

Nonce jest szyfrowany AES-GCM kluczem wdrożenia z AAD obejmującym domenę, urządzenie, UUID próby i hash tokenu. Dla `state_changed` użyta jest inna domena; zamiana szyfrogramów pomiędzy protokołami nie daje poprawnego odczytu. Zakończone szyfrogramy są usuwane zgodnie z obsługą kolejki. TTL, ograniczona liczba wysyłek i trwałe wiadro adresu ograniczają nadużycia również przez tworzenie kolejnych instalacji.

## 7. Token bucket: napełnianie, limity i ochrona przed wyścigami

### Co oznacza napełnianie wiadra

**Token bucket** to pula pozwoleń na wykonanie operacji. Nowe wiadro zaczyna pełne,
jedno dopuszczone żądanie zabiera jedną jednostkę, a upływ czasu przywraca budżet
do ustalonej pojemności. Umożliwia krótką serię żądań po bezczynności i ogranicza
dalsze tempo. Niewykorzystany czas nie tworzy zapasu ponad pojemność.

Napełnianie jest **wyliczane przy odczycie/rezerwacji**, bez osobnego timera
uruchamianego dla każdego wiadra. Minuta zegarowa nie resetuje limitu. Sposób
naliczania i znaczenie zmiennych zależą od warstwy:

| Warstwa | Jak wraca budżet | Znaczenie konfiguracji |
| --- | --- | --- |
| HTTP w pamięci: hasło, MFA, join i mobilne API | Całe jednostki; jedna co `ceil(window / capacity)` nanosekund. Zegar monotoniczny `System.nanoTime()`, więc przestawienie daty systemowej nie odblokowuje puli. | `*_WINDOW` to czas pełnego odnowienia pustej puli przy danej pojemności; `*_LIMIT` / `MAX_ATTEMPTS` to pojemność. |
| Komendy START/CANCEL w PostgreSQL | `tokens` przechowuje także ułamki: `min(capacity, tokens + upływ / refill)`. Operacja wymaga co najmniej 1 i odejmuje 1. | `SCHOOL_ALARM_START_REFILL` / `SCHOOL_ALARM_CANCEL_REFILL` to czas odnowienia **jednej** jednostki. |
| Nowy challenge Pushy w PostgreSQL | Całe jednostki `floor(upływ / refill)`; niewykorzystana część interwału pozostaje do następnej rezerwacji, dopóki pula nie jest pełna. | `PUSH_BINDING_TOKEN_REFILL` to czas odnowienia **jednej** jednostki, `TOKEN_CAPACITY` — pojemność. |

Pule bazodanowe używają zegara PostgreSQL `clock_timestamp()` i blokad. Tabela
`school_alarm_rate_limits` ma osobne wiadro dla instalacji i akcji START/CANCEL,
a `push_binding_rate_limits` — dla hasha adresu Pushy. Nie są tymi samymi limitami
co limit liczby wywołań HTTP. Ich kolumny i relacje opisuje [schemat bazy](baza-danych.md).

### Przykłady z wartościami domyślnymi

- Join i podgląd QR współdzielą **60** jednostek/IP, pełne odnowienie **1 min**.
  Po szybkiej serii wyczerpującej pulę pierwsza nowa jednostka wróci po około
  **1 s**, dziesięć po 10 s, pełne 60 po minucie bez kolejnego zużycia.
- MFA ma **5** jednostek/konto i okno **5 min**. Po wyczerpaniu pierwsza nowa
  próba jest po **60 s**, a nie dopiero po pięciu minutach. Poprawna próba również
  zużywa jednostkę; zalogowanie nie czyści pozostałego budżetu limitera.
- START ma **3** jednostki/instalację i refill **1 min na jednostkę**. Pusta
  pula wróci do pełna po **3 min** bez zużycia. To nie znaczy, że wolno uruchomić
  trzy równoczesne alarmy: niezależnie obowiązuje jeden aktywny test szkoły.
- CANCEL ma **6** jednostek i refill **10 s na jednostkę**, więc pełne odnowienie
  pustej puli zajmuje **60 s**. Jego budżet jest oddzielny od START.
- Nowe challenge dla tego samego adresu Pushy mają pojemność **3** i refill
  **1 min na jednostkę**. Nowa instalacja z innym Bearerem nie omija tego wiadra
  dla tego samego adresu. Ponowienie już zapisanej próby nie tworzy nowego challenge.

Zmiana `*_WINDOW` w HTTP na `5m` i zmiana `*_REFILL` w puli DB na `5m` mają zatem
inne skutki. Pełny katalog nazw, wartości i ograniczeń jest w
[konfiguracji ENV](konfiguracja-env.md).

### Wspólna rezerwacja, Retry-After i rozmiar rejestru

Jedno żądanie może wymagać kilku wiader. Hasło wymaga jednocześnie budżetu IP,
pary IP+konto i konta; chronione mobilne API budżetu operacji dla instalacji oraz
IP. Rezerwacja w `TokenBucketRegistry` jest atomowa: albo odejmuje po jednostce
ze wszystkich właściwych pul, albo odmawia bez częściowego zużycia innych pul.
Każdy rodzaj operacji API ma własne klucze; np. status własnego testu i status szkoły
nie zużywają tej samej puli operacji.

`Retry-After` podaje wyliczony czas do spełnienia wszystkich warunków, zaokrąglony
w górę do pełnych sekund, co najmniej 1 s. Jest wskazówką do kolejnej próby,
nie rezerwacją miejsca: inny klient może w tym czasie zużyć odnowiony budżet.
Odświeżanie co ułamek sekundy nie przyspiesza napełniania.

Limit `MAX_BUCKETS` ogranicza liczbę kluczy w pamięci. Przed rezerwacją usuwane są
tylko pełne wiadra, które można odtworzyć bez przyznania dodatkowego budżetu.
Gdy brak miejsca na nowe klucze, rejestr odmawia i wylicza czas do zwolnienia
odpowiedniej liczby miejsc. Nie wyrzuca częściowo zużytych pul tylko dlatego,
że pojawił się nowy adres. Każdy limiter ma własny rejestr; liczba 4096 nie oznacza
limitu odbiorców alarmu ani liczby wierszy w bazie.

Żądanie, które przejdzie rezerwację HTTP, zużywa limit także przy późniejszej
błędnej walidacji lub nieudanej operacji. Retry również jest nowym żądaniem HTTP.
Nie oznacza to zużywania budżetu chronionego endpointu przez każdy niepoprawny
Bearer: filtr push działa po uwierzytelnieniu instalacji. MFA rezerwuje próbę
przed sprawdzeniem kodu, gdy sesja nie ma już ważnego potwierdzenia.

Trwały budżet logiczny jest rozliczany wewnątrz transakcji nowej komendy/challenge.
Wycofanie transakcji wycofuje też jego zmianę. Identyczne ponowienie istniejącej
komendy nie zużywa ponownie logicznego START/CANCEL, lecz nadal przechodzi limiter
HTTP. Retry wysyłki tego samego zadania przez worker ma osobny licznik prób
i nie jest nowym żądaniem/challenge użytkownika.

### Domyślne progi

Poniższe wartości pochodzą z konfiguracji w kodzie, nie z prywatnego środowiska.

| Operacja | Pojemność | Odnowienie / zakres |
| --- | --- | --- |
| Join + preview łącznie | 60 na IP | Pełne odnowienie w 1 min, jedna jednostka/s. |
| Hasło panelu | 20/IP, 10/IP+konto, 30/konto | Pełne odnowienie w 5 min; wspólna atomowa rezerwacja wszystkich pul. |
| MFA | 5/konto | Pełne odnowienie w 5 min. |
| Rejestracja/potwierdzenie/wyłączenie push | 12/instalację, 120/IP | Pełne odnowienie w 1 min. |
| Własny zdalny test | 2/instalację, 30/IP | Pełne odnowienie w 1 min. |
| Status własnego testu | 60/instalację, 300/IP | Pełne odnowienie w 1 min. |
| Stan szkoły + odczyt wyniku komendy | 60/instalację, 6000/IP | Pełne odnowienie w 1 min. |
| ACK | 120/instalację, 12000/IP | Pełne odnowienie w 1 min. |
| HTTP komendy szkolnej | 30/instalację, 600/IP | Pełne odnowienie w 1 min. |
| Logiczny START, trwała pula DB | 3/instalację | Jedna jednostka co 1 min. |
| Logiczny CANCEL, trwała pula DB | 6/instalację | Jedna jednostka co 10 s. |
| Challenge Pushy, trwała pula DB | 3/adres Pushy | Jedna jednostka co 1 min. |

Limitery HTTP mają ograniczoną liczbę wiader (domyślnie `4096`), są lokalne dla instancji i znikają po restarcie. Pule logicznych komend i adresów Pushy są w PostgreSQL. API odrzuca przekroczenie jako `429` z `Retry-After`; logowanie hasłem przekierowuje do strony błędu, a MFA wyświetla komunikat z nagłówkiem oczekiwania. Nie należy zakładać `429` dla formularzy panelu.

IP pochodzi z `request.getRemoteAddr()`. Na wdrożeniu za proxy konfiguracja `SERVER_FORWARD_HEADERS_STRATEGY=framework` musi współpracować z zaufanym proxy, które kontroluje/przepisuje `Forwarded` i `X-Forwarded-For`. Samo włączenie tej zmiennej nie dowodzi odporności na podszycie się pod IP. Trzeba sprawdzić bezpośrednią niedostępność portu backendu, rzeczywisty adres klienta i brak obejścia limitu własnym nagłówkiem. Wspólne szkolne Wi-Fi współdzieli limit IP.

Nie ma ogólnego limitera każdego żądania, limitu prób niepoprawnego Bearera ani jawnej globalnej polityki rozmiaru każdego body JSON. Istnieją walidacje DTO i limity konkretnych odpowiedzi/wiadomości, lecz przed publicznym obciążeniem potrzebne są ograniczenia wielkości, czasu i współbieżności na poziomie serwera/proxy. Kilka replik wymaga współdzielonych limitów HTTP.

Idempotencja join, własnego testu i komend ogranicza duplikaty po utracie odpowiedzi. Blokady szkoła → urządzenie i kontrola aktywnego członkostwa porządkują start, cancel, leave i usuwanie. Outbox ma krótkie dzierżawy, `SKIP LOCKED`, token wykonania i ponowne sprawdzenie wysyłalności. Stary wynik HTTP nie może zatwierdzić pracy z unieważnioną dzierżawą. Mimo tego wiadomości już przyjętej przez Pushy nie można wycofać, a utrata odpowiedzi może wywołać duplikat — odbiornik musi zachować deduplikację i rewizje.

## 8. Telefon: transport, magazyn, komponenty

`ApiConfig` wymaga HTTPS origin bez danych logowania, ścieżki, query i fragmentu. Zeskanowany QR jest wyłącznie kodem, więc nie może przekierować Bearera na cudzy serwer. `HttpSchoolApi` buduje ścieżki `/api/`, odrzuca `..`, query i fragment, jawnie dodaje Bearera i **nie podąża za redirectem**. Używa domyślnej weryfikacji TLS, bez bypassu certyfikatu. Domyślny limit całego wywołania i połączenia to 90 s, bezczynność połączeń 15 s, maksymalna odpowiedź 1 MiB. Po timeout abortuje żądanie. Brak dodatkowego certificate pinning jest ograniczeniem obecnej implementacji, nie obejściem TLS.

Natywne ACK również nie podążają za przekierowaniem, mają ograniczone czasy połączenia/odczytu i przesyłają Bearera tylko do zapisanego origin. Natywna walidacja dopuszcza lokalne origin HTTP wyłącznie przy `BuildConfig.DEBUG`; zwykła konfiguracja Dart nadal wymaga HTTPS. Manifest aplikacji wyłącza cleartext traffic.

Własny `SecureSessionStore` przechowuje szyfrogramy w prywatnych SharedPreferences. AES-256-GCM, losowy IV, tag 128 bitów i AAD nazwy wpisu chronią poufność i integralność sesji, prób join/challenge, stanów i kolejki ACK. Klucz pozostaje w Android Keystore; kod nie wymaga uwierzytelnienia użytkownika przy każdym odczycie, ponieważ odbiór musi działać przy blokadzie ekranu. To nie jest gwarancja sprzętowego StrongBox na każdym urządzeniu. Limit własnej koperty wynosi 512 KiB; błędy odczytu nie wypisują ciphertextu ani sekretu.

Oddzielne ustawienia odbiornika i metadane dostarczenia są w prywatnych preferencjach, a SDK przechowuje własne poświadczenia Pushy. Nie należy rozszerzać stwierdzenia o naszym szyfrowanym magazynie na każdą wewnętrzną daną SDK. Aplikacja ma `allowBackup=false`; reguły backupu i device transfer wykluczają wszystkie domeny danych. Reinstalacja nie jest automatycznym odtworzeniem starego członkostwa.

Tylko launcher `MainActivity` jest eksportowany. Własne odbiorniki Pushy, boot i dismiss oraz usługi odbioru, audio i ACK mają `exported=false`; JobService dodatkowo wymaga `BIND_JOB_SERVICE`. Wiadomość z dowolnego zewnętrznego broadcastu nie jest publicznym API odtwarzania. Obsługa kontrolek powiadomienia korzysta z własnych intencji, a zakres i generacja chronią opóźnione zakończenia operacji.

`401` może unieważnić tylko nadal aktualne poświadczenie i generację. Natywny znacznik odebrania dostępu jest trwały, aby spóźniony zapis Fluttera nie przywrócił odrzuconej sesji. Zakończenie członkostwa czyści stan, potwierdzenia, powiadomienia i dźwięk. Przy leave offline pozostają zaszyfrowane dane wyłącznie potrzebne do zakończenia operacji na serwerze; lokalny odbiór członkostwa zostaje wyłączony.

## 9. Autentyczność push, replay i zgody systemowe

`PushRuntime` wyłącza FCM/fallback, logowanie payloadów oraz wbudowany foreground service SDK; utrzymanie połączenia przejmuje nasza usługa. Włączona jest ścisła weryfikacja nazwy hosta SDK. Transport działa niezależnie od aktywnego Fluttera, ale wymaga świadomego opt-in, łączności i możliwości pracy w tle.

Odbiornik odczytuje tylko wspierany schemat. Szkolny alarm musi pasować do lokalnej szkoły, UUID, typu, rewizji, długości/treści i czasu. START ma rewizję 1, CANCEL 2. Trwały lokalny stan i historia eventów tłumią duplikaty oraz opóźniony START po odwołaniu. TTL wiadomości jest oddzielny od ważności alarmu; domyślnie odpowiednio do 300 s i do 24 h w walidatorze APK, z przyszłym skew do 30 s. Backend stosuje krótsze domyślne terminy testu: 120 s doręczenia i 10 min alarmu.

Walidacja zakresu i replay nie stanowi podpisu kryptograficznego payloadu. Posiadacz `PUSHY_SECRET_API_KEY` z wiedzą o trasie może zlecić wiadomość w prawidłowym formacie. `alarm_test` celowo nie ma `school_id` ani `device_id`; jest chroniony transportem dostawcy, opt-in, schematem, TTL i historią zdarzeń, nie szkolnym zakresem wiadomości. Dodanie podpisów backendu wymaga osobnego protokołu, dystrybucji kluczy i rotacji; nie jest obecnie wdrożone.

`state_changed` i challenge są rozdzielone od alarmów. `state_changed` sam nie wylogowuje i nie odbiera uprawnień — zapisuje pasującą, cichą wskazówkę dla synchronizacji HTTPS. Opóźniona lub podrobiona wskazówka nie zastępuje odpowiedzi API. Brak push o usunięciu nie blokuje następnego zwykłego sprawdzenia dostępu.

Aplikacja odczytuje rzeczywiste uprawnienia, stan kanałów, głośność alarmów, wyciszenie i politykę „Nie przeszkadzać”. Nie włącza samowolnie głośności i nie przestawia globalnego trybu telefonu. Dostęp do ustawień „Nie przeszkadzać”, zapisany wyjątek kanału, dopuszczenie alarmów i rzeczywista słyszalność są oddzielnymi stanami. Ustawienie `USAGE_ALARM` nie daje uniwersalnej gwarancji przejścia przez każdą blokadę producenta.

Kod respektuje wyłączone powiadomienia, kanały oraz wybór użytkownika dotyczący dźwięku i wibracji; dodatkowy odtwarzacz nie służy obchodzeniu odebranej zgody. Skończona usługa audio sprząta focus, wakelock, odtwarzacz i własny foreground po zakończeniu. Stałe ciche powiadomienie odbiornika informuje o działającym połączeniu w tle; jego kanał można ukryć oddzielnie, zachowując włączone kanały alarmów. Szczegółowe warunki opisuje [mechanizm Androida](powiadomienia-android.md).

## 10. Logi, diagnostyka i dane osobowe

Backend zwraca kontrolowane `{code, message}`. Globalne ustawienia wyłączają ujawnianie komunikatu, błędów bindowania i stacktrace w standardowych błędach. Obsługa API zapisuje klasę wyjątku/przyczyny i miejsce w kodzie zamiast treści żądania lub surowej odpowiedzi Pushy. DTO sekretów mają redagowane `toString()`. Panel ukrywa wrażliwe kolumny. Nie oznacza to, że dowolne dodatkowe logowanie frameworka/proxy będzie automatycznie bezpieczne.

Pushy wymaga `api_key` w query żądania dostawcy. Nie wolno włączać logowania pełnych URL/body wysyłki ani `jdk.httpclient.HttpClient.log`; stacktrace sieci może zawierać adres z sekretem. SDK ma wyłączone logowanie payloadów. Flutter pokazuje własne komunikaty, a debug socket zapisuje najwyżej kod errno. Do logów, zrzutów i zgłoszeń nie trafiają Bearery, `recoveryToken`, nonce, token Pushy, URI dźwięków, sekret MFA ani prywatne `.env`.

Eksport diagnostyki schematu 5 jest listą dozwolonych danych: producent/model, wersje systemu/aplikacji, wybrane ustawienia kanałów i głośności, stany odbiornika i odtwarzacza, klasyfikacje wyników i czasy. Nie eksportuje surowego snapshotu platformy, API tokenu, tokenu Pushy, URI dźwięku/fingerprintu ustawień, identyfikatorów szkoły/alarmu/zdarzenia ani danych osoby. Raport nadal ujawnia model telefonu, godziny aktywności i konfigurację prywatności — należy przekazywać go świadomie osobie pomagającej.

Backend przechowuje imię/nazwisko nauczyciela, szkołę, identyfikatory instalacji, trasy oraz historię poleceń i doręczeń. Uczeń nie ma rekordu osobowego w obecnym join. Historia może zachować `triggered_by_name` jako tekst nawet po usunięciu urządzenia/osoby, aby nie utracić informacji o autorze alarmu. Usunięcie urządzenia nie jest więc obietnicą wymazania wszystkich jego danych z audytu, backupów ani systemu Pushy.

Usunięcie szkoły obejmuje jej powiązane dane aplikacji; usunięcie urządzenia zachowuje historię szkoły; usunięcie QR zachowuje dotychczasowe dostępy. `mobile_state_outbox` może przez ograniczony czas zachować zaszyfrowany adres również po usunięciu rekordu, aby dostarczyć wskazówkę o zmianie dostępu; przy zakończeniu zadania usuwa ten adres. Konieczne pozostaje ustalenie polityki retencji historii, logów, kopii i danych dostawcy oraz odpowiedzialności szkoły/operatora. Kod nie jest potwierdzeniem spełnienia wszystkich obowiązków organizacyjnych.

## 11. Sekrety, build i infrastruktura

Trzymaj lokalne sekrety w ignorowanym `.env`, a na hostingu w konfiguracji usługi. Wzorzec `.env.example` zawiera przykładowe hasła. Plik `mobile/config/server.json` jest szablonem dla `server.local.json`. Dane z tej kopii są publiczne w APK i muszą ograniczać się do adresu serwera oraz parametrów aplikacji. Gradle kopiuje z otoczenia lub lokalnego `.env` do `BuildConfig` wyłącznie publiczne limity z zamkniętej listy.

Wersje `release` mają osobne ustawienia podpisu w katalogu `mobile/android`.
Wariant `demo` używa `demo-key.properties`, a `connected` używa `key.properties`.
Klucze i oba pliki konfiguracyjne muszą pozostać poza repozytorium. Bez odpowiedniej
konfiguracji powstaje niepodpisane APK. Aktualizacje wymagają zachowania klucza
danego wydania.

Repozytorium ma konfigurację Gitleaks z domyślnymi regułami. Wyjątek dotyczy dokładnego, deterministycznego klucza testowego i konkretnych fixture'ów, a nie całego katalogu ani dowolnego klucza. Samo istnienie konfiguracji nie dowodzi wykonania skanu przed każdym push. W razie ujawnienia sekretu usunięcie go z ostatniego commita nie wystarcza — konieczna jest rotacja i ocena historii/logów/artefaktów.

Przed publikacją, z katalogu repozytorium, przy Gitleaks **8.30.1 lub nowszym**:

```powershell
gitleaks git . --log-opts="--all --full-history" --redact=100
gitleaks git . --staged --redact=100
```

Pierwsze polecenie obejmuje historię wszystkich lokalnych referencji, drugie przygotowany indeks. Skan indeksu nie obejmuje nieprzygotowanych zmian; przed commitem należy świadomie objąć kontrolą finalny zestaw plików. `--redact=100` ogranicza ujawnianie znalezionych sekretów w samym raporcie.

Backendowy klient Pushy ma stały host HTTPS, `Redirect.NEVER`, deadline, limit odpowiedzi i bezpieczne klasy błędów; testowy override hosta dopuszcza wyłącznie jawny loopback. Klient nie przyjmuje URL dostawcy od telefonu, więc nie udostępnia ogólnego proxy HTTP. Telefon i backend używają standardowej weryfikacji TLS; nie ma zdalnej opcji wyłączenia weryfikacji.

Kontener backendu działa jako UID/GID `10001`, bez roota. Obraz ma healthcheck do lokalnego Actuator na `8081`, łagodne zamykanie i ograniczony czas kończenia pracy. Compose publikuje PostgreSQL i backend domyślnie tylko na `127.0.0.1`, używa trwałego wolumenu PostgreSQL oraz limitu pamięci backendu. W historycznym wdrożeniu HTTPS obsługiwało proxy Render, a baza była osobną usługą. Nie należy wystawiać administracyjnego portu `8081` ani PostgreSQL bez świadomych reguł dostępu.

Actuator udostępnia tylko `health`, bez szczegółów. Publiczny healthcheck `/login` hostingu potwierdza dostępność HTTP, a nie całą drogę alarmu. Stan dispatchera jest częścią wewnętrznego health, lecz sam healthcheck nie wysyła powiadomienia operatorowi i nie gwarantuje restartu. Dockerfile buduje z `-DskipTests`: udany build obrazu nie oznacza zaliczenia testów.

Współdzielone logowanie panelu, pamięciowe sesje/limitery HTTP i budzenie outbox zakładają dziś jedną aktywną instancję. Automatyczne skalowanie nie jest gotowym sposobem zapewnienia redundancji. Darmowy hosting testowy może się usypiać; nie jest podstawą deklaracji ciągłej dostępności. Aktualnych limitów/cenników dostawców nie należy wywodzić z archiwalnych porównań w dokumentacji.

## 12. Kopie, odtwarzanie i reakcja operatora

### Kopia i odzyskanie

Przed migracją lub resetem należy wykonać `pg_dump` w formacie custom, sprawdzić kod zakończenia i `pg_restore --list`, a następnie przetestować odtworzenie w osobnej pustej bazie. Czytelna lista archiwum nie zastępuje testu restore. Kopia zawiera dane osobowe, jawne kody QR i adresy Pushy, dlatego musi znajdować się poza repozytorium, być szyfrowana i mieć kontrolowany dostęp/retencję.

Osobno należy zachować `ADMIN_MFA_ENCRYPTION_KEY`, konfigurację połączenia, konta panelu i identyfikację wersji aplikacji/migracji. Klucz MFA jest potrzebny także do oczekujących danych challenge i `state_changed`. Nie wolno generować nowego klucza przy każdym deployu istniejącej bazy. Nie ma zaimplementowanej wielowersyjnej rotacji klucza szyfrującego — podmiana w Environment bez migracji szyfrogramów uniemożliwia ich odczyt.

Obecny zestaw Flyway to **V1, V2 i V3**, z końcową wersją `3`. Aktualna baza mająca obecne V1/V2 dostaje V3 bez resetu. Dawna testowa historia V1–V15 nie jest zgodna z nowym plikiem początkowym: przed przejściem wymagany jest świadomy reset dedykowanej bazy testowej albo osobno przygotowana migracja danych. Nie usuwa się samej historii Flyway ani nie używa `repair`/baseline do zamaskowania niezgodności.

Reset musi zatrzymać **wszystkie** korzystające z bazy backendy i workery, także auto-deploy; uśpienie serwera nie jest zatrzymaniem. Przed destrukcyjnym SQL operator porównuje host, `current_database()`, `current_user`, właściciela schematu i listę tabel. Nie stosuje się procedury kasowania schematu do bazy współdzielonej z innymi aplikacjami. Po resecie uruchamia się właściwy nowy obraz, sprawdza trzy migracje, ponownie konfiguruje MFA, szkoły i QR. Telefony dołączają ponownie. Pełny [runbook resetu i komendy](stack-technologiczny.md#świadomy-reset-osobnej-bazy-testowej) są w stacku technologicznym.

Odtworzenie starej kopii wymaga odpowiadającej jej wersji backendu i klucza. Zewnętrzne połączenie administracyjne PostgreSQL powinno mieć kontrolę adresów IP i wymagać TLS; nie wkleja się pełnego URL z hasłem do terminalowego logu, czatu ani repozytorium. Rozdzielenie konta runtime od roli migracji i inicjalizacji bazy jest nadal zadaniem produkcyjnym.

### Minimalne działania po incydencie

| Sytuacja | Działanie |
| --- | --- |
| Ujawniony kod QR | Usuń zaproszenie, wydaj nowe, sprawdź utworzone instalacje. Usunięcie QR nie odbiera już przyznanego dostępu. |
| Zgubiony telefon / ujawniony Bearer | Odbierz dostęp instalacji lub usuń ją w panelu. Sprawdź historię i aktywne trasy. Nowe dołączenie wymaga zaufanego QR. |
| Ujawniony klucz Pushy | Obróć sekret u dostawcy i w backendzie, odtwórz kontener/usługę, sprawdź logi i artefakty. Wysłane wiadomości mogą nadal być w drodze; nie uznawaj ich za wycofane. |
| Ujawnione konto panelu | Zmień hasło i kontrolowanie unieważnij aktywne sesje; oceń MFA i zmiany administracyjne. Sama zmiana zmiennej środowiskowej bez ponownego uruchomienia nie wczyta nowej wartości. |
| Utrata klucza szyfrującego | Odtwórz właściwą kopię sekretu. Bez niej baza nie odszyfruje MFA i oczekujących danych; nie zastępuj go losową wartością w nadziei naprawy. |
| Worker `DOWN` / zatrzymany postęp | Usuń przyczynę bazy/schedulera/zasobów i kontrolowanie uruchom backend ponownie; zachowane rekordy odtworzą pracę z ważnym TTL. |
| Błędny sekret dostawcy | Wynik `AUTHENTICATION_FAILED` jest trwały. Po poprawieniu konfiguracji utwórz nową próbę; nie oczekuj nieskończonego retry zakończonego rekordu. |

Zmiana `.env` Compose wymaga odtworzenia kontenera z nowym środowiskiem; samo `docker compose restart` wczytuje poprzednie zmienne kontenera. Zmiana sekretu Pushy nie wymaga resetu bazy.

## 13. Co pozostaje przed wdrożeniem produkcyjnym

Poniższe punkty są pracą do wykonania lub potwierdzenia, nie opisem gotowych funkcji:

- kontrolowana weryfikacja i zatwierdzanie nauczycieli, odrębne konta/zakresy administratorów szkół i sposób odbierania uprawnień;
- test proxy: Secure cookies, TLS, adres klienta i podrobione nagłówki, ograniczenie dostępu do bazy i Actuator;
- limity rozmiaru/czasu/współbieżności całego API, próby obciążenia dla jednej szkoły i wspólnego Wi-Fi;
- automatyczne szyfrowane backupy poza usługą, test restore z MFA, retencja, wymagany czas odtworzenia i dopuszczalna utrata danych;
- monitoring opóźnienia/wieku outbox, API, pamięci, dysku, kopii i dostępności drogi push, z osobą reagującą na awarie;
- wersjonowane release, testy przed wdrożeniem, kontrolowane migracje i sprawdzony rollback; rotacja kluczy oraz odzyskanie MFA;
- retencja i uprawnienia do danych, informacja o prywatności i ustalenia z organizacją/dostawcami;
- rozwiązanie wieloinstancyjne, jeśli wymagana jest redundancja, oraz decyzja o dodatkowym podpisie payloadu w odpowiednim modelu zagrożeń;
- dalsze testy fizycznych telefonów, utraty/odzyskania sieci, restartów, długiego tła, odebranych zgód i zmienionego czasu. Udany pojedynczy test nie dowodzi pełnej dostępności.

## 14. Źródła implementacji

- [SecurityConfiguration](../backend/src/main/java/pl/schoolalarm/backend/config/SecurityConfiguration.java), [DeviceApiSecurityConfiguration](../backend/src/main/java/pl/schoolalarm/backend/config/DeviceApiSecurityConfiguration.java), [DeviceApiTokenFilter](../backend/src/main/java/pl/schoolalarm/backend/security/DeviceApiTokenFilter.java), [application.properties](../backend/src/main/resources/application.properties).
- [MfaService](../backend/src/main/java/pl/schoolalarm/backend/service/MfaService.java), [TotpService](../backend/src/main/java/pl/schoolalarm/backend/service/TotpService.java), [MfaSecretCipher](../backend/src/main/java/pl/schoolalarm/backend/security/MfaSecretCipher.java), [MfaSession](../backend/src/main/java/pl/schoolalarm/backend/security/MfaSession.java), [AdminMfaController](../backend/src/main/java/pl/schoolalarm/backend/controller/AdminMfaController.java).
- [DeviceApiTokenService](../backend/src/main/java/pl/schoolalarm/backend/security/DeviceApiTokenService.java), [MembershipJoinRecovery](../backend/src/main/java/pl/schoolalarm/backend/service/MembershipJoinRecovery.java), [DeviceService](../backend/src/main/java/pl/schoolalarm/backend/service/DeviceService.java), [SchoolAlarmRepository](../backend/src/main/java/pl/schoolalarm/backend/repository/SchoolAlarmRepository.java).
- [PushBindingService](../backend/src/main/java/pl/schoolalarm/backend/service/PushBindingService.java), [PushBindingSecrets](../backend/src/main/java/pl/schoolalarm/backend/security/PushBindingSecrets.java), [PushyClient](../backend/src/main/java/pl/schoolalarm/backend/service/PushyClient.java), [MobileStatePushService](../backend/src/main/java/pl/schoolalarm/backend/service/MobileStatePushService.java).
- [TokenBucket](../backend/src/main/java/pl/schoolalarm/backend/security/TokenBucket.java), [TokenBucketRegistry](../backend/src/main/java/pl/schoolalarm/backend/security/TokenBucketRegistry.java), [RateLimitDecision](../backend/src/main/java/pl/schoolalarm/backend/security/RateLimitDecision.java), [pozostałe limitery](../backend/src/main/java/pl/schoolalarm/backend/security), [trwałe wiadro challenge](../backend/src/main/java/pl/schoolalarm/backend/repository/PushBindingRepository.java).
- [AdminTableCatalog](../backend/src/main/java/pl/schoolalarm/backend/config/AdminTableCatalog.java), [szablony panelu](../backend/src/main/resources/templates), [panel.js](../backend/src/main/resources/static/admin/static/panel.js), [AdminDeletionService](../backend/src/main/java/pl/schoolalarm/backend/service/AdminDeletionService.java).
- [HttpSchoolApi](../mobile/lib/service/school_api.dart), [ApiConfig](../mobile/lib/config/api_config.dart), [SecureSessionStore](../mobile/android/app/src/main/java/pl/schoolalarm/mobile/session/SecureSessionStore.java), [SchoolAlarmRuntime](../mobile/android/app/src/main/java/pl/schoolalarm/mobile/push/SchoolAlarmRuntime.java), [PushRuntime](../mobile/android/app/src/main/java/pl/schoolalarm/mobile/push/PushRuntime.java).
- [AndroidManifest](../mobile/android/app/src/main/AndroidManifest.xml), [backup_rules](../mobile/android/app/src/main/res/xml/backup_rules.xml), [data_extraction_rules](../mobile/android/app/src/main/res/xml/data_extraction_rules.xml), [Gradle app](../mobile/android/app/build.gradle.kts), [NotificationDiagnostics](../mobile/lib/service/notification_diagnostics.dart).
- [Migracje](../backend/src/main/resources/db/migration), [Dockerfile](../backend/Dockerfile), [Compose](../compose.yaml), [.env.example](../.env.example), [.gitleaks.toml](../.gitleaks.toml).
