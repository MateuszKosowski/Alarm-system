# AlarmSystem — wyniki prób dźwięku na telefonach

Stan: 25 października 2026. Poniższa tabela dotyczy wersji testowej 0.1.0 /
build 1; dalsze akapity uzupełniają ją o późniejsze próby.
Wyniki nie są gwarancją dla wszystkich wersji
systemu, ustawień ani przyszłych alarmów.

Oryginalny [raport Google Deep Research](Notatka%20deep%20research.txt) jest
materiałem wejściowym użytkownika, zachowanym bez zmian. Jego twierdzenia nie
stanowią zweryfikowanej specyfikacji; poniższe wyniki opisują rzeczywiste próby.

## Dotychczasowe obserwacje

| Telefon | System | Potwierdzony wynik | Zakres i ograniczenia |
| --- | --- | --- | --- |
| realme 9 / RMX3521 | Android 14 | Po włączeniu nadrzędnych opcji „Dzwonek” i „Wibracja” aplikacji działają dźwięk i wibracje. Użytkownik potwierdził także wyciszenie z DND. | Wcześniej te opcje były wyłączone. Nie ma osobno utrwalonego eksportu każdej udanej kombinacji profilu. |
| realme 12 Pro+ 5G | Android 16, realme UI 7.0 | Użytkownik zgłosił poprawne działanie bez problemów. | Nie podano osobnych wyników i eksportów dla wszystkich profili dźwięku. |
| Google Pixel 9 Pro XL | Android 17 / API 37 | Dźwięk potwierdzony przy wyciszeniu; osobno zgłoszono udaną próbę z DND. | Eksport: ringerMode=0, DND wyłączone, channelBypassesDnd=true. DND potwierdzono relacją z oddzielnej próby. |
| REDMI Note 15 / 2510DRA23E | Android 16, HyperOS 3.0.302.0 | Lokalna próba ma dźwięk w zwykłym trybie; przy wyciszeniu tylko powiadomienie i wibracje. | Eksport: ringerMode=1, DND wyłączone, channelBypassesDnd=false. Pełny tryb cichy bez wibracji nie został osobno potwierdzony. |
| Samsung Galaxy S23 / SM-S911B | Android 16 / API 36 | Użytkownik potwierdził dźwięk w zwykłym trybie; przy wyciszeniu są powiadomienie i wibracje, bez dźwięku. | Eksport: ringerMode=1, DND wyłączone, channelBypassesDnd=false. Dokładnej wersji One UI i rodzaju próby nie podano. Wynik profilu Mute do ustalenia. |

Późniejsza próba build 2 na realme 9 potwierdziła dźwięk zarówno powiadomienia,
jak i osobnego odtwarzacza w zwykłym trybie, w profilu wibracji oraz przy pełnym
wyciszeniu z priorytetowym DND dopuszczającym alarmy. Szczegóły i sprawdzenie
zatrzymania po przejściu na pulpit opisuje
[wynik eksperymentu build 2](android-alarm-audio-test.md#wynik-fizycznej-próby-realme-9).

Po instalacji builda 3 na realme 12 Pro+ użytkownik potwierdził słyszalny alarm
Pushy przy wyciszeniu. Odwołanie i główna lokalna próba były ciche: odwołanie
jest w tym buildzie celowo bez sygnału, a lokalny przycisk nadal uruchamia
starą ścieżkę powiadomienia. Zakres relacji opisuje
[wynik builda 3](android-remote-alarm-audio.md#późniejsza-relacja-realme-12-pro).

25 października po instalacji builda 6 i lokalnej próbie na realme 9
użytkownik potwierdził poprawne działanie po przywróceniu banera.
Następnie tester Pixela zgłosił dźwięk, wibracje i baner w zwykłym trybie
oraz przy wyciszeniu, a także działanie w „Nie przeszkadzać”. Głośność
sygnału reaguje na suwak alarmów. Kolejna relacja potwierdziła działanie przy
zablokowanym ekranie, a diagnostyka schematu 5 potwierdziła build 6 i własny
player z przyznanym fokusem podczas alarmu szkolnego (`ringerMode=0`,
„Nie przeszkadzać” w tym eksporcie wyłączone). Odwołanie odebrano bez osobnej
oceny jego sygnału.
Następnie użytkownik zgłosił poprawne działanie realme 12 Pro+ na buildzie 6
w zwykłym trybie, wibracjach, wyciszeniu, „Nie przeszkadzać” i przy blokadzie
ekranu. Diagnostyka potwierdziła zakończone odtwarzanie alarmu szkolnego
z przyznanym fokusem. W chwili eksportu aktywne DND dopuszczało alarmy,
oba wyjątki kanałów były wyłączone, a specjalny dostęp DND nieprzyznany.
Tester Samsunga S23 również potwierdził build 6 w pięciu scenariuszach:
zwykły dźwięk, wibracje, wyciszenie, „Nie przeszkadzać” i zablokowany ekran.
Przy wyciszeniu wymienił dźwięk, wibracje i baner, a przy blokadzie dźwięk
i wibracje. Odwołanie w zwykłym trybie również zgłosił jako działające.
Diagnostyka potwierdziła własny player z przyznanym fokusem, zakończone
odtwarzanie i opublikowane powiadomienie. Ten zgłaszany wcześniej problem
S23 jest więc rozwiązany w przetestowanej konfiguracji.
Na test tego konkretnego APK oczekuje jeszcze Xiaomi:
[plan i wyniki builda 6](android-build6-device-tests.md).

## Interpretacja wcześniejszego wyniku Samsunga (build 1)

Eksport z 22 października 2026, 22:29:21 UTC (23 października, 00:29 czasu
polskiego) pokazuje włączone powiadomienia, dźwięk i wibracje kanału, ważność 4,
USAGE_ALARM, głośność alarmów 11/15 (73%), niewyciszony strumień i brak błędów
odczytu. Specjalny dostęp DND jest przyznany, ale wyjątek kanału wyłączony.
Zrzut z godziny 00:22 pokazuje wcześniejszy stan bez specjalnego dostępu;
nie należy traktować ich jako jednoczesnych, sprzecznych odczytów.

`localTest=not_run` oraz brak `lastNotificationPostedAt` i `lastDeliveryResult`
nie dokumentują konkretnego zdarzenia testowego. Nie podważają relacji
użytkownika o widocznym powiadomieniu i braku dźwięku. Samo `lastReceivedAt`
nie wiąże eksportu z konkretną próbą: może dotyczyć innego lub historycznego
zdarzenia. Lokalna próba nie zapisuje znaczników wysłania powiadomienia push.

`currentSettingsAllowAlarm=true` oznacza spełnienie odczytywanych warunków,
nie fizyczną słyszalność. Ten wynik wymaga ostrożnego opisu w aplikacji.

## Różnice, których nie można jeszcze utożsamić z przyczyną

- Publiczne wartości profilu: 0 = Silent, 1 = Vibrate, 2 = Normal.
  Udany eksport Pixela ma 0, a nieudane Xiaomi i Samsunga mają 1.
  Nie należy więc tłumaczyć całej różnicy wyłącznie producentem.
- Pixel ma także włączony wyjątek DND kanału, a Xiaomi i Samsung go nie mają.
  To kolejna różnica, ale DND w porównywanych eksportach jest wyłączone.
  Nie ma jeszcze dowodu, że ten wyjątek naprawi zwykły profil Vibrate lub Mute.
- Opisane próby builda 1 odtwarzały dźwięk z kanału powiadomień.
  Na tamtym etapie nie przetestowano osobnego odtwarzacza na Xiaomi ani Samsungu.
  Późniejszy build 6 przeszedł opisaną wyżej serię na S23; Xiaomi nadal oczekuje
  na próbę aktualnego APK.

## Źródła i zakres ustawień Samsunga

Samsung rozdziela profile Sound, Vibrate i Mute oraz tryb DND.
[Ustawienia dźwięku, wibracji i powiadomień](https://www.samsung.com/us/support/answer/ANS10002549/)

Wyjątek „Ring even when set to Vibrate or Mute” producent opisuje dla połączeń
od konkretnego kontaktu. Nie jest to potwierdzony wyjątek dla powiadomień aplikacji.
[Wyjątki połączeń](https://www.samsung.com/us/support/troubleshoot/TSG10007267/)

„Silence alarms when system sound is off” jest ustawieniem aplikacji Clock.
Nie ma podstaw do podawania go jako naprawy AlarmSystem.
[Samsung Clock](https://www.samsung.com/us/support/answer/ANS10002623/)

Nie znaleziono pierwotnej dokumentacji Samsunga gwarantującej, że samo
USAGE_ALARM w kanale pozwala ominąć profile Vibrate i Mute.

## Historyczny plan porównania Samsunga

Przed udanym testem builda 6 planowano na S23 porównać ten sam test w profilach Normal, Vibrate i Mute,
przy wyłączonym DND i pozostałych ustawieniach bez zmian. Normal i Vibrate
miały wówczas wynik relacjonowany przez użytkownika. Sprawdzenie Mute miało
ustalić, czy profil Vibrate był istotną częścią problemu.

Badanie Xiaomi i sprawdzone ekrany opisuje
[notatka HyperOS](xiaomi-hyperos-settings-research.md).
Plan porównania powiadomienia z osobnym odtwarzaniem, weryfikacji wyjątku
kanału i prób w tle opisuje [dalsze badanie](android-alarm-sound-next-steps.md).
Build 3 podłącza własny odtwarzacz do Pushy; jego zakres opisuje
[test dźwięku zdalnego](android-remote-alarm-audio.md).
