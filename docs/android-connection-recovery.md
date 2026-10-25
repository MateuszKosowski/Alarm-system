# Odświeżenie po niedostępności serwera — build 5

25 października 2026 użytkownik zgłosił, że po uruchomieniu aplikacji przed
serwerem widzi zapisany stan szkoły, błąd połączenia i nieaktywne przyciski
nauczyciela. Ręczne „Odśwież status” nie usuwało błędu po starcie serwera.

## Potwierdzony błąd i poprawka

`ConnectedSchoolController._drainRefresh()` zerował oczekujące odświeżenie
także wtedy, gdy zostało zgłoszone podczas kończącego się nieudanego odczytu.
W efekcie kliknięcie użytkownika mogło zostać zgubione za odczytem automatycznym.

Build `0.1.0+5` zachowuje takie kliknięcie i wykonuje jeden kolejny odczyt.
Zastępuje nim timer poprzedniego błędu, aby wolny kolejny odczyt nie dostawał
jeszcze jednego zbędnego ponowienia. Zachowano `Retry-After`, limit ponowień,
scalanie zdarzeń i zapis sesji szkoły. Nie wprowadzono stałego odpytywania.

Cztery regresje potwierdzają: odzyskanie stanu po błędzie, tylko jedno
natychmiastowe ponowienie przy trwałej awarii, brak dodatkowej próby starego
timera oraz respektowanie `Retry-After`. Testy zgubionego kliknięcia i starego
timera najpierw odtworzyły awarię. Pełny zestaw 277 testów Flutter przeszedł;
`flutter analyze` bez uwag. Kod dźwięku z builda 4 pozostaje bez zmian.

## Osobne ustalenia na realme 9

Nie należy utożsamiać poprawki kolejki z całą przyczyną zgłoszenia.
Sprawdzony z komputera `/login` zwrócił HTTP 200, a nieuwierzytelnione
`/api/devices/me` oczekiwane HTTP 401. Na telefonie po kliknięciu
odświeżenia build 4 nadal pokazywał błąd transportu.

Po zainstalowaniu builda 5 jako aktualizacji własne żądanie API zgłosiło
`SocketException` z `osError.errorCode=101` (brak trasy sieciowej), również
w świeżym procesie. W logu debug zapisujemy wyłącznie numer errno, bez adresów,
tokenów i surowych wyjątków. Taki błąd nie jest odpowiedzią HTTP śpiącego serwera.

Android pokazywał domyślną sieć komórkową z dostępem INTERNET i VALIDATED,
a polityka sieciowa UID aplikacji nie wskazywała efektywnej blokady.
Wynik polecenia `ping` jako shell nie rozstrzyga połączenia UID aplikacji.
Wi-Fi było wyłączone; nie zmieniano przełączników łączności ani zezwoleń.
Po odblokowaniu sprawdzono ekran „Wykorzystanie danych” AlarmSystem:
„Wyłącz komórkową transmisję danych” = Wył., „Wyłącz Wi-Fi” = Wył.,
„Używaj danych w tle” = Wł. Nie znaleziono blokady dostępu w tych ustawieniach.

Domyślna sieć INTERNET miała adresy i trasę IPv6, bez adresu i domyślnej trasy
IPv4 w odczytanych LinkProperties. Publiczny DNS adresu serwera zwrócił dwa
rekordy A i zero rekordów AAAA. Render opisuje używanie IPv4 w
[dokumentacji DNS](https://render.com/docs/custom-domains#2-configure-dns-with-your-provider).
To wskazówka do sprawdzenia trasy lub translacji IPv6/IPv4 operatora, nie dowód
konkretnej awarii NAT64/464XLAT. Nie zmieniano APN, DNS ani ustawień sieciowych.
Porównanie po Wi-Fi pozostaje do wykonania; telefon odłączono od USB.

Później użytkownik potwierdził, że telefon czasem losowo traci dostęp do
internetu, a restart przywrócił działanie. Ten konkretny incydent ustąpił
po restarcie telefonu; nie przypisujemy tego poprawce aplikacji ani nie
uznajemy IPv6 za potwierdzoną przyczynę. Osobny błąd kolejki odświeżania
został odtworzony testami i poprawka pozostaje zasadna.

Sprawdzenie kodu natywnego i bytecode Pushy SDK 1.0.129 nie wykazało
przypinania całego procesu do sieci. Nie dodano resetowania powiązania sieci,
nie czyszczono sesji i nie zmuszano użytkownika do ponownego dołączenia.

## Artefakt

`AlarmSystem-test-2026-10-25-build5.apk` zbudowano z `config/server.json`.
Numer wersji i zgodność podpisu z buildem 4 potwierdzono. Aktualizację
zainstalowano na realme 9 / RMX3521, serial 129733e8, zachowując dane aplikacji.
