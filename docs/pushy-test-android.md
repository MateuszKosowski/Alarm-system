# Zdalny test Pushy na Androidzie

Ta instrukcja prowadzi od założenia konta do wysłania powiadomienia na realme 9 4G
(RMX3521, Android 14). Nie potrzebujesz VPS, domeny, uruchomionego Dockera ani
naszego backendu. Wiadomość wysyłasz samodzielnie z panelu Pushy:

**Panel Pushy → usługa Pushy → odbiornik Androida → lokalna sygnalizacja alarmu.**

Integracja obsługuje teraz wyłącznie wiadomości `alarm_test`. Nie uruchamia
prawdziwych alarmów szkoły i nie rejestruje urządzenia w naszym backendzie.

18 października 2026 użytkownik potwierdził odbiór na realme 9 4G z Androidem 14:
najpierw przy otwartej aplikacji, a następnie po usunięciu jej z ostatnich
aplikacji i zablokowaniu ekranu. Była to próba zgłoszona przez użytkownika;
nie potwierdza jeszcze odbioru po długim bezruchu, restarcie ani na LTE.

## 1. Załóż konto i dodaj aplikację

1. Otwórz [rejestrację Pushy](https://dashboard.pushy.me/register).
2. Załóż konto Trial, potwierdź adres e-mail, jeżeli panel o to poprosi, i zaloguj
   się. Do rozpoczęcia Trial nie jest potrzebna karta płatnicza.
3. Otwórz [Create an App](https://dashboard.pushy.me/apps/new).
4. Jako nazwę wpisz `AlarmSystem`, a w **Android Package Name** dokładnie:

   ```text
   pl.schoolalarm.mobile
   ```

5. Ustawienia iOS zostaw na później. Utwórz aplikację przyciskiem **Create**.

Pushy łączy instalację Androida z aplikacją w panelu na podstawie tego
identyfikatora. Nie wklejamy klucza konta do projektu mobilnego i nie potrzebujemy
pliku `google-services.json`. W tej integracji FCM i FCM Fallback są wyłączone.
[Oficjalna instrukcja tworzenia aplikacji](https://pushy.me/docs/android/create-app).

**Secret API Key pozostaje w panelu dostawcy.** Nie wklejaj go do czatu, kodu
Fluttera, konfiguracji Gradle, parametrów kompilacji ani plików śledzonych przez
Git. Do tego testu nie trzeba go nam przekazywać. Późniejsza wysyłka z backendu
będzie korzystać z sekretu przechowywanego wyłącznie po stronie serwera.
[Zasady klucza w dokumentacji Send Notifications API](https://pushy.me/docs/api/send-notifications).

## 2. Wgraj aktualną aplikację na telefon

Podłącz realme kablem USB i odblokuj ekran. W PowerShell uruchom:

```powershell
Set-Location 'E:\Java\Projects\Alarm\mobile'
& 'E:\Flutter\bin\flutter.bat' devices
& 'E:\Flutter\bin\flutter.bat' run -d 129733e8
```

Poczekaj na zainstalowanie i uruchomienie aplikacji. Jeżeli po ponownym
podłączeniu identyfikator telefonu w `flutter devices` jest inny, użyj tego
aktualnego. To aktualizacja istniejącej instalacji: nie odinstalowuj aplikacji
i nie czyść jej danych, żeby zachować lokalne przypisanie i uprawnienia.

Kod natywnego odbiornika wymaga ponownej kompilacji i instalacji. Sam hot reload
nie doda biblioteki Pushy, usługi Androida ani wpisów manifestu. Biblioteka jest
dodana do modułu Androida; nie trzeba ręcznie dopisywać kolejnego pakietu Flutter.
[Pushy Android SDK](https://pushy.me/docs/android/get-sdk).

Ta kompilacja `debug` służy do testów. Produkcyjny APK/AAB musi mieć własny,
chroniony klucz podpisujący. Konfiguracja wydania może znajdować się w
ignorowanym `mobile/android/key.properties` z polami `storeFile`, `storePassword`,
`keyAlias` i `keyPassword`; ścieżka `storeFile` jest rozwiązywana względem
`mobile/android`. Sam klucz i hasła pozostają poza Git. Bez tej konfiguracji
wydanie `release` nie otrzymuje podpisu debug. Zmiana z istniejącego podpisu debug
na inny podpis release zwykle wymaga zaplanowanej reinstalacji i ponownej
konfiguracji telefonu — nie wykonuj jej przy okazji obecnego testu.

## 3. Włącz odbiór na telefonie

1. Na ekranie **Twoja szkoła** wybierz **Otwórz ustawienia**. Widok
   **Powiadomienia i uprawnienia** zawiera całą konfigurację: powiadomienia,
   „Nie przeszkadzać”, dźwięk, wibracje, baterię, odbiór Pushy i lokalny test.
2. Włącz powiadomienia, dźwięk, wibracje i wymagane ustawienia
   „Nie przeszkadzać”. Samo zezwolenie na dostęp do „Nie przeszkadzać” nie zastępuje
   wyjątku w kanale **Alarmy szkolne**.
3. W tym samym widoku naciśnij **Włącz odbiór**. Ta świadoma operacja użytkownika
   rozpoczyna rejestrację i uruchamia usługę odbioru.
4. Poczekaj na **Urządzenie zarejestrowane** oraz stan włączonej usługi w tle.
5. Przez **Otwórz ustawienia baterii** wyłącz optymalizację baterii dla AlarmSystem.
   Nazwy opcji zależą od wersji realme UI. Jeżeli telefon ma osobne ustawienia
   autostartu i zezwolenia na działanie w tle, także je sprawdź.
6. Rozwiń **Diagnostyka połączenia** i w sekcji **Token telefonu do testu** wybierz
   **Pokaż token**, potem **Kopiuj token**.

Po powrocie z ustawień Androida ten sam widok odczytuje aktualne uprawnienia.
Wyjście z niego nie wyłącza odbioru Pushy; służy do tego **Wyłącz odbiór**.

W tej aktualizacji sygnalizacja korzysta z nowego kanału Androida
`school_alarms_v2`, z krótkim wzorem trzech wibracji. Jeśli wcześniejsza instalacja
miała już wyjątek „Nie przeszkadzać”, sprawdź go ponownie dla aktualnego kanału
**Alarmy szkolne**. Dostęp aplikacji do ustawień DND pozostaje osobnym uprawnieniem;
zgoda i wyjątek starego kanału nie zastępują ustawień nowego kanału.

Token identyfikuje konkretną instalację telefonu w Pushy. Nie jest naszym tokenem
dostępu do API ani `Secret API Key`. Nadal traktuj go jako prywatny identyfikator
odbiorcy: nie publikuj go, nie zapisuj w Git i zasłaniaj go na zrzutach ekranu.
Panel Pushy możesz otworzyć na telefonie, żeby wkleić token bez przesyłania go
przez dodatkowe usługi. Gdy wrócisz do aplikacji, token można ponownie odsłonić.
[Rejestracja urządzenia w Pushy](https://pushy.me/docs/android/register-devices).

Stałe, spokojne powiadomienie usługi odbioru jest oczekiwane. To osobny kanał od
powiadomienia alarmowego; nie oznacza trwającego alarmu. Korzystamy z własnej
usługi `foreground` typu `specialUse`, która podtrzymuje pracę odbiornika. Nie
ukrywamy jej i nie włączamy odbioru bez decyzji użytkownika. Publikacja w Google
Play będzie wymagała opisania i oceny zastosowania tego typu usługi.
[Typ usługi specialUse](https://developer.android.com/develop/background-work/services/fgs/service-types#special-use).

Zarejestrowanie telefonu nie dowodzi, że połączenie jest aktualnie aktywne ani
że system dopuści sygnalizację w każdej sytuacji. Wyjątek baterii i usługa w tle
zmniejszają ograniczenia, ale zachowanie realme nadal trzeba zmierzyć.
[Doze i App Standby](https://developer.android.com/training/monitoring-device-state/doze-standby),
[ograniczenia Cached Apps Freezer opisane przez Pushy](https://support.pushy.me/hc/en-us/articles/44515682336653-How-can-I-receive-notifications-in-the-background-on-devices-with-the-Cached-Apps-Freezer-enabled).

## 4. Przygotuj świeżą wiadomość testową

W PowerShell, z głównego katalogu projektu, uruchom:

```powershell
Set-Location 'E:\Java\Projects\Alarm'
.\scripts\New-PushTestPayload.ps1 -CopyToClipboard
```

Skrypt wyświetli JSON i skopiuje go do schowka komputera. **Niczego nie wysyła**,
nie łączy się z internetem i nie potrzebuje żadnego klucza ani tokenu.

Możesz ustawić inną treść lub krótszy czas ważności:

```powershell
.\scripts\New-PushTestPayload.ps1 -Message 'Test odbioru przy zablokowanym ekranie' -TtlSeconds 90 -CopyToClipboard
```

Przygotowane dane mają następujące pola:

| Pole | Znaczenie |
|---|---|
| `type` | Zawsze `alarm_test`. Inne typy nie uruchamiają tego testu. |
| `event_id` | Nowy UUID zapisany małymi literami, wygenerowany przy każdym uruchomieniu. |
| `issued_at` | Czas utworzenia jako całkowita liczba sekund Unix. |
| `expires_at` | Termin ważności, domyślnie 120 sekund po utworzeniu. |
| `message` | Treść testu, domyślnie maksymalnie 240 punktów kodowych Unicode. |

Generuj JSON **bezpośrednio przed każdą wysyłką**. Nie dopisuj cudzysłowów do
liczb i nie używaj starego JSON-a z wcześniejszej próby. Aplikacja odrzuca
wiadomości wygasłe, zbyt daleko z przyszłości, niepoprawne i powtórzone.
Ponowna wysyłka tego samego `event_id` celowo nie uruchamia kolejnego alarmu.
Telefon i komputer powinny mieć automatyczną datę i godzinę.

Limity znajdują się w głównym `.env` i w publicznym `.env.example`:

```dotenv
PUSH_TEST_MAX_TTL_SECONDS=300
PUSH_TEST_CLOCK_SKEW_SECONDS=30
PUSH_TEST_MAX_MESSAGE_LENGTH=240
PUSH_TEST_HISTORY_LIMIT=128
```

Są to jawne parametry kompilacji mobilnej, a nie sekrety. Do APK trafia tylko
ta lista ustawień; plik `.env` jako całość nie jest pakowany do aplikacji.
Zmiana limitów telefonu wymaga ponownego zbudowania i zainstalowania APK.
Generator odczytuje wyłącznie `PUSH_TEST_MAX_TTL_SECONDS` i
`PUSH_TEST_MAX_MESSAGE_LENGTH`, bez wypisywania `.env`, wykonywania jego zawartości
lub importowania pozostałych wpisów. Maksymalny TTL może wynosić 1–3600 sekund,
a limit treści 1–1000 punktów Unicode. Przekazany `-TtlSeconds` musi zmieścić się
w aktualnym maksimum; jego domyślna wartość wynosi 120 sekund.

## 5. Wyślij próbę z panelu Pushy

1. W panelu otwórz aplikację **AlarmSystem**.
2. Wybierz **Send Push Notification** albo odpowiadającą jej opcję wysyłki.
3. Jako odbiorcę (**Device Token**, **To** lub wybór urządzenia) ustaw token
   swojej instalacji. Nie wybieraj wszystkich urządzeń ani topicu.
4. W polu danych JSON — **Data**, **Custom Data** lub **Payload** — wklej cały
   obiekt wygenerowany przez skrypt. Chodzi o zawartość `data`, nie pełne żądanie
   API: nie otaczaj jej dodatkowymi polami `to`, `data` ani `notification`.
5. Jeśli panel udostępnia **Time to live**, ustaw 120 sekund albo wartość swojego
   `-TtlSeconds`. To ogranicza przechowywanie wiadomości po stronie dostawcy.
   Aplikacja niezależnie sprawdza `expires_at` przed sygnalizacją.
6. Sprawdź, czy telefon ma włączony internet, i wyślij wiadomość.

Sama demonstracyjna wiadomość „Hello World” nie spełnia naszego formatu i zostanie
zignorowana. Nazwy i układ pól panelu mogą się zmieniać; dokumentacja dostawcy
opisuje dane jako obiekt `data`. Nie wklejaj JSON-a do samego pola tekstu
powiadomienia. Jeżeli ekran pokazuje tylko prostą treść, przejdź do zaawansowanej
wysyłki z własnymi danymi JSON. Klucz konta nadal pozostaje w panelu dostawcy.
[Wysyłanie testu](https://pushy.me/docs/android/send-test-notification),
[schemat danych i TTL](https://pushy.me/docs/api/send-notifications).

Pierwsza próba powinna być świadoma: telefon wyda sygnał i zawibruje. W widoku
**Powiadomienia i uprawnienia** rozwiń **Diagnostyka połączenia**.
Sekcja **Ostatnia próba** pokazuje czas odebrania wiadomości i przekazania
powiadomienia Androidowi. Zapisany czas nie dowodzi, że dźwięk był słyszalny — to
sprawdzamy osobno.

## 6. Sprawdź blokadę ekranu i pracę w tle

Dla każdej próby uruchom generator ponownie, tuż przed wysyłką. Wygenerowany JSON
zachowuje ważność przez 120 sekund, więc po długim oczekiwaniu przygotuj nowy.

W pierwszej próbie z zamkniętą aplikacją użytkownik ponownie wysłał ten sam JSON.
Taki test nie sprawdza odbioru w tle: powtórzony `event_id` zostaje odrzucony,
a po terminie ważności odpada również sprawdzenie `expires_at`. Dopiero świeża
wiadomość pozwoliła potwierdzić odbiór po usunięciu aplikacji z ostatnich
aplikacji i zablokowaniu ekranu.

| Próba | Co zrobić przed wysłaniem |
|---|---|
| Aplikacja otwarta | Wyślij pierwszy test i potwierdź dźwięk, wibracje oraz powiadomienie. |
| Aplikacja w tle | Naciśnij Home, odczekaj chwilę, wyślij nowy test. |
| Ekran zablokowany | Zablokuj telefon i wyślij nowy test. |
| Dłuższy bezruch | Odłącz kabel i ładowarkę, odłóż telefon z wygaszonym ekranem na 30–60 minut, dopiero wtedy wygeneruj i wyślij nowy test. |
| LTE | Wyłącz Wi-Fi i powtórz próbę na danych komórkowych. |
| Restart telefonu | Uruchom telefon ponownie, odblokuj go przynajmniej raz, sprawdź powrót stałego powiadomienia usługi, zablokuj ekran i wyślij nowy test. |
| Wyciszenie i DND | Powtórz świadomie próby w tych trybach po sprawdzeniu głośności alarmów i wyjątku kanału. |

Jeżeli po restarcie nie wróci powiadomienie odbiornika, otwórz aplikację i sprawdź
stan. Zapisz ten wynik jako ograniczenie, zamiast zakładać, że odbiór działał.

**Wymuś zatrzymanie** w ustawieniach Androida to osobna sytuacja: system zatrzymuje
aplikację, a odbiornik nie powinien być wtedy traktowany jako działający.
Otwórz aplikację ponownie, aby wznowić pracę. Usunięcie z ostatnich aplikacji to
inna operacja, ale niektórzy producenci także ograniczają po niej pracę w tle;
warto wykonać i zapisać osobną próbę dla realme.

Zapisuj: warunki próby, opóźnienie, obecność powiadomienia, dźwięk i wibrację.
Pojedynczy sukces nie stanowi gwarancji odbioru na innych telefonach ani dowodu
gotowości systemu do rzeczywistego zastosowania szkolnego.

## Przechowywanie danych i dalsze wdrożenie

- SDK przechowuje swoje dane rejestracji instalacji w prywatnym obszarze
  aplikacji. Nie należy przedstawiać tego jako przechowywania przez Android
  Keystore. Kopie zapasowe danych aplikacji są wyłączone, żeby nie klonować tych
  danych przy odtwarzaniu telefonu.
- Nasz kod nie wypisuje tokenu ani treści odebranych wiadomości do logów.
  Logowanie payloadów SDK jest wyłączone. W wydaniu release reguły R8 usuwają
  wywołania logowania SDK. Kompilacja debug może nadal zawierać log SDK z tokenem
  przy rejestracji; nie publikuj całego logcat i nie dodawaj go do zgłoszeń.
- Token jest domyślnie ukryty w UI, a jego pokazanie i skopiowanie wymaga osobnej
  czynności. Kopiowanie przenosi go do schowka telefonu; po użyciu usuń go ze
  schowka lub nadpisz innym tekstem.
- Na późniejszym backendzie `Secret API Key` trafi do zmiennej środowiskowej lub
  magazynu sekretów. Backend zautoryzuje nauczyciela i szkołę, wybierze odbiorców
  oraz wyśle wiadomość. Aplikacja mobilna nigdy nie potrzebuje uprawnienia do
  wysyłania dowolnych wiadomości przez konto Pushy.
- Ten etap nie dodaje iOS. Dla iPhone'a Pushy korzysta z APNs; potrzebujemy osobno
  konfiguracji Apple, dostępu do Maca/Xcode, podpisywania i testów na iPhonie.
  Założenie pierwszej wersji iOS pozostaje przy Time Sensitive.
  [Konfiguracja APNs w Pushy](https://pushy.me/docs/ios/setup-apns-auth).

Przed publikacją dochodzą podpisanie wydania, ocena `specialUse` przez Google
Play, testy wielu urządzeń i długiej pracy w tle oraz pełne połączenie z naszym
API. Obecny test służy do sprawdzenia rzeczywistej drogi dostarczenia i
sygnalizacji bez zakupu serwera.
