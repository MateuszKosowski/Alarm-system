# Testy urządzeń i historia zmian

## Demo offline 0.2.0+7

27 grudnia 2026 r. [test wydania](../.github/workflows/demo.yml) na emulatorze
Androida 15 (API 35, x86_64) przeszedł cały scenariusz na świeżej instalacji
zoptymalizowanego APK. Zainstalowana kopia miała jednorazowy podpis testowy.

| Próba | Zaobserwowany wynik |
| --- | --- |
| Start bez uprawnienia `INTERNET` | Ekran wyboru roli otworzył się bez konfiguracji serwera. |
| Nauczyciel uruchamia symulację i przełącza widok na ucznia | Uczeń widzi aktywny alarm z danymi zgłaszającego. |
| Powrót do widoku nauczyciela i odwołanie | Ekran pokazuje zakończenie próby. |
| Wymuszone zatrzymanie i ponowne otwarcie | Aplikacja przywraca rolę nauczyciela. Symulowany alarm znika. |

Przy pierwszych próbach na emulatorze API 37 odczyt danych szkoły blokował
start wersji release mimo przechodzących testów widgetów. Po zmianie
`shared_preferences_android` na 2.4.28 powyższy scenariusz przeszedł na API 35.
Test API 37 pozostaje do powtórzenia. Test automatyczny nie weryfikuje głośności
na fizycznym telefonie ani dostarczania przez Pushy.

## Wersja z serwerem

Poniższy rejestr obejmuje próby przeprowadzone do **25 października 2026 r.**
z ówczesnym serwerem. Mechanizm sygnalizacji opisuje
[dokumentacja Androida](powiadomienia-android.md).

Wynik „działa” pochodzi z relacji użytkownika lub testera. Odczyt ustawień,
`notification_posted`, `displayed`, przyznany audio focus i `completed` odtwarzacza
nie dowodzą samodzielnie, że człowiek usłyszał sygnał. Eksport pokazuje ustawienia
w chwili kopiowania; nie zawsze są to ustawienia z chwili poprzedniej próby.
Godziny z końcówką `Z` i godziny w tabelach diagnostycznych są w UTC.

## 1. Wyniki na telefonach

Dotyczy rozesłanego **0.1.0+6**, schematu diagnostyki **5**.

| Telefon | System / nakładka | Potwierdzony zakres builda 6 | Co pozostaje nieustalone |
| --- | --- | --- | --- |
| realme 9 / RMX3521 | Android 14 / API 34 | Lokalna próba po naprawie banera oceniona jako poprawna. Wcześniejszy eksperyment builda 2 przeszedł trzy konfiguracje audio. | Brak nowej pełnej macierzy lokalna próba / Pushy / odwołanie we wszystkich trybach na buildzie 6. |
| realme 12 Pro+ 5G / RMX3840 | Android 16 / API 36, realme UI 7.0 | Użytkownik sprawdził zwykły dźwięk, wibracje, pełne wyciszenie, „Nie przeszkadzać” i blokadę ekranu; wszystkie warunki ocenił pozytywnie. Diagnostyka potwierdza zakończony alarm szkolny z własnego odtwarzacza. | Nie ma osobnego rozpisania lokalnej próby, odwołania i każdego elementu sygnalizacji dla każdego trybu. |
| Google Pixel 9 Pro XL | Android 17 / API 37 | Zwykły dźwięk i wyciszenie: dźwięk, wibracje i baner. Osobno zgłoszono działanie przy „Nie przeszkadzać” i blokadzie ekranu. Głośność reaguje na suwak alarmów. | Odebrano odwołanie, ale nie oceniono osobno jego dźwięku. Brak odrębnego pomiaru każdego elementu przy aktywnym „Nie przeszkadzać”. |
| Samsung Galaxy S23 / SM-S911B | Android 16 / API 36, numer One UI niepodany | Zwykły dźwięk, wibracje, wyciszenie, „Nie przeszkadzać”, zablokowany telefon bez otwartego widoku aplikacji. Przy wyciszeniu wprost potwierdzono dźwięk, wibracje i baner; przy blokadzie dźwięk i wibracje. Odwołanie w zwykłym trybie również działało. | Brak pełnego eksportu z każdej próby i numeru One UI. Nie badano systemowego „Wymuś zatrzymanie”. |
| Xiaomi REDMI Note 15 / 2510DRA23E | Android 16 / API 36, HyperOS 3.0.302.0 | **Brak wyniku builda 6.** Starsza lokalna próba oparta na dźwięku kanału była cicha przy wyciszeniu. | Dźwięk po wyciszeniu, baner i odbiór w tle po zmianie odtwarzacza. |

Pięć warunków podanych przez testera nie oznacza wszystkich możliwych kombinacji
trybu, blokady, sieci i rodzaju zdarzenia. Pozytywny wynik S23 rozwiązuje wcześniejszy
problem w przetestowanej konfiguracji; nie jest deklaracją zgodności ze wszystkimi
Samsungami. Analogicznie traktujemy pozostałe modele.

## 2. Wersje i identyfikacja badanego APK

| Build / diagnostyka | Zmiana istotna dla interpretacji prób |
| --- | --- |
| 1 / schema 1 | Dźwięk i wibracje pochodzą z kanału powiadomień z atrybutami alarmu. Diagnostyka rozdziela zgody, kanał, głośność i tryb „Nie przeszkadzać”. |
| 2 / schema 2 | Dodano porównawczy przycisk „Sprawdź sam dźwięk”: własny `MediaPlayer` tylko na widocznym ekranie. Główna próba i Pushy nadal używają poprzedniego mechanizmu. |
| 3 / schema 3 | Własny odtwarzacz w krótkiej usłudze `mediaPlayback` obsługuje zdalny alarm szkolny i test Pushy własnego telefonu. Lokalna próba nadal jest porównaniem starego kanału; odwołanie jest celowo ciche. |
| 4 / schema 4 | Jeden silnik dla lokalnej próby, Pushy, alarmu szkolnego i odwołania. Usunięto osobny eksperymentalny przycisk. Odwołanie dostaje własny krótki sygnał. |
| 5 / schema 4 | Zachowano audio builda 4. Naprawiono gubienie ręcznego odświeżenia oczekującego za nieudanym żądaniem automatycznym. |
| 6 / schema 5 | Oddzielny cichy kanał wizualny o wysokiej ważności przywraca możliwość banera przy własnym odtwarzaniu. Diagnostyka rozdziela kanały i wskazuje właściciela audio. |

Rozesłany plik builda 6:

```text
mobile/build/app/outputs/flutter-apk/AlarmSystem-test-2026-10-25-build6.apk
SHA-256: BD2398A1F092395073EDB31AA7BA0763DD88DA06ABBF4D7003E62B119BB7AEA3
```

Była to wersja debug z `targetSdk=36` i `minSdk=24`, instalowana także
na telefonie z API 37. Repozytorium nie zawiera tego pliku.

Po rozesłaniu APK dodano warunek respektowania wyłączonych wibracji starego
kanału, gdy użytkownik włączy wibracje nowego kanału wizualnego. Tę zmianę
sprawdzono testem jednostkowym. Wyniki z telefonów dotyczą wcześniejszego
pliku o podanej sumie SHA-256.

## 3. Pierwsze obserwacje

Prace zaczęły się od problemów z dźwiękiem, mimo działających dostaw Pushy,
powiadomień i wibracji w tle. Początkowe informacje były niepełne:
na starszym realme widoczny był wyjątek „Nie przeszkadzać” w kanale, na realme UI 7
wyjątki były w globalnym ekranie aplikacji; Pixel działał, a na Samsungu zgłoszono
brak dźwięku nawet w zwykłym trybie.

Późniejsze próby i eksporty doprecyzowały te informacje. W szczególności w aktualnej
wówczas wersji Samsung miał dźwięk po włączeniu zwykłego profilu telefonu. Nie wolno
przenosić pierwszej obserwacji o braku dźwięku w zwykłym trybie na wszystkie następne
wersje i próby.

Wstępny raport Google Deep Research posłużył do sformułowania hipotez.
Próby koncentrowały się na publicznych ustawieniach Androida i respektowaniu
głośności wybranej przez użytkownika.

### 3.1. realme 9: brak dźwięku i wibracji — 22 października, build 1

Urządzenie: RMX3521, Android 14 / API 34, aplikacja 0.1.0+1.

| Eksport UTC | Profil telefonu / „Nie przeszkadzać” | Wyjątek kanału | Odczyt dźwięku / wibracji | Relacja |
| --- | --- | --- | --- | --- |
| 13:25:48.561 | Silent (`ringerMode=0`), filtr 2, alarmy dozwolone | false | false / false | Powiadomienie bez dźwięku i wibracji. |
| 13:27:11.502 | Silent, filtr 2, alarmy dozwolone | true | false / false | Nadal bez dźwięku i wibracji. |
| 13:31:29.858 | Normal (`ringerMode=2`), filtr 1, tryb wyłączony | true | false / false | Nadal bez dźwięku i wibracji. |

Wszystkie trzy eksporty: powiadomienia dozwolone, ważność kanału 4, głośność alarmów
16/16 i strumień niewyciszony, brak błędów odczytu. Specjalny dostęp do polityki
„Nie przeszkadzać” nie był przyznany. `localTest.status=notification_posted`
potwierdzał wysłanie lokalnego powiadomienia, nie jego sygnał.

Na ekranie ustawień aplikacji znaleziono wyłączone nadrzędne opcje **„Dzwonek”
i „Wibracja”**. Po ich włączeniu użytkownik potwierdził dźwięk i wibracje.
Następnie potwierdził je także po wyciszeniu telefonu i włączeniu „Nie przeszkadzać”.
Odczyt publicznego API na tym telefonie uwzględniał nadrzędne blokady producenta;
surowa konfiguracja przechowywana przez system nie była powodem, aby je ignorować.

Wniosek z tej serii: sam wyjątek kanału nie naprawia wyłączonego dźwięku aplikacji.
Dostęp do ustawień polityki i faktyczny wyjątek kanału to osobne stany.

### 3.2. realme 12 Pro+: pierwsza ogólna relacja — build 1

Na realme 12 Pro+ 5G, Android 16, realme UI 7.0, zainstalowano APK ręcznie,
bez trybu programisty. Użytkownik zgłosił, że wszystko było w porządku.
Nie zapisano wtedy osobnych wyników każdego profilu ani eksportu warunków.
Późniejszy szczegółowy eksperyment builda 2 wykazał różnicę między kanałem
powiadomień i odtwarzaczem. Sama wcześniejsza ogólna relacja nie pozwala uznać
tej różnicy za dowiedzioną regresję konkretnej zmiany kodu.

### 3.3. Pixel: sygnał przy wyciszeniu — 22 października, build 1

Pixel 9 Pro XL, Android 17 / API 37. Tester potwierdził działanie przy wyciszeniu,
osobno także przy „Nie przeszkadzać”. Po zmniejszeniu głośności alarmów sygnał był
cichy; po przywróceniu maksimum wróciła jego głośność.

Eksport `2026-10-22T14:27:39.749724Z`: Silent (`ringerMode=0`),
„Nie przeszkadzać” **wyłączone** (`interruptionFilter=1`), kanał o ważności 3,
wyjątek kanału włączony, dostęp do polityki nieprzyznany, dźwięk i wibracje włączone,
atrybuty `USAGE_ALARM=4` / `CONTENT_TYPE_SONIFICATION=4`, alarmy 7/7,
strumień niewyciszony, brak błędów odczytu. Pushy: odbiór 14:27:15.692,
publikacja 14:27:16.747, wynik `displayed`. `localTest=not_run`.
Udany test aktywnego „Nie przeszkadzać” pochodzi z odrębnej relacji, nie tego JSON.

### 3.4. Xiaomi: kanał jest włączony, lecz wyciszenie tłumi dźwięk — 22 października

REDMI Note 15 / 2510DRA23E, Android 16 / API 36, HyperOS **3.0.302.0**, build 1.
Użytkownik doprecyzował, że **obie porównywane próby były lokalne**:
w zwykłym trybie dźwięk działał, po wyciszeniu były tylko powiadomienie i wibracje.

Eksport `2026-10-22T16:14:09.808913Z`: `ringerMode=1` (Vibrate),
`interruptionFilter=1` (tryb „Nie przeszkadzać” wyłączony), ważność 4,
dźwięk i wibracje włączone, atrybuty 4/4, alarmy 15/15 i strumień niewyciszony.
Wyjątek kanału false, dostęp do polityki false, `readErrors=[]`,
`currentSettingsAllowAlarm=true`. Dostęp przyznano później, zgodnie ze zrzutem.
Eksport nie dokumentował publikacji konkretnej lokalnej próby; nie podważa to
relacji testera. Odczyt gotowości nie potwierdził słyszalności.

Sprawdzono ręcznie następujące ekrany:

| Ekran | Zaobserwowany stan / ustalenie |
| --- | --- |
| Dźwięk i wibracje | Głośność alarmów na maksimum, „Tryb cichy” włączony, wyciszanie multimediów w tym trybie wyłączone, „Nie przeszkadzać” wyłączone. |
| Dodatkowe ustawienia dźwięku | Opcje multimediów i dźwięków systemowych; nie znaleziono potwierdzonego wyjątku AlarmSystem od zwykłego wyciszenia. |
| Powiadomienia AlarmSystem | Dźwięk, wibracje i uprawnienia do wyświetlania włączone. |
| Kategoria „Alarmy szkolne” | Dźwięk `school_alarm_test`, wibracje włączone; brak widocznego przełącznika obejścia zwykłego trybu cichego. |
| „Nie przeszkadzać” | Osobny zestaw ustawień. Badany problem występował również przy jego wyłączeniu. |

Po utracie dostępu do telefonu przejrzano instrukcje producenta i dokumentację
innych systemów alarmowych. Nie potwierdzono ścieżki do wyjątku od zwykłego
wyciszenia dla HyperOS 3.0.302.0. Wyjątek „Nie przeszkadzać” nie jest tym samym
ustawieniem. Podłączenie USB bez debugowania nie daje zdalnego dostępu do
ustawień; dalsze próby wymagają ręcznej instalacji APK i relacji testera.

Materiały z tego badania: [Xiaomi: dźwięk i wibracje](https://www.mi.com/uk/support/article/KA-33157/),
[podręcznik HyperOS 3.0, strona PDF 27](https://gl123.alsgp0.mi-fds.com/gl123/Generic%20User%20Guide%20for%20HyperOS%203/Generic%20User%20Guide%20for%20HyperOS%203.0_update.pdf#page=27),
[wybór dźwięku aplikacji](https://www.mi.com/global/support/faq/details/KA-492686/).
Instrukcje [PagerDuty](https://docs.pagerduty.com/get-started/mobile-app-settings),
[NERV](https://nerv.app/en/support.html),
[Callgoose](https://docs.callgoose.com/sqibs/android-mobile-app) i
[SolarWinds](https://documentation.solarwinds.com/en/success_center/incident-response/content/notifications/understanding-incident-notifications.htm)
były porównaniem sposobów konfiguracji ich własnych aplikacji, nie dowodem
istnienia takiego przełącznika ani gotowym rozwiązaniem dla AlarmSystem.

### 3.5. Samsung: zwykły profil działa, szybkie wyciszenie nie — 22/23 października

Galaxy S23 / SM-S911B, Android 16 / API 36, build 1; numer One UI niepodany.
W aktualnej wówczas wersji użytkownik potwierdził dźwięk po wyłączeniu wyciszenia.
Po szybkim wyciszeniu dzwoneczkiem pozostawały powiadomienie i wibracje.

Eksport `2026-10-22T22:29:21.988447Z`: profil Vibrate (`ringerMode=1`),
„Nie przeszkadzać” wyłączone, kanał o ważności 4 z dźwiękiem i wibracjami,
atrybuty 4/4, alarmy 11/15 (73%) i strumień niewyciszony, brak błędów odczytu.
Dostęp do polityki przyznany, wyjątek kanału false. Zrzut z 00:22 czasu polskiego
pokazuje wcześniejszy brak dostępu, eksport z 00:29 już dostęp przyznany;
nie są to dwa odczyty tego samego momentu.

`localTest=not_run` i brak znaczników publikacji push nie wiążą eksportu
z konkretną próbą. Samo `lastReceivedAt` również jej nie identyfikuje.
Na tym etapie pełny profil Silent bez wibracji nie miał osobnego wyniku.
Późniejszy build 6 sprawdzono już także w tym profilu.

W badaniu rozdzielono ustawienia Sound / Vibrate / Mute od „Nie przeszkadzać”.
Opisany przez Samsunga wyjątek dla kontaktu i ustawienie jego aplikacji Clock
nie są udokumentowaną naprawą powiadomień AlarmSystem:
[profile dźwięku](https://www.samsung.com/us/support/answer/ANS10002549/),
[wyjątki połączeń](https://www.samsung.com/us/support/troubleshoot/TSG10007267/),
[Samsung Clock](https://www.samsung.com/us/support/answer/ANS10002623/).

## 4. Eksperyment z własnym odtwarzaczem — build 2, 23 października

Porównywano ten sam plik dźwiękowy, bez zmiany pozostałych ustawień:
**A** — główna lokalna próba przez kanał powiadomień;
**B** — historyczny przycisk „Sprawdź sam dźwięk” przez `MediaPlayer`.
B nie dodawał wibracji, działał tylko na widocznym ekranie i nie zmieniał Pushy.
Po każdej próbie tester miał ocenić odsłuch. Ten przycisk usunięto w buildzie 4.

### 4.1. realme 9: obie ścieżki słyszalne

| Warunki | A: powiadomienie | B: odtwarzacz |
| --- | --- | --- |
| Normal, `ringerMode=2`, „Nie przeszkadzać” wyłączone | Słyszalne | Słyszalne |
| Vibrate, `ringerMode=1`, „Nie przeszkadzać” wyłączone | Słyszalne | Słyszalne |
| Silent, `ringerMode=0`, priorytetowe „Nie przeszkadzać” z dozwolonymi alarmami | Słyszalne | Słyszalne |

Warunki: alarmy 16/16, niewyciszone; dostęp do polityki i wyjątek kanału włączone.
Ostatnią parę powtórzono, bo przy pierwszym wykonaniu użytkownik nie oceniał odsłuchu;
pozytywny wynik dotyczy powtórzenia. Nie sprawdzano dźwięku przy zakazie alarmów.

Odczyt systemu w próbie B potwierdził `android.media.MediaPlayer`, stan `started`,
`USAGE_ALARM`, `CONTENT_TYPE_SONIFICATION`, głośnik i `GAIN_TRANSIENT`.
Po pełnych próbach nie pozostawał aktywny własny player ani jego fokus.
W osobnej próbie przejścia na pulpit przed końcem dźwięku player zwolniono około
1,5 sekundy od jego startu; po powrocie widoczna była „Próba zatrzymana”.
Nie jest to pomiar opóźnienia od przycisku Home, ponieważ przejście i `onStop`
są asynchroniczne.

Po próbach przywrócono Normal, wyłączone „Nie przeszkadzać”, dzwonek 1/16,
alarmy 16/16. Wynik potwierdził lokalny eksperyment na realme 9, a nie jeszcze
odtwarzanie po Pushy w tle lub działanie na Samsungu i Xiaomi.

### 4.2. realme 12 Pro+: rozstrzygające porównanie

Build 2: przy profilach wibracji i wyciszenia A było ciche, a B słyszalne.
Dodanie aplikacji do wyjątków „Nie przeszkadzać” nie przywróciło dźwięku A.

Eksport `2026-10-23T11:28:43.342815Z`, RMX3840 / API 36:
Vibrate (`ringerMode=1`), filtr 1, ważność 4, dźwięk i wibracje włączone,
atrybuty 4/4, flagi 0, szacowany strumień `STREAM_ALARM=4`, głośność 16/16,
brak wyciszenia i błędów odczytu, dostęp do polityki i wyjątek kanału false.
W tym eksporcie `audioTest=not_run`; nie stanowi on zapisu późniejszego odsłuchu B.

Porównanie uzasadniło wdrożenie własnego odtwarzacza do dostawy zdalnej.
Nie dowodziło jeszcze, że zadziała on w tle na pozostałych markach.
Nie uzyskano osobnych fizycznych wyników B na Samsungu ani Xiaomi.

## 5. Własny dźwięk po Pushy i ujednolicenie — buildy 3 i 4

### 5.1. realme 12 Pro+, build 3

Po podłączeniu odtwarzacza do zdalnego alarmu użytkownik zgłosił:

- alarm z Pushy jest słyszalny również przy wyciszeniu;
- odwołanie nie ma dźwięku przy wyciszeniu;
- główna lokalna próba nie ma dźwięku przy wyciszeniu.

Dwie ostatnie obserwacje odpowiadały ówczesnemu kodowi: odwołanie było celowo
bez sygnału, a lokalny przycisk nadal uruchamiał A. Nie były dowodem awarii
nowego zdalnego odtwarzacza. Nie zapisano pełnej diagnostyki tej serii.

### 5.2. build 4: wspólny mechanizm

Na żądanie użytkownika podłączono nowy silnik do wszystkich sygnałów i usunięto B
z diagnostyki. Lokalna próba, indywidualny test Pushy, szkolny alarm i świeże odwołanie
zaczęły używać wspólnego odtwarzania. Odwołanie ma obecnie ten sam plik co alarm,
lecz jest osobnym, ograniczonym w czasie sygnałem. Reguły odróżniania świeżego
odwołania od historycznej synchronizacji opisuje [mechanizm Androida](powiadomienia-android.md).

Weryfikacja kodu objęła m.in. izolowanie zatrzymania lokalnej próby od nowszego
alarmu zdalnego i odrzucanie spóźnionych callbacków. Samo przygotowanie i instalacja
APK nie oznaczają pełnej potwierdzonej macierzy fizycznej builda 4.

## 6. Dwa odrębne problemy realme 9 — 25 października

### 6.1. Sieć i ręczne odświeżanie, build 5

Użytkownik otworzył aplikację przed uruchomieniem serwera, po czym nadal widział
brak połączenia i zapisany stan szkoły. Podczas badania serwer odpowiadał
z komputera, natomiast telefon również po świeżym uruchomieniu procesu zgłaszał
`errno=101` (brak trasy sieciowej). Dostęp aplikacji do danych komórkowych,
Wi-Fi i danych w tle był włączony. Rozważano różnicę IPv6 telefonu / IPv4 serwera,
lecz **nie potwierdzono jej jako przyczyny**.

Użytkownik ustalił, że stary telefon czasem traci internet; po jego restarcie
połączenie wróciło. Nie przypisujemy tego powrotu poprawce kodu ani nie zalecamy
kasowania sesji, tokenów i członkostwa szkoły jako naprawy sieci.

Niezależnie znaleziono rzeczywisty błąd kolejki odświeżania: ręczne żądanie
oczekujące za nieudanym automatycznym mogło zostać zgubione. Build 5 zachowuje
jedno oczekujące odświeżenie i anuluje nieaktualny timer, z ograniczonym budżetem
ponowień i respektowaniem `Retry-After`. Cztery testy regresji sprawdzają ten
przypadek. Jest to uzasadniona poprawka mimo niezależnej awarii internetu telefonu.

### 6.2. Dźwięk i wpis są, ale brak banera — build 6

Po ujednoliceniu audio użytkownik zgłosił dźwięk i wpis w pasku, lecz brak banera.
Poprzedni sposób uciszania kanału przez grupowanie ograniczał także wyskakiwanie.
Build 6 rozdzielił wizualną część alarmu od odtwarzania, zachowując zgody starego
kanału. Nie wymuszono podwyższenia ważności ustawionej przez użytkownika.

Po instalacji aktualizacji na realme 9 uruchomiono lokalną próbę przy odblokowanym
ekranie i wyłączonym „Nie przeszkadzać”. Użytkownik potwierdził: „działa super teraz”.
Nie zapisano osobnej pełnej macierzy profili tej wersji. Pojedynczy techniczny zrzut
wykonany bardzo wcześnie nie uchwycił banera; potwierdzenie pochodzi z obserwacji
użytkownika. Nie potrzebowano nowej szerokiej zgody systemowej.

## 7. Udane próby rozesłanego builda 6 — 25 października

### 7.1. Pixel 9 Pro XL

| Próba | Relacja testera |
| --- | --- |
| Normal | Dźwięk, wibracje i baner. |
| Wyciszenie | Potwierdzony pełny zestaw. |
| „Nie przeszkadzać” | Zgłoszone działanie, bez ponownego wyliczenia każdego składnika. |
| Zmiana głośności alarmów | Głośność sygnału reaguje na ten suwak. |
| Odwołanie w zwykłym trybie | Odebrane; dźwięku odwołania nie oceniono osobno. |
| Zablokowany ekran | Po ponowieniu tester potwierdził działanie. |

Eksport `2026-10-25T11:16:43.302172Z`: build 6, API 37, oba kanały włączone
z ważnością 4, oba wyjątki kanałów true, dostęp do polityki false,
`notificationAudioOwner=player`. Kanał wizualny ma celowo dźwięk i wibracje false;
źródłowe zgody są włączone. Alarmy 7/7, strumień niewyciszony, Silent,
„Nie przeszkadzać” w chwili eksportu **wyłączone**, `readErrors=[]`.

Alarm szkolny, próba 11: żądanie 11:16:40.848, start 11:16:41.112,
fokus `granted`, `foregroundServiceStarted=true`, stan **`playing`**.
Eksport wykonano około 2,2 sekundy po starcie czterosekundowego pliku;
`finishedAt=null` jest prawidłowym stanem trwającej próby. Nie dowodzi ani
zawieszenia, ani późniejszego zakończenia. Pushy: odbiór 11:16:38.035,
publikacja 11:16:40.866, `displayed`, odbiornik i wyjątek baterii włączone.

Blokadę ekranu i osobną próbę aktywnego „Nie przeszkadzać” potwierdza rozmowa,
nie pola tego eksportu. Nie zgłoszono podwójnego dźwięku, ale nie oznaczamy
jego braku jako osobnego, formalnie sprawdzonego warunku.

### 7.2. realme 12 Pro+ 5G

Użytkownik wymienił pięć udanych warunków: zwykły dźwięk, wibracje, wyciszenie,
„Nie przeszkadzać” i zablokowany telefon. Eksport
`2026-10-25T11:31:18.029387Z` potwierdza RMX3840, Android 16 / API 36, build 6.

Oba kanały są włączone, mają ważność 4; właściciel audio to `player`, źródłowe
zgody na dźwięk i wibracje włączone, wizualny kanał celowo cichy i bez wibracji.
Alarmy 16/16 i strumień niewyciszony. W chwili kopiowania: Silent,
`interruptionFilter=2`, `dndReason=alarms_allowed`, dostęp do polityki false,
oba wyjątki kanałów false, brak błędów odczytu.

Alarm szkolny, próba 13: żądanie 11:30:44.511, start 11:30:44.705,
koniec 11:30:49.098, fokus `granted`, usługa uruchomiona,
status i powód zatrzymania `completed`. Cykl odtwarzacza trwał około 4,39 sekundy.
Publikacja powiadomienia: 11:30:44.554. Odbiornik działa, Pushy zarejestrowane,
wyjątek baterii włączony.

To przykład działania przy dopuszczeniu alarmów w „Nie przeszkadzać”, bez dostępu
do polityki i bez wyjątku kanału. Nie jest to dowód działania przy zakazie alarmów.
Eksport jest około 29 sekund po zakończeniu sygnału, więc nie odtwarza historycznie
wszystkich ustawień z chwili startu. Późniejszy `lastReceivedAt=11:31:07.569`
i `lastDeliveryResult=null` nie podważają wcześniejszego zakończenia; nie łączymy
bez identyfikatorów tych pól z jednym zdarzeniem. Nie podano osobno sygnału
odwołania i banera w każdym trybie; ogólny pozytywny wynik pięciu warunków pozostaje ważny.

### 7.3. Samsung Galaxy S23

| Kolejny warunek | Relacja testera |
| --- | --- |
| Normal | Alarm działa. |
| Odwołanie po zwykłym alarmie | Po prośbie o odwołanie ponownie potwierdzono działanie. |
| Wibracje | Alarm działa. |
| Silent | Wprost: dźwięk, wibracje i popup. |
| „Nie przeszkadzać” | Alarm działa. |
| Zablokowany telefon, aplikacja „wyłączona” | Wprost: wibracje i dźwięk; poprawny odbiór. |

„Wyłączona” w rozmowie oznacza brak otwartego widoku; nie dokumentuje
systemowego **„Wymuś zatrzymanie”**. Nie obiecujemy dostawy po takim zatrzymaniu.

Eksport `2026-10-25T12:50:23.726884Z`: SM-S911B / API 36 / build 6.
Oba kanały włączone z ważnością 4, właściciel audio `player`, źródłowe zgody na
dźwięk i wibracje włączone, wizualny cichy i bez wibracji, alarmy 11/15 (73%),
strumień niewyciszony, brak błędów odczytu. W chwili eksportu profil Vibrate,
„Nie przeszkadzać” wyłączone, dostęp do polityki i oba wyjątki kanałów false.

Alarm szkolny, próba 8: odbiór 12:41:57.033, publikacja 12:41:57.521,
żądanie playera 12:41:57.496, start 12:41:57.556, koniec 12:42:01.639.
Fokus `granted`, usługa uruchomiona, `completed`, wynik publikacji `displayed`;
około 4,08 sekundy odtwarzania. Pushy, odbiornik i wyjątek baterii są włączone.

Eksport wykonano około osiem minut po tej próbie. Ustawienia z chwili kopiowania
nie są historycznym snapshotem jej startu. Działanie w „Nie przeszkadzać” pochodzi
z osobnej relacji. To pozytywna weryfikacja mechanizmu na urządzeniu, na którym
wcześniej szybkie wyciszenie tłumiło sygnał starego powiadomienia.

## 8. Stałe powiadomienie odbiornika — osobna obserwacja

25 października użytkownik zgłosił, że stale widoczna karta „Odbieranie powiadomień”
jest uciążliwa. To informacja działającej usługi odbioru, a nie alarm szkolny
ani kilkusekundowa informacja playera. Nie wprowadzono z tego powodu nowego APK.

Zaproponowano ręczne ukrycie **tylko kategorii „Odbieranie powiadomień”** przez
długie przytrzymanie karty i ustawienia kategorii. Globalne powiadomienia aplikacji
i kanały alarmowe mają pozostać włączone; nie zatrzymujemy odbiornika, aby ukryć kartę.
Systemowy wskaźnik aktywnych aplikacji może pozostać. Szczegóły są w
[opisie mechanizmu](powiadomienia-android.md).

Jest to instrukcja konfiguracyjna, **nie potwierdzony test dostawy po ukryciu**.
Taką próbę należy dopisać po wykonaniu. Podstawa:
[instrukcja Pushy](https://support.pushy.me/hc/en-us/articles/8961466967437-How-can-I-enable-foreground-service-functionality-on-Android).

## 9. Weryfikacja automatyczna i jej granice

Liczby opisują kolejne stany projektu, nie liczbę prób na telefonach. Część testów
usuwano wraz z eksperymentalnym UI, stąd spadek nie oznacza automatycznie regresji.

| Etap | Flutter | Natywne testy Java | Pozostała weryfikacja |
| --- | --- | --- | --- |
| Punkt odniesienia przed eksperymentem | 275 | 91 | Stan historyczny. |
| Build 3 | 287 | 127 | Sprawdzono nową zdalną ścieżkę. |
| Build 4 | 273 | 122 | Usunięto osobny eksperyment i jego testy. |
| Build 5 | 277 | Brak osobnego wyniku | Analiza Fluttera bez błędów, cztery testy regresji odświeżania. |
| Zamrożone APK build 6 | 285 | 129 | Analiza i budowa debug APK zakończone powodzeniem. |
| Po poprawce wibracji w wersji 0.1.0+6 | 285 | 130 | Analiza Fluttera i budowa debug APK zakończone powodzeniem. Ówczesny skan Gitleaks historii i przygotowanych zmian nie wykrył sekretów. |

Testy kodu sprawdzają m.in. walidację TTL, duplikaty, wycofanie zgody, blokady
ustawień, właściciela audio, fallback, zatrzymanie i zwalnianie zasobów,
odwołania, spóźnione callbacki, synchronizację i kolejkę odświeżeń.
Nie zastępują odsłuchu, oceny banera ani prób zarządzania procesami przez OEM.

## 10. Procedura powtórzenia prób

Pełna seria wymaga [wariantu z własnym backendem](stack-technologiczny.md#własny-backend)
i skonfigurowanej usługi Pushy. Na każdym telefonie oceniać osobno lokalną
próbę, test Pushy własnej instalacji i alarm szkolny z odwołaniem.
Przycisk nauczyciela wysyła do urządzeń danej szkoły; „Sprawdź odbiór ze szkoły”
dotyczy tylko tego telefonu.

1. Zachować głośność alarmów wyraźnie powyżej zera oraz włączone powiadomienia,
   dźwięk aplikacji i odbiór. Zapisać połączenie ze słuchawkami/głośnikiem.
2. Z wyłączonym „Nie przeszkadzać” sprawdzić kolejno Normal, Vibrate i Silent.
   Nie utożsamiać ikony dzwoneczka z jednym konkretnym profilem na każdej marce.
3. W każdym profilu uruchomić lokalną próbę, potem alarm Pushy przy aplikacji
   w tle. Osobno zapisać dźwięk, wibracje, wpis w pasku i baner na odblokowanym ekranie.
4. Wysłać i odwołać alarm szkolny. Odwołanie powinno zmienić stan i, jeśli aktualne
   ustawienia pozwalają, zagrać jeden krótki sygnał. Plik jest obecnie taki sam jak START.
5. Powtórzyć przy „Nie przeszkadzać” dopuszczającym alarmy i z blokadą ekranu.
   Polityka może dopuszczać audio, a jednocześnie blokować baner; zapisać oba wyniki.
6. Sprawdzić dostawę po dłuższym bezruchu, utracie i odzyskaniu sieci oraz po
   restarcie. Osobno zbadać odbiór po ukryciu samej kategorii odbiornika.
7. W kontrolowanej próbie wyłączyć dźwięk/ustawić alarmy na zero lub zabronić alarmów
   w „Nie przeszkadzać”. Oczekiwane jest respektowanie blokady, bez wymuszania głośności.

Przy błędzie najpierw zachować wynik i diagnostykę, potem zmienić **jedno** ustawienie
i powtórzyć tę samą próbę. Nie wymagamy debugowania USB na cudzych telefonach.
Nie zmieniać kilku zgód naraz i nie usuwać aplikacji przed zapisaniem wyniku.

Pozostają do rozszerzenia fizyczne próby długiego Doze, restartów, Bluetooth,
konkurujących dźwięków, odmowy uruchomienia FGS i fokusu, kilku alarmów,
spóźnionych odwołań oraz cofania zgód podczas odtwarzania. Część ma pokrycie
jednostkowe; nie oznaczamy jej jako sprawdzonej na każdej marce.

### Formularz nowego wyniku

```text
Data i godzina / strefa:
Telefon / model / Android / API / pełna wersja nakładki:
Wersja aplikacji / build / nazwa i SHA-256 APK:
Rodzaj: lokalna próba / test Pushy własnego telefonu / alarm szkolny / odwołanie
Profil: Normal / Vibrate / Silent
Nie przeszkadzać: wyłączone / dozwolone alarmy / zakazane alarmy / nieustalone
Ekran: odblokowany / zablokowany; aplikacja: otwarta / w tle / zamknięty widok
Głośność alarmów / słuchawki lub głośnik:
Dźwięk: tak / nie / podwójny
Wibracje: tak / nie
Wpis w pasku: tak / nie
Baner przy odblokowanym ekranie: tak / nie / blokowany ustawieniami
Czy przycisk ustawień prowadził do właściwego ekranu:
Diagnostyka przed zmianą ustawień i po próbie:
Wykonana pojedyncza zmiana / wynik powtórzenia:
```

Nie publikować tokenów, danych osobowych, identyfikatorów debugowania ani prywatnych
rozmów testerów. Wystarcza zanonimizowany wynik i eksport diagnostyki aplikacji.
