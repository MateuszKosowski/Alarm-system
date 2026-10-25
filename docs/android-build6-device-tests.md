# Testy builda 6 na telefonach

Artefakt: `mobile/build/app/outputs/flutter-apk/AlarmSystem-test-2026-10-25-build6.apk`.
SHA-256: `BD2398A1F092395073EDB31AA7BA0763DD88DA06ABBF4D7003E62B119BB7AEA3`.
Podpis zgodny z wcześniejszymi buildami; instalacja jako aktualizacja bez
usuwania aplikacji i bez trybu programisty. Eksport diagnostyki: schemat 5.

## Kolejność

| Telefon | System | Co ma rozstrzygnąć próba | Stan builda 6 |
| --- | --- | --- | --- |
| Samsung Galaxy S23 / SM-S911B | Android 16, One UI do zapisania | Dźwięk po wyciszeniu, poprawna ścieżka ustawień i baner | Pozytywne: zwykły dźwięk, wibracje, wyciszenie, „Nie przeszkadzać” i zablokowany ekran. Przy wyciszeniu potwierdzone dźwięk, wibracje i baner; przy blokadzie dźwięk i wibracje. Odwołanie w zwykłym trybie również zgłoszone jako działające. |
| REDMI Note 15 / 2510DRA23E | Android 16, HyperOS 3.0.302.0 | Dźwięk po wyciszeniu, baner/pływające powiadomienie | Do sprawdzenia |
| realme 12 Pro+ 5G / RMX3840 | Android 16, realme UI 7.0 | Główna próba i odwołanie tym samym silnikiem co Pushy oraz baner | Pozytywny wynik we wszystkich zgłoszonych warunkach: zwykły dźwięk, wibracje, wyciszenie, „Nie przeszkadzać” i zablokowany ekran. Diagnostyka potwierdza build 6 i zakończone odtwarzanie alarmu szkolnego. |
| Pixel 9 Pro XL | Android 17 / API 37 | Brak regresji: dźwięk, baner i odbiór przy blokadzie | Pozytywny wynik podstawowej serii: zwykły tryb, wyciszenie, „Nie przeszkadzać” i blokada ekranu zgłoszone jako działające. Diagnostyka potwierdza build 6 i własny player podczas alarmu szkolnego przy wyciszeniu. |
| realme 9 / RMX3521 | Android 14 | Lokalna próba po poprawce banera | Użytkownik potwierdził poprawne działanie; nie jest to pełna macierz trybów |

## Relacja z Samsunga S23 — 25 października 2026

Użytkownik przekazał cztery zrzuty rozmowy z testerem i eksport schematu 5
z `capturedAt=2026-10-25T12:50:23.726884Z`. Raport potwierdza Samsung
SM-S911B, Android 16 / API 36 i `appBuild=6`; numeru One UI nie podano.

| Próba według rozmowy | Potwierdzenie testera |
| --- | --- |
| Zwykły dźwięk | Zgłosił działanie alarmu. |
| Odwołanie po zwykłym alarmie | Po prośbie o odwołanie ponownie zgłosił działanie. |
| Wibracje | Zgłosił działanie alarmu. |
| Pełne wyciszenie | Wprost potwierdził dźwięk, wibracje i wyskakujące powiadomienie. |
| „Nie przeszkadzać” | Zgłosił działanie alarmu. |
| Zablokowany telefon, aplikacja „wyłączona” | Wprost potwierdził wibracje i dźwięk oraz poprawne działanie. |

„Wyłączona aplikacja” w rozmowie nie jest dowodem systemowego „Wymuś
zatrzymanie”; wynik opisuje zgłoszony odbiór bez otwartego ekranu aplikacji.
Nie uogólniamy go na zatrzymanie całego procesu przez użytkownika w ustawieniach.

Konfiguracja podczas kopiowania: `ringerMode=1`, „Nie przeszkadzać” wyłączone
(`interruptionFilter=1`, `dndReason=dnd_off`), głośność alarmów 11/15 (73%),
strumień niewyciszony, oba kanały włączone z ważnością 4. Specjalny dostęp DND
i oba wyjątki kanałów były wyłączone. Udana próba aktywnego „Nie przeszkadzać”
jest potwierdzona osobną relacją, bez eksportu polityki z tamtego momentu.

`notificationAudioOwner=player`; kanał wizualny nie ma własnego dźwięku ani
wibracji, a źródłowe zgody na dźwięk i wibracje są włączone. `readErrors=[]`.
Odbiornik Pushy jest włączony i zarejestrowany, działa jego usługa w tle,
a wyjątek optymalizacji baterii przyznano.

Ostatni zapisany alarm szkolny (`source=school_alarm`, próba 8) otrzymano
o 12:41:57.033 UTC. Publikacja powiadomienia: 12:41:57.521, start playera:
12:41:57.556, zakończenie: 12:42:01.639. Fokus przyznano, usługę odtwarzania
uruchomiono, stan i powód zakończenia to `completed`; wynik publikacji
to `displayed`. Sygnał odtwarzano przez około 4,08 sekundy.

Eksport jest około osiem minut późniejszy od tej próby, dlatego nie traktujemy
bieżącej konfiguracji jako historycznego odczytu tuż przed startem. Słyszalność
i poszczególne tryby potwierdza relacja testera. To pozytywna weryfikacja
nowej ścieżki na modelu, na którym wcześniej przy wyciszeniu brakowało dźwięku;
nie jest gwarancją dla wszystkich wersji systemu i pozostałych Samsungów.

## Relacja z realme 12 Pro+ — 25 października 2026

Użytkownik potwierdził poprawne działanie przy zwykłym dźwięku, wibracjach,
wyciszeniu, „Nie przeszkadzać” i przy zablokowanym telefonie. Eksport schematu 5
z `capturedAt=2026-10-25T11:31:18.029387Z` potwierdza realme RMX3840,
Android 16 / API 36 i `appBuild=6`.

Konfiguracja podczas kopiowania: `ringerMode=0`, `interruptionFilter=2`,
`dndAllowance=allowed`, `dndReason=alarms_allowed`, głośność alarmów 16/16,
strumień niewyciszony. Nie przyznano specjalnego dostępu do polityki DND,
a oba kanały mają `canBypassDnd=false`. Udana relacja obejmuje więc także
konfigurację opartą na dopuszczeniu alarmów w aktywnym trybie, bez wyjątku
kanału. Nie jest to dowód działania przy wyraźnym zakazie alarmów.

Oba kanały są włączone i mają ważność 4; `notificationAudioOwner=player`.
Brak dźwięku i wibracji w kanale wizualnym jest zamierzony. Źródłowa zgoda
na dźwięk i wibracje pozostaje włączona; `readErrors=[]`.

Zdalny alarm szkolny (`source=school_alarm`, próba 13) został zlecony
o 11:30:44.511 UTC, rozpoczął się o 11:30:44.705 i zakończył o 11:30:49.098.
Fokus przyznano, usługę odtwarzania uruchomiono, stan i powód zakończenia
to `completed`. Potwierdzenie słyszalności pochodzi z relacji użytkownika,
a te pola dodatkowo dokumentują prawidłowy cykl odtwarzacza.

Odbiornik Pushy jest włączony i zarejestrowany; usługa odbioru działa,
wyjątek baterii przyznano. `lastNotificationPostedAt=11:30:44.554 UTC`
jest zgodne z publikacją alarmu. Późniejszy `lastReceivedAt=11:31:07.569 UTC`
i `lastDeliveryResult=null` nie podważają zakończonej wcześniejszej próby;
nie wiążemy ich bez identyfikatorów z tym samym zdarzeniem.

Eksport wykonano około 29 sekund po zakończeniu playera. Nie zawiera on
historycznego odczytu ustawień ani blokady ekranu tuż przed startem, więc
szczegóły całej serii opieramy na relacji użytkownika, a nie tylko na JSON.
Nie podano osobnego wyniku dźwięku odwołania ani rozbicia banera i wibracji
dla każdego trybu; nie wymagamy ich ponowienia do uznania zgłoszonej serii
warunków za pozytywną.

## Relacja z Pixela — 25 października 2026

Użytkownik przekazał zrzuty rozmowy z dotychczasowym testerem Pixela
9 Pro XL oraz eksport schematu 5 z `capturedAt=2026-10-25T11:16:43.302172Z`,
potwierdzający Android 17 / API 37 i `appBuild=6`.

| Warunki z rozmowy | Potwierdzony zakres |
| --- | --- |
| Zwykły dźwięk | Tester potwierdził dźwięk, wibracje i wyskakujące powiadomienie. |
| Wyciszenie | Na pytanie o pełny zestaw tester potwierdził jego działanie przy zwykłym wyciszeniu. |
| „Nie przeszkadzać” | Po prośbie o ten tryb tester odpowiedział „Działa”; nie wyliczył ponownie osobno dźwięku, wibracji i banera. |
| Głośność | Tester potwierdził reakcję sygnału na ustawienie głośności alarmów. |
| Odwołanie w zwykłym trybie | Potwierdził odebranie odwołania; nie określił osobno słyszalności i wibracji odwołania. |
| Zablokowany ekran | Po prośbie o ponowienie przy zamkniętym ekranie tester potwierdził „Działa”. |

Nie zgłoszono podwójnego dźwięku, ale nie oznaczamy tego jako odrębnie
przetestowanego warunku. Blokadę ekranu potwierdza relacja testera;
diagnostyka nie zapisuje stanu blokady ani widoczności Activity.
Odrębny odsłuch sygnału odwołania pozostaje niepotwierdzony.

Eksport potwierdza dla konkretnego alarmu szkolnego:

- `ringerMode=0`, głośność alarmów 7/7, strumień niewyciszony;
- `interruptionFilter=1` i `dndReason=dnd_off`: w chwili tego eksportu
  „Nie przeszkadzać” było wyłączone; poprzednia pozytywna próba tego trybu
  pozostaje osobną relacją, bez eksportu aktywnej polityki;
- włączone oba kanały, ważność obu 4, wyjątek DND obu kanałów true,
  `policyAccessGranted=false` oraz brak błędów odczytu;
- `notificationAudioOwner=player`, dźwięk i wibracje kanału wizualnego false,
  dźwięk i zgoda na wibracje źródła true — zgodnie z architekturą builda 6;
- Pushy zarejestrowane, odbiornik w tle włączony, wyjątek baterii przyznany,
  wynik publikacji `displayed`;
- `remoteAudio.source=school_alarm`, usługa odtwarzania uruchomiona,
  fokus `granted`, player `playing`, `statusAvailable=true`.

Zlecenie playera: 11:16:40.848 UTC, start: 11:16:41.112 UTC. Eksport wykonano
około 2,2 sekundy od startu, więc `finishedAt=null` jest prawidłowym stanem
w trakcie czterosekundowego pliku. Nie stanowi samodzielnego dowodu zawieszenia
ani późniejszego zakończenia. `localTest=not_run` odpowiada tej próbie zdalnej;
nie podważa poprawnego odbioru alarmu szkolnego.

## Pierwsza seria dla każdego telefonu

Pozostawić głośność alarmów powyżej zera i włączone powiadomienia, dźwięk
aplikacji oraz odbiór ze szkoły. Najpierw wyciszyć telefon dzwoneczkiem,
z wyłączonym „Nie przeszkadzać”.

1. Uruchomić lokalną „Próbę alarmu”. Oczekiwane: baner przy odblokowanym
   ekranie, wpis w pasku, jeden sygnał dźwiękowy i wibracje.
2. Przejść na pulpit, pozostawić ekran odblokowany i wysłać alarm z drugiego
   urządzenia nauczyciela. Sprawdzić ponownie baner, wpis, dźwięk i wibracje.
3. Zablokować ekran i wysłać kolejny alarm. Sprawdzić dźwięk i wibracje oraz
   obecność powiadomienia zgodną z ustawieniami blokady; nie wymagamy
   otwarcia pełnoekranowego widoku ani automatycznego odblokowania telefonu.
4. Odwołać alarm z urządzenia nauczyciela. Oczekiwany osobny sygnał odwołania
   i zmiana treści powiadomienia. Plik dźwiękowy jest obecnie taki sam jak START.

Wysyłka i odwołanie alarmu szkolnego dotyczą urządzeń w danej szkole;
indywidualne „Sprawdź odbiór ze szkoły” testuje odbiór tylko bieżącej instalacji.

## Dalsza seria

Powtórzyć lokalną próbę, Pushy i odwołanie w zwykłym trybie dźwięku,
a następnie przy wyciszeniu z „Nie przeszkadzać” dopuszczającym alarmy.
W tym ostatnim wariancie osobno oceniać dźwięk i powiadomienie: system może
świadomie tłumić banery mimo dozwolonego dźwięku alarmu.

Na koniec sprawdzić pojedynczą dostawę po kilku minutach na zablokowanym
ekranie oraz po restarcie telefonu. Przy błędzie nie zmieniać kilku ustawień
naraz; zapisać pierwszy wynik i diagnostykę, następnie wykonać jedną zmianę
i powtórzyć tę samą próbę.

## Zapis wyniku

Przed kolejną próbą skopiować diagnostykę i dopisać:

```text
Telefon / Android / nakładka:
Tryb: zwykły / wyciszony dzwoneczkiem / wyciszony + Nie przeszkadzać
Próba: lokalna / Pushy / odwołanie
Ekran: odblokowany / zablokowany
Dźwięk: tak / nie / podwójny
Wibracje: tak / nie
Powiadomienie w pasku: tak / nie
Baner przy odblokowanym ekranie: tak / nie
Czy ustawienia aplikacji prowadziły we właściwe miejsce:
```

Nie kwalifikować `completed` odtwarzacza jako potwierdzonego odsłuchu.
Wynik bez diagnostyki pozostaje ważną relacją użytkownika, ale nie pozwala
odtworzyć wszystkich warunków konkretnej próby.
