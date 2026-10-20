# Plan następnych kroków — Android

## Implementacja integracji — 20.10.2026

W repozytorium jest już rzeczywisty onboarding przez API, bezpieczna sesja telefonu,
automatyczne przypisanie Pushy, test własnego telefonu oraz szkolny alarm testowy
z przyciskami nauczyciela i statusem ucznia. Dodano odwołanie, synchronizację
rewizji, natywny odbiór i potwierdzenia. Wymagane są aktualizacja backendu na Render
i nowe APK; poniższe starsze plany opisują wcześniejsze etapy prac.
[Aktualny zakres, wdrożenie i test](integracja-serwer.md).

## Aktualizacja wdrożenia — 20.10.2026

Backend i panel z hasłem oraz 2FA działają na **Render Web Service Free**;
baza to **Render Postgres Free**, w regionie Frankfurt. HTTPS obsługuje Render,
a Compose pozostaje środowiskiem lokalnym. [Konfiguracja](darmowy-hosting-testowy.md).
Najbliższy cel to integracja mobilnej ścieżki QR → API → Pushy z tym backendem.

## Ustalenie na następną sesję — 19.10.2026

Na prośbę użytkownika dalsza implementacja zostaje na następną sesję.
Najbliższy zakres: połączenie aplikacji mobilnej z prawdziwym API oraz przygotowanie
backendu do wdrożenia na serwerze. Poniższe ustalenie aktualizuje starszą kolejność etapów.

**Potwierdzony stan:** użytkownik wykonał dołączenie i rejestrację tokenu w Postmanie,
a następnie potwierdził odebranie testu na telefonie wysłanego ścieżką
backend w Dockerze → Pushy → Android. Backend ma autoryzowane API tokenu Pushy,
kolejkę testów z retry i wygasaniem oraz limity token bucket. Sama mobilka nadal
nie wykonuje automatycznie dołączenia ani rejestracji w naszym API.
Po świeżej instalacji odbiór Pushy trzeba świadomie włączyć w aplikacji.
Kolejka działa zdarzeniowo: uruchomienie po commicie, timery ponowień,
odzyskiwanie po starcie i błędach oraz nadzór workera przez healthcheck.
Bez zadań nie wykonuje cyklicznych zapytań do kolejki.

Następna sesja:

1. **Konfiguracja adresu API.** Jedno centralne źródło konfiguracji z adresami dla
   środowisk lokalnego, testowego i produkcyjnego, przekazywanymi przy uruchomieniu
   lub budowaniu aplikacji. Bez adresów zaszytych w ekranach i serwisach.
   Produkcja korzysta z HTTPS. Adres pochodzący z QR nie może dowolnie zmieniać
   serwera, któremu aplikacja wysyła kod dołączenia lub prywatny token.
2. **Rzeczywista ścieżka mobilna.** Skan QR, weryfikacja zaproszenia i danych szkoły
   oraz roli po stronie backendu, formularz nauczyciela, dołączenie, bezpieczny zapis
   tokenu API, odtworzenie szkoły po uruchomieniu. Przypisanie do szkoły wynika z API;
   produkcyjny przebieg nie korzysta z demonstracyjnych zaproszeń ani pozornego sukcesu.
3. **Automatyczne powiązanie Pushy.** Po świadomym włączeniu odbioru zapisać aktualny
   token telefonu w backendzie, obsłużyć ponowienie, rotację i reinstalację.
   Dopiąć opuszczenie szkoły z potwierdzeniem po 5 s oraz unieważnieniem dostępu
   i wyłączeniem trasy na serwerze. Klucz konta Pushy pozostaje wyłącznie w backendzie.
4. **Sprawdzenie wdrożenia backendu.** Zweryfikować HTTPS i proxy Render,
   połączenie z bazą, sekrety serwera, migracje zachowujące dane,
   kopie zapasowe wraz z odtworzeniem, healthchecki, monitoring i logowanie bez sekretów.
   Przygotować krótką instrukcję pierwszego wdrożenia, aktualizacji i wycofania wersji.
5. **Test całości na Renderze.** Na uruchomionym backendzie
   sprawdzić QR → API → zapis instalacji i tokenu → test Pushy na telefonie,
   również poza lokalną siecią. Podpis wydania Androida i konfiguracja środowiska
   mają umożliwiać powtarzalną budowę. Wdrożenie testowego odbioru nie oznacza jeszcze
   gotowego produkcyjnego systemu alarmów szkolnych — prawdziwe alarmy pozostają osobnym etapem.

Kryterium najbliższego etapu: nowa instalacja aplikacji przechodzi rzeczywiste
dołączenie i test powiadomienia bez ręcznego wykonywania żądań w Postmanie,
a zmianę środowiska obsługuje konfiguracja. Nie kupujemy hostingu ani nie wdrażamy
niczego w ramach samego zapisania tego planu.

## Dotychczasowy plan i dalsze etapy

Teraz budujemy wersję na Androida i sprawdzamy ją na Twoim telefonie. iOS wraca do zakresu po uruchomieniu Androida. Proponowany Flutter pozwoli wykorzystać wspólny interfejs i logikę przy późniejszej wersji na iPhone’a; integracje systemowe nadal wymagają pracy dla każdej platformy.

Gotowe są: panel właściciela systemu z hasłem i 2FA, tworzenie szkół i QR, podgląd tabel, API dołączania instalacji, migracje PostgreSQL, Docker i wdrożenie testowe na Renderze. Jest lokalna aplikacja mobilna; brakuje jej integracji z API, API alarmów i procesu wysyłającego powiadomienia.

Równolegle z pierwszym krokiem trzeba rozstrzygnąć kanał push na Androidzie. Google zabrania używania FCM do alarmów zagrożenia i innych zastosowań, których awaria może skutkować obrażeniami lub śmiercią. Wybór dostawcy i potwierdzenie dopuszczalności tego zastosowania poprzedzają implementację rzeczywistej wysyłki. Nie blokuje to QR ani dołączania do szkoły. [Dokumentacja FCM](https://firebase.google.com/docs/cloud-messaging/customize-messages/setting-message-priority#life_critical_use_cases).

1. **QR szkoły i API dołączania.**

   **Zaimplementowane.** W panelu administrator wybiera szkołę i rolę (`STUDENT` lub `TEACHER`), a następnie generuje kod i QR z terminem ważności. Domyślny czas ustawia `JOIN_CODE_TTL` w `.env`. `POST /api/devices/join` sprawdza kod i zapisuje instalację w `devices` z rolą odczytaną z zaproszenia w bazie. Telefon otrzymuje prywatny token tylko przy rejestracji; baza przechowuje jego hash. `GET /api/devices/me` odczytuje aktualne przypisanie instalacji. Są limity prób dołączania i osobne uwierzytelnianie telefonu, niezależne od sesji panelu. [Kontrakt API](api-urzadzen.md).

   Gotowe, gdy prawidłowy kod tworzy instalację w odpowiedniej szkole, a błędny lub wygasły kod jest odrzucany.

   Join nauczyciela wymaga dodatkowo imienia i nazwiska;
   osoba i instalacja są zapisywane w jednej transakcji. Na tym etapie zakładamy rejestrację
   nauczycieli w obecności administratora i ufamy podanym danym. Walidacja sprawdza format
   danych, a nie tożsamość. Uczniowie dołączają bez danych osobowych.

2. **Mała aplikacja Flutter na Twoim Androidzie.**

   **W trakcie.** Jest lokalny prototyp w `mobile`: ekran powitalny, rzeczywisty skaner QR,
   ręczne wpisanie kodu, obsługa uprawnienia aparatu oraz formularz nauczyciela z walidacją
   i checkboxem. Dwa jawne zaproszenia demonstracyjne pozwalają przejść całą ścieżkę UI.
   Dowolny inny kod o poprawnym formacie kończy się informacją o konieczności weryfikacji;
   aplikacja nie zgaduje szkoły ani roli. Nie ma jeszcze wywołań API, tokenów instalacji
   ani odbioru push. Lokalne dołączenie jest już zapisywane na telefonie: po restarcie
   otwiera się **Twoja szkoła**, a opuszczenie wymaga potwierdzenia po 5 sekundach.
   Jest automatyczna ocena konfiguracji zgód powiadomień,
   dostępu DND i lokalny test z rzeczywistym powiadomieniem Androida, dźwiękiem alarmowym
   oraz wibracją. Nie potwierdza on odbioru z serwera. Szczegóły: [aplikacja mobilna](../mobile/README.md).

   Przygotowujemy środowisko, APK i ekran skanowania QR lub ręcznego wpisania kodu. Po dołączeniu aplikacja pokazuje szkołę i status połączenia z API. Token zapisujemy w bezpiecznym magazynie urządzenia; użytkownik nie tworzy loginu ani hasła.

   Formularz dołączenia nauczyciela zawiera imię, nazwisko oraz checkbox „Potwierdzam
   poprawność podanych danych”. Przycisk „Dołącz” jest dostępny po uzupełnieniu poprawnych
   danych i zaznaczeniu checkboxa. Potwierdzenie pozostaje lokalnym stanem UI: nie jest
   wysyłane do API ani zapisywane w bazie. Backend nadal wymaga i waliduje imię oraz
   nazwisko dla kodu nauczyciela. Ten formularz jest do wdrożenia wraz z aplikacją mobilną.

   Gotowe, gdy skanujesz QR telefonem, widzisz swoją szkołę i odpowiadający jej rekord `devices` w panelu. [Przygotowanie Androida dla Fluttera](https://docs.flutter.dev/platform-integration/android/setup).

3. **Serwer testowy z trwałym adresem HTTPS.**

   **Uruchomiony na Renderze.** Backend i baza są osobnymi usługami Free we Frankfurcie. Publiczny adres i HTTPS zapewnia platforma; Compose służy do pracy lokalnej. Do sprawdzenia pozostają integracja telefonu przez LTE, limity za proxy, restart i wybudzanie. Darmowa baza wygasa po 30 dniach.

   Gotowe, gdy dołączenie działa z telefonu przez internet i HTTPS, a baza nie jest publicznie dostępna.

4. **Rejestracja push i indywidualny test powiadomienia.**

   Po rozstrzygnięciu kanału Android wdrażamy adapter dostawcy, rejestrowanie i aktualizowanie tokenu push oraz podstawowy worker outbox z ponowieniami i obsługą nieważnych tokenów. W aplikacji dodajemy zdalny test adresowany wyłącznie do tej instalacji. Aktualny lokalny ekran automatycznie ocenia konfigurację na podstawie ustawień Androida; opcjonalny test pozwala sprawdzić dźwięk i wibracje. Sam status konfiguracji nie potwierdza odebrania zdalnego powiadomienia.

   Gotowe, gdy test dociera przy aplikacji zamkniętej i zablokowanym ekranie; sprawdzamy też brak internetu, brak uprawnień i ustawienia telefonu. Przyjęcie wysyłki przez dostawcę nie jest potwierdzeniem odbioru na telefonie.

5. **Nauczyciele oraz start, odwołanie i ważność alarmów.**

   W panelu dodajemy nadawanie i odbieranie uprawnień nauczyciela oraz konfigurację kategorii alarmów — obecnie ta tabela jest pusta. API sprawdza rolę i szkołę instalacji. Uruchomienie i odwołanie zapisują historię wraz z zadaniami outbox w jednej transakcji. Powtórzone żądanie nie tworzy kolejnego alarmu. Aplikacja odczytuje aktualny stan i historię, rozróżniając odwołanie od wygaśnięcia.

   Gotowe, gdy nauczyciel uruchamia i odwołuje alarm dla swojej szkoły, uczeń otrzymuje osobne powiadomienia, a inna szkoła nie dostaje tych komunikatów.

6. **Widgety, test całego przebiegu i pilotaż.**

   Dodajemy widget ucznia ze stanem, godziną zdarzenia i ostatnią aktualizacją oraz widget nauczyciela z uruchamianiem i odwoływaniem. Natywną część Androida można pisać w Javie i połączyć z Flutterem. Zdarzenia dostają identyfikatory oraz kolejność, aby opóźniony komunikat nie przywrócił odwołanego alarmu. [Integracja Fluttera z kodem platformy](https://docs.flutter.dev/platform-integration/platform-channels).

   Przebieg nauczyciel–uczeń sprawdzamy na dwóch instalacjach: Twój telefon i emulator wystarczą do części testów, a odbiór push i zachowanie widgetów potwierdzamy na fizycznych telefonach. Przed pilotażem przygotowujemy kopie bazy i klucza 2FA, sprawdzamy odtworzenie oraz monitorujemy dostępność API i zaległe zadania wysyłki.

**Pierwszy kamień milowy:** QR w panelu → skan telefonem → instalacja przypisana do szkoły w bazie.

**Drugi kamień milowy:** po wyborze dopuszczonego kanału push nauczyciel uruchamia alarm, a drugi telefon odbiera go przy zamkniętej aplikacji.

Na etapie rozwoju uprawnieniami zarządza właściciel przez obecny panel globalny.
Oryginalne wymagania dla iOS pozostają zapisane w `docs/wymagania.md`.

## Do wdrożenia później: konta administratorów szkół

Status: **do zrobienia**, przed produkcyjną obsługą wielu szkół.

Obecny panel globalny jest panelem właściciela/twórcy systemu i zapewnia dostęp do wszystkich szkół oraz tabel.
Administrator szkoły otrzyma osobne konto przypisane do jednej szkoły i dostęp wyłącznie do jej danych oraz operacji.
Konto administratora szkoły będzie odrębne od roli `TEACHER` instalacji mobilnej.

- Właściciel systemu tworzy konto administratora szkoły i przypisuje je do konkretnej szkoły.
- Logowanie do panelu szkolnego wymaga hasła i 2FA, podobnie jak obecny panel globalny.
- Administrator widzi dane swojej szkoły, jej kody dołączenia, instalacje, nauczycieli i historię alarmów.
- W swojej szkole generuje kody QR, zatwierdza imienne przypisanie instalacji nauczycieli oraz nadaje i odbiera możliwość uruchamiania i odwoływania alarmów.
- Dołączenie nauczyciela już wymaga imienia i nazwiska w jednym żądaniu. Obecnie rejestracja opiera się na zaufaniu w obecności administratora; formalne zatwierdzanie przypisania przez panel szkoły pozostaje do dodania.
- Backend sprawdza przypisanie szkoły dla każdego odczytu i zapisu. Zmiana ID szkoły lub rekordu w żądaniu nie może dać dostępu do innej szkoły.
- Panel szkolny nie udostępnia globalnego podglądu tabel, kont innych administratorów ani konfiguracji systemu.

Kryterium gotowości: administrator szkoły A może zarządzać swoją szkołą, ale nie odczyta ani nie zmieni danych szkoły B również przez bezpośrednie żądania HTTP. Zatwierdzanie nauczycieli oraz rejestrowanie autorów alarmów muszą zachować powiązanie osoby, instalacji i szkoły.
