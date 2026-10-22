# Porównawcza próba dźwięku — APK build 2

23 października 2026, wersja 0.1.0 / build 2, gałąź
`codex/android-alarm-sound`.

## Próba na telefonie bez trybu programisty

1. Zainstaluj nowe APK jako aktualizację. Pozostaw głośność alarmów wyraźnie
   powyżej zera. Na początek wyłącz „Nie przeszkadzać”.
2. W konfiguracji alarmów uruchom zwykłą „Próbę alarmu”. Zapisz, czy słychać
   dźwięk i czuć wibracje. To dotychczasowe powiadomienie.
3. Rozwiń „Pomoc i diagnostyka” i wybierz „Sprawdź sam dźwięk”. Potwierdź
   próbę i pozostań na tym ekranie przez około 4 sekundy. To ten sam plik
   odtwarzany osobnym mechanizmem; ta próba nie dodaje wibracji.
4. Zaznacz „Tak” albo „Nie” przy pytaniu o słyszalność. Skopiuj diagnostykę.
5. Wycisz telefon dzwoneczkiem i powtórz oba testy. Pomiędzy nimi odczekaj
   kilka sekund. Zachowaj tę samą głośność alarmów i połączenie z ewentualnymi
   słuchawkami/głośnikiem. Po drugiej próbie ponownie zaznacz wynik i skopiuj
   diagnostykę, zanim zmienisz profil telefonu.

Nie trzeba znać nazw profili: aplikacja zapisze ich wartości. Zmiana profilu
po próbie będzie zaznaczona w eksporcie. Na tym etapie wystarczą zwykły dźwięk
i wyciszenie, z których tester korzysta na co dzień.

Najbardziej rozstrzygający wynik na Samsungu/Xiaomi: zwykła próba jest cicha,
a „Sprawdź sam dźwięk” jest słyszalne przy tym samym wyciszeniu. Wynik ma
potwierdzić tester; sam komunikat o zakończeniu próby nie potwierdza dźwięku.

## Zakres wersji testowej

Nowa próba działa tylko na widocznym ekranie aplikacji. Odtwarzanie kończy się
po pliku, po Stop, wyjściu z ekranu/aplikacji, utracie audio focus, błędzie lub
limicie 6 sekund liczonym od rozpoczęcia próby. Kolejne próby nie nakładają się;
przy przejściu do nowego testu kasowany jest poprzedni lokalny sygnał.

Nie zmieniamy głośności, profilu dzwonka, polityki DND ani ustawień istniejącego
kanału. Wyłączone powiadomienia/dźwięk aplikacji, zerowa lub wyciszona głośność
alarmów i zablokowane alarmy nadal blokują nową próbę. Jest to świadome
zachowanie testu, a nie wymaganie samego `MediaPlayer`.

Obsługa Pushy i dźwięk alarmów przychodzących pozostają na dotychczasowej
ścieżce powiadomień. Sukces nowej próby dopiero uzasadni sprawdzenie własnego
odtwarzacza w tle i przy blokadzie. Ten APK nie wdraża jeszcze nowego silnika
dźwięku do alarmów ze szkoły.

## Diagnostyka

Eksport ma `schemaVersion=2`. Zachowuje `localTest` oraz dane odbiornika,
a dodaje `audioTest`: identyfikator próby, czas żądania/startu/zakończenia,
status i powód zatrzymania, wynik audio focus, wybrane ustawienia tuż przed
odtwarzaniem oraz osobną odpowiedź testera `manualObservation.heard`.
`statusAvailable=false` oznacza, że nie udało się odświeżyć natywnego wyniku;
wcześniejszy snapshot pozostaje wyłącznie historią.

`completed` potwierdza zakończenie odtwarzacza, nie usłyszenie alarmu.
Odpowiedź użytkownika jest zerowana przy każdej nowej próbie.

Pola `soundFlags` i `sound*Estimate` uzupełniają konfigurację oraz warunki
nowej próby. `getVolumeControlStream()` wskazuje dopasowany suwak regulacji;
te szacunki nie dowodzą faktycznego routingu ani słyszalności. Nie zmieniają
dotychczasowego `currentSettingsAllowAlarm`.

Eksport pomija URI dźwięku, tokeny, dane osób, fingerprint ustawień i surowe
wyjątki. Wyniki ostatniej próby są przechowywane w pamięci, nie w historii
serwerowej; po ponownym uruchomieniu aplikacji należy wykonać nową próbę.

Uzasadnienie architektury i dalsze warunki testów w tle:
[plan badań](android-alarm-sound-next-steps.md).
