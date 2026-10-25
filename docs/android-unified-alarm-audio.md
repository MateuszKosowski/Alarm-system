# Jeden mechanizm dźwięku — build 4

Opis historyczny ujednolicenia odtwarzacza. Aktualny build 6 przywraca również
baner: [bieżąca instrukcja](android-build6-device-tests.md).

Build `0.1.0+4` używa tego samego natywnego odtwarzacza do głównej próby
lokalnej, indywidualnej próby Pushy, alarmu szkolnego i jego odwołania.
Osobny przycisk „Sprawdź sam dźwięk” oraz wcześniejszy eksperymentalny
odtwarzacz zostały usunięte.

Zmiana wynika z próby realme 12 Pro+: alarm Pushy był słyszalny przy
wyciszeniu, a główny przycisk próby nadal korzystał z cichej na tym telefonie
ścieżki powiadomień. Odwołanie było w buildzie 3 celowo bez sygnału.
Build 4 usuwa ten podział.

## Zachowanie

| Zdarzenie | Dźwięk |
| --- | --- |
| „Sprawdź alarm → Uruchom próbę alarmu” | Wspólny odtwarzacz, działa także bez włączonego odbioru Pushy. |
| „Sprawdź odbiór ze szkoły” | Ten sam odtwarzacz po poprawnym odbiorze Pushy. |
| Alarm ze szkoły | Ten sam odtwarzacz w usłudze działającej w tle. |
| Świeże odwołanie alarmu | Zatrzymuje pasujący alarm i uruchamia sygnał odwołania. |

W tej wersji wszystkie ścieżki używają tego samego pliku dźwiękowego
aplikacji i głośności alarmów telefonu. Nie dodano osobnej melodii odwołania.
Pozostają bramki powiadomień, dźwięku kanału, głośności alarmów i dopuszczenia
alarmów w „Nie przeszkadzać”. Aplikacja nie zmienia profilu ani głośności.

Odtwarzacz jest skończony: około cztery sekundy pliku, najwyżej sześć sekund
łącznie z przygotowaniem. Dla START i testu Pushy limit skraca również
pozostały termin ważności zdarzenia. Odwołanie ma własny krótki sygnał:
upływ czasu pierwotnego alarmu nie blokuje świeżego odwołania.
Historyczne odwołania odczytane podczas synchronizacji pozostają bez sygnału.
Odwołanie starszego alarmu nie przerywa dźwięku innego, właśnie odtwarzanego
alarmu szkolnego. W tej sytuacji informacja o odwołaniu pojawia się bez
dodatkowego dźwięku.

Przyjęcie zlecenia przez odtwarzacz wycisza drugi dźwięk i wibrację samego
powiadomienia; zachowana jest skończona wibracja aplikacji zgodna z ustawieniami.
Nie kasujemy istniejącego kanału ani wyborów użytkownika. Jak w buildzie 3,
wyciszanie elementu grupy może ograniczać wyskakujący baner; widoczność na
blokadzie nadal zależy od systemu i jego ustawień.

Przycisk zatrzymania próby, zamknięcie jej widoku oraz otwarcie lub usunięcie jej
powiadomienia zatrzymują tylko lokalną próbę. Nie mogą zatrzymać nowszego
alarmu ze szkoły. Wyłączenie odbioru zatrzymuje sygnały zdalne i zablokuje
oczekujące zlecenia zdalne; lokalna próba nie wymaga rejestracji Pushy.

## Próba na telefonie

1. Zainstaluj build 4 jako aktualizację poprzedniej aplikacji.
2. Wycisz telefon dzwoneczkiem, pozostaw głośność alarmów powyżej zera.
   Na pierwszą próbę wyłącz „Nie przeszkadzać”.
3. Wybierz „Sprawdź alarm → Uruchom próbę alarmu”. Sprawdź dźwięk i wibracje.
   Przycisk zatrzymania powinien zakończyć oba sygnały.
4. Wyjdź na pulpit, zablokuj telefon i wyślij alarm z drugiego urządzenia
   nauczyciela. Następnie odwołaj go. Sprawdź oba powiadomienia i oba dźwięki.
5. Powtórz w zwykłym trybie oraz z „Nie przeszkadzać” dopuszczającym alarmy.
   Każdy wynik zapisz osobno i skopiuj diagnostykę przed kolejną próbą.

## Diagnostyka

Schemat 4 usuwa eksperymentalne `audioTest` i odpowiedź odsłuchową starej
próby. Zachowuje `remoteAudio` dla porównywania raportów; mimo historycznej
nazwy pole opisuje ostatnie zlecenie wspólnego odtwarzacza. `source` wskazuje
`local_test`, `push_test`, `school_alarm` lub `school_alarm_cancel`.

Etapy `accepted`, `playing` i `completed` nie zastępują oceny odsłuchu.
`localTest.notification_posted` i `push.lastDeliveryResult` nadal opisują
publikację powiadomienia. Raport nie eksportuje treści zdarzeń, identyfikatorów
alarmów, URI ani sekretów. Szczegóły pozostają w zwiniętej diagnostyce.

Historia implementacji w tle i ograniczeń Androida:
[opis builda 3](android-remote-alarm-audio.md).

## Weryfikacja

273 testy Flutter i 122 testy jednostkowe Androida przeszły; `flutter analyze`
nie zgłasza uwag. Usunięto testy dawnego, osobnego eksperymentu, a nowe przypadki
sprawdzają lokalną próbę bez Pushy, sygnał odwołania, ochronę nowszego alarmu
i wspólne warunki gotowości. Podczas przygotowania APK żaden telefon nie był
widoczny w ADB; fizyczny odsłuch builda 4 pozostaje do wykonania.
APK debug zbudowano z `config/server.json`, `versionCode=4` i target SDK 36.
Podpis zweryfikowano jako zgodny z buildem 3; plik
`AlarmSystem-test-2026-10-23-build4.apk` zapisano obok poprzednich APK.
