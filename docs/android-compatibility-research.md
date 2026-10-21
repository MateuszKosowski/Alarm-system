# Android: wspólna konfiguracja i niezawodność sygnalizacji alarmu

Stan researchu: 20 października 2026. Dokument opisuje propozycję dalszych prac; nie oznacza wdrożenia nowego odtwarzacza ani potwierdzenia zgodności na wszystkich telefonach.

## Wniosek i decyzja

Mamy realną podstawę do obsługi wielu popularnych rodzin Androida. Ujednolicamy zachowanie naszej aplikacji, jej diagnostykę i sposób otwierania ustawień systemowych. Ekranów ustawień producentów nie da się zrobić identycznymi. Nie mamy jeszcze pomiarów pozwalających podać odsetek obsługiwanych telefonów.

Rekomenduję kolejno: diagnostykę dźwięku na problematycznym realme, poprawę modelu gotowości telefonu, porównawczy prototyp własnego odtwarzacza alarmu i testy kilku rodzin urządzeń. Dopiero wynik prototypu powinien zdecydować o zmianie mechanizmu audio w produkcji.

## Co wiemy z obecnych prób i kodu

| Urządzenie | Obserwacja | Czego jeszcze nie potwierdzono |
| --- | --- | --- |
| realme 9 4G, Android 14 | Wcześniejsze próby odbioru i sygnalizacji działały; dostępny przełącznik wyjątku kanału | Pełna macierz stanów baterii, sieci i trybów |
| realme 12 Pro+ 5G, Android 16 | Powiadomienie i wibracja dotarły; zgłoszony brak dźwięku przy wyciszeniu; wyjątki aplikacji są w głównym DND | Jednoczesny stan DND, głośność i wyciszenie strumienia alarmowego, rzeczywiste atrybuty kanału |
| Pixel kolegi | Użytkownik potwierdził działanie | Model, Android oraz dokładne ustawienia podczas próby |
| Samsung (w rozmowie wskazano S23) | Powiadomienie i wibracje działają; użytkownik potwierdził brak dźwięku także przy normalnie włączonym dźwięku telefonu | Wersja One UI/Androida, głośność i mute strumienia alarmów, stan kanału oraz DND |

Obecny `AlarmNotificationService` tworzy kanał `school_alarms_v2` z `USAGE_ALARM`. Cały dźwięk pochodzi z tego kanału. Wibracje dodatkowo uruchamiamy samodzielnie przez `Vibrator`. Nie mamy oddzielnego odtwarzacza audio. Kanał stałego odbiornika Pushy jest osobny i nie nadpisuje kanału alarmów.

`NotificationSettings.ready` oraz natywne `isReady()` wymagają jednocześnie dostępu do polityki DND i `channel.canBypassDnd()`. To zbyt wąski model do opisania wszystkich dostępnych sposobów dopuszczenia alarmu. Wcześniej dodany przycisk wyjątków poprawia nawigację, ale jeszcze nie przebudowuje tej oceny.

Trzeba rozróżnić: wiadomość odebraną, powiadomienie przekazane Androidowi, próbę odtworzenia dźwięku oraz dźwięk faktycznie usłyszany przez człowieka. Obecne `displayed` i receipt `POSTED` nie potwierdzają ostatniego etapu.

### Aktualizacja po próbie na Samsungu

Brak dźwięku także w trybie normalnym oznacza, że nie należy ograniczać diagnozy do wyjątków DND. Normalny tryb dzwonka nadal nie potwierdza niezerowej głośności osobnego strumienia alarmów ani aktywnego dźwięku kanału.

Sprawdzono lokalny plik i ostatnie zbudowane APK: `school_alarm_test.wav` jest obecny w archiwum i identyczny bajtowo ze źródłem. To niepusty, czterosekundowy WAV PCM, mono, 16 bitów, 24 kHz. Szczyt próbek wynosi około 45% pełnej skali, RMS około 27%. Wyklucza to brak pliku w tym APK i całkowicie pusty sygnał; nie potwierdza odtworzenia na Samsungu.

Pierwsza zmiana eksperymentalna powinna udostępnić dwie jawne próby: obecny kanał powiadomienia oraz ten sam plik przez własny `MediaPlayer`. Próby muszą działać bez obowiązkowego specjalnego dostępu DND, nie zmieniać ustawień telefonu, kończyć się automatycznie i umożliwiać zatrzymanie. Pierwszy prototyp dotyczy aktywnego widoku; produkcyjne działanie w tle wymaga osobnej weryfikacji FGS. Dopiero porównanie rozstrzygnie, czy istotny jest kanał, strumień alarmów, czy samo odtwarzanie.

## 1. Wspólne API i różne ekrany producentów

Kanały, zgoda na powiadomienia i DND są elementami Androida. Google zaznacza, że układ ustawień zależy od telefonu. Filtry aplikacji i dopuszczenie alarmów są odrębnymi ustawieniami. [Pomoc Androida](https://support.google.com/android/answer/9069335?hl=en)

Domyślna nawigacja powinna korzystać z publicznych akcji systemowych:

| Cel | Standardowe wejście | Postępowanie, gdy ekran niedostępny |
| --- | --- | --- |
| Powiadomienia aplikacji | `ACTION_APP_NOTIFICATION_SETTINGS` | Szczegóły aplikacji, potem ogólne ustawienia |
| Kanał alarmów | `ACTION_CHANNEL_NOTIFICATION_SETTINGS` z pakietem i identyfikatorem kanału | Powiadomienia aplikacji |
| Wyjątki DND | `ACTION_ZEN_MODE_PRIORITY_SETTINGS` | Ustawienia dźwięku, potem ogólne ustawienia |
| Specjalny dostęp do polityki DND | `ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS` | Instrukcja ręczna; nie uznawać tego za nadanie wyjątku |
| Głośność alarmów | `ACTION_SOUND_SETTINGS` | Ogólne ustawienia i instrukcja wyboru suwaka alarmów |
| Optymalizacja baterii | `ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS` | Szczegóły aplikacji i instrukcja producenta |

Każde otwarcie musi obsługiwać brak aktywności lub odmowę. Nie zakładamy, że istnieje konkretny ekran, ponieważ wersja Androida lub marka pasuje do warunku. Ponowny odczyt stanu następuje po powrocie do aplikacji. [Publiczne akcje Settings](https://developer.android.com/reference/android/provider/Settings)

Przykłady różnic potwierdzone u producentów:

| Rodzina | Ustawienia istotne dla konfiguracji |
| --- | --- |
| Android/Pixel | DND lub Tryby, filtry aplikacji, alarmy i inne przerwania |
| realme UI 7 | Dźwięk i wibracje → Nie przeszkadzać → Aplikacje |
| Samsung | Wyjątki baterii obejmują listę Never sleeping apps |
| Xiaomi/Redmi | Niektóre modele mają dodatkową zgodę Background autostart |

Źródła: [realme UI 7, strony 207–208](https://image01.realme.net/general/20251222/1766367044320e685db6f93624f6ca164990cc19c1237.pdf#page=207), [Samsung Developer](https://developer.samsung.com/mobile/app-management.html), [przykład Redmi 13C](https://www.mi.com/global/support/faq/details/KA-497677/). Ścieżki z instrukcji konkretnego modelu nie są dowodem, że występują na wszystkich modelach danej marki.

Pierwszy wybór to standardowy ekran systemowy. Instrukcję producenta pokazujemy jako pomoc. Opcjonalny adapter producenta można oprzeć na jego oficjalnym API, z obsługą braku ekranu. Samsung dokumentuje takie wejście do list aplikacji usypianych. Nie budujemy listy zgadywanych prywatnych komponentów ustawień.

## 2. Jak poprawić ocenę DND

Specjalny dostęp do polityki DND, wyjątek kanału i dopuszczenie dźwięków alarmowych to różne fakty. Samo przyznanie pierwszego nie włącza pozostałych.

`canBypassDnd()` opisuje flagę kanału, a dokumentacja uzależnia jej działanie od aktywnej polityki dopuszczającej kanały priorytetowe. `false` nie dowodzi z kolei, że alarm jest zablokowany: Android może dopuszczać kategorię alarmów. [NotificationChannel](https://developer.android.com/reference/android/app/NotificationChannel#canBypassDnd()), [implementacja filtrowania Androida 16](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-release/services/core/java/com/android/server/notification/ZenModeFiltering.java)

Do aktywnej polityki na API 30+ służy `getConsolidatedNotificationPolicy()`. Nie należy zastępować jej polityką własnej reguły aplikacji. Publiczne API nie ujawnia wszystkich szczegółów wyjątków i polityk producentów. Brak dostępu do szczegółu ma dawać stan „nie można potwierdzić”, a nie automatycznie „wyłączone”. [NotificationManager](https://developer.android.com/reference/android/app/NotificationManager#getConsolidatedNotificationPolicy())

Proponowany model rozdziela:

- zgody i ustawienia możliwe do odczytania;
- dopuszczenie sygnału przez obecny tryb telefonu;
- nieustalone elementy konfiguracji;
- historyczny wynik konkretnej próby na urządzeniu.

Status DND powinien mieć przynajmniej trzy wartości: dozwolone na podstawie dostępnych danych, blokowane, nieustalone. Wyłączone DND obecnie nie potwierdza działania w przyszłym trybie nocnym. Ustawienia odczytujemy ponownie także przed sygnalizacją alarmu.

Należy zweryfikować potrzebę specjalnego dostępu DND dla każdej operacji. Nie powinien być uniwersalnym warunkiem uruchomienia lokalnej próby, jeśli dana operacja i odczyt działają bez niego. Odczyty mają obsługiwać wyjątki i brak danych na konkretnym systemie.

Lokalna próba powinna być dostępna także wtedy, gdy części konfiguracji nie możemy potwierdzić, z jasną informacją o ograniczeniu. Nie wolno zmieniać takiej próby w fałszywe zielone potwierdzenie uprawnienia. Automatyczny status konfiguracji pozostaje oparty na danych systemowych; nie wracamy do ręcznych checkboxów udających zgody.

Nie próbujemy wyłączać globalnego DND. Dla aplikacji targetujących API 35+ zmiana polityki jest dodatkowo związana z regułą aplikacji łączoną z innymi regułami systemu. [Zmiany Androida 15](https://developer.android.com/about/versions/15/behavior-changes-15#dnd-changes)

## 3. Jak zbadać brak dźwięku i ujednolicić audio

Samo `USAGE_ALARM` nie jest gwarancją przebicia wszystkich ustawień telefonu. DND może blokować strumień alarmowy mimo wyjątku kanału. [AudioAttributes](https://developer.android.com/reference/android/media/AudioAttributes#USAGE_ALARM), [ZenPolicy.Builder.allowAlarms](https://developer.android.com/reference/android/service/notification/ZenPolicy.Builder#allowAlarms(boolean))

Najpierw potrzebny jest kontrolowany eksperyment na realme mamy:

1. Ten sam plik dźwiękowy przez obecny kanał oraz przez testowy natywny odtwarzacz `MediaPlayer` z `USAGE_ALARM`.
2. Osobno tryb normalny, cichy bez DND i DND z odpowiednim wyjątkiem.
3. Głośność alarmów powyżej zera; dodatkowo odczyt `isStreamMute(STREAM_ALARM)`.
4. Próba na otwartej aplikacji, następnie przy zablokowanym ekranie i działającym odbiorniku.
5. Powtórzenie tych samych warunków na Pixelu, później Samsungu.

To pozwoli odróżnić problem ustawień od różnicy między dźwiękiem powiadomienia a samodzielnym odtwarzaniem. Bez wyniku nie można stwierdzić, że zmiana odtwarzacza naprawi problem.

Jeżeli prototyp przejdzie te próby, docelowy `AlarmSignalController` może niezależnie zarządzać powiadomieniem, dźwiękiem i wibracją. Odtwarzanie powinno mieć jednego właściciela, limit czasu, obsługę audio focus, zakończenie przy odwołaniu i sprzątanie zasobów. Publiczne `MediaPlayer.setWakeMode` umożliwia utrzymanie pracy podczas krótkiego odtwarzania przy zablokowanym ekranie. [Odtwarzanie w tle](https://developer.android.com/media/platform/mediaplayer/background)

Przed produkcją trzeba ustalić, jak uniknąć jednoczesnego dźwięku kanału i odtwarzacza oraz jak zachować świadomą decyzję użytkownika o wyłączeniu sygnału. Nie usuwamy i nie odtwarzamy kanału w celu nadpisania ustawień użytkownika. Po utworzeniu kanału jego zachowanie pozostaje pod kontrolą użytkownika. [Zarządzanie kanałami](https://developer.android.com/develop/ui/compose/notifications/channels)

## 4. Warunki odtwarzania w tle

Dla target API 35+ uzyskanie audio focus wymaga widocznej aplikacji lub działającego foreground service. Obecny, świadomie włączany odbiornik stanowi przydatną podstawę, ale trzeba sprawdzić jego rzeczywisty stan podczas alarmu. [Audio focus](https://developer.android.com/media/optimize/audio-focus)

Odtwarzanie w tle wymaga odpowiedniego typu usługi i deklaracji. Typ `mediaPlayback` należy rozważyć dla rzeczywistego odtwarzania; nie uruchamiamy odtwarzania przy samym restarcie telefonu. Target 35+ ogranicza start tego typu z `BOOT_COMPLETED`. [Typy foreground services](https://developer.android.com/develop/background-work/services/fgs/service-types#media)

Android 12+ ogranicza uruchamianie nowej usługi FGS w tle. Zwykła wiadomość MQTT Pushy nie jest udokumentowanym wyjątkiem high-priority FCM. Plan musi obejmować: działający już FGS, prawdziwy dostępny wyjątek systemowy albo brak możliwości uruchomienia audio i zachowanie powiadomienia z konkretnym wynikiem diagnostycznym. Jednym z udokumentowanych wyjątków jest zwolnienie aplikacji z optymalizacji baterii przez użytkownika. [Ograniczenia startu FGS](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start)

Android 17 dodatkowo ogranicza interakcje audio z tła dla wszystkich aplikacji na tym systemie. Wymaga widocznej aktywności lub odpowiedniego FGS; target 37 wnosi dodatkowe warunki WIU. Samo odtworzenie odbiornika po restarcie nie potwierdza spełnienia tych warunków. To osobny punkt w macierzy zgodności przy rozszerzaniu wsparcia. Nie dodajemy uprawnienia exact alarm wyłącznie jako obejścia tej kontroli. [Audio w tle w Androidzie 17](https://developer.android.com/about/versions/17/changes/bg-audio)

## 5. Odbiór w tle i ograniczenia baterii

Własny, jawnie włączany FGS i Pushy są podstawą do testów. Nie są dowodem, że proces nigdy nie zostanie zatrzymany. Pushy opisuje wpływ optymalizacji producentów, freezer i sieci na opóźnienia. [Pushy: opóźnienia w tle](https://support.pushy.me/hc/en-us/articles/360043864771-Why-are-my-notifications-delayed-when-my-Android-app-is-in-the-background)

W konfiguracji warto osobno pokazać stan odbiornika i standardowego wyjątku baterii. Ustawień OEM, których nie da się odczytać, nie oznaczamy jako przyznanych. Dla realme producent opisuje dodatkowe zezwolenie na aktywność w tle. [realme: zarządzanie baterią](https://www.realme.com/in/support/kw/doc/2068398)

Usunięcie aplikacji z ostatnich, zatrzymanie przez menedżer aktywnych aplikacji i „Wymuś zatrzymanie” to różne przypadki. Jawne zatrzymanie przez użytkownika musi być respektowane. Nie obiecujemy samodzielnego wznowienia z każdego takiego stanu. [Zatrzymywanie FGS przez użytkownika](https://developer.android.com/develop/background-work/services/fgs/handle-user-stopping), [Android 15: stopped state](https://developer.android.com/about/versions/15/behavior-changes-all#stopped-state)

Pełnoekranowy ekran alarmu ani exact alarms nie rozwiązują same z siebie odbioru push i dźwięku. Zastosowanie takich uprawnień wymaga osobnego uzasadnienia funkcją aplikacji; nie zakładamy automatycznej kwalifikacji szkolnego systemu do wyjątków sklepu. [Google Play: FGS i pełny ekran](https://support.google.com/googleplay/android-developer/answer/13392821), [AlarmManager i zaplanowane alarmy](https://developer.android.com/develop/background-work/services/alarms)

## 6. Proponowany wspólny widok konfiguracji

Pozostaje jeden widok, z trzema obszarami oraz testem:

| Obszar | Automatycznie odczytywane dane | Pomoc, jeśli brakuje ustawienia |
| --- | --- | --- |
| Powiadomienia | Zgoda aplikacji, aktywność i ważność kanału | Standardowy ekran aplikacji lub kanału |
| Dźwięk i wibracje | Głośność i mute alarmów, konfiguracja audio, bieżące ograniczenia DND | Głośność alarmów, wyjątki DND, alternatywna ścieżka kanału |
| Odbiór w tle | Włączenie odbiornika, działający FGS, standardowy wyjątek baterii | Ustawienia baterii i instrukcja dla producenta |
| Test | Faktyczne zdarzenia odebrania i uruchomienia sygnalizacji | Próba przy zablokowanym ekranie i w trybie cichym |

Wartość nieustalona ma być jawna. Nie dodajemy obowiązkowej listy ręcznie zatwierdzanych zgód. Ustawienia po powrocie odświeżają się bez wymiany całych kafelków i skakania układu.

## 7. Diagnostyka bez sekretów

Do odczytu na urządzeniu lub bezpiecznego eksportu wystarczą: producent i model, Android/API, wersja aplikacji, tryb dzwonka, filtr DND, głośność i mute alarmów, ważność kanału, obecność dźwięku i jego audio usage, wibracje, stan FGS, wyjątek baterii oraz wynik focus/playera.

Nie dołączamy tokenu API, tokenu Pushy, kodów zaproszenia, danych osoby ani pełnych logów telefonu. Nie należy zapisywać „usłyszano” na podstawie `notify()`, `player.start()` lub callbacku zakończenia pliku. Możliwe zdarzenia techniczne to np. `RECEIVED`, `POSTED`, `AUDIO_START_REQUESTED`, `AUDIO_STARTED`, `AUDIO_FAILED` z ograniczonym zestawem powodów. Ewentualne rozszerzenie receipts backendu jest osobną zmianą kontraktu.

## 8. Etapy realizacji i warunki przejścia

1. **Diagnostyka:** kontrolowane porównanie audio na realme; zebranie brakujących szczegółów Pixela. Bez dowodów nie przepisujemy całego odtwarzania.
2. **Model konfiguracji:** rozdzielenie zgód, stanu bieżącego i nieustalonych danych; usunięcie założenia, że każdy telefon ma ten sam przełącznik kanału. Wspólne reguły w Java i Dart oraz testy wariantów DND.
3. **Prototyp audio:** jeden natywny odtwarzacz z prawidłowym cyklem życia. Najpierw lokalnie, potem z Pushy i przy zablokowanym ekranie.
4. **Nawigacja i pomoc:** standardowe intenty, fallbacki, krótkie instrukcje producentów. Dodatkowe adaptery tylko po sprawdzeniu źródła i urządzenia.
5. **Testy urządzeń:** Pixel, Samsung, realme/OPPO oraz Xiaomi/Redmi. Publikacja wyników dla konkretnych wersji zamiast deklaracji niezmierzonego procentu zgodności.

Dla każdego telefonu testujemy: dźwięk normalny, tryb cichy, DND z wyjątkiem, głośność alarmów zero jako próbę negatywną; otwartą aplikację, blokadę ekranu, usunięcie z ostatnich, 30 minut i noc bez używania, restart z pierwszym odblokowaniem; Wi-Fi i LTE, odzyskanie sieci, oszczędzanie baterii i cofniętą zgodę.

Każda wysyłka ma nowy identyfikator i aktualny TTL. Osobno sprawdzamy duplikat, wygasłą wiadomość oraz odwołanie przed i podczas odtwarzania. Kryterium działania obejmuje także brak starego alarmu po odwołaniu i brak sygnału po wyjściu ze szkoły. Końcowe próby wykonujemy bez aktywnej sesji debugowania na komputerze.

Wynik zapisujemy z modelem, wersją systemu/nakładki/aplikacji, stanem ustawień, czasem doręczenia i rzeczywistą obserwacją dźwięku/wibracji. Dopiero te wyniki pozwolą ocenić, jak szerokie wsparcie faktycznie uzyskaliśmy.
