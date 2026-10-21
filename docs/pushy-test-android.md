# Test Pushy na Androidzie z działającym backendem

Aktualizacja: **21.10.2026**. Test korzysta z aplikacji połączonej z naszym API:

**Aplikacja → backend → Pushy → odbiornik Androida → powiadomienie i sygnalizacja.**

Nie generujemy ręcznie JSON-a, nie kopiujemy tokenu telefonu i nie wysyłamy próby
z panelu dostawcy. Backend wybiera odbiorcę na podstawie uwierzytelnionego urządzenia.

## 1. Przygotuj konto i backend

1. Załóż konto w [panelu Pushy](https://dashboard.pushy.me/register) i utwórz aplikację
   **AlarmSystem**. Android Package Name musi odpowiadać aplikacji:
   `pl.schoolalarm.mobile`. Konfiguracja iOS/APNs jest osobnym etapem.
2. W **API Authentication** odczytaj **Secret API Key**. Wartość ustaw wyłącznie
   jako `PUSHY_SECRET_API_KEY` na backendzie: lokalnie w ignorowanym `.env`,
   na Renderze w **Environment**. Nie umieszczaj jej w APK, konfiguracji Fluttera,
   repozytorium, czacie ani zrzutach ekranu.
3. Wdróż aktualny backend z automatyczną weryfikacją Pushy i migracjami z repozytorium.
   Po zmianie zmiennych środowiskowych uruchom usługę z nową konfiguracją.
4. W panelu administratora utwórz szkołę oraz odpowiedni kod QR dołączenia.

Szczegóły: [Pushy na backendzie](pushy-backend.md),
[integracja i wdrożenie serwera](integracja-serwer.md).

## 2. Zainstaluj aplikację i dołącz przez QR

Zainstaluj aktualny APK z konfiguracją tego samego backendu. W katalogu `mobile`
możesz zbudować go poleceniem:

```powershell
flutter build apk --debug --dart-define-from-file=config/server.json
```

Wynik: `mobile/build/app/outputs/flutter-apk/app-debug.apk` względem katalogu
repozytorium. `config/server.json` zawiera wyłącznie publiczne ustawienia połączenia;
Secret API Key Pushy pozostaje na serwerze. Wersja debug służy do testów;
wydanie produkcyjne wymaga własnego chronionego klucza podpisującego.

Otwórz aplikację i zeskanuj QR wygenerowany w panelu tego serwera. Nie używaj
publicznych kodów z `mobile/demo`: działają tylko w jawnym trybie demonstracyjnym.
Przy aktualizacji istniejącej aplikacji nie trzeba jej odinstalowywać ani czyścić danych.

## 3. Włącz i potwierdź odbiór

1. W **Twoja szkoła → Otwórz ustawienia** otwórz **Powiadomienia i uprawnienia**.
2. Włącz powiadomienia i sprawdź dźwięk, wibracje, ustawienia „Nie przeszkadzać”
   oraz zgodę na pracę w tle/baterię. Dostępne opcje i ich położenie zależą od telefonu.
3. Włącz odbiór Pushy. **Pozostaw aplikację otwartą do zakończenia weryfikacji.**
4. Backend wysyła cichą wiadomość techniczną. Nie powoduje ona banera, dźwięku
   ani wibracji. Aplikacja automatycznie potwierdza odbiór; dopiero potem nowa
   trasa staje się aktywna i udostępniony jest test z serwera.

Po reinstalacji ten sam mechanizm bez ręcznej operacji administratora zastępuje
stare przypisanie dopiero po poprawnym dowodzie odbioru. Szkoła i rola wynikają
z nowego QR. Jeżeli próba czeka lub wygasła, sprawdź internet oraz stan backendu
i skorzystaj z ponowienia pokazanego przez aplikację. Nie usuwaj danych telefonu
ani rekordów bazy jako sposobu na ominięcie weryfikacji.

[Przepływ, błędy i konfiguracja automatycznej rejestracji](automatyczna-rejestracja-pushy.md).

## 4. Wyślij próbę na własny telefon

W tym samym widoku znajdź **Test połączenia z serwerem**, wybierz
**Wyślij próbę na ten telefon** i zatwierdź. Próba może uruchomić dźwięk,
wibracje oraz powiadomienie. Dotyczy wyłącznie bieżącego urządzenia.

Osobny lokalny test sprawdza sygnalizację bez serwera. Przycisk nauczyciela
**Wyślij alarm testowy** na ekranie głównym wysyła natomiast alarm do szkoły;
nie używaj go do próby jednego telefonu. Test całej szkoły wykonuj po uzgodnieniu
go z uczestnikami, a następnie sprawdź także odwołanie alarmu.

Wynik przyjęcia przez Pushy nie potwierdza odbioru na telefonie. Potwierdzenie
odbiornika nie dowodzi, że człowiek usłyszał dźwięk: osobno oceń powiadomienie,
wibracje i słyszalność. Każdą nową próbę wyślij przyciskiem aplikacji;
nie odtwarzaj starej wiadomości, którą odbiornik może odrzucić jako duplikat lub wygasłą.

## 5. Sprawdź pracę w tle

| Warunki | Sposób sprawdzenia |
| --- | --- |
| Otwarta aplikacja | Wyślij próbę na własny telefon i sprawdź trzy elementy sygnalizacji. |
| Tło i blokada ekranu | Wyślij próbę i od razu przejdź do tła/zablokuj ekran; jeśli nadejdzie przed blokadą, taka próba nie potwierdza odbioru na zablokowanym ekranie. |
| Zablokowany ekran przed wysyłką | Użyj drugiego telefonu nauczyciela w osobnej, uzgodnionej szkole testowej. Zablokuj telefon ucznia, a następnie wyślij szkolny alarm testowy i jego odwołanie. |
| LTE | Wyłącz Wi-Fi na odbiorcy i powtórz próbę przez dane komórkowe. |
| Dłuższy bezruch | Odłącz odbiorcę od kabla i ładowarki, pozostaw wygaszony przez 30–60 minut, potem wyślij nowy test z drugiego telefonu. |
| Restart odbiorcy | Uruchom telefon ponownie, odblokuj go i sprawdź powrót usługi odbioru; następnie zablokuj ekran i wyślij nową próbę. |
| Tryb cichy i „Nie przeszkadzać” | Sprawdź osobno oba tryby, głośność alarmów oraz wyjątki aplikacji/kanału. Zapisz obecność powiadomienia, wibracji i dźwięku. |

Usunięcie aplikacji z ostatnich i **Wymuś zatrzymanie** w ustawieniach Androida
to różne operacje. Po wymuszonym zatrzymaniu otwórz aplikację ponownie;
nie zakładaj działającego odbioru. Jeśli po restarcie usługa nie wróci, odnotuj
to i otwórz aplikację, aby sprawdzić stan. Nie wysyłaj testu do nieuprzedzonych osób.

Render Free może usypiać backend; podczas uśpienia backend nie obsługuje wysyłek
i timerów. Pierwsze żądanie może wymagać oczekiwania lub ponowienia. Wiadomości
mają ograniczony czas ważności. Nie traktuj tego środowiska jako gotowego
systemu alarmowego wymagającego ciągłej dostępności.

## Znane ograniczenia dźwięku

Odbiór powiadomienia, działająca wibracja i słyszalny dźwięk są osobnymi wynikami.
Testy użytkownika pokazały różnice między Androidem i nakładkami: na Samsungu
zgłoszono brak dźwięku również w zwykłym trybie, a na realme z Androidem 16
problem w trybie cichym. Nie obiecujemy jeszcze jednakowego zachowania na wszystkich
modelach ani omijania każdego wariantu wyciszenia. Stan badań i plan prób opisuje
[analiza zgodności Androida](android-compatibility-research.md).

Nie publikuj pełnego logcat: wydanie debug SDK może wypisać token przy rejestracji.
Nasza diagnostyka nie powinna ujawniać sekretów ani pełnych danych wiadomości.
Wyniki zapisuj jako model telefonu, wersję Androida, warunki, opóźnienie oraz trzy
osobne obserwacje: powiadomienie, wibracja, dźwięk.
