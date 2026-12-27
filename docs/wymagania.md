# Wymagania projektu AlarmSystem

Projekt zakończył się na etapie **alarmów testowych**. Poniższe wymagania
opisują wariant z serwerem, sprawdzany na Androidzie w wersji **0.1.0+6**
w październiku 2026 r. Dawne wdrożenie jest niedostępne.

[Demo offline](stack-technologiczny.md#demo-offline) w wersji **0.2.0+7**
pozwala wybrać rolę i prześledzić alarm oraz odwołanie na jednym telefonie.
Do sprawdzenia panelu i komunikacji między urządzeniami potrzebne jest
[własne środowisko](stack-technologiczny.md#uruchomienie-backendu-lokalnie).

## Cel i granice systemu

AlarmSystem przypisuje telefon do szkoły, przekazuje alarm testowy przez internet,
pokazuje jego stan i odwołanie oraz uruchamia powiadomienie, krótki dźwięk i wibracje.
Nauczyciel uruchamia alarm w aplikacji; uczeń odbiera sygnał i odczytuje stan.
Administrator systemu zarządza szkołami, zaproszeniami i instalacjami przez panel WWW.

Dźwięk ma działać także przy zwykłym wyciszeniu i w „Nie przeszkadzać”, jeżeli
ustawienia dopuszczają alarmy. Nie oznacza to przełamania każdej blokady: znaczenie
mają zgody, głośność alarmów, polityka telefonu, stan procesu, sieć, bateria oraz
dostępność backendu i Pushy. Udana próba modelu nie gwarantuje zgodności całej marki.
System nie ma zadeklarowanego SLA, gwarantowanego czasu doręczenia ani potwierdzenia,
że człowiek usłyszał sygnał.

## Role i dostęp

| Rola | Zaimplementowane uprawnienia | Ograniczenia |
|---|---|---|
| Administrator całego systemu | Hasło i TOTP; tworzenie/usuwanie szkół; generowanie i usuwanie zaproszeń; podgląd rekordów; usuwanie urządzeń. | Panel nie wysyła alarmów i nie jest panelem administratora pojedynczej szkoły. |
| Nauczyciel | Dołączenie kodem nauczyciela, podanie imienia i nazwiska; odczyt stanu; uruchomienie i odwołanie alarmu testowego swojej szkoły; test własnego telefonu. | Szkołę i rolę rozstrzyga backend. Brak osobnego procesu zatwierdzania przez administratora szkoły. |
| Uczeń | Dołączenie kodem ucznia bez imienia i nazwiska; odczyt i odbiór alarmów szkoły; test własnego telefonu. | Nie może uruchamiać ani odwoływać alarmów szkolnych. |

Zaproszenie nauczyciela daje realne uprawnienia po dołączeniu. Obecna procedura
organizacyjna zakłada przekazanie go uprawnionej osobie w obecności administratora.
Samo wpisanie nazwiska nie weryfikuje tożsamości. Lokalny zapis roli w telefonie
nie jest dowodem uprawnienia dla API.

## Wymagania funkcjonalne — obecna implementacja

### WF-01. Szkoły i zaproszenia

Administrator tworzy szkołę oraz zaproszenie dla wybranej szkoły i roli ucznia lub
nauczyciela. QR zawiera losowy kod; szkoła i rola pochodzą z bazy, nie z decyzji
telefonu. QR można wyświetlić i pobrać jako SVG. Zaproszenie jest wielokrotne do
upływu ważności, domyślnie 24 godzin. Zmiana konfiguracji ważności dotyczy nowych
zaproszeń. Wygaśnięcie lub usunięcie kodu blokuje nowe dołączenia, zachowując już
utworzone członkostwa.

Usunięcie zaproszenia wymaga wpisania `USUŃ`, urządzenia — jego identyfikatora,
a szkoły — jej nazwy. Widok pokazuje zakres operacji. Usunięcie szkoły kasuje jej
powiązane dane w transakcji i zachowuje inne szkoły oraz słowniki systemowe.
Usunięcie urządzenia zachowuje szkolną historię alarmów.

Panel ma paginację, ukrywa sekrety w podglądzie i odświeża widoczne dane, domyślnie
co 15 sekund oraz po powrocie do karty lub odzyskaniu sieci. Nie powinien przy tym
nadpisywać wpisywanych formularzy ani potwierdzenia usuwania.

### WF-02. Dołączenie i trwała sesja telefonu

Aplikacja skanuje QR aparatem lub przyjmuje pełny kod ręcznie. Kamera nie jest
obowiązkowa; odmowa zgody nie blokuje ręcznego dołączenia. Przed dołączeniem
użytkownik widzi szkołę oraz rolę i potwierdza wybór. Nauczyciel podaje poprawne
imię i nazwisko; osoba i instalacja zapisują się w jednej transakcji. Nazwy są
walidowane i normalizowane do Unicode NFC.

Formularz nauczyciela wymaga zaznaczenia „Potwierdzam poprawność podanych danych”.
To lokalna blokada UI: checkbox nie jest zapisywaną w backendzie zgodą ani
weryfikacją tożsamości. API niezależnie waliduje imię i nazwisko.

Instalacja otrzymuje token API. Telefon chroni sesję magazynem natywnym opartym na
Android Keystore i wiąże ją z adresem serwera. Po ponownym uruchomieniu odtwarza
szkołę, sprawdzając dostęp w API. Dołączenie ma obsługę ponowień po utracie
odpowiedzi. W aplikacji aktywne jest jedno przypisanie do szkoły.

### WF-03. Ustawienia telefonu i świadome zgody

Widok **Powiadomienia i uprawnienia** obejmuje powiadomienia, dźwięk, wibracje,
głośność alarmów, „Nie przeszkadzać”, pracę w tle i odbiór Pushy. Aplikacja odczytuje
dostępne ustawienia i sprawdza je po powrocie z systemu. Zwykły widok ma krótkie
instrukcje i przyciski; szczegóły techniczne są w rozwijanej diagnostyce i eksporcie.

Publiczne ekrany ustawień Androida są pierwszym wyborem, potem ekrany zastępcze.
Nie ma kompletnej, potwierdzonej mapy prywatnych ekranów każdej wersji realme UI,
One UI i HyperOS. Dostęp do ustawień „Nie przeszkadzać”, wyjątek kanału,
dopuszczenie alarmów i zwykłe wyciszenie to różne stany.

Użytkownik sam włącza odbiór Pushy i zatwierdza zgody systemowe. Aplikacja nie
podnosi automatycznie głośności, nie wyłącza „Nie przeszkadzać” i nie uznaje samego
specjalnego dostępu za dowód słyszalności. Ocena „ustawienia pozwalają” opisuje
warunki odczytane z systemu; ostateczna próba wymaga odsłuchu.

### WF-04. Potwierdzone powiązanie Pushy

Po włączeniu odbioru SDK uzyskuje token Pushy. Backend wiąże go z uwierzytelnioną
instalacją po automatycznym potwierdzeniu odebrania cichego wyzwania. Samo
przesłanie tokenu nie dowodzi kontroli nad odbiornikiem. Proces ma ograniczony czas
ważności, liczbę prób i ponowienia.

Po reinstalacji poprawny dowód może zastąpić wcześniejszą instalację powiązaną z
tym tokenem. Zastąpienie następuje po weryfikacji, z zachowaniem historii.
Nie ma ręcznej procedury przejmowania tokenu w panelu.

### WF-05. Trzy rodzaje prób

| Próba | Zakres | Co sprawdza |
|---|---|---|
| Lokalna „Uruchom próbę alarmu” | Ten telefon; bez backendu i Pushy. | Powiadomienie, wspólny odtwarzacz, wibracje i bieżące ustawienia. |
| „Sprawdź odbiór ze szkoły” | Backend → Pushy → ta instalacja. | Rejestrację, internet, kolejkę, odbiór, prezentację i sygnalizację jednego telefonu. |
| Nauczyciel: „Wyślij alarm testowy” | Szkoła nauczyciela. | Zapis alarmu, rozesłanie do odbiorników szkoły i osobne odwołanie. |

Wszystkie te ścieżki oraz odwołanie korzystają ze wspólnego mechanizmu dźwięku.
Usunięto eksperymentalny przycisk „Sprawdź sam dźwięk”. Udana próba lokalna nie
potwierdza sprawności serwera ani odbioru w tle.

### WF-06. Alarm szkolny i odwołanie

Tylko nauczyciel należący do szkoły może uruchomić lub odwołać jej alarm testowy.
Backend sprawdza rolę, szkołę, stan i limity operacji. Dla szkoły nie można utworzyć
drugiego aktywnego alarmu testowego równolegle.

Przed startem interfejs wymaga potwierdzenia i informuje, że sygnał obejmie telefony
szkoły. Nierozstrzygnięte polecenie blokuje bezrefleksyjne wysłanie nowego; jawne
ponowienie też wymaga potwierdzenia i używa poprzedniego identyfikatora. Użytkownik
widzi, że ponowienie może dopiero teraz wykonać wcześniej niezapisaną operację.

Polecenie ma identyfikator żądania pozwalający odczytać wynik i ponowić tę samą
operację po utracie odpowiedzi. Użycie identyfikatora dla innej operacji jest
odrzucane. Zapis alarmu, zdarzenia i odbiorców kolejki jest transakcyjny. Domyślnie
alarm jest ważny 10 minut, a okna dostarczenia startu i odwołania wynoszą po
120 sekund. To ustawienia, nie obietnica czasu doręczenia.

Odwołanie jest osobnym zdarzeniem z wyższą rewizją i własnym sygnałem. Backend
zapisuje je również przy chwilowym braku konfiguracji dostawcy. Wygaśnięcie nie
uruchamia nowego sygnału. Domyślnie informacja o odwołaniu jest w widoku do 30 minut.

### WF-07. Odbiór i sygnalizacja Androida

Wiadomości odbiera natywny kod Java, bez działającego ekranu Fluttera. Sprawdza
strukturę, adresata, identyfikatory, ważność i rewizję; odrzuca duplikaty oraz
spóźniony start, jeśli zna już odwołanie. Telefon pokazuje powiadomienie, osobno
uruchamia krótki dźwięk i wibracje zgodnie z ustawieniami. Głośność pochodzi z
paska **alarmów**, nie multimediów.

Kanał o wysokiej ważności umożliwia baner; jego pokazanie rozstrzyga system i
użytkownik. Dźwięk odtwarza własny `MediaPlayer` z `USAGE_ALARM`. Sygnalizacja
jest skończona, nie jest stale dzwoniącym budzikiem wymagającym potwierdzenia.

Odbiór w tle używa włączanej przez użytkownika usługi z cichym stałym
powiadomieniem. Krótka usługa odtwarzania działa na czas sygnału. Zamknięcie
widoku lub usunięcie z ostatnich programów trzeba odróżniać od systemowego
„Wymuś zatrzymanie”, wyłączenia odbioru i dodatkowych ograniczeń producenta.
Nie ma gwarancji odbioru we wszystkich tych stanach.

### WF-08. Stan, offline i odzyskiwanie połączenia

API jest źródłem uprawnień i stanu szkoły. Przy błędzie widok zachowuje ostatni
znany stan z informacją o braku aktualnych danych; nie jest to bieżące potwierdzenie
bezpieczeństwa. Akcje zarządzania wymagają aktualnie potwierdzonego dostępu i stanu.

Synchronizacja następuje po starcie, powrocie z tła, odzyskaniu internetu, zdarzeniu
Pushy, własnej operacji i ręcznym odświeżeniu. Zbiegające się wyzwalacze są scalane,
a błędy mają ograniczone retry z rosnącym odstępem. Aplikacja nie odpytuje bez
końca API o alarmy, gdy nic się nie dzieje. Czasowe sprawdzanie wyniku trwa tylko
podczas uruchomionej próby odbioru pojedynczego telefonu.

### WF-09. Opuszczenie szkoły i odebranie dostępu

Opuszczenie szkoły wymaga potwierdzenia po pięciu sekundach i operacji backendu;
nie jest wyłącznie skasowaniem lokalnego napisu. Usunięcie szkoły lub urządzenia
zapisuje cichą wskazówkę `state_changed`. Telefon sprawdza dostęp także przy
następnym uruchomieniu, powrocie z tła i połączeniu z siecią.

Potwierdzona odpowiedź API o utracie dostępu usuwa sesję i lokalne alarmy, zamyka
stare widoki i prowadzi do dołączenia. Sam push nie usuwa sesji, a spóźniona wiadomość
starej instalacji nie powinna usunąć nowego przypisania. Telefon offline wykryje
zmianę po odzyskaniu kontaktu. Wiadomości przekazane wcześniej Pushy mogą pozostać
w drodze mimo późniejszego usunięcia urządzenia.

### WF-10. Kolejki i potwierdzenia

Backend przechowuje zadania w PostgreSQL z ograniczonymi retry, ważnością,
dzierżawami i odzyskiwaniem po restarcie. Pracę wyzwalają zdarzenia po commicie
i jednorazowe timery; pusta kolejka nie jest stale odpytywana. Telefon odsyła
etapy odbioru/prezentacji; natywny kod ma ograniczoną kolejkę ponowień potwierdzeń
po błędzie sieci.

Przyjęcie polecenia przez API, zapis kolejki, przyjęcie przez Pushy, odbiór na
telefonie, publikacja powiadomienia i uruchomienie odtwarzacza to osobne etapy.
Żaden sam w sobie nie potwierdza, że człowiek usłyszał alarm.

## Wymagania jakościowe i ograniczenia

| Obszar | Wymaganie / stan |
|---|---|
| Bezpieczeństwo | HTTPS, token instalacji, autoryzacja według szkoły i roli; hasło + TOTP panelu; walidacja, CSRF panelu i limity nadużyć. Szczegóły: [bezpieczeństwo](bezpieczenstwo.md). |
| Dane | Uczeń nie podaje imienia i nazwiska, nauczyciel je podaje. Identyfikatory, adresy i tokeny także wymagają ochrony; brak nazwiska ucznia nie oznacza pełnej anonimowości. |
| Zgody | Kamera, powiadomienia, odbiór w tle i wyjątki systemowe mają czytelny cel. Odmowa wymaga informacji o ograniczeniu, bez samowolnej zmiany ustawień. |
| Użyteczność | Polski, prosty język, duże przyciski i krótkie instrukcje; technika w diagnostyce. Testy UI obejmują mały ekran i tekst 200%, nie są pełnym audytem dostępności. |
| Android | Instalacja od API 24 według użytego SDK, konfiguracja alarmów od API 26. [Stack](stack-technologiczny.md) wyjaśnia zależność od Flutter SDK. Fizyczne potwierdzenie obejmuje tylko zapisane modele/scenariusze. |
| Niezawodność | Transakcje, idempotencja, rewizje, TTL, deduplikacja i ograniczone retry działają. Brak zadeklarowanego SLA i gwarancji obejścia odcięcia sieci lub blokady systemu. |
| Utrzymanie | Migracje, trwała baza, healthcheck i konfiguracja środowiskowa istnieją. Backup/restore, monitoring, redundancja i wydajność wymagają procedur oraz pomiarów wdrożenia. |

## Poza zakresem prototypu

Poniższe pomysły i warunki wdrożenia pozostały na etapie analizy.

| Element | Stan / potrzebna decyzja |
|---|---|
| Kategorie alarmów i instrukcje bezpieczeństwa | W słowniku jest jedna kategoria `SCHOOL_TEST`. Pozostałe komunikaty, procedury użycia i akceptacja szkoły są do opracowania. |
| Widget nauczyciela i ucznia | Brak działających widgetów Androida i iOS. Docelowo szybka akcja nauczyciela i widok stanu ucznia; ochrona przed przypadkowym uruchomieniem wymaga projektu. |
| Administrator szkoły | Brak osobnego konta/panelu i zatwierdzania nauczyciela po dołączeniu. Potrzebny model uprawnień, audytu oraz odzyskiwania dostępu. |
| iPhone / iOS | Słownik platform uwzględnia iOS, ale w obecnym repozytorium nie ma katalogu aplikacji iOS ani odbioru Pushy/APNs, sygnalizacji i sprawdzonego wydania iOS. Critical Alerts, Time Sensitive i AlarmKit były tematami researchu, nie wdrożoną integracją ani przyznaną zgodą Apple. |
| Publikacja | Są testowe APK i konfiguracja podpisu release. Publikacja sklepowa, ocena usługi `specialUse` i spełnienie wymogów sklepów nie są potwierdzone. |
| Realne zagrożenia | Wymagają zaakceptowania ograniczeń, warunków dostawcy, prywatności/retencji, alternatywnego alarmowania, utrzymania, testów obciążenia i odtworzenia. Brak deklaracji zastąpienia szkolnego systemu bezpieczeństwa. |

## Kryteria weryfikacji przed ewentualnym pilotażem

1. Dla każdego telefonu wykonać lokalną próbę, próbę odbioru pojedynczego telefonu
   i alarm szkolny z odwołaniem. Dźwięk, wibracje, wpis i baner oceniać oddzielnie.
2. Powtórzyć przy dźwięku, wibracjach, wyciszeniu, „Nie przeszkadzać” z dozwolonymi
   alarmami oraz przy zablokowanym ekranie i zamkniętym widoku. Osobno sprawdzić
   alarmy zabronione i głośność alarmów zero: wynik ma respektować wybór użytkownika.
3. Sprawdzić cofnięcie zgód, utratę i powrót sieci, restart, duplikaty, odwołanie
   przed spóźnionym startem i wygaśnięcie.
4. Sprawdzić izolację szkół, odmowę komend ucznia, ponowienie polecenia, usunięcie
   szkoły/urządzenia i ponowne dołączenie/reinstalację.
5. Przed pilotażem ustalić liczbę odbiorców i zmierzyć pełną drogę, szkolne Wi-Fi,
   kolejki i recovery. Wprowadzić monitoring oraz sprawdzony backup/restore.
   Nie wyprowadzać pojemności z kilku udanych prób.

Historia prób: [testy urządzeń](testy-urzadzen.md). Kanały, odtwarzacz i stałe
powiadomienie: [mechanizm Androida](powiadomienia-android.md). API, zdarzenia i
model danych: [przepływy danych](przeplywy-danych.md).

## Źródła implementacji

- [Kontrolery](../backend/src/main/java/pl/schoolalarm/backend/controller),
  [logika alarmów](../backend/src/main/java/pl/schoolalarm/backend/service/SchoolAlarmService.java),
  [repozytorium alarmów](../backend/src/main/java/pl/schoolalarm/backend/repository/SchoolAlarmRepository.java).
- [Schemat i słowniki](../backend/src/main/resources/db/migration),
  [panel](../backend/src/main/resources/templates/admin),
  [limity i TTL](../backend/src/main/resources/application.properties).
- [Kontroler dołączonej aplikacji](../mobile/lib/controller/connected_school_controller.dart),
  [ekran szkoły](../mobile/lib/screens/connected_school_home.dart),
  [ustawienia](../mobile/lib/screens/notification_setup_screen.dart),
  [sesja](../mobile/lib/service/session_store.dart).
- [Odbiornik Pushy](../mobile/android/app/src/main/java/pl/schoolalarm/mobile/push),
  [sygnalizacja Androida](../mobile/android/app/src/main/java/pl/schoolalarm/mobile/notifications),
  [manifest wspólny](../mobile/android/app/src/main/AndroidManifest.xml),
  [manifest wariantu connected](../mobile/android/app/src/connected/AndroidManifest.xml).
