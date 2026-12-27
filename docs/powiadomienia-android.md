# Powiadomienia i dźwięk alarmu na Androidzie

Poniższy opis dotyczy wariantu `connected` i mechanizmu opracowanego
podczas prób wersji `0.1.0+6` w październiku 2026 r.
[Wersja demonstracyjna](stack-technologiczny.md#demo-offline) udostępnia
lokalną próbę dźwięku w ustawieniach aplikacji. Symulacja alarmu na ekranie
szkoły działa bez Pushy.

Wyniki odsłuchów oraz zmiany kolejnych APK są w [historii testów urządzeń](testy-urzadzen.md).
Pełną drogę wiadomości i potwierdzeń opisują [przepływy danych](przeplywy-danych.md).

## Jak telefon obsługuje alarm

AlarmSystem odbiera Pushy w natywnym kodzie Androida, bez uruchamiania ekranu
Fluttera. Powiadomienie na ekranie, dźwięk i wibracje mają osobne mechanizmy.
Domyślnie Android pokazuje powiadomienie na cichym kanale o wysokiej ważności,
a krótki dźwięk odtwarza aplikacja jako **alarm**, we własnej usłudze.
Ten sam silnik obsługuje próbę lokalną, próbę przez Pushy, alarm szkolny
i jego świeże odwołanie.

Wcześniej dźwięk należał do systemowego powiadomienia. Na niektórych telefonach
zachowywał się jak powiadomienie wyciszane dzwoneczkiem, mimo atrybutu
`USAGE_ALARM` i niezerowej głośności alarmów. Własny odtwarzacz usuwa tę
zależność w domyślnej konfiguracji. Próby builda 6 potwierdziły poprawę
na Samsungu S23, realme 12 Pro+ i Pixelu 9 Pro XL; **ten build nadal wymaga
próby na badanym Xiaomi**. Nie jest to gwarancja przejścia przez każdą blokadę.

Aplikacja pozostawia użytkownikowi wybór: nie podgłaśnia telefonu, nie przełącza
profilu dźwięku, nie wyłącza „Nie przeszkadzać” i nie resetuje ustawień kanałów.
Blokada alarmów w aktywnym „Nie przeszkadzać”, zerowa głośność alarmów lub
wyłączona zgoda na dźwięk blokują własny odtwarzacz.

```mermaid
flowchart TD
    P[Pushy MQTT] --> R[Natywny odbiornik Androida]
    R --> V[Walidacja szkoły, czasu, rewizji i duplikatu]
    L[Próba lokalna] --> N[AlarmNotificationService]
    V --> N
    N --> G{Zgody i wybór właściciela sygnału}
    G -->|domyślnie| B[Cichy kanał wizualny: powiadomienie i baner]
    G -->|domyślnie| A[AlarmPlaybackService: krótki MediaPlayer]
    G -->|wibracje dozwolone| H[Skończona wibracja alarmowa]
    G -->|odmowa startu lub własny dźwięk kanału| C[Systemowy dźwięk i wibracje kanału]
    R --> T[Stan lokalny i kolejka potwierdzeń do API]
```

Stała usługa odbiornika utrzymuje podstawę pracy w tle. Krótka usługa
odtwarzacza istnieje tylko na czas sygnału. Są to dwie różne usługi i dwa
różne powiadomienia techniczne.

## Kanał powiadomień a głośność telefonu

**Kanał powiadomień** to kategoria ustawień jednej aplikacji: użytkownik może
wyłączyć kategorię, jej dźwięk, wibracje albo wyskakiwanie. **Strumień audio**
określa sposób odtwarzania i odpowiedni suwak głośności telefonu. Kilka kanałów
powiadomień nie oznacza kilku dodatkowych suwaków głośności.

Własny odtwarzacz deklaruje `AudioAttributes.USAGE_ALARM` oraz
`CONTENT_TYPE_SONIFICATION`. Korzysta z głośności **Alarm / Alarmy / Budzik**;
odczyt kontrolny to `AudioManager.STREAM_ALARM`. Suwak może być schowany
w rozwiniętym panelu głośności lub ustawieniach dźwięku producenta.
Nazwa i położenie nie są jednakowe na wszystkich telefonach. Wyciszenie
dzwoneczkiem oraz wyzerowanie głośności alarmów są oddzielnymi operacjami.

| Kanał i identyfikator | Domyślne ustawienia | Rola w aktualnym kodzie |
| --- | --- | --- |
| **Alarmy szkolne** — `school_alarms_v2` | `HIGH=4`, plik `school_alarm_test`, wibracje włączone, bez żądanego wyjątku „Nie przeszkadzać” | Zachowuje dotychczasowe zgody na dźwięk i wibracje; ścieżka zastępcza systemowego sygnału. |
| **Alarmy szkolne — na ekranie** — `school_alarm_visual_v1` | Ważność odziedziczona przy utworzeniu ze starego kanału, bez dźwięku i wibracji | Zwykłe powiadomienie alarmowe i możliwość banera; nie dubluje własnego playera. |
| **Odbieranie powiadomień** — `push_connection_v1` | `LOW=2`, bez dźwięku i wibracji | Stała informacja o działaniu `PushConnectionService`; identyfikator powiadomienia `9108`. |
| **Odtwarzanie alarmu** — `alarm_playback_v1` | `LOW=2`, bez dźwięku i wibracji | Krótkie powiadomienie usługi odtwarzacza z akcją „Zatrzymaj dźwięk”; identyfikator `9110`. |

Kanał wizualny powstaje tylko wtedy, gdy jeszcze go nie ma. Jego początkowa
ważność to ważność starego kanału ograniczona do zakresu `0..4`; kopiowane są
widoczność na blokadzie i ustawienie znacznika ikony. Istniejące kanały nie są
usuwane ani odtwarzane dla podniesienia ważności lub przywrócenia dźwięku.
W Androidzie użytkownik zarządza zachowaniem utworzonego kanału.
[Zasady kanałów Androida](https://developer.android.com/develop/ui/compose/notifications/channels).

Wyjątek „Nie przeszkadzać” nie jest automatycznie gwarantowany przy migracji.
Kod próbuje zachować dodatnią flagę starego kanału wyłącznie przy rzeczywiście
przyznanym dostępie do polityki; po utracie dostępu tworzy kanał bez tej flagi.
Potem odczytuje faktyczny stan. Wyjątek nadany użytkownikowi dla starej kategorii
może wymagać osobnego ustawienia dla wizualnej lub całej aplikacji. Sam odczyt
statusu może utworzyć brakujące kanały, lecz nie przywraca ich wcześniejszych zgód.

Własny player używa dołączonego pliku aplikacji, około czterosekundowego
`school_alarm_test.wav`. Melodia wybrana w starym kanale nie zastępuje tego
pliku: obecność dźwięku w starym kanale stanowi zgodę. W ścieżce zastępczej
lub przy przejęciu audio przez kanał odtwarza już system, zgodnie z ustawieniami
tego kanału. Nie ma obecnie osobnej melodii odwołania alarmu.

## Wybór właściciela dźwięku i poszanowanie ustawień

Publikacja wymaga zgody na powiadomienia aplikacji i włączenia **obu** kanałów
alarmowych. Efektywna ważność to minimum ważności starego i wizualnego kanału.
Nie można obejść wyłączonego starego kanału przez publikację na nowym.
Stan jest odczytywany także przed samą publikacją, aby zmiana ustawień podczas
oczekiwania na start usługi nie została pominięta.

Domyślnie właścicielem audio jest `player`. System publikuje wówczas na kanale
wizualnym bez drugiego dźwięku, a aplikacja osobno odtwarza alarm. Pole
`notificationAudioOwner=player` opisuje wybraną trasę; samo nie potwierdza zgody
na odtworzenie ani uruchomienia playera.

Nietypowe, ręcznie zmienione ustawienia rozstrzygane są następująco:

| Ustawienia użytkownika | Zachowanie |
| --- | --- |
| Brak własnego dźwięku kanału wizualnego, zgodne wibracje | Własny player; ręczna wibracja tylko gdy jest dozwolona i kanał wizualny sam nie wibruje. |
| Użytkownik przypisał dźwięk kanałowi wizualnemu, stara zgoda na dźwięk włączona | Audio przejmuje kanał (`channel`); player nie startuje, nie ma podwójnego dźwięku. Mogą wrócić ograniczenia wyciszenia właściwe dla powiadomień producenta. |
| Własny dźwięk wizualnego kanału, stara zgoda na dźwięk wyłączona | Trasa `blocked`: publikacja na starym kanale respektującym wyłączony dźwięk. |
| Stare wibracje wyłączone, wizualne ręcznie włączone | Publikacja na starym kanale, bez playera; nie przywraca wyłączonych wibracji i nie dubluje dźwięku. Właściciel `channel` przy dozwolonym starym dźwięku, inaczej `blocked`. |
| Dowolny kanał alarmowy wyłączony | Brak publikacji i własnego sygnału. |
| Ważność poniżej `DEFAULT=3` | Brak własnego dźwięku i ręcznej wibracji; ustawienia systemowego powiadomienia nadal należą do użytkownika. |

Ostatni przypadek sprzecznej zgody na wibracje dodano podczas przeglądu przed
scaleniem. Test logiki obejmuje tę regresję; odsłuchy udostępnionego APK build 6
dotyczą wcześniejszej kompilacji. Domyślna trasa nie zmieniła się wskutek tej
poprawki. Szczegóły rozróżnia [historia testów](testy-urzadzen.md).

## Baner, pasek i blokada ekranu

Powiadomienia alarmowe mają kategorię `CATEGORY_ALARM`, prywatną widoczność
`VISIBILITY_PRIVATE`, rozwijaną treść i otwierają aplikację po dotknięciu.
Kolejny sygnał może alarmować ponownie (`setOnlyAlertOnce(false)`). Alarm
szkolny i jego odwołanie aktualizują powiadomienie o tym samym tagu alarmu.
Aktywny alarm ma systemowy czas usunięcia odpowiadający pozostałej ważności;
powiadomienie odwołania nie ma takiego automatycznego limitu. Próbę lokalną
i indywidualną próbę Pushy wyróżnia tytuł `TEST — AlarmSystem`.

W buildach 3–5 drugi dźwięk kanału tłumiło grupowanie z
`GROUP_ALERT_SUMMARY`. Tłumienie alertu elementu grupy ograniczało również
wyskakujący baner: był dźwięk playera i wpis w pasku, ale bez okienka.
Build 6 publikuje domyślnie na cichym kanale wizualnym o wysokiej ważności,
**bez tego grupowania**. Nie używa cichego pliku dźwiękowego ani prywatnego API.
[API zachowania alertów grupy](https://developer.android.com/reference/android/app/Notification.Builder#setGroupAlertBehavior(int)).

Wyjątek jest zamierzony: jeżeli po migracji użytkownik obniży stary kanał
poniżej `HIGH=4`, pozostawiając wizualny na `HIGH`, kod nadal tłumi wyskakiwanie
na wizualnej trasie. Nowy kanał nie ma przywracać natarczywości, którą użytkownik
wcześniej zmniejszył. Gdy właścicielem jest kanał, wybierana jest w tej sytuacji
stara kategoria.

Wysoka ważność pozwala systemowi rozważyć baner, lecz nie gwarantuje jego
pokazania. Wpływają na to pływające powiadomienia producenta, aktywny ekran,
ustawienia blokady i tłumienie efektów wizualnych w „Nie przeszkadzać”.
Na zablokowanym ekranie należy oceniać powiadomienie na blokadzie oddzielnie
od banera nad otwartą aplikacją. Kod nie uruchamia ekranu pełnoekranowego
i nie żąda `USE_FULL_SCREEN_INTENT`.

## Cykl życia własnego odtwarzacza

`AlarmPlaybackService` jest natywną, niewyeksportowaną usługą Androida typu
`mediaPlayback`. Nie potrzebuje aktywnego Fluttera. `AlarmPlaybackRequests`
pilnuje zleceń, a `AlarmPlaybackSession` czasu, odtwarzacza i zakończenia.

1. Powstaje klucz próby i jej termin końcowy. Dla zdarzeń zdalnych wymagana
   jest także utrzymana zgoda na odbiór; próba lokalna działa bez rejestracji Pushy.
2. Odczyt ustawień sprawdza możliwość odtwarzania. Niedostępne krytyczne
   odczyty nie są interpretowane jako przyznana zgoda.
3. Wywołanie `startForegroundService()` może zostać odrzucone przez Androida.
   Przyjęcie oznacza tylko `accepted`, nie rozpoczęcie dźwięku.
4. Usługa najpierw wywołuje `startForeground()` z cichym powiadomieniem
   „Odtwarzanie alarmu”. Następnie tworzy `MediaPlayer` i uruchamia
   `prepareAsync()`.
5. Po przygotowaniu ponownie sprawdza zgody, ważność, anulowanie i stan odbioru.
   Żąda `AUDIOFOCUS_GAIN_TRANSIENT` z atrybutami alarmu, bez oczekiwania
   na opóźniony fokus. Startuje tylko po przyznaniu fokusu.
6. Po zakończeniu lub przerwaniu zwalnia player, fokus i blokadę uśpienia,
   usuwa timer, kończy usługę oraz jej techniczne powiadomienie.

Limit całego zlecenia wynosi **6000 ms od jego zgłoszenia**, łącznie
z kolejką i przygotowaniem. Nie jest to sześć dodatkowych sekund od momentu
pojawienia się dźwięku. Dla START i indywidualnej próby Pushy obowiązuje też
pozostały czas ważności zdarzenia; krótszy limit wygrywa. Player nie zapętla
pliku. Krótka `PARTIAL_WAKE_LOCK` ma zabezpieczający limit **8000 ms**
i jest zwalniana także przy normalnym zakończeniu.

Przy utracie fokusu, przejściowym odebraniu fokusu lub żądaniu ściszenia
(`CAN_DUCK`) player kończy próbę. Nie walczy z innymi źródłami audio.
Zakończenie powodują również Stop, pasujące odwołanie, zastąpienie nową próbą,
wyłączenie odbioru dla sygnału zdalnego, błąd, timeout lub zniszczenie usługi.
`START_NOT_STICKY` zapobiega automatycznemu ponowieniu odtwarzania po zabiciu
procesu. Po odtworzeniu procesu zapisane `accepted/preparing/playing` zmienia
się na `stopped` z powodem `process_restarted`.

Synchroniczne odrzucenie startu usługi lub brak gotowości playera pozostawia
trasę systemowego powiadomienia na starym kanale. Ograniczenia OEM mogą wtedy
ponownie wyciszyć dźwięk. Późniejszy błąd fokusu, przygotowania albo odtwarzania
jest zapisany w diagnostyce; nie uruchamia automatycznie kolejnego dźwięku,
który mógłby odezwać się z opóźnieniem lub nałożyć na poprzedni.

Jeżeli publikacja powiadomienia zawiedzie już po zleceniu playera, jego zlecenie
jest przerywane. Nie zostaje sam dźwięk bez towarzyszącego powiadomienia.
Ten przypadek różni się od prawdziwego odwołania: ponowna próba publikacji może
skorzystać z drogi zastępczej, natomiast odwołanego alarmu nie wolno wznowić.

## Warunki odtworzenia i „Nie przeszkadzać”

Własne audio wymaga czytelnego, obsługiwanego stanu Androida i jednocześnie:

- zgody systemowej na powiadomienia aplikacji, w tym `POST_NOTIFICATIONS`
  na Androidzie 13/API 33+;
- istniejących i włączonych obu kanałów alarmowych, o efektywnej ważności
  co najmniej `DEFAULT=3`;
- włączonego dźwięku w źródłowym kanale „Alarmy szkolne”;
- dodatniej, niewyciszonej głośności alarmów i poprawnego odczytu jej maksimum;
- `dndAllowance=allowed` z bieżącej polityki „Nie przeszkadzać”.

Zwykły profil dzwonka `ringerMode=0/1` nie blokuje tej trasy. Jednocześnie
`canRunTest=true` wymaga tylko możliwości publikacji powiadomienia: wolno
uruchomić próbę również po to, aby zobaczyć, że przy danych ustawieniach dźwięk
jest zablokowany. `currentSettingsAllowAlarm=true` to pozytywna ocena odczytanych
warunków audio, a nie wynik odsłuchu ani test całego połączenia.

Trzy niezależne fakty bywają mylone:

| Fakt | Znaczenie |
| --- | --- |
| `policyAccessGranted` | Aplikacja ma specjalny dostęp do polityki „Nie przeszkadzać”. Samo przyznanie nie czyni jej powiadomień wyjątkami. |
| `channelBypassesDnd` | Wyjątek zapisany w kanale wizualnym; `legacyChannelBypassesDnd` opisuje stary kanał, również gdy jest on wybierany jako ścieżka zastępcza. To nie jest ogólny wyjątek od wyciszenia dzwoneczkiem. |
| `dndAllowance` | Bieżąca ocena dopuszczenia **alarmowego audio** przez aktywną politykę, niezależna od samego flagowania kanału. |

Dla `interruptionFilter=1` „Nie przeszkadzać” jest wyłączone; dla `4`
dopuszczone są alarmy; `3` oznacza całkowite wyciszenie. Przy `2` kod sprawdza
kategorię alarmów w aktywnej polityce: na API 30+ używa
`getConsolidatedNotificationPolicy()`, na API 28–29 `getNotificationPolicy()`.
Na API 26–27 lub przy niedostępnym odczycie priorytetowych alarmów wynik
pozostaje `unknown`. Nie jest zamieniany na „działa” ani „użytkownik zabronił”.

Własny player nie traktuje flagi obejścia kanału jako zgody na złamanie
systemowego zakazu alarmów. Z kolei `channelBypassesDnd=false` nie oznacza
automatycznie ciszy: realme 12 Pro+ i Samsung zagrały w badanych konfiguracjach
własnym playerem, bez wyjątku kanału. Dźwięk i wizualne wyjątki ocenia się
osobno. Dostęp do polityki pozostaje opcjonalny; aplikacja nie przełącza DND.

## Wibracje

Domyślna wizualna kategoria nie wibruje. Aplikacja wysyła do wibratora cały
skończony przebieg: trzy impulsy po **1400 ms**, rozdzielone pauzami po
**250 ms**, razem około **4,7 s**. Nie jest to pętla zależna od późniejszego
wywołania Fluttera. API 33+ otrzymuje `VibrationAttributes.USAGE_ALARM`,
starszy obsługiwany Android atrybuty audio alarmu. Gdy sprzęt pozwala sterować
amplitudą, impulsy mają maksymalną amplitudę.

Ręczny efekt wymaga włączonych powiadomień i kanałów, efektywnej ważności
co najmniej `3`, zgody na wibracje w starym kanale, dostępnego wibratora oraz
dopuszczenia alarmów w „Nie przeszkadzać”. Nie jest uruchamiany drugi raz,
gdy za wibracje odpowiada kanał. Ścieżka zastępcza pozostawia wibracje systemowi.
Klucz właściciela zapobiega zatrzymaniu nowszej wibracji zdalnej przez zamknięcie
starej próby lokalnej albo odwołanie innego alarmu.

## Próby, alarm i odwołanie

| Operacja | Droga i zakres |
| --- | --- |
| **Sprawdź alarm → Uruchom próbę alarmu** | Lokalny `showTest()`, źródło `local_test`; powiadomienie, player i wibracja bez serwera i bez opt-in Pushy. Nie dowodzi odbioru ze szkoły. |
| **Sprawdź odbiór ze szkoły** / próba na własny telefon | API → Pushy → odbiornik, źródło `push_test`; dotyczy tylko bieżącej instalacji. |
| **Wyślij alarm testowy** nauczyciela | Zdarzenie START dla szkoły, źródło `school_alarm`; przechodzi przez weryfikację sesji i uprawnień, backend, Pushy oraz natywny stan telefonu. |
| **Świeże odwołanie** | Zatrzymuje pasujący START i uruchamia krótki sygnał `school_alarm_cancel` z osobnym kluczem i własnym limitem; także gdy pierwotny START już wygasł. |
| **Historyczne odwołanie lub wygaśnięcie** | Porządkuje stan i usuwa pasujące sygnały/powiadomienie, bez odgrywania starego zdarzenia. |
| **Weryfikacja przypisania Pushy, zmiana danych/roli** | Ciche komunikaty techniczne, poza ścieżką alarmu i jej awaryjnym dźwiękiem. |

Historyczne odwołanie z synchronizacji (`source=SYNC`) oznacza konkretnie:
brak wcześniejszego lokalnego stanu `ACTIVE` tego alarmu, brak czasu odwołania
lub odwołanie starsze niż `PUSH_TEST_MAX_TTL_SECONDS` — domyślnie 300 sekund.
Świeże odwołanie odebrane przez SYNC dla znanego lokalnie aktywnego alarmu
może więc sygnalizować tak jak Pushy. Zduplikowane lub starsze rewizje nie
powtarzają sygnału; nowsze odwołanie nie może zostać cofnięte opóźnionym START.

Jeśli inny alarm szkolny jest już przyjęty lub gra, odwołanie starego alarmu
nie przerywa go nową melodią. Informacja odwołania może zostać opublikowana,
a jej audio otrzyma powód `another_alarm_active`. Przerywane są tylko zasoby
pasującego alarmu. Przeterminowane zlecenie oczekujące w kolejce nie zastępuje
prawidłowego bieżącego odtwarzania.

W pamięci procesu istnieje ograniczona historia **128 zleceń** playera,
identyfikowanych kluczem i rosnącym tokenem próby. Niezależnie istnieją trwałe
zabezpieczenia duplikatów i rewizji odbiornika. Stare akcje Stop, opóźnione
callbacki i CANCEL dla poprzedniej próby nie mogą sterować nowszym playerem.
Akcja Stop powiadomienia ma również znacznik właściciela bieżącego procesu.

Zatrzymanie lokalnej próby, opuszczenie jej widoku oraz otwarcie/usunięcie jej
powiadomienia kończą tylko lokalny sygnał. Historyczna nazwa metody mostka
`stopTestVibration` obejmuje teraz **lokalny dźwięk i wibrację**. Samo przejście
aplikacji w tło nie jest zdarzeniem opuszczenia trasy i nie stanowi mechanizmu
zatrzymywania zdalnego alarmu. Wyłączenie odbioru blokuje również oczekujące
zdalne zlecenia i kończy zdalne sygnały; lokalna próba nie wymaga tego opt-in.

Oddzielny eksperyment **„Sprawdź sam dźwięk”** z builda 2 został usunięty
przy ujednoliceniu w buildzie 4. Nie jest elementem obecnej diagnostyki.

## Stałe powiadomienie odbiornika

`PushConnectionService` działa po świadomym włączeniu odbioru. Jest własną
usługą `specialUse`, z opisem zastosowania w manifeście. Wyłącza własny FGS
SDK Pushy, wywołuje `Pushy.listen()` i pozostawia połączenie MQTT mechanizmom
SDK. FCM jest jawnie wyłączone. Usługa zwraca `START_STICKY` przy poprawnej
pracy; nie jest to obietnica, że system lub producent nigdy jej nie zatrzyma.

Powiadomienie **„Odbieranie powiadomień”** informuje o utrzymywanej usłudze,
nie o odebranym alarmie. Jest ciche, bez wibracji, z `ongoing=true`,
`onlyAlertOnce=true`, ukrytym czasem i prywatną widocznością na blokadzie.
Pozostaje podczas odbioru, również gdy żaden alarm nie jest aktywny.
`foregroundServiceEnabled` w sekcji `push` mierzy działanie tej usługi,
a nie łączność MQTT ani aktywność odtwarzacza.

Jeżeli użytkownik chce schować tylko tę stałą informację:

1. Przytrzymuje to powiadomienie i otwiera ustawienia jego kategorii.
2. Wyłącza wyłącznie **„Odbieranie powiadomień”** (`push_connection_v1`).
3. Pozostawia włączone powiadomienia aplikacji i obie kategorie alarmowe.

To użytkownik ukrywa kategorię. Kod nadal prowadzi usługę i nie zamienia
`stopForeground()` w sposób na ukrycie jej działania. Pushy opisuje takie
ukrycie kanału w punkcie 6 swojej [instrukcji FGS](https://support.pushy.me/hc/en-us/articles/8961466967437-How-can-I-enable-foreground-service-functionality-on-Android).
W aplikacji nie dodano jeszcze osobnego skrótu do tego kanału. Dokładny układ
ekranu i możliwość ukrywania zależą od wersji systemu i producenta.

Na Androidzie 13+ wpis w systemowej liście **Aktywne aplikacje** może pozostać
mimo ukrycia kategorii. Wybranie tam Stop zatrzymuje aplikację i audio;
nie jest ukryciem informacji. [Zatrzymywanie FGS przez użytkownika](https://developer.android.com/develop/background-work/services/fgs/handle-user-stopping).
Nie obniżamy domyślnej ważności FGS do `MIN` wyłącznie dla zniknięcia ikony:
Android wymaga co najmniej niskiego priorytetu i może pokazać własną informację
o pracy w tle. [Uruchamianie FGS](https://developer.android.com/develop/background-work/services/fgs/launch).

## Nawigacja do ustawień i różnice producentów

Kod wybiera publiczne akcje `Settings`, a przy braku dostępnego ekranu lub
odmowie dostępu próbuje kolejnego. Nie korzysta z listy prywatnych komponentów
realme, Xiaomi ani Samsunga. Otwarty ekran nie oznacza, że dana nakładka pokaże
na nim poszukiwany przełącznik: fallback reaguje na błąd otwarcia, nie potrafi
odczytać zawartości ekranu producenta.

| Cel | Pierwsza akcja | Kolejne dostępne ekrany |
| --- | --- | --- |
| Dźwięk i wibracje alarmów | `ACTION_CHANNEL_NOTIFICATION_SETTINGS` + `school_alarms_v2` | Powiadomienia aplikacji → informacje o aplikacji → ustawienia główne. |
| Wyświetlanie alarmów | `ACTION_CHANNEL_NOTIFICATION_SETTINGS` + `school_alarm_visual_v1` | Powiadomienia aplikacji → informacje o aplikacji → ustawienia główne. |
| Powiadomienia aplikacji | `ACTION_APP_NOTIFICATION_SETTINGS` | Informacje o aplikacji → ustawienia główne. |
| Wyjątki „Nie przeszkadzać” | `ACTION_ZEN_MODE_PRIORITY_SETTINGS` | Kanał wizualny → ustawienia dźwięku → ustawienia główne. |
| Opcjonalny specjalny dostęp do polityki | `ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS` | Ustawienia dźwięku → ustawienia główne. |
| Głośność alarmów | `ACTION_SOUND_SETTINGS` | Ustawienia główne. |
| Zgoda na pracę poza optymalizacją baterii | `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` dla pakietu | Lista wyjątków baterii → informacje o aplikacji → ustawienia główne. |

Po powrocie na ekran aplikacja odczytuje stan ponownie. Po zamknięciu pytania
o `POST_NOTIFICATIONS` wykonuje odczyt również bez oczekiwania na zdarzenie
`resumed`. Gdy Android nie chce już ponownie pokazać pytania, aplikacja
kieruje do ustawień zamiast zapętlać prośbę o tę samą zgodę.

| Rodzina telefonu | Co ustalono | Granica potwierdzenia |
| --- | --- | --- |
| Starszy realme / realme 9 | W ustawieniach aplikacji istotne są osobne „Dzwonek” i „Wibracja”; na badanej konfiguracji był przełącznik wyjątku kanału. Ich wyłączenie wyjaśniło pierwotną ciszę. | Nie przenosić nazw i układu na wszystkie realme. |
| realme 12 Pro+, realme UI 7 | Wyjątki aplikacji są w globalnym „Nie przeszkadzać”. Dodanie wyjątku nie naprawiło zwykłego wyciszenia starej ścieżki; nowy silnik przeszedł serię builda 6. | Wynik dotyczy konkretnego modelu i konfiguracji. |
| Samsung S23 | Stara ścieżka milkła po wyciszeniu dzwoneczkiem; build 6 zagrał również przy wyciszeniu i „Nie przeszkadzać”. | Brak dźwięku przy wyłączonym DND nie uzasadnia szukania kolejnego wyjątku DND. Układ kategorii zależy od One UI. |
| Pixel 9 Pro XL | Build 6 działał w zgłoszonych profilach i przy blokadzie. | Test API 37 dotyczy aplikacji targetującej API 36. |
| REDMI Note 15, HyperOS 3.0.302.0 | Przejrzano dźwięk, ustawienia dodatkowe, „Nie przeszkadzać”, powiadomienia aplikacji i kategorię alarmów. Nie potwierdzono wyjątku od zwykłego trybu cichego. | Nowego silnika builda 6 jeszcze nie sprawdzono na tym urządzeniu; nie dopisywać naprawy. |

Instrukcja producenta jest wskazówką do ręcznej konfiguracji konkretnego modelu,
nie specyfikacją publicznego API. Tabela prywatnych komponentów ze starego
raportu Deep Research nie została wdrożona: wymagałaby osobnej weryfikacji
każdej wersji, a sama nawigacja nie naprawia sposobu odtwarzania audio.
Nie należy też przenosić z tego raportu pomysłów wymuszania głośności ani
wyłączania globalnego „Nie przeszkadzać”.

W badaniu Xiaomi przed wdrożeniem playera sprawdzono również ogólny
[podręcznik HyperOS 3.0, strona PDF 27](https://gl123.alsgp0.mi-fds.com/gl123/Generic%20User%20Guide%20for%20HyperOS%203/Generic%20User%20Guide%20for%20HyperOS%203.0_update.pdf#page=27).
Opisywał oddzielnie wyciszenie połączeń/powiadomień i „Nie przeszkadzać”;
nie potwierdził poszukiwanego wyjątku aplikacji od trybu cichego w 3.0.302.0.
Ogólna instrukcja nie dowodzi braku takiej funkcji we wszystkich wydaniach.
[Oficjalna instrukcja Xiaomi wyboru dźwięku aplikacji](https://www.mi.com/global/support/faq/details/KA-492686/)
prowadzi do powiadomień aplikacji i ustawień dźwięku, a nie opisuje wyjątku
od zwykłego wyciszenia.

Rozdzielenie własnego alarmowego audio od kanału nie jest unikalnym pomysłem
AlarmSystem. [PagerDuty opisuje osobno ustawienia głośności i DND](https://docs.pagerduty.com/get-started/mobile-app-settings),
a przy własnym sygnale zaleca brak dźwięku kategorii, aby nie uzyskać dwóch
dźwięków. To potwierdza znany wzorzec architektury, nie działanie naszego APK
na konkretnym Redmi ani potrzebę przejęcia głośności telefonu.

Bez telefonu można sprawdzić oficjalne API, instrukcje i przetestować reakcję
aplikacji na brak aktywności ustawień. Dokładny ekran OEM i słyszalność wymagają
testera. Sam kabel USB nie zapewnia ADB bez debugowania. Dla telefonów bez
trybu programisty wystarczają instalacja aktualizacyjnego APK, krótkie próby,
zrzuty i eksport diagnostyki; nie deklaruje się zdalnego odczytu tych ustawień.

## Wersje Androida, uprawnienia i praca w tle

Obecna konfiguracja Gradle pobiera `minSdk/compileSdk/targetSdk` z Fluttera.
Przy użytym do builda 6 SDK są to odpowiednio **24 / 36 / 36**.
Natywne funkcje konfiguracji i odbioru alarmów wymagają **API 26+**;
możliwość instalacji Fluttera na niższym API nie oznacza obsługi tego mechanizmu.

- [Manifest wspólny](../mobile/android/app/src/main/AndroidManifest.xml)
  obejmuje `VIBRATE`, `WAKE_LOCK`, `POST_NOTIFICATIONS`,
  `ACCESS_NOTIFICATION_POLICY`, `FOREGROUND_SERVICE`
  i `FOREGROUND_SERVICE_MEDIA_PLAYBACK`. Uprawnienie `CAMERA` służy do skanowania QR.
- [Wariant connected](../mobile/android/app/src/connected/AndroidManifest.xml)
  dodaje odbiorniki Pushy oraz `INTERNET`, `ACCESS_NETWORK_STATE`,
  `RECEIVE_BOOT_COMPLETED`, `FOREGROUND_SERVICE_SPECIAL_USE`
  i `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`.
- [Wariant demoRelease](../mobile/android/app/src/demoRelease/AndroidManifest.xml)
  usuwa `INTERNET` również wtedy, gdy uprawnienie deklaruje biblioteka.

Android 14+ wymaga zadeklarowanego typu FGS i odpowiadającego mu uprawnienia.
Odbiornik i audio mają osobne deklaracje zgodne z faktycznymi zadaniami.
Dla targetu 35+ nie wolno uruchamiać `mediaPlayback` z `BOOT_COMPLETED`:
nasz boot receiver odtwarza tylko wcześniej włączony odbiornik, nie dźwięk.
[Typy FGS i mediaPlayback](https://developer.android.com/develop/background-work/services/fgs/service-types#media).

Android 12+ ogranicza start nowego FGS w tle. MQTT Pushy nie jest wiadomością
FCM o wysokim priorytecie i nie daje tego wyjątku. Działający odbiornik oraz
przyznany przez użytkownika wyjątek optymalizacji baterii pomagają spełnić
warunki pracy, ale kod nadal obsługuje odmowę uruchomienia audio.
[Ograniczenia i wyjątki startu FGS](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start).

Przy targetowaniu API 35+ uzyskanie audio focus wymaga widocznej aplikacji
lub FGS. Dlatego odtwarzacz promuje usługę przed przygotowaniem audio
i żądaniem fokusu. [Audio focus](https://developer.android.com/media/optimize/audio-focus).

Android 17 wymaga dla audio z tła widocznej aktywności lub FGS innego niż
`shortService`, niezależnie od targetu. Podniesienie targetu do API 37 dodaje
warunki uprawnień usługi do działania „podczas używania” (WIU).
Udany test urządzenia Pixel API 37 przy target36 nie potwierdza automatycznie
działania po podniesieniu targetu. Wymaga to osobnego przeglądu i prób.
Nie dodano exact alarms jako obejścia; bieżący kod nie używa `SCHEDULE_EXACT_ALARM`
ani `USE_EXACT_ALARM`. [Android 17: audio w tle](https://developer.android.com/about/versions/17/changes/bg-audio).

## Restart, sieć i odzyskiwanie stanu

`PushBootReceiver` reaguje na `BOOT_COMPLETED` i `MY_PACKAGE_REPLACED`.
Próbuje przywrócić odbiornik, tylko jeżeli poprzednio włączono odbiór i istnieją
dane rejestracji Pushy. Odmowa systemu nie kasuje zgody użytkownika i nie jest
raportowana jako działająca usługa; użytkownik może ponowić z otwartego widoku.
Nie ma obsługi przed pierwszym odblokowaniem przez `LOCKED_BOOT_COMPLETED`.

Wyjście na pulpit, usunięcie z ostatnich, Stop w aktywnych aplikacjach i
**Wymuś zatrzymanie** nie są równoważne. Usługi mają `stopWithTask=false`,
ale producent nadal może ograniczać proces. Po jawnym zatrzymaniu trzeba
ponownie otworzyć aplikację i sprawdzić odbiór. Relacja testera „apka wyłączona”
nie dowodzi próby po systemowym force-stop.

Telefon potrzebuje internetu do Pushy i do API. Stan `registered=true`
oznacza zapisane poświadczenia SDK, nie aktywne połączenie ani potwierdzone
przypisanie backendowe. `foregroundServiceEnabled=true` również nie dowodzi
aktualnej łączności. Zerwanie sieci może opóźnić odbiór, synchronizację lub
wysłanie potwierdzenia; każde z nich ma odrębny stan.

Po powrocie do aplikacji synchronizacja API może uzupełnić aktualny stan alarmu.
Ważne zdarzenie nadal podlega rewizjom i deduplikacji; nie powtarza się na każdym
odświeżeniu. Nieważny czasowo START nie uruchamia alarmu. Historyczne odwołanie
porządkuje stan bez dźwięku. Nie wolno utożsamiać synchronizacji po utracie sieci
z dowodem odebrania wiadomości Pushy.

Potwierdzenia `RECEIVED` i `POSTED` są kolejkowane natywnie do API; awaria
drogi zwrotnej nie może blokować miejscowego sygnału. `POSTED` potwierdza
przekazanie powiadomienia do Androida. Nie potwierdza banera ani odsłuchu.
Warstwy serwera, Pushy, walidacji, publikacji i audio trzeba diagnozować osobno.
Szczegóły ponowień i źródeł `PUSH/SYNC` są w [przepływach danych](przeplywy-danych.md).

## Diagnostyka — schemat 5

Przycisk **„Odśwież i skopiuj diagnostykę”** ponawia odczyt konfiguracji
i stanu odbiornika, następnie próbuje odczytać ostatni wynik natywnego playera.
Brak aktualnych ustawień blokuje kopiowanie, zamiast przedstawiać stary stan
jako aktualny. Niedostępny odczyt samego playera nie blokuje reszty raportu;
oznaczany jest przez `remoteAudio.statusAvailable=false`. Odczyt playera ma
limit dwóch sekund. Raport nie prowadzi stałego odpytywania ani sam nie wywołuje
alarmu.

| Część/pole | Znaczenie i granica interpretacji |
| --- | --- |
| `schemaVersion=5`, `capturedAt` | Format eksportu i czas jego utworzenia w UTC. |
| `device` | Producent, model, wersja Androida i API, wersja aplikacji oraz build; przy porównaniach istotne są wszystkie te dane. |
| `configuration.channelCreated/channelEnabled` | Zbiorczy stan bieżącej pary kanałów; `channelEnabled` wymaga obu włączonych. Nie jest już wyłącznie stanem historycznego `school_alarms_v2`. |
| `channelImportance` | Minimum ważności obu kanałów; `soundChannelImportance` i `visualChannelImportance` pokazują składowe. `0=NONE`, `1=MIN`, `2=LOW`, `3=DEFAULT`, `4=HIGH`. |
| `channelBypassesDnd` | Flaga kanału wizualnego; dla porównania jest `legacyChannelBypassesDnd`. |
| `visualChannel*` | Istnienie, włączenie, ważność, obecność dźwięku/wibracji i bypass nowej kategorii ekranu. Domyślne `SoundEnabled=false` i `VibrationEnabled=false` są prawidłowe. |
| `soundEnabled`, `vibrationEnabled` | Efektywne publiczne odczyty starej kategorii, również po wpływie przełączników dźwięku/wibracji producenta. |
| `soundUsage=4`, `soundContentType=4`, `soundFlags` | Atrybuty dźwięku starego kanału; `4/4` to ALARM/SONIFICATION. Nie są pomiarem aktualnego playera. |
| `soundVolumeControlStreamEstimate`, `soundStream*Estimate` | Szacunek mapowania atrybutów starego kanału na suwak i odczyty tego strumienia. Nie dowodzą rzeczywistego wyjścia ani słyszalności. |
| `alarmVolume/Max/Percent`, `alarmStreamMuted` | Głośność i wyciszenie strumienia alarmów w momencie odczytu. |
| `ringerMode` | `0` — wyciszenie, `1` — wibracje, `2` — zwykły dźwięk. Nie oznacza stanu „Nie przeszkadzać”. |
| `interruptionFilter`, `dndAllowance`, `dndReason` | Aktywny filtr i odrębna ocena alarmów `allowed/blocked/unknown` wraz z powodem. |
| `readErrors` | Nazwy grup odczytów, które się nie powiodły; nie surowe wyjątki. Nieznany stan nie jest potwierdzoną odmową. |
| `canRunTest`, `currentSettingsAllowAlarm` | Możliwość próby powiadomienia oraz ocena warunków własnego audio; żadne nie dowodzi odsłuchu. |
| `localTest.lastRequestedAt/status` | Czas ostatniej próby z aktualnego widoku i `notification_posted/not_run`. Stan widoku może zostać wyzerowany po wyjściu; nie jest trwałą historią prób. |
| `remoteAudio` | Ostatnia próba wspólnego silnika, mimo historycznej nazwy także lokalna. `source` rozróżnia cztery ścieżki; to jeden wynik, nie historia wszystkich alarmów. |
| `push.enabled/registered` | Opt-in odbioru i zapisane poświadczenia SDK; nie potwierdzenie przydziału szkoły, aktywnej trasy i bieżącej sieci. |
| `push.foregroundServiceEnabled` | Bieżący stan usługi odbiornika. |
| `push.batteryOptimizationIgnored` | Publiczny wyjątek optymalizacji baterii; nie wszystkie dodatkowe zgody producenta. |
| `push.lastReceivedAt` | Ostatni zapis czasu przyjętego zdarzenia toru alarmowego/testowego. Dla szkolnego stanu zapis może pochodzić również z SYNC, więc nie jest licznikiem każdej ramki MQTT. |
| `push.lastNotificationPostedAt` | Ostatnia skuteczna publikacja z toru zdalnego, niezależna od ostatniego odebranego komunikatu i lokalnej próby. |
| `push.lastDeliveryResult` | Bieżący dozwolony kod publikacji; może być `null`, np. gdy ostatnia operacja tylko uaktualniła stan, a wewnętrzny `state_updated` nie jest eksportowany. Dawniejszy czas publikacji wtedy nie znika. |

Pola `remoteAudio` mają następującą semantykę:

- `attemptId` jest licznikiem zleceń procesu, a nie identyfikatorem alarmu
  backendu. `source` ma wartości `local_test`, `push_test`, `school_alarm`
  lub `school_alarm_cancel`.
- `requestedAt` to czas zgłoszenia; `startedAt` pojawia się po wywołaniu
  startu playera; `finishedAt` oznacza zakończenie lub odmowę. `null`
  nie jest automatycznie błędem, np. podczas trwającego odtwarzania.
- `accepted` — przyjęte zlecenie; `preparing` — obsługa przez sesję;
  `playing` — wywołany start; `completed` — zakończenie pliku;
  `stopped` — przerwanie; `blocked` — niespełnione warunki;
  `failed` — błąd; `not_run/unknown` — brak próby lub wiarygodnego odczytu.
- `focusResult` to `not_requested/granted/denied/unknown`.
  `foregroundServiceStarted=true` opisuje etap **tej próby**, a nie usługę
  aktualnie pracującą po kilku minutach.
- `stopReason` precyzuje m.in. odmowę zgód, zero głośności, blokadę alarmów,
  odrzucenie startu/promocji FGS, odmowę/utratę fokusu, timeout, anulowanie,
  zastąpienie, wyłączenie odbioru, restart procesu lub `another_alarm_active`.

`displayed` i `notification_posted` mówią o publikacji, a nie o wyświetlonym
banerze. `sound_blocked` jest oceną warunków lub problemu wibracji przy publikacji;
`displayed` nie gwarantuje, że asynchroniczne audio dostało fokus i zagrało.
**Nawet `completed` z przyznanym fokusem nie dowodzi, że człowiek usłyszał alarm.**
Mogą istnieć ograniczenia producenta, aktywna rozmowa, zewnętrzne wyjście audio
lub inne warunki, których ten raport nie mierzy.

Konfiguracja jest aktualna w chwili kopiowania, a `remoteAudio` może opisywać
próbę sprzed kilku minut. Nie jest to utrwalony komplet ustawień sprzed startu.
Dlatego należy kopiować raport przed zmianą profilu i następną próbą oraz
dołączyć osobno obserwacje testera: dźwięk, wibracje, baner/wpis i blokada ekranu.

Eksport korzysta z list dozwolonych pól. Nie zawiera tokenów, treści zdarzeń,
identyfikatorów alarmów, danych osób, URI dźwięku, fingerprintu konfiguracji ani
surowych wyjątków. Sekcja `audioTest` i jej `manualObservation` należały do
dawnego eksperymentu i nie występują w schemacie 5.
[Bezpieczeństwo eksportu i magazynów](bezpieczenstwo.md).

## Krótka procedura sprawdzenia telefonu

1. Pozostaw włączone powiadomienia aplikacji i obie kategorie alarmowe.
   Sprawdź dźwięk/wibracje aplikacji oraz głośność **alarmów**, nie tylko dzwonka.
2. Uruchom próbę lokalną, następnie próbę odbioru przez Pushy. Najpierw zwykły
   dźwięk, potem wyciszenie dzwoneczkiem, osobno „Nie przeszkadzać” z alarmami.
3. Z drugiego telefonu wyślij alarm i odwołanie, gdy odbiorca ma aplikację
   w tle i ekran już zablokowany. Nie wybieraj „Wymuś zatrzymanie”.
4. Dla każdej próby zapisz osobno słyszalność, wibracje i obecność powiadomienia;
   baner oceniaj przy odblokowanym ekranie. Skopiuj diagnostykę przed zmianą ustawień.

Brak banera przy działającym dźwięku prowadzi do kategorii wizualnej i ustawień
pływających powiadomień. Brak dźwięku przy poprawnym odbiorze prowadzi do
właściciela audio, zgód, głośności alarmów, polityki alarmów i wyniku playera.
Brak zdarzenia prowadzi do odbiornika, sieci, rejestracji, ważności i backendu.
Pełna macierz, próby odmowy zgód, dłuższy bezruch, restart, Wi-Fi/LTE
i dotychczasowe wyniki znajdują się w [testach urządzeń](testy-urzadzen.md).

## Mapa źródeł implementacji

| Odpowiedzialność | Źródła |
| --- | --- |
| Publikacja, kanały, odczyt ustawień, haptics | [AlarmNotificationService.java](../mobile/android/app/src/main/java/pl/schoolalarm/mobile/notifications/AlarmNotificationService.java), [AlarmChannelPolicy.java](../mobile/android/app/src/main/java/pl/schoolalarm/mobile/notifications/AlarmChannelPolicy.java), [AlarmSettingsState.java](../mobile/android/app/src/main/java/pl/schoolalarm/mobile/notifications/AlarmSettingsState.java), [AndroidPushTestVibration.java](../mobile/android/app/src/main/java/pl/schoolalarm/mobile/notifications/AndroidPushTestVibration.java) |
| Player, czas, deduplikacja i wybór trasy | [AlarmPlaybackService.java](../mobile/android/app/src/main/java/pl/schoolalarm/mobile/notifications/AlarmPlaybackService.java), [AlarmPlaybackSession.java](../mobile/android/app/src/main/java/pl/schoolalarm/mobile/notifications/AlarmPlaybackSession.java), [AlarmPlaybackRequests.java](../mobile/android/app/src/main/java/pl/schoolalarm/mobile/notifications/AlarmPlaybackRequests.java), [RemoteAlarmAudioRouting.java](../mobile/android/app/src/main/java/pl/schoolalarm/mobile/notifications/RemoteAlarmAudioRouting.java) |
| Odbiornik, opt-in, boot, stan i potwierdzenia | [PushConnectionService.java](../mobile/android/app/src/main/java/pl/schoolalarm/mobile/push/PushConnectionService.java), [PushRuntime.java](../mobile/android/app/src/main/java/pl/schoolalarm/mobile/push/PushRuntime.java), [PushMessageReceiver.java](../mobile/android/app/src/main/java/pl/schoolalarm/mobile/push/PushMessageReceiver.java), [PushBootReceiver.java](../mobile/android/app/src/main/java/pl/schoolalarm/mobile/push/PushBootReceiver.java), [SchoolAlarmRuntime.java](../mobile/android/app/src/main/java/pl/schoolalarm/mobile/push/SchoolAlarmRuntime.java), [NotificationReceiptJobService.java](../mobile/android/app/src/main/java/pl/schoolalarm/mobile/push/NotificationReceiptJobService.java) |
| Publiczne ustawienia i integracja Fluttera | [AlarmNotificationsBridge.java](../mobile/android/app/src/main/java/pl/schoolalarm/mobile/notifications/AlarmNotificationsBridge.java), [PushNotificationsBridge.java](../mobile/android/app/src/main/java/pl/schoolalarm/mobile/push/PushNotificationsBridge.java), [notification_setup_screen.dart](../mobile/lib/screens/notification_setup_screen.dart), [notification_setup_controller.dart](../mobile/lib/controller/notification_setup_controller.dart) |
| Diagnostyka i jej kontrakt | [notification_diagnostics.dart](../mobile/lib/service/notification_diagnostics.dart), [notification_settings.dart](../mobile/lib/model/notification_settings.dart), [remote_alarm_audio.dart](../mobile/lib/model/remote_alarm_audio.dart), [remote_alarm_audio_service.dart](../mobile/lib/service/remote_alarm_audio_service.dart) |
| Typy usług, uprawnienia i zależności Androida | [Manifest wspólny](../mobile/android/app/src/main/AndroidManifest.xml), [manifest connected](../mobile/android/app/src/connected/AndroidManifest.xml), [build.gradle.kts](../mobile/android/app/build.gradle.kts) |

Wymagania funkcjonalne i ograniczenia produktu są w [wymaganiach](wymagania.md),
a wersje narzędzi oraz sposób budowania w [stacku technologicznym](stack-technologiczny.md).
