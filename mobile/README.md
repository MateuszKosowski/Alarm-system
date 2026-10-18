# AlarmSystem — Android

Pierwsze uruchomienie aplikacji Flutter. Aktualny etap to lokalny prototyp procesu
odczytania kodu, dołączenia do szkoły i konfiguracji lokalnego alarmu testowego.
Nie wykonuje żądań do backendu, nawet jeśli
Docker jest uruchomiony. Możesz sprawdzić interfejs bez serwera i bez internetu
na telefonie. Zdalny test używa Pushy i wymaga internetu; odbiornik włączasz jawnie
przyciskiem. Powiadomienia, „Nie przeszkadzać”, dźwięk, wibracje, baterię,
odbiór Pushy i lokalny test konfigurujesz w jednym widoku
**Powiadomienia i uprawnienia**, dostępnym z **Twoja szkoła → Otwórz ustawienia**.
Token i historię ostatniej próby pokazuje rozwijana **Diagnostyka połączenia**.
Konto, rejestrację telefonu i wysyłkę bez VPS
opisuje [instrukcja testu Pushy](../docs/pushy-test-android.md).
Skaner używa modelu ML Kit dołączonego do APK, bez pobierania go przy
pierwszym skanowaniu.

## Uruchomienie na telefonie

Potrzebne są Flutter SDK, Android SDK i telefon z włączonym debugowaniem USB.
W katalogu `mobile` wykonaj:

```powershell
flutter pub get
flutter devices
flutter run -d 129733e8
```

Ostatnia wartość to identyfikator obecnego telefonu testowego. Przy innym urządzeniu
użyj identyfikatora z `flutter devices`. Po poprawnym połączeniu debuggera `r` wykonuje
hot reload, `R` hot restart, a `q` kończy sesję.

APK do ręcznej instalacji można zbudować poleceniem:

```powershell
flutter build apk --debug
```

Plik: `build/app/outputs/flutter-apk/app-debug.apk`. To wersja debug, do lokalnych prób.

W `android/gradle.properties` wyłączono przyrostowy cache kompilatora Kotlina.
Zapobiega to błędowi różnych dysków, gdy projekt jest na E:, a pakiety z Pub na C:.
Dotyczy to bibliotek Androida; hot reload kodu Darta pozostaje dostępny.

## Co można sprawdzić

1. Ekran powitalny z nazwą AlarmSystem.
2. Skanowanie QR aparatem: prośba o uprawnienie, ramka skanowania i latarka, jeśli
   urządzenie ją obsługuje. Po wyjściu z ekranu lub przejściu w tło aparat jest zatrzymywany.
3. Odmowa dostępu do aparatu i przejście do ręcznego wpisania kodu.
4. Ręczne wpisanie lub wklejenie kodu; niepoprawny format wyświetla błąd.
5. Dwa przykładowe zaproszenia: uczeń oraz nauczyciel. Nie ma wyboru rzeczywistej roli
   użytkownika; rolę zaproszenia w przyszłości zwróci serwer.
6. Formularz nauczyciela: wymagane imię, nazwisko i checkbox potwierdzenia. Walidacja
   obsługuje Unicode, polskie litery, złożone nazwiska, apostrofy i limit 100 znaków po
   normalizacji NFC. Checkbox jest tylko stanem UI.
7. Domyślny ekran **Twoja szkoła** z rolą i danymi nauczyciela. Dołączenie jest
   zapamiętywane po zamknięciu aplikacji. **Opuść szkołę** wymaga osobnego
   potwierdzenia, odblokowanego po 5 sekundach; samo odliczanie nie usuwa danych.
8. Wspólny ekran konfiguracji uprawnień Androida, baterii i odbioru Pushy oraz
   prawdziwe lokalne powiadomienie testowe z dźwiękiem i wibracją, bez połączenia
   z serwerem.
9. Rejestrację w Pushy, token telefonu i odbiór wiadomości `alarm_test` z panelu
   dostawcy. Odbiornik jest natywny, niezależny od ekranu Fluttera. Faktyczny odbiór
   podczas uśpienia wymaga prób na fizycznym urządzeniu. 18 października 2026
   użytkownik potwierdził odbiór na realme 9 4G z Androidem 14 po usunięciu aplikacji
   z ostatnich aplikacji i zablokowaniu ekranu. Dłuższy bezruch, LTE i restart
   pozostają do osobnego sprawdzenia.

Otwórz `demo/index.html` w przeglądarce na komputerze i zeskanuj jeden z dwóch kodów.
Pliki SVG są lokalne — strona nie wysyła danych ani nie korzysta z usług generowania QR.
Te same zaproszenia są dostępne przez przycisk **Wypróbuj przykładowe zaproszenie**
w aplikacji. Publiczne kody demonstracyjne nie mają żadnych uprawnień w backendzie.

Kody QR generowane w istniejącym panelu zawierają sam losowy kod Base64URL (43 znaki),
bez zakodowanej nazwy szkoły i roli. Dlatego skanowanie takiego kodu działa, ale bez
backendu aplikacja wyświetli ekran **Zaproszenie wymaga weryfikacji**. Sprawdzenie formatu
nie potwierdza istnienia, ważności ani autentyczności zaproszenia.

## Stan danych i ograniczenia

Tryb testowy jest oznaczony w interfejsie. Żadne urządzenie nie jest rejestrowane
w szkole przez backend. Aplikacja nie otrzymuje i nie generuje tokenów API ani nie
zapisuje kodów QR. Zapamiętuje lokalnie nazwę szkoły, rolę oraz imię i nazwisko
nauczyciela w prywatnych ustawieniach aplikacji (`SharedPreferencesAsync`). Po restarcie
odtwarza ekran **Twoja szkoła**, bez ponownego skanowania. Potwierdzone opuszczenie
szkoły usuwa ten zapis; odmowa lub anulowanie potwierdzenia zachowują przypisanie.
Lokalny zapis nie nadaje żadnych uprawnień w backendzie. Przyszłe tokeny API będą
wymagały osobnego, bezpiecznego magazynu, a rolę i szkołę zweryfikuje serwer.

Aplikacja nie odbiera alarmów z serwera. Status **Powiadomienia i dźwięk skonfigurowane**
wynika automatycznie z odczytu wymaganych ustawień Androida. Nie wymaga testu ani
checkboxów i nie potwierdza fizycznego odtworzenia dźwięku lub wibracji. Cofnięcie
zgody lub zmiana ustawień aktualizują status przy powrocie do aplikacji; nieudany
odczyt nie zachowuje nieaktualnego zielonego potwierdzenia.
Uprawnienia i ustawienia kanału powiadomień zapisuje Android; pozostają po zamknięciu
aplikacji i po opuszczeniu szkoły. Aplikacja zapamiętuje też lokalnie sam fakt
wcześniejszego wyświetlenia pytania o uprawnienie, aby obsłużyć jego trwałą odmowę.
Ten znacznik nie zawiera danych osobowych. Kolejny etap obejmie
połączenie z istniejącym API, bezpieczny magazyn tokenu i odtworzenie rejestracji instalacji.
Zanim zostanie połączony formularz z API, należy ustalić sposób poznania roli zaproszenia:
obecnie backend ma `join` i `me`, a nie osobny endpoint podglądu zaproszenia.

## Lokalny test powiadomień i wyciszenie

1. Zeskanuj przykładowy QR z `demo/index.html` i wybierz **Dołącz testowo**.
2. Na ekranie **Twoja szkoła** wybierz **Otwórz ustawienia**. Wszystkie kolejne
   czynności wykonujesz w jednym widoku **Powiadomienia i uprawnienia**;
   ustawienia systemowe otwierają się z odpowiednich przycisków.
3. Nadaj zgodę na powiadomienia. Na Androidzie 13+ aplikacja otwiera pytanie systemowe.
   Po trwałej odmowie przycisk kieruje do ustawień aplikacji.
4. Otwórz ustawienia dostępu **Nie przeszkadzać**, wybierz AlarmSystem i przyznaj
   dostęp. Wróć do aplikacji; odczyta ona aktualne ustawienia. Dopiero wtedy tworzy
   kanał alarmowy, jeżeli jeszcze nie istnieje. Dostęp do ustawień i wyjątek kanału
   to osobne ustawienia: nowy kanał wymaga ręcznego włączenia wyjątku w systemie.
   Kolejne odświeżenia tylko odczytują istniejący kanał; nie próbują przełączać
   omijania DND ani nadpisywać decyzji użytkownika.
5. Jeżeli dostęp jest przyznany, ale omijanie DND pozostaje wyłączone, drugi kafelek
   pokaże przycisk **Włącz alarmy w „Nie przeszkadzać”**. Otwiera ustawienia
   **Alarmy szkolne**. Na realme włącz tam **Pozwól na powiadomienia w trybie
   Nie przeszkadzać**. Po powrocie aplikacja odczyta rzeczywisty stan; przycisk
   znika po włączeniu wyjątku i wraca po jego wyłączeniu.
   Sprawdź także, czy alarmy aplikacji, ich dźwięk i wibracje są włączone.
   Jeśli nie, użyj przycisku ustawień alarmów. Głośność **alarmów** musi być większa
   od zera. Gdy aktywny tryb DND blokuje alarmy, dopuść alarmy w jego ustawieniach.
6. Wybierz **Uruchom alarm testowy** i potwierdź ostrzeżenie o dźwięku. Wyświetli się
   systemowe powiadomienie **TEST — AlarmSystem**. Dołączony dźwięk trwa 4 sekundy,
   a dodatkowa wibracja alarmowa daje 3 impulsy w ciągu około 4,7 sekundy.
   Baner na górze ekranu chowa system Android; aplikacja nie ustawia jego czasu
   wyświetlania. Wpis pozostaje w rozwijanej liście powiadomień bez automatycznego
   usunięcia po czasie. Wyjście z konfiguracji i zamknięcie
   aktywności zatrzymują wibrację, ale nie kasują wpisu.
   Przycisk **Zatrzymaj i usuń test** zatrzymuje sygnał i usuwa powiadomienie.
   Można też otworzyć powiadomienie lub przesunąć je w liście, żeby je usunąć.
7. Sprawdź na telefonie widoczność powiadomienia, dźwięk i wibrację. Test jest opcjonalny;
   status konfiguracji pojawia się automatycznie, gdy wymagane zgody, kanał alarmowy,
   wyjątek DND, dźwięk, wibracje i głośność alarmów mają odpowiednie ustawienia.

W tym samym widoku ustawisz wyjątek oszczędzania baterii i włączysz lub wyłączysz
odbiór Pushy. **Diagnostyka połączenia** zawiera token telefonu i ostatni odebrany
test; jest domyślnie zwinięta. Wyjście z konfiguracji nie wyłącza odbiornika.

Przetestuj zwykły tryb, wyciszony dzwonek oraz DND. Alarm używa atrybutów dźwięku
`USAGE_ALARM`, dlatego korzysta z głośności alarmów zamiast dzwonka. Może zabrzmieć
przy wyciszonym dzwonku, ale nie oznacza to obejścia wyzerowanej głośności alarmów
czy całkowitej ciszy w DND. Dostęp DND i rzeczywiste `canBypassDnd()` kanału są
sprawdzane oddzielnie; sam przyznany dostęp nie jest gwarancją dźwięku.
W aktywnym DND aplikacja zachowawczo sprawdza także dopuszczenie alarmów w polityce
systemowej. Nie zmienia globalnej głośności, trybu dzwonka ani polityki DND.

Wibracja zwykłego powiadomienia jest w trybie cichym blokowana przez Androida.
Dlatego lokalny test dodatkowo używa bezpośrednio `Vibrator` z przeznaczeniem
`USAGE_ALARM`. Silnik wibracji dostaje maksymalną żądaną amplitudę `255`, jeśli
urządzenie obsługuje sterowanie amplitudą; w pozostałych przypadkach używany jest
zwykły efekt włącz/wyłącz. Rzeczywista siła nadal zależy od sprzętu, ustawień
intensywności i ograniczeń systemu. Nie włączamy żadnych uprzywilejowanych flag
omijania polityki DND ani nie zmieniamy ustawień telefonu.

Wzór to 3 impulsy po 1400 ms rozdzielone przerwami po 250 ms. Efekt powtarza się, ale
natywny timer zatrzymuje go po około 4700 ms. Powtarzanie zapobiega zastąpieniu go
przez późniejszą jednorazową wibrację powiadomienia, które Android przetwarza
asynchronicznie. Nowy test zatrzymuje poprzedni efekt i jego timer. Wyjście z ekranu,
przycisk zatrzymania, odrzucenie powiadomienia i zakończenie aktywności również
zatrzymują wibrację. Przy zamknięciu konfiguracji dźwięk systemowego powiadomienia
może dokończyć swój krótki sygnał; jego natychmiastowe zatrzymanie zapewnia usunięcie
powiadomienia. To mechanizm lokalnej próby; nie jest dowodem działania w tle po push.
Wyłączona wibracja kanału nadal blokuje uruchomienie lokalnego testu.

Sprawdź osobno zwykły tryb, wyciszony dzwonek i DND na fizycznym urządzeniu.
Samo wywołanie API nie potwierdza fizycznej wibracji. Powtarzanie testów bardzo szybko
może podlegać systemowemu ograniczaniu dźwięków powiadomień.

Implementacja wymaga Androida 8+. Na starszych systemach oraz innych platformach
ekran zgłasza brak obsługi i nie oznacza konfiguracji jako ukończonej. Kanał ma stałe
ID `school_alarms_v2`. Wersja v2 ma wzór wibracji zgodny z nowym, skończonym
efektem odbiornika push. Przy aktualizacji z v1 trzeba sprawdzić ustawienia
aktualnego kanału i ponownie włączyć jego wyjątek DND. Stary kanał nie jest
usuwany, a odświeżanie nie zmienia ustawień istniejącego kanału.
Natywna obsługa znajduje się w pakiecie `pl.schoolalarm.mobile.notifications`,
połączonym z Flutterem przez `MethodChannel`. Nie wymaga nowej biblioteki powiadomień.

To test **sygnalizacji lokalnej**. Nie sprawdza push, internetu, opóźnienia dostawcy,
odbioru przy zamkniętej aplikacji ani pod zablokowanym ekranem. Nie używa harmonogramu,
uprawnienia do dokładnych alarmów, odtwarzacza w tle ani pełnoekranowych intencji.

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
flutter build apk --debug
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
- [shared_preferences](https://pub.dev/packages/shared_preferences) — lokalny zapis szkoły i roli;
  nie służy do przechowywania tokenów API.
- [Pushy Android SDK](https://pushy.me/docs/android/get-sdk) `1.0.129` — natywny
  odbiornik push. Secret API Key nie trafia do aplikacji, FCM jest wyłączone.
  Wydanie release usuwa logowanie SDK przez R8; debug może logować token rejestracji.
