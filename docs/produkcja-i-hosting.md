# Środowisko serwerowe i gotowość do produkcji

Stan kodu i ofert sprawdzony: **17 października 2026 r.**

## Co robimy teraz

Można już uruchomić publiczny serwer **testowy** z HTTPS. Następny cel to połączenie
telefonu z API i rzeczywiste dołączenie instalacji do szkoły. Obecna aplikacja
zapamiętuje przypisanie lokalnie; nie komunikuje się z backendem i nie odbiera push.

Limitowanie żądań należy przygotować i sprawdzić **przed wystawieniem API do
internetu**. Logikę testujemy lokalnie, a konfigurację adresu klienta, proxy i progi
sprawdzamy ponownie na docelowym serwerze. Nie czekamy z tym na rzeczywistych uczniów.

Serwer testowy nie oznacza gotowości do obsługi rzeczywistych alarmów. Na początek
wystarczy jedna VM Linux z Docker Compose: Caddy, backend i PostgreSQL.
Celowałbym w **2 vCPU, 4 GB RAM i 40–60 GB SSD/NVMe**. To punkt startowy do testów,
nie deklaracja pojemności produkcyjnej. Obraz aplikacji najlepiej budować lokalnie
lub w CI i wdrażać gotowy; kompilacja Javy na VM konkuruje o pamięć z bazą i aplikacją.

## Zabezpieczenia, które już są

Poniższe parametry to domyślne wartości kodu i `.env.example`, a nie odczyt sekretów
z lokalnego `.env`.

| Obszar | Obecny stan |
|---|---|
| Dołączanie urządzeń | Token Bucket na IP: pojemność 60 tokenów, uzupełnianie jednego co sekundę; `429` i `Retry-After`. |
| Hasło panelu | Token Bucket: pojemność 20 na IP / 10 na IP + konto / 30 na konto; pojedynczy token wraca co 15 / 30 / 10 sekund. Wszystkie limity sprawdzane atomowo. |
| Authenticator | Token Bucket na konto: pojemność 5, jeden token co minutę. |
| Token instalacji | 32 losowe bajty; baza przechowuje hash tokenu. Szkoła i rola wynikają z bazy. |
| Panel | Hasło i TOTP, CSRF, CSP, timeout sesji, cookies `HttpOnly` i `SameSite=Strict`. Nakładka HTTPS ustawia także `Secure`. |
| Sieć serwera | `compose.server.yaml` usuwa publikację portów backendu i PostgreSQL. Publiczny jest Caddy na 80/443. |
| Kontenery | Backend działa bez roota, ma healthcheck, limit pamięci i łagodne zamykanie; usługi mają restart i baza trwały wolumen. |

Wiadra startują pełne i uzupełniają się pojedynczymi tokenami, bez cyklicznego resetu.
Stan jest przechowywany w pamięci jednej instancji i znika przy restarcie.
Przy jednym backendzie można od tego zacząć. Kilka instancji wymaga wspólnego
budżetu limitów, jeżeli mają obowiązywać dla całego wdrożenia.

Implementacja: [limiter dołączania](../backend/src/main/java/pl/schoolalarm/backend/security/DeviceJoinAttemptLimiter.java),
[filtr dołączania](../backend/src/main/java/pl/schoolalarm/backend/security/DeviceJoinAttemptFilter.java),
[limiter panelu](../backend/src/main/java/pl/schoolalarm/backend/security/AdminAttemptLimiter.java),
[nakładka serwerowa](../compose.server.yaml).

## Przed publicznym udostępnieniem serwera testowego

- [ ] Wybrać VM, aktualnie wspierany Linux, region, publiczny IPv4 oraz domenę lub subdomenę.
      Dla prostoty: Ubuntu 24.04 LTS, bez panelu hostingowego i dodatkowych usług zarządzanych.
- [ ] Włączyć 2FA konta u dostawcy; SSH na klucz, ograniczyć dostęp administracyjny,
      ustawić aktualizacje systemu i zapisać sposób odzyskania dostępu przez konsolę dostawcy.
- [ ] Ustawić firewall i sprawdzić porty z innej sieci. Publiczne TCP 80/443,
      UDP 443 tylko dla HTTP/3, SSH według przyjętych ograniczeń. PostgreSQL 5432,
      backend 8080 i Actuator 8081 nie mogą być publiczne.
- [ ] Uruchomić oba pliki Compose: `compose.yaml` oraz `compose.server.yaml`,
      z wersją Compose obsługującą `!reset`. Sprawdzić HTTPS, przekierowanie z HTTP
      i odnawianie certyfikatu przez Caddy.
- [ ] Przygotować osobny serwerowy `.env`: nowe losowe hasła, `APP_DOMAIN`,
      `ACME_EMAIL`, stały `ADMIN_MFA_ENCRYPTION_KEY`. Bez sekretów w Git i logach;
      plik dostępny tylko dla administratora wdrożenia.
- [ ] Sprawdzić przez HTTPS logowanie, TOTP, CSRF i cookies `Secure`.
- [ ] Zweryfikować limity przez Caddy: poprawny adres klienta oraz brak możliwości
      obejścia limitów podrobionymi `Forwarded` / `X-Forwarded-For`.
      Backend ma być dostępny wyłącznie przez zaufane proxy.
- [ ] Ustalić limity rozmiaru JSON, czasu obsługi i współbieżności oraz ochronę
      pozostałego API przed nadużyciem. Obecnie nie ma ogólnego limitu wszystkich endpointów.
- [ ] Dobrać limit dołączania do szkolnego Wi-Fi. Wiele telefonów może mieć ten sam
      publiczny IP, więc pojemność 60 i tempo 1 token/s mogą utrudnić wspólne dołączanie klas.
- [ ] Ustawić rotację logów oraz zewnętrzne sprawdzanie dostępności z powiadomieniem
      o awarii. Healthcheck kontenera sam nie powiadamia operatora.
- [ ] Przeprowadzić test połączenia telefonu przez internet, np. przez LTE,
      oraz kontrolowany restart VM i kontenerów.
- [ ] Ustalić koszt po zakończeniu próby, sposób anulowania oraz termin migracji
      lub dalszego opłacenia usługi. Alert kosztowy nie jest twardym limitem wydatków.

Samo skonfigurowanie UFW nie dowodzi zamknięcia portów opublikowanych przez Docker:
reguły Dockera mogą ominąć filtrowanie UFW. Dlatego ograniczamy publikację portów
i sprawdzamy dostęp z zewnątrz. [Dokumentacja Docker](https://docs.docker.com/engine/network/packet-filtering-firewalls/#docker-and-ufw).

Limity żądań są jednym elementem ochrony zasobów; potrzebne są również ograniczenia
rozmiaru danych, czasu i wykonywanej pracy. [OWASP API4](https://api-security.owasp.org/editions/2023/en/0xa4-unrestricted-resource-consumption/).

## Przed danymi prawdziwej szkoły i pilotażem alarmów

- [ ] Automatyczna, szyfrowana kopia bazy **poza VM**, ustalona retencja oraz alarm
      po nieudanym backupie. Osobno zabezpieczyć klucz szyfrowania MFA i inne sekrety.
- [ ] Odtworzyć bazę i MFA na czystym środowisku. Ustalić dopuszczalną utratę danych
      oraz czas przywracania. Snapshot u tego samego dostawcy jest dodatkowym zabezpieczeniem.
- [ ] Rozdzielić użytkownika PostgreSQL aplikacji od konta inicjalizującego bazę
      i uprawnień migracyjnych. Obecnie backend używa konta startowego PostgreSQL.
- [ ] Testy przed wdrożeniem, wersjonowane obrazy oraz procedura wycofania wersji.
      Dockerfile obecnie buduje z `-DskipTests`; samo zbudowanie obrazu nie uruchamia testów.
- [ ] Kontrolowane migracje Flyway, kopia przed zmianami i plan zgodności poprzedniej
      wersji aplikacji z bazą. Na serwerze z realnymi danymi nie przepisujemy wykonanych
      migracji i nie resetujemy wolumenów jak w lokalnym środowisku rozwojowym.
- [ ] Monitoring błędów API, opóźnień, pamięci, dysku, backupów i wieku najstarszych
      zadań outbox; ustalona osoba reagująca na awarie oraz procedura incydentu.
- [ ] Rejestracja i aktualizacja tokenu push, bezpieczny magazyn tokenu API na telefonie,
      unieważnianie instalacji i odebranie uprawnień nauczycielowi. Opuszczenie szkoły
      musi ostatecznie zmieniać przypisanie także w backendzie.
- [ ] API uruchamiania i odwoływania alarmu oraz worker outbox. Obecnie są schematy
      tabel, ale te funkcje i wysyłka nie są jeszcze wdrożone.
- [ ] Autoryzacja według szkoły i roli, izolacja szkół, idempotencja startu i odwołania,
      kolejność zdarzeń, ważność i odrzucanie przeterminowanych komunikatów.
- [ ] Oddzielne limity dla alarmów i odwołań, z priorytetem dla poprawnych operacji.
      Nie wolno bez testów objąć ich niskim wspólnym limitem na IP, który zużyje cała szkoła.
- [ ] Sprawdzona kolejka: retry z ograniczeniami, obsługa nieważnych tokenów,
      wygaszanie zadań i rozróżnienie przyjęcia przez dostawcę od odbioru na urządzeniu.
- [ ] Testy na fizycznych telefonach: tło, zamknięcie procesu, blokada ekranu,
      wyciszenie, DND, oszczędzanie energii, zmiana sieci, offline i cofnięcie zgód.
- [ ] Test obciążenia odpowiadający jednoczesnemu alarmowi dla docelowej liczby
      urządzeń. Dopiero wynik pozwoli dobrać pojemność infrastruktury.
- [ ] Uzgodnione zasady dostępu do danych, retencji i usuwania, informacja o prywatności
      oraz role i odpowiednie umowy ze szkołą i dostawcami przetwarzającymi dane.
      [UODO o usługach infrastruktury i powierzeniu](https://www.uodo.gov.pl/pl/673/4488).
- [ ] Ustalony poziom dostępności. Jedna VM z bazą jest pojedynczym punktem awarii;
      redundancję i odtwarzanie dobieramy do wymagań prawdziwego wdrożenia szkolnego.

Przed rzeczywistymi alarmami trzeba rozstrzygnąć zgodny z warunkami dostawcy kanał
push. Google wprost wyklucza użycie FCM do emergency alerts i innych zastosowań,
których awaria może spowodować obrażenia lub śmierć. Samo uruchomienie serwera tego
nie rozwiązuje. [FCM — Life critical use cases](https://firebase.google.com/docs/cloud-messaging/customize-messages/setting-message-priority#life_critical_use_cases).

## Hosting sprawdzony 17.10.2026

Poniższe propozycje służą wyborowi miejsca wdrożenia. Nie utworzono kont,
nie zamówiono usług ani nie zaakceptowano płatnych zobowiązań.

Rozszerzony research push Android/iOS i instrukcja pierwszego wdrożenia:
[hosting, push i pierwsze wdrożenie](hosting-push-i-pierwsze-wdrozenie.md).

### RapidDC VPS NVMe Rapid — aktualna propozycja prostego miesięcznego testu

- **2 vCPU, 4 GB RAM, 50 GB NVMe, publiczny IPv4**, dane w Polsce.
- Regularnie **49,19 zł brutto/mies.**; kod `PROMONVME20` daje **39,35 zł brutto**
  za pierwszy miesiąc przy wybranym rozliczeniu miesięcznym. Potem cena regularna.
- Potwierdzić dostępność i wersję Ubuntu 24.04 LTS przed płatnością; strona pokazuje
  Ubuntu i możliwość ISO, ale publicznie nie odsłania listy wersji.
- Nie potwierdzono darmowego testu VPS. Firewall ustawiamy samodzielnie.

Źródła: [oferta](https://rapiddc.pl/serwery-vps-nvme),
[formalny cennik](https://rapiddc.pl/templates/HostHub_PL/regulaminy/Cennik_i_Warunki_swiadczenia_uslugi_VPS_NVMe_04_03_2026.pdf),
[lokalizacja danych](https://rapiddc.pl/o-nas).

### OVH Public Cloud — propozycja na pierwszy miesiąc testów

- Pierwszy projekt: **1000 zł kredytu na 30 dni**. Voucher trzeba aktywować przy tworzeniu
  projektu; dotyczy Public Cloud, a nie zwykłej oferty VPS.
- Dostępny region **Warszawa**; konkretny model instancji wybieramy według dostępności.
  Wybrać Linux, co najmniej 4 GB RAM, dysk i publiczny IPv4.
- Wymagana ważna metoda płatności. Po wygaśnięciu próby lub wyczerpaniu kredytu
  działające zasoby są płatne. Trzeba pilnować również dysków, IP i backupów.
- Cennik Public Cloud zmienił się 1.10.2026: dla wskazanych w nim usług IPv4 i dysk
  mogą być osobnymi pozycjami. Nie przenosić wprost starej ceny samej instancji na całość.
- To dobry wybór, jeśli priorytetem jest dłuższa próba bez wydawania środków w ramach
  kredytu. Zwykły VPS daje prostszy stały abonament po testach.

Źródła: [próba i warunki](https://www.ovhcloud.com/pl/public-cloud/free-trial/),
[regiony instancji](https://www.ovhcloud.com/pl/public-cloud/virtual-instances/),
[aktualny cennik](https://www.ovhcloud.com/pl/public-cloud/prices/).

### NODEA KVM NVMe — zwykły VPS w Polsce z krótką próbą

- Fizyczna lokalizacja: **Gdynia, GAC133**.
- `VM.NVME_0.00`: **1 vCPU, 4 GB RAM, 45 GB NVMe, 40,59 zł brutto/mies.**
- Większy `VM.NVME_0.25`: **2 vCPU, 7,5 GB RAM, 90 GB, 81,18 zł brutto/mies.**
- Dostawca reklamuje **24 godziny bezpłatnego testu**, po zgłoszeniu w uwagach zamówienia.
- Mały wariant nadaje się do początkowych testów przy budowaniu obrazu poza VM.
  Przy zamówieniu potwierdzić dostępność, aktualny wspierany Linux i publiczny IPv4.
  Publiczna lista systemów na stronie zawiera starsze obrazy, więc nie zakładamy,
  że wymieniony tam Ubuntu 20.04 jest właściwym nowym systemem na 2026 r.
- W ponownej kontroli link zamówienia prowadził do hostingu DirectAdmin,
  a nie VPS. Przed wyborem potrzebny kontakt z dostawcą; nie jest to obecnie
  rekomendowana najprostsza ścieżka samodzielnego zakupu.

Źródło: [NODEA KVM NVMe — parametry, cena, lokalizacja i test](https://nodea.pl/vps-kvm-nvme).

### OVH VPS-1 — tania opcja, gdy będzie dostępny Linux w Polsce

- Oferta: **2 vCPU, 4 GB RAM, 40 GB NVMe, od 20,07 zł brutto/mies.**
- Link z ceny „od” prowadzi do wariantu `pricing=upfront12`; nie jest to potwierdzona
  cena umowy na jeden miesiąc. Sprawdzić całkowitą płatność z góry i odnowienie.
- Podczas sprawdzania publiczne API OVH zwróciło dla `vps-2027-model1` w WAW
  `linuxStatus=out-of-stock`. Dla modeli 2 i 3 również zwróciło brak Linuxa w WAW,
  mimo ogólnego `status=available`. Nie przedstawiam ich jako od razu dostępnego
  serwera Linux w Polsce. Dostępność zmienia się i wymaga ponownego sprawdzenia.

Źródła: [cennik VPS](https://www.ovhcloud.com/pl/vps/),
[konfigurator ceny z płatnością z góry](https://www.ovhcloud.com/pl/vps/configurator/?planCode=vps-2027-model1&pricing=upfront12),
[publiczne API dostępności VPS-1](https://eu.api.ovh.com/v1/vps/order/rule/datacenter?ovhSubsidiary=PL&planCode=vps-2027-model1).

### Pozostałe sprawdzone oferty

- **Aruba Cloud:** polska oferta pokazuje 50 zł kredytu po wniosku i weryfikacji
  oraz VPS O2A4 Linux 2 vCPU / 4 GB / 40 GB z IPv4 za 36,89 zł brutto/mies.
  PL1 to Warszawa, ale publiczne strony nie potwierdzają jednoznacznie możliwości
  nowego zamówienia tego konkretnego planu w PL1. Wymaga sprawdzenia w panelu.
  [Próba](https://www.arubacloud.pl/przetestuj-za-darmo.aspx),
  [cennik](https://www.arubacloud.pl/cloud-computing/cloud-pro-cennik.aspx),
  [lokalizacje](https://www.arubacloud.pl/zaplecze-techniczne.aspx).
- **Mikrus:** aktualna oferta podaje serwery w Finlandii i współdzielony IPv4.
  Darmowy FROG ma 256 MB RAM / 3 GB dysku; nie odpowiada naszemu zestawowi Java,
  PostgreSQL i Docker Compose ani założeniu serwera w Polsce. [Oferta](https://mikr.us/).

## Proponowana decyzja

Jeśli wolimy prosty miesięczny VPS: **RapidDC VPS NVMe Rapid na jeden miesiąc**,
po sprawdzeniu systemu, dostępności i kwoty w koszyku. Jeśli priorytetem jest
dłuższy test w ramach darmowego kredytu: **OVH Public Cloud, Warszawa,
z voucherem pierwszego projektu**, po potwierdzeniu kredytu i sumy kosztów w panelu.
OVH VPS pozostaje tańszą opcją do ponownego sprawdzenia, gdy pojawi się dostępność
Linuxa w Polsce. NODEA wymaga wyjaśnienia nieprawidłowego linku zamówienia.

Do każdej opcji dochodzą ustalony adres DNS/domena oraz kopie poza VM.
Przed uruchomieniem danych realnej szkoły trzeba wykonać odpowiednią część listy
powyżej; samo opłacenie serwera nie zmienia stanu gotowości aplikacji.
