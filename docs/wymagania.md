**Prosta aplikacja alarmowa dla szkół w Polsce.**

Działanie aplikacji:

1. Uczeń i nauczyciel instalują aplikację oraz dołączają do szkoły kodem lub QR.
2. Przechodzą obowiązkową konfigurację: udzielają wymaganych uprawnień systemowych i odbierają alarm testowy, potwierdzając działanie powiadomienia, dźwięku i wibracji.
3. Administrator szkoły nadaje nauczycielom uprawnienia do wysyłania i odwoływania alarmów.
4. Nauczyciel naciska przycisk w swoim widgecie. Serwer zleca rozesłanie komunikatu „Uwaga zagrożenie — ukryj się” do urządzeń przypisanych do szkoły.
5. Uczniowie otrzymują powiadomienie alarmowe. Aplikacja wykorzystuje dźwięk alarmowy i wibrację, z uwzględnieniem ograniczeń systemowych opisanych poniżej. Widgety uczniów aktualizują się, pokazując wyróżniony status **ALARM**, treść komunikatu i godzinę jego uruchomienia.
6. Odwołanie alarmu powoduje wysłanie osobnego powiadomienia „Alarm odwołany” oraz zlecenie aktualizacji widgetów do statusu **ALARM ODWOŁANY**, z godziną odwołania.

Założenia i zakres pierwszej wersji:

- Uczeń nie musi mieć otwartej aplikacji. Komunikaty odbiera system telefonu przez powiadomienia push.
- Zakładamy włączony telefon, internet oraz udzielone wymagane uprawnienia systemowe.
- Aplikacja ma jeden obowiązkowy tryb alarmowy. Uczeń nie wybiera sposobu sygnalizacji w aplikacji, a po zakończeniu konfiguracji nie musi niczego uruchamiać przy otrzymaniu alarmu.
- **Na iPhone’ach pierwsza wersja korzysta z powiadomień Time Sensitive.** Mogą one przechodzić przez tryb „Nie przeszkadzać” / Focus, jeśli użytkownik dopuszcza takie powiadomienia w systemie.
- **Pierwsza wersja na iPhone’ach nie omija trybu cichego i nie wymusza maksymalnej głośności.** Dźwięk jest odtwarzany z głośnością systemową, a wibracja wymaga jej włączenia w ustawieniach telefonu.
- Docelowym rozszerzeniem jest omijanie wyciszenia i maksymalna sygnalizacja alarmu. Na iPhone’ach wymaga to uzyskania uprawnienia **Critical Alerts** od Apple lub potwierdzenia działania rozwiązania opartego na **AlarmKit**. To rozszerzenie pozostaje poza pierwszą wersją.
- Nauczyciel ma widget do uruchamiania i odwoływania alarmów. Uczeń ma widget pokazujący ostatni znany status, godzinę zdarzenia i czas ostatniej aktualizacji.
- Aktualizacja widgetu może nastąpić później niż wyświetlenie powiadomienia, zależnie od działania systemu telefonu.
- Pierwsza wersja obejmuje termin ważności alarmu, historię zdarzeń oraz prosty panel administratora szkoły.









1. Sprawdź dokładnie czy technicznie jest to możliwe
2. Przygotuj stack technologiczny, Java + jakiś front, docker, gdzieś ten serwer hostować
3. Oszacuj ile realnie potrzeba czasu do uruchomienia pierwszej wersji w środkowisku produkcyjnym - liczy się czas
