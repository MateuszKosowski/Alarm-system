# Przywrócenie banera alarmowego — build 6

Użytkownik zgłosił dźwięk i wpis w pasku powiadomień bez wyskakującego banera.
To regresja sposobu wyciszania drugiego dźwięku w buildach 3–5.

## Przyczyna

Powiadomienie będące elementem grupy z `GROUP_ALERT_SUMMARY` nie wywołuje
własnego sygnału. To API wycisza także wyskakiwanie. Android SystemUI
odrzuca taki element podczas oceny heads-up przez
`suppressAlertingDueToGrouping()`.
[Publiczny opis grupowania](https://developer.android.com/reference/android/app/Notification.Builder#setGroupAlertBehavior(int)),
[warunek SystemUI](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-release/packages/SystemUI/src/com/android/systemui/statusbar/notification/interruption/NotificationInterruptStateProviderImpl.java#608).

## Implementacja

Wspólny `MediaPlayer` i jego zgody pozostają. Powiadomienia, których dźwięk
obsługuje player, korzystają z nowego kanału `school_alarm_visual_v1`:
bez dodatkowego dźwięku i wibracji, z ważnością odziedziczoną z istniejącego
kanału. Przy wysokiej ważności nie używamy grupowania tłumiącego alerty.
Kanał z wysoką ważnością może kwalifikować się do banera także bez URI dźwięku.
[Obliczanie ważności](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-release/services/core/java/com/android/server/notification/NotificationRecord.java#399),
[ocena banera w SystemUI](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-release/packages/SystemUI/src/com/android/systemui/statusbar/notification/interruption/NotificationInterruptStateProviderImpl.java#426).

Stary `school_alarms_v2` pozostaje źródłem istniejących zgód na dźwięk
i wibracje oraz zastępczą ścieżką przy odrzuceniu uruchomienia usługi.
Nie usuwamy kanału ani nie resetujemy wyborów użytkownika. Do publikacji
i odtwarzania wymagane są włączone oba kanały; efektywna ważność jest
minimum obu. Obniżenie starego kanału po migracji nadal ogranicza baner.
Nowy kanał powstaje tylko raz, bez automatycznego ponownego podnoszenia ważności.

Jeśli użytkownik nada nowemu kanałowi własny dźwięk, sygnał przejmuje kanał,
bez równoczesnego playera. Ograniczenia wyciszenia producenta mogą wtedy
powrócić. Ta konfiguracja jest widoczna w diagnostyce jako właściciel dźwięku.
Kanałowe wibracje nie są dublowane ręcznym efektem. Sprzeczność z wyłączoną
starą zgodą na dźwięk pozostawia tę zgodę respektowaną.

Ustawienia dźwięku i wibracji nadal prowadzą do starego kanału, a nowe
„Wyświetlanie powiadomień” prowadzi do faktycznie używanego kanału banera.
Raport schematu 5 zawiera odrębnie stan kanału wizualnego i źródła dźwięku.

Wyjątku „Nie przeszkadzać” nie uznajemy za automatycznie odziedziczony.
Jeżeli publiczny dostęp pozwala zachować wcześniej przyznany bypass,
odczytujemy rzeczywisty wynik; przy braku dostępu nowy kanał może wymagać
ustawienia wyjątku przez użytkownika. Dopuszczenie alarmów dźwiękowych nie
gwarantuje banera, jeżeli polityka systemu tłumi efekty wizualne.

## Próby

Sprawdzić na realme 9 lokalną próbę przy odblokowanym ekranie, z wyłączonym
„Nie przeszkadzać”: baner, wpis w pasku, jeden dźwięk i wibracje zgodne
z ustawieniami. Powtórzyć po wyciszeniu dzwoneczkiem. Następnie sprawdzić
alarm Pushy i odwołanie, także przy aplikacji w tle.

Osobno sprawdzić: wyłączony stary kanał, wyłączony nowy kanał, obniżoną
ważność dowolnego kanału, ustawiony przez użytkownika dźwięk nowego kanału
oraz ponowne uruchomienie aplikacji bez resetu ustawień. Rzeczywiste opcje
„Pływające powiadomienia” i ograniczenia blokady ekranu pozostają po stronie
producenta; nie każdą z nich da się odczytać publicznym API.

## Weryfikacja builda 6

285 testów Flutter i 129 testów jednostkowych Androida przeszło.
`flutter analyze` nie zgłasza uwag. Testy obejmują zachowanie poprzednich
odmów i obniżonej ważności, jeden właściciel dźwięku, brak drugiej wibracji,
nową nawigację oraz diagnostykę bez prywatnych URI i danych błędów.

Build 6 zainstalowano jako aktualizację na realme 9 / RMX3521, Android 14.
Przy odblokowanym ekranie uruchomiono lokalną próbę; „Nie przeszkadzać” było
wyłączone. Użytkownik potwierdził poprawne działanie po tej próbie („działa
super teraz”). Profilu dzwonka nie utrwalono w tej próbie. Ten wynik nie
potwierdza jeszcze wszystkich trybów ani innych modeli telefonów.

Plan i miejsce na kolejne wyniki:
[testy builda 6 na urządzeniach](android-build6-device-tests.md).

## Przegląd przed scaleniem do main

Dodatkowa regresja obejmuje sprzeczną konfigurację: wyłączone wibracje
w źródłowym kanale i ręcznie włączone w kanale wizualnym. Publikacja używa
wtedy źródłowego kanału bez uruchamiania drugiego odtwarzacza, aby nie omijać
odmowy ani nie dublować dźwięku. Domyślna, przetestowana konfiguracja cichego
kanału wizualnego pozostaje bez zmian. Wyniki fizyczne powyżej dotyczą
udostępnionego APK build 6; dodatkowy przypadek sprawdzono testem logiki.
