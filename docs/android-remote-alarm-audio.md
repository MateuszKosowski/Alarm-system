# Dźwięk alarmu po Pushy — build 3

Opis historyczny. Build 4 ujednolicił wszystkie ścieżki i usunął osobną próbę
dźwięku. Aktualny build 6 opisują [testy na telefonach](android-build6-device-tests.md).

Wersja `0.1.0+3` podłącza osobny odtwarzacz do poprawnie zweryfikowanego
alarmu szkolnego i indywidualnego testu Pushy. To kolejny etap po lokalnym
[porównaniu dźwięku w buildzie 2](android-alarm-audio-test.md).

Na realme RMX3840 z Androidem 16 użytkownik potwierdził, że przy wyciszeniu
zwykłe testowe powiadomienie było ciche, a „Sprawdź sam dźwięk” było słyszalne.
Dodanie aplikacji do wyjątków „Nie przeszkadzać” nie naprawiło powiadomienia.
Wynik uzasadnia próbę własnego odtwarzacza po odbiorze Pushy; nie potwierdza
jeszcze działania tego odtwarzacza w tle na Samsungu ani Xiaomi.

## Implementacja

- Odbiornik zachowuje walidację typu zdarzenia, czasu ważności, przynależności
  do szkoły, kolejności zmian i dotychczasowe filtrowanie duplikatów.
  Komunikaty techniczne o rejestracji lub zmianie danych pozostają ciche.
- `AlarmPlaybackService` działa jako krótka usługa `mediaPlayback`. Najpierw
  wyświetla informację systemową, później przygotowuje `MediaPlayer` i prosi
  o `AUDIOFOCUS_GAIN_TRANSIENT`. Używa `USAGE_ALARM` oraz
  `CONTENT_TYPE_SONIFICATION`. Nie zależy od widoczności ekranu Fluttera.
- Odtwarzany jest dotychczasowy, około czterosekundowy plik aplikacji. Nie
  przejmujemy melodii wybranej przez użytkownika w ustawieniach kanału.
  Istniejący kanał nadal rozstrzyga zgodę na powiadomienia i dźwięk.
- Własny odtwarzacz sprawdza powiadomienia, kanał i jego dźwięk, głośność
  alarmów oraz dopuszczenie alarmów w bieżącym „Nie przeszkadzać”. Nie zmienia
  głośności, profilu telefonu ani wyjątków użytkownika. Przygotowanie ponawia
  odczyt przed odtwarzaniem.
- Gdy usługa przyjmie zlecenie, powiadomienie na dotychczasowym kanale
  `school_alarms_v2` korzysta z `GROUP_ALERT_SUMMARY` jako element grupy bez
  podsumowania. Zapobiega to drugiemu dźwiękowi i systemowej wibracji; aplikacja
  zachowuje własną krótką wibrację. Nie kasujemy ani nie zmieniamy kanału.
  To ustawienie może również ograniczać wyskakujący baner. Widoczność
  powiadomienia na blokadzie nadal zależy od ustawień telefonu.
- Synchroniczne odrzucenie startu usługi pozostawia wcześniejszą ścieżkę
  powiadomienia. Późniejszy błąd przygotowania lub fokusu trafia do diagnostyki;
  nie uruchamia drugiego, potencjalnie nakładającego się dźwięku.
- Dźwięk kończy się po pliku, odwołaniu pasującego alarmu, przycisku
  „Zatrzymaj dźwięk”, wyłączeniu odbioru, utracie fokusu lub błędzie. Limit
  całej próby wynosi sześć sekund od zlecenia, najwyżej do wygaśnięcia zdarzenia.
  Usługa nie odtwarza ponownie
  alarmu po odtworzeniu procesu przez system.

`mediaPlayback` i wymagane uprawnienie są zadeklarowane w manifeście.
Start następuje po odebranym zdarzeniu, bez uruchamiania odtwarzacza z boot
receivera. Zgodność deklaracji nie gwarantuje, że system dopuści każdy start
z tła. Pushy używa MQTT; nie zakładamy wyjątku dla wiadomości FCM.
[Typ usługi](https://developer.android.com/develop/background-work/services/fgs/service-types#media),
[warunki fokusu](https://developer.android.com/media/optimize/audio-focus),
[wyciszenie elementów grupy](https://developer.android.com/reference/android/app/Notification.Builder#setGroupAlertBehavior(int)),
[start z tła](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start).

## Test na telefonie znajomego

1. Zainstaluj APK build 3 jako aktualizację, bez usuwania aplikacji.
2. Pozostaw włączone powiadomienia, dźwięk aplikacji i odbiór ze szkoły.
   Ustaw głośność alarmów powyżej zera.
3. Wycisz telefon dzwoneczkiem. Na pierwszą próbę wyłącz „Nie przeszkadzać”.
4. Przejdź na pulpit i zablokuj ekran. Nie wybieraj systemowego „Wymuś
   zatrzymanie”. Wyślij alarm z drugiego urządzenia nauczyciela.
5. Zapisz, czy były powiadomienie, wibracje i dźwięk. Otwórz aplikację
   i skopiuj diagnostykę, zanim zmienisz ustawienia lub wykonasz następną próbę.
6. Powtórz przy „Nie przeszkadzać” z dozwolonymi alarmami, a następnie
   w zwykłym trybie dźwięku. Osobno sprawdź odwołanie alarmu i serię dwóch
   alarmów. Powtórz odbiór po dłuższej bezczynności i restarcie telefonu.

Zwykła lokalna „Próba alarmu” nadal sprawdza poprzedni mechanizm powiadomienia.
„Sprawdź sam dźwięk” pozostaje lokalnym porównaniem na otwartym ekranie.
Nową ścieżkę sprawdza alarm szkolny lub „Sprawdź odbiór ze szkoły”, który
wysyła test wyłącznie do bieżącej instalacji.

## Diagnostyka

Eksport `schemaVersion=3` zachowuje poprzednie pola i dodaje `remoteAudio`:
czas zlecenia, startu i zakończenia, etap odtwarzacza, wynik fokusu, powód
zakończenia oraz informację o uruchomieniu usługi. Ostatni wynik jest zapisany
lokalnie, aby można go było odczytać po powrocie do aplikacji. Po śmierci
procesu nie raportujemy poprzedniego odtwarzacza jako nadal grającego.

`accepted` oznacza przyjęte zlecenie. `playing` oznacza wywołany start playera,
a `completed` jego zakończenie. Żaden z tych stanów nie dowodzi, że użytkownik
usłyszał sygnał. `push.lastDeliveryResult=displayed` nadal opisuje publikację
powiadomienia, nie wynik dźwięku. Odsłuch potwierdza tester.

Raport nie eksportuje treści alarmów, ich identyfikatorów, tokenów, URI dźwięku
ani surowych wyjątków. Brak odczytu nowej diagnostyki nie blokuje kopiowania
pozostałego raportu.

## Weryfikacja builda 3 — 23 października 2026

`flutter analyze` bez uwag; 287 testów Flutter i 127 testów jednostkowych
Androida przeszło. APK debug z konfiguracją `config/server.json` zbudowano
z `versionCode=3`, target SDK 36 i podpisem zgodnym z buildem 2.
Zapisano go obok poprzednich APK jako `AlarmSystem-test-2026-10-23-build3.apk`.

Przy tej kompilacji żaden telefon nie był widoczny w ADB. Nie potwierdzono
jeszcze fizycznym odsłuchem zdalnej ścieżki builda 3 przy blokadzie ekranu.

## Późniejsza relacja: realme 12 Pro+

Użytkownik po instalacji builda 3 zgłosił:

| Próba przy wyciszonym telefonie | Relacja użytkownika | Interpretacja implementacji |
| --- | --- | --- |
| Alarm odebrany przez Pushy | Dźwięk słyszalny | Własny odtwarzacz działa w tym wyciszeniu. |
| Odwołanie alarmu | Brak dźwięku | Build 3 publikuje odwołanie celowo bez sygnału i zatrzymuje pasujący odtwarzacz. |
| „Sprawdź alarm → Uruchom próbę alarmu” | Brak dźwięku | Główna lokalna próba nadal używa starej ścieżki powiadomienia, pozostawionej do porównania. |

Przy tej relacji nie dołączono nowej diagnostyki ani osobnego potwierdzenia
blokady ekranu, stanu „Nie przeszkadzać” i wartości profilu dzwonka.
Nie dopisujemy tych warunków do wyniku. Poprzednia udana lokalna próba
„Sprawdź sam dźwięk” i obecny alarm Pushy wskazują skuteczność nowego
odtwarzacza w zgłoszonym wyciszeniu. Nie dowodzą jeszcze wyniku na Samsungu
ani Xiaomi.

Główny przycisk próby docelowo powinien sprawdzać ten sam mechanizm co alarm
szkolny. Pozostawienie porównawczej ścieżki w tym miejscu jest mylące dla
użytkownika; stare powiadomienie można zachować jako test diagnostyczny.
