# AlarmSystem — Android

Wersja testowa **0.1.0 / build 6** przywraca możliwość wyskakiwania banera
przy własnym odtwarzaniu dźwięku: [baner alarmu](../docs/android-alarm-banner.md).
Zachowuje poprawkę builda 5 dotyczącą gubienia odświeżenia oczekującego
za nieudanym odczytem serwera: [odzyskiwanie połączenia](../docs/android-connection-recovery.md).
Zachowuje wspólny odtwarzacz z builda 4 do głównej próby,
alarmów Pushy oraz odwołania alarmu. Usunięto osobny przycisk „Sprawdź sam dźwięk”.
Instrukcja: [testy aktualnego builda na telefonach](../docs/android-build6-device-tests.md).

Aplikacja Flutter łączy się z backendem HTTPS: odczytuje rzeczywisty QR,
rejestruje instalację, zapisuje jej token w magazynie szyfrowanym przez Android
Keystore i przywraca szkołę po ponownym uruchomieniu. Nauczyciel wysyła i odwołuje
alarm testowy dla szkoły, a uczeń widzi aktualny stan. Odbiór Pushy i obsługa
alarmów w tle działają natywnie, bez aktywnego ekranu Fluttera.

Powiadomienia, „Nie przeszkadzać”, dźwięk, wibracje, baterię i odbiór Pushy
konfigurujesz w **Twoja szkoła → Otwórz ustawienia**. W tym samym widoku są
próba lokalnej sygnalizacji oraz wysyłka z serwera na ten jeden telefon.
Przycisk nauczyciela na głównym ekranie wysyła próbę do całej szkoły.
Skaner ma model ML Kit dołączony do APK. Widgety i wersja iOS pozostają kolejnym etapem.

## Uruchomienie na telefonie

Potrzebne są Flutter SDK, Android SDK i telefon z włączonym debugowaniem USB.
W katalogu `mobile` wykonaj:

```powershell
flutter pub get
flutter devices
flutter run -d 129733e8 --dart-define-from-file=config/server.json
```

Ostatnia wartość to identyfikator obecnego telefonu testowego. Przy innym urządzeniu
użyj identyfikatora z `flutter devices`. Po poprawnym połączeniu debuggera `r` wykonuje
hot reload, `R` hot restart, a `q` kończy sesję.

APK do ręcznej instalacji można zbudować poleceniem:

```powershell
flutter build apk --debug --dart-define-from-file=config/server.json
```

Plik: `build/app/outputs/flutter-apk/app-debug.apk`. To wersja debug, do lokalnych prób.

`config/server.json` zawiera wyłącznie publiczną konfigurację kompilacji:

- `API_BASE_URL` — stały origin HTTPS, bez loginu, hasła, ścieżki i sekretów;
- `API_TIMEOUT_SECONDS` — domyślnie 90 sekund, aby uwzględnić uruchamianie serwera;
- `API_SYNC_RETRY_BASE_SECONDS` — domyślnie 2 sekundy, początkowy odstęp ponowienia nieudanej synchronizacji;
- `API_SYNC_RETRY_MAX_SECONDS` — domyślnie 60 sekund, maksymalny odstęp ponowień;
- `API_SYNC_RETRY_MAX_ATTEMPTS` — domyślnie 6, limit automatycznych ponowień po błędzie;
- `API_SELF_TEST_CHECK_SECONDS` — domyślnie 5 sekund, odstęp sprawdzania wyniku wyłącznie trwającej próby pojedynczego telefonu;
- `API_SELF_TEST_TIMEOUT_SECONDS` — domyślnie 120 sekund, granica oczekiwania dla starego serwera bez `expiresAt`; odpowiedź aktualnego serwera określa właściwy termin;
- `API_PUSH_RETRY_SECONDS` — domyślnie 15 sekund, odstęp ponowienia po błędzie rejestracji powiadomień; podczas weryfikacji aplikacja respektuje też czas podany przez serwer;
- `DEMO_MODE` — `false` dla integracji z serwerem.

Adres można też podać przez `--dart-define=API_BASE_URL=https://twoj-serwer.example`.
Brak poprawnego adresu nie włącza demonstracji: aplikacja pokaże błąd konfiguracji.
Adres nie pochodzi z kodu QR. Przekierowania HTTP są odrzucane, aby nie przesłać
tokenu na inny host. Zmiana originu blokuje użycie zapisanej sesji poprzedniego serwera.
Secret API Key Pushy pozostaje wyłącznie w zmiennych środowiskowych backendu.
Nie dodawaj go do konfiguracji Fluttera, plików JSON ani APK.

## Synchronizacja po zdarzeniach

Otwarta aplikacja nie odpytuje cyklicznie backendu o stan alarmów ani natywnego
odbiornika o nowe wiadomości. Odbiornik Androida przekazuje zmiany do Fluttera
przez strumień zdarzeń. Alarm działa natywnie również przy zamkniętym widoku.

Jednorazowa synchronizacja następuje po uruchomieniu, powrocie z tła, odzyskaniu
internetu, odebraniu nowego alarmu lub cichej informacji o zmianie danych oraz po
własnych operacjach użytkownika. Ręczny przycisk pozostaje dostępny; automatyczna
synchronizacja nie zmienia jego podpisu na „Odświeżanie…”. Zbiegające się wyzwalacze
są scalane, a nieudane żądania mają ograniczone ponowienia z rosnącym odstępem.

Usunięcie szkoły lub urządzenia zapisuje na backendzie ciche zlecenie Pushy
`state_changed`. Powiadomienie jest wyłącznie wskazówką do sprawdzenia dostępu:
sesję usuwa potwierdzona odpowiedź uwierzytelnionego API. Spóźniona wiadomość
dotycząca poprzedniego urządzenia nie kończy nowej sesji. Samo ukrycie stanu
„Alarm odwołany” po czasie ustawionym na serwerze jest lokalną zmianą widoku.

W `android/gradle.properties` wyłączono przyrostowy cache kompilatora Kotlina.
Zapobiega to błędowi różnych dysków, gdy projekt jest na E:, a pakiety z Pub na C:.
Dotyczy to bibliotek Androida; hot reload kodu Darta pozostaje dostępny.

## Co można sprawdzić

1. Ekran powitalny z nazwą AlarmSystem.
2. Skanowanie QR aparatem: prośba o uprawnienie, ramka skanowania i latarka, jeśli
   urządzenie ją obsługuje. Po wyjściu z ekranu lub przejściu w tło aparat jest zatrzymywany.
3. Odmowa dostępu do aparatu i przejście do ręcznego wpisania kodu.
4. Ręczne wpisanie lub wklejenie kodu; niepoprawny format wyświetla błąd.
5. Podgląd zaproszenia pobrany z serwera: szkoła, rola i ważność kodu. Użytkownik
   nie wybiera uprawnień samodzielnie; określa je zapis zaproszenia w bazie.
6. Formularz nauczyciela: wymagane imię, nazwisko i checkbox potwierdzenia. Walidacja
   obsługuje Unicode, polskie litery, złożone nazwiska, apostrofy i limit 100 znaków po
   normalizacji NFC. Checkbox jest tylko stanem UI.
7. Domyślny ekran **Twoja szkoła** z rolą i danymi nauczyciela. Dołączenie jest
   zapamiętywane po zamknięciu aplikacji. **Opuść szkołę** wymaga osobnego
   potwierdzenia, odblokowanego po 5 sekundach; samo odliczanie nie usuwa danych.
8. Wspólny ekran konfiguracji uprawnień Androida, baterii i odbioru Pushy oraz
   prawdziwe lokalne powiadomienie testowe z dźwiękiem i wibracją, bez połączenia
   z serwerem.
9. Automatyczne przypisanie tokenu Pushy po potwierdzeniu odbioru cichej wiadomości
   technicznej przez bieżącą instalację. Podczas konfiguracji pozostaw aplikację otwartą.
   Po reinstalacji potwierdzona nowa instalacja zastępuje starą; szkoła i rola wynikają
   wyłącznie z nowego QR. Nie trzeba kopiować tokenów ani wykonywać ręcznego odzyskiwania
   w panelu. Do zakończenia weryfikacji aplikacja pokazuje oczekiwanie i blokuje zdalny test.
10. Zdalny test pojedynczego telefonu: **Otwórz ustawienia → Sprawdź odbiór ze
    szkoły**. Potwierdzenie dotyczy konkretnego `eventId`, nie poprzedniej próby.
11. Dwa telefony lub telefon i emulator: nauczyciel **Wyślij alarm testowy**,
    uczeń **Alarm testowy**, następnie nauczyciel **Odwołaj alarm** i uczeń
    **Alarm odwołany**. Uczniowi nie pokazujemy przycisków zarządzania alarmami.
12. Ponowienie po przerwaniu internetu, odtworzenie dołączenia po zamknięciu
    procesu, opuszczenie szkoły bez internetu i dokończenie go po ponownym połączeniu.

Przed próbą musisz wdrożyć backend z endpointami podglądu, odzyskiwania dołączenia,
opuszczenia szkoły oraz alarmów opisanymi w kodzie tego repozytorium. Stare wdrożenie
obsługujące wyłącznie `join`, `me` i test Pushy nie wystarczy. Utwórz szkołę i kody
ucznia oraz nauczyciela w panelu wdrożonego serwera. Wysyłka szkolnego alarmu wymaga
aktywnego przypisania Pushy u odbiorców. Brak odbiorców jest jawnie sygnalizowany.

## Jawny tryb demonstracyjny

Do podglądu bez backendu uruchom `flutter run --dart-define=DEMO_MODE=true`.
Wtedy dostępne są dwa przykładowe zaproszenia i oznaczenie trybu testowego.

Otwórz `demo/index.html` w przeglądarce na komputerze i zeskanuj jeden z dwóch kodów.
Pliki SVG są lokalne — strona nie wysyła danych ani nie korzysta z usług generowania QR.
Te same zaproszenia są dostępne przez przycisk **Wypróbuj przykładowe zaproszenie**
w aplikacji. Publiczne kody demonstracyjne nie mają żadnych uprawnień w backendzie.

Kody QR z panelu zawierają sam losowy kod Base64URL (43 znaki), bez nazwy szkoły
i roli. W trybie rzeczywistym rozpoznaje je backend. W demonstracji nieznany kod
otworzy **Zaproszenie wymaga weryfikacji**; poprawny format nie nadaje uprawnień.

## Stan danych i ograniczenia

Aplikacja rzeczywista używa szyfrowanej koperty sesji: origin serwera, prywatny
token API, identyfikator instalacji, szkoła, ostatni status oraz nieukończone operacje.
Kod dołączenia, `requestId` i losowy `recoveryToken` są zachowane przed wysłaniem
rejestracji. Ponowienie po utracie odpowiedzi używa identycznego żądania; po sukcesie
dane zaproszenia i odzyskiwania są usuwane z koperty. Token API nie jest tokenem
Pushy i nie trafia do zwykłych ustawień Fluttera, logów ani widoku diagnostycznego.

Brak internetu zachowuje ostatnie dane, ale widok oznacza brak aktualnego połączenia.
HTTP 401 usuwa lokalne uprawnienia tej instalacji. Opuszczenie wymaga świadomego
potwierdzenia po pięciu sekundach; po potwierdzeniu aplikacja wyłącza lokalne
członkostwo i prosi serwer o unieważnienie. Gdy brakuje internetu, zachowuje w
szyfrowanym magazynie wyłącznie sesję potrzebną do dokończenia tej operacji.

Tryb demonstracyjny zapisuje wyłącznie dane prezentacji w `SharedPreferencesAsync`.
Nigdy nie są one używane jako dowód członkostwa ani źródło uprawnień w trybie serwerowym.

Status **Powiadomienia i dźwięk skonfigurowane**
wynika automatycznie z odczytu wymaganych ustawień Androida. Nie wymaga testu ani
checkboxów i nie potwierdza fizycznego odtworzenia dźwięku lub wibracji. Cofnięcie
zgody lub zmiana ustawień aktualizują status przy powrocie do aplikacji; nieudany
odczyt nie zachowuje nieaktualnego zielonego potwierdzenia.
Uprawnienia i ustawienia kanału powiadomień zapisuje Android; pozostają po zamknięciu
aplikacji i po opuszczeniu szkoły. Aplikacja zapamiętuje też lokalnie sam fakt
wcześniejszego wyświetlenia pytania o uprawnienie, aby obsłużyć jego trwałą odmowę.
Ten znacznik nie zawiera danych osobowych. Sam status uprawnień nie potwierdza
dostarczenia wiadomości przez Pushy ani fizycznego usłyszenia sygnału.

## Lokalny test powiadomień i wyciszenie

1. Dołącz do rzeczywistej szkoły; przykładowe QR i **Dołącz testowo** działają tylko
   po jawnym uruchomieniu `DEMO_MODE=true`.
2. Na ekranie **Twoja szkoła** wybierz **Otwórz ustawienia**. Wszystkie kolejne
   czynności wykonujesz w jednym widoku **Ustaw alarmy szkolne**;
   ustawienia systemowe otwierają się z odpowiednich przycisków.
3. Nadaj zgodę na powiadomienia. Na Androidzie 13+ aplikacja otwiera pytanie systemowe.
   Po trwałej odmowie przycisk kieruje do ustawień aplikacji.
4. Gdy odczyt wskazuje wyłączony dźwięk lub wibracje, główny przycisk otwiera
   powiadomienia całej aplikacji. Na realme sprawdź **Dzwonek** i **Wibracja**,
   następnie kategorię **Alarmy szkolne**, jeśli nadal jest wyciszona.
   Przycisk **Sprawdź ustawienia wyciszenia** otwiera wyjątki DND. Jeśli potrzebnej
   opcji nie widać, **Nie widzę tej opcji → Otwórz inne ustawienia dźwięku** otwiera
   kanał alarmów. Obie ścieżki są dostępne niezależnie od specjalnego dostępu DND. Kanał powstaje
   bez wymagania tego dostępu. Aplikacja nie przełącza wyjątku kanału ani nie
   nadpisuje istniejących ustawień. Niedostępny ekran ma kolejne publiczne wejścia
   zastępcze; brak przełącznika na otwartym ekranie wymaga wybrania drugiej ścieżki.
   Ustawienia banera otwiera osobny przycisk **Ustaw wyświetlanie alarmu**,
   prowadzący do kategorii **Alarmy szkolne — na ekranie**.
5. Sprawdź wyjątki aplikacji i dopuszczenie **alarmów** w globalnym DND. Na części
   realme wyjątek jest też w kanale **Alarmy szkolne**. Po powrocie widok ponownie
   odczyta dane systemowe. Dostęp DND, bypass kanału i dopuszczenie alarmów są
   osobnymi ustawieniami. Głośność alarmów jest pokazywana procentowo; stan mute
   i nieudane odczyty są widoczne w zwijanej sekcji **Pomoc i diagnostyka**.
   DND ma stany dozwolone, blokowane oraz
   nieustalone. Wyłączone DND teraz nie potwierdza działania przyszłego trybu nocnego.
6. Wybierz **Uruchom próbę alarmu** i potwierdź ostrzeżenie o dźwięku. Wyświetli się
   systemowe powiadomienie **TEST — AlarmSystem**. Dołączony dźwięk trwa 4 sekundy,
   a dodatkowa wibracja alarmowa daje 3 impulsy w ciągu około 4,7 sekundy.
   Baner na górze ekranu chowa system Android; aplikacja nie ustawia jego czasu
   wyświetlania. Wpis pozostaje w rozwijanej liście powiadomień bez automatycznego
   usunięcia po czasie. Wyjście z konfiguracji i zamknięcie
   aktywności zatrzymują lokalny dźwięk i wibrację, ale nie kasują wpisu.
   Przycisk **Zatrzymaj próbę** zatrzymuje sygnał i usuwa powiadomienie.
   Można też otworzyć powiadomienie lub przesunąć je w liście, żeby je usunąć.
7. Sprawdź na telefonie widoczność powiadomienia, dźwięk i wibrację. Test jest
   dostępny również przy niepełnej konfiguracji audio lub DND; wymaga tylko
   włączonych powiadomień aplikacji i dostępnego kanału. Przekazanie powiadomienia
   nie potwierdza słyszalności. Brak wibratora ani specjalnego dostępu DND nie
   wyklucza poprawnej konfiguracji dźwięku.
8. W sekcji **Pomoc i diagnostyka** przycisk **Odśwież i skopiuj diagnostykę**
   kopiuje JSON z modelem i wersją telefonu,
   ustawieniami kanału, głośnością/mute alarmów, bieżącym DND i stanem odbiornika.
   Kopia pomija tokeny, dane osób, URI dźwięku i surowe błędy. Po nieudanym pełnym
   odczycie aplikacja nie eksportuje poprzedniego snapshotu jako aktualnego.
   Na realme 9 wykonaj po jednej próbie w trybie normalnym, cichym bez DND i z DND;
   po każdej zapisz obserwację dźwięku/wibracji i skopiuj diagnostykę.

W tym samym widoku ustawisz wyjątek oszczędzania baterii i włączysz lub wyłączysz
odbiór Pushy. Token przypisuje się automatycznie do backendu. Rozwijana
**Diagnostyka połączenia** z ręcznym kopiowaniem tokenu pozostaje tylko w demonstracji.
Wyjście z konfiguracji nie wyłącza odbiornika.

Przetestuj zwykły tryb, wyciszony dzwonek oraz DND. Domyślny odtwarzacz używa atrybutów dźwięku
`USAGE_ALARM`, dlatego korzysta z głośności alarmów zamiast dzwonka. Może zabrzmieć
przy wyciszonym dzwonku, ale nie oznacza to obejścia wyzerowanej głośności alarmów
czy całkowitej ciszy w DND. Dostęp DND i rzeczywiste `canBypassDnd()` kanału są
sprawdzane oddzielnie; sam przyznany dostęp nie jest gwarancją dźwięku.
W aktywnym DND aplikacja zachowawczo sprawdza także dopuszczenie alarmów w polityce
systemowej. Nie zmienia globalnej głośności, trybu dzwonka ani polityki DND.

Na realme 9 (RMX3521, Android 14) potwierdzono dodatkowe przełączniki **Dzwonek**
i **Wibracja** dla całej aplikacji. Ich wyłączenie pozostawia powiadomienia widoczne,
ale wycisza sygnalizację także bez DND. Publiczne `getNotificationChannel()`
i `getNotificationChannels()` zwracają wtedy efektywny stan: brak dźwięku,
atrybutów audio i wibracji. Jednocześnie `dumpsys notification` nadal pokazuje
zapisany dźwięk i wzór wibracji kanału. To nie jest powód do odtwarzania kanału
ani ignorowania odczytu API. Włączenie obu opcji przywróciło sygnalizację i odczyty;
interfejs kieruje do ustawień powiadomień całej aplikacji przed kategorią alarmów.
Próba użytkownika po włączeniu tych opcji potwierdziła dźwięk, wibracje
i powiadomienie zarówno w trybie normalnym, jak i przy wyciszeniu dzwonka
oraz aktywnym „Nie przeszkadzać” z dopuszczonymi alarmami i wyjątkiem kanału.
Ten wynik dotyczy tego urządzenia i konfiguracji, nie pozostałych producentów.

22 października 2026 użytkownik przetestował również realme 12 Pro+ 5G
z Androidem 16 i realme UI 7.0, instalując ręcznie aktualne APK testowe.
Zgłosił poprawne działanie i brak napotkanych problemów. Nie były potrzebne
dodatkowe zmiany kodu dla tego modelu.

22 października 2026 zgłoszono udany test Pixel 9 Pro XL, Android 17 (API 37).
Tester potwierdził zrozumiałe prowadzenie przez ustawienia oraz słyszalny alarm
na wyciszonym telefonie. Przy niskim ustawieniu głośności alarmów sygnał był cichy,
a po zwiększeniu głośności wrócił do zwykłego poziomu. Osobna próba po włączeniu
„Nie przeszkadzać” również została zgłoszona jako udana.
Eksport diagnostyki potwierdza odbiór przez Pushy i przekazanie powiadomienia
Androidowi (`lastDeliveryResult=displayed`); `localTest=not_run` dotyczy wyłącznie
osobnego testu lokalnego. Kanał miał włączony dźwięk i wibracje, `USAGE_ALARM`,
ważność 3 i wyjątek DND, przy nieprzyznanym specjalnym dostępie DND.
W chwili eksportu telefon był wyciszony, głośność alarmów wynosiła 7/7,
a „Nie przeszkadzać” było wyłączone. Wynik próby z tym trybem pochodzi z relacji
testera. Relacja nie potwierdza osobno fizycznych wibracji ani blokady ekranu.

Na REDMI Note 15 (2510DRA23E, Android 16, HyperOS 3.0.302.0) lokalna próba
działała z dźwiękiem przy niewyciszonym telefonie, ale w trybie cichym dawała
tylko powiadomienie i wibracje. Kanał, dźwięk aplikacji i głośność alarmów były
włączone; DND było wyłączone. Na sprawdzonych ekranach systemu nie znaleziono
wyjątku trybu cichego. Wynik aktualnego builda 6 na tym modelu pozostaje
do sprawdzenia; wcześniejsze badanie opisano w
[notatce Xiaomi / HyperOS](../docs/xiaomi-hyperos-settings-research.md).

23 października 2026 użytkownik zgłosił podobny wynik na Samsungu Galaxy S23
(SM-S911B, Android 16): w zwykłym trybie dźwięk jest słyszalny, a po wyciszeniu
pozostają powiadomienie i wibracje. Eksport wskazuje profil Vibrate (ringerMode=1),
DND wyłączone, dźwięk kanału włączony i głośność alarmów 73%.
25 października tester potwierdził już poprawne działanie builda 6: zwykły dźwięk,
wibracje, wyciszenie, „Nie przeszkadzać” oraz zablokowany ekran. Przy wyciszeniu
wprost potwierdził dźwięk, wibracje i baner; odwołanie również zostało zgłoszone
jako działające. Porównanie urządzeń i zakres potwierdzonych prób opisuje
[zestawienie testów telefonów](../docs/android-alarm-device-tests.md).
Źródła i plan kolejnych prób porównujących dźwięk powiadomienia z osobnym
odtwarzaczem zawiera [dalsze badanie dźwięku alarmu](../docs/android-alarm-sound-next-steps.md).

Wibracja zwykłego powiadomienia może być w trybie cichym blokowana przez system.
Dlatego lokalny test dodatkowo używa bezpośrednio `Vibrator` z przeznaczeniem
`USAGE_ALARM`. Silnik wibracji dostaje maksymalną żądaną amplitudę `255`, jeśli
urządzenie obsługuje sterowanie amplitudą; w pozostałych przypadkach używany jest
zwykły efekt włącz/wyłącz. Rzeczywista siła nadal zależy od sprzętu, ustawień
intensywności i ograniczeń systemu. Nie włączamy żadnych uprzywilejowanych flag
omijania polityki DND ani nie zmieniamy ustawień telefonu.

Wzór to 3 impulsy po 1400 ms rozdzielone przerwami po 250 ms. Jest przekazywany
sprzętowi jako skończony efekt trwający około 4700 ms, bez powtarzania i bez timera
Fluttera. Nowy sygnał zastępuje poprzedni efekt. Wyjście z ekranu lokalnej próby,
przycisk zatrzymania, odrzucenie jej powiadomienia i zakończenie aktywności
zatrzymują lokalny dźwięk i wibrację. Sprzątanie lokalnej próby nie zatrzymuje
nowszego alarmu ze szkoły. Sam lokalny test nie dowodzi odbioru Pushy w tle.
Wyłączona wibracja kanału lub brak sprzętu nie blokują testu powiadomienia;
dodatkowa wibracja uruchamia się tylko przy potwierdzonych warunkach jej działania.

Sprawdź osobno zwykły tryb, wyciszony dzwonek i DND na fizycznym urządzeniu.
Samo wywołanie API nie potwierdza fizycznej wibracji. Powtarzanie testów bardzo szybko
może podlegać systemowemu ograniczaniu dźwięków powiadomień.

Implementacja wymaga Androida 8+. Na starszych systemach oraz innych platformach
ekran zgłasza brak obsługi i nie oznacza konfiguracji jako ukończonej.
Kanał `school_alarms_v2` zachowuje istniejące zgody na dźwięk i wibracje.
Domyślne powiadomienie korzysta z cichego kanału `school_alarm_visual_v1`,
a sygnał odtwarza wspólny `MediaPlayer` w krótkiej usłudze `mediaPlayback`.
Wyłączenie dowolnego kanału blokuje publikację i nowy sygnał; aplikacja nie usuwa
kanałów ani nie resetuje ich ustawień. Wyjątek DND rzeczywistego kanału
wyświetlania trzeba oceniać osobno; nie zakładamy jego automatycznego przeniesienia.
Natywna obsługa znajduje się w pakiecie `pl.schoolalarm.mobile.notifications`,
połączonym z Flutterem przez `MethodChannel`. Nie wymaga nowej biblioteki powiadomień.

To test **sygnalizacji lokalnej**. Nie sprawdza push, internetu, opóźnienia dostawcy,
odbioru przy zamkniętej aplikacji ani pod zablokowanym ekranem. Używa tego samego
skończonego odtwarzacza co alarmy Pushy. Nie używa harmonogramu,
uprawnienia do dokładnych alarmów ani pełnoekranowych intencji.

Podstawy zachowania systemowego: [uprawnienie powiadomień](https://developer.android.com/develop/ui/compose/notifications/notification-permission),
[dźwięk alarmów](https://developer.android.com/reference/android/media/AudioAttributes#USAGE_ALARM),
[wyjątek DND kanału](https://developer.android.com/reference/android/app/NotificationChannel#setBypassDnd(boolean)),
[wibracje alarmowe](https://developer.android.com/reference/android/os/Vibrator#vibrate(android.os.VibrationEffect,%20android.os.VibrationAttributes)),
[amplituda efektu](https://developer.android.com/reference/android/os/VibrationEffect#createWaveform(long[],%20int[],%20int)),
[obsługa wibracji w AOSP](https://android.googlesource.com/platform/frameworks/base/+/android16-qpr2-release/services/core/java/com/android/server/notification/NotificationAttentionHelper.java).

## Podział kodu

- `lib/main.dart` — uruchomienie aplikacji.
- `lib/app.dart` — polska lokalizacja i nawigacja.
- `lib/config` — kolory i wspólny motyw.
- `lib/controller` — odtworzenie i przejścia procesu dołączenia oraz konfiguracja powiadomień.
- `lib/model` — kod, zaproszenie, rola i lokalne przypisanie.
- `lib/repository` — źródło zaproszeń, dane demonstracyjne i lokalny zapis przypisania.
- `lib/service` — walidacja danych oraz interfejs i most do powiadomień Androida.
- `lib/screens` — poszczególne ekrany, w tym rzeczywisty skaner aparatu.
- `lib/widgets` — wspólne elementy interfejsu.
- `test` — testy reguł i całego przepływu UI; skaner w testach przepływu jest zastąpiony atrapą.
- `android/app/src/main/java/pl/schoolalarm/mobile/push` — rejestracja Pushy,
  usługa odbioru w tle, przyjmowanie i walidacja testów, odrzucanie duplikatów.

## Weryfikacja

```powershell
flutter analyze
flutter test
flutter build apk --debug --dart-define-from-file=config/server.json
```

Testy obejmują ucznia i nauczyciela, wymaganie potwierdzenia, Unicode, niepoprawne kody,
prawdziwy kod bez danych szkoły, wynik skanera, odtworzenie dołączenia, potwierdzenie
opuszczenia szkoły po 5 sekundach oraz mały ekran z tekstem 200%.
Obejmują także odmowę i cofnięcie zgód, automatyczny status konfiguracji, błędy odczytu
ustawień oraz brak podwójnego testu po szybkim kliknięciu.
Testy Fluttera zastępują powiadomienia atrapą: odczyt aparatem, systemowe dialogi,
dźwięk i wibrację przy wyciszeniu trzeba dodatkowo sprawdzić na fizycznym telefonie.

Natywne testy JVM czasu wibracji, walidacji wiadomości push i ochrony przed
powtórzeniami można uruchomić z katalogu `mobile/android`:

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

Używają atrap silnika wibracji i zegara; nie uruchamiają sygnału na podłączonym telefonie.

## Zależności

- [mobile_scanner](https://pub.dev/packages/mobile_scanner) — CameraX/ML Kit, model dołączony do aplikacji.
- `flutter_localizations` — polskie komunikaty standardowych elementów Fluttera.
- [unorm_dart](https://pub.dev/packages/unorm_dart) — normalizacja Unicode NFC zgodna z backendem.
- [shared_preferences](https://pub.dev/packages/shared_preferences) — demonstracyjny zapis szkoły i roli;
  nie służy do przechowywania tokenów API.
- [Pushy Android SDK](https://pushy.me/docs/android/get-sdk) `1.0.129` — natywny
  odbiornik push. Secret API Key nie trafia do aplikacji, FCM jest wyłączone.
  Wydanie release usuwa logowanie SDK przez R8; debug może logować token rejestracji.
