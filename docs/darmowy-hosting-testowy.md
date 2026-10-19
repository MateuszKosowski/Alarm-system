# Darmowy hosting testowy AlarmSystem

Oferty sprawdzono **19 października 2026 r.**; wybór dostawcy i opis kodu
zaktualizowano **20 października 2026 r.** Preferencja właściciela: **jeden dostawca,
bez karty płatniczej i bez automatycznych dopłat**. Dopuszczalne są usypianie
i ograniczenia zasobów.

## Rekomendacja

Wybrany wariant do pierwszych testów: **Render Web Service Free + Render Postgres
Free**, na jednym koncie i w regionie Frankfurt. Darmowa baza wygasa po 30 dniach;
przed tym terminem trzeba zdecydować o dalszym utrzymaniu i wyeksportować potrzebne
dane. Render obsługuje Dockerfile, a HTTPS i adres aplikacji dostarcza platforma.
[Docker na Render](https://render.com/docs/docker),
[adres i port usługi](https://render.com/docs/web-services).

Backend i panel działają na Renderze od **20.10.2026**. Potwierdzono start,
migracje i logowanie z 2FA; baza `school-alarm-db` to PostgreSQL 18, Frankfurt, Free.
To potwierdza uruchomienie w planie 512 MB, lecz nie jest testem obciążeniowym
ani pomiarem pojemności systemu. Wariant **Render + Aiven** pozostaje alternatywą, jeśli
ważniejsza okaże się baza bez 30-dniowego terminu niż wspólny dostawca.

Render deklaruje dostęp bez karty dla prototypów. Aiven również pozwala utworzyć
bezpłatną bazę bez danych płatniczych. Wybieramy wyraźnie plany **Free**, bez
podpinania karty i bez uruchamiania płatnych dodatków.
[Render o bezpłatnym dostępie](https://render.com/articles/platforms-with-a-real-free-tier-for-developers-in-2026),
[Aiven Free](https://aiven.io/free-postgresql-database).

## Wymagania wynikające z kodu

| Element | Stan projektu | Znaczenie dla hostingu |
|---|---|---|
| Backend | Java 25, Spring Boot 4.1.1, własny wieloetapowy Dockerfile | Hosting musi uruchamiać dowolny kontener Linux; nie potrzebujemy natywnej obsługi tej wersji Javy. |
| Dane | PostgreSQL 18, Flyway, JPA/JDBC | Potrzebna jest osobna trwała baza. System plików usypianego kontenera nie zastępuje bazy. |
| Panel | Thymeleaf w tym samym backendzie | Jeden kontener obsłuży panel i API. |
| Push | Wywołania HTTPS do `api.pushy.me` | Nie trzeba uruchamiać własnego brokera MQTT ani publikować portu push na backendzie. |
| Kolejka | Zdarzenia po commicie, jednorazowe timery i odzyskiwanie po błędzie lub restarcie | Potrzebujemy czasu CPU również po odpowiedzi HTTP; pusta kolejka nie jest cyklicznie odpytywana. |
| Warunek pracy kolejki | Włączony outbox i skonfigurowany klucz Pushy | Bez klucza Pushy worker pomija pracę z bazą. |
| Pamięć | Compose ogranicza backend do 1 GB | Warianty 512 MB wymagają pomiaru i ustawień JVM. |
| Porty | Aplikacja 8080; Actuator 8081 | Platformowy healthcheck trzeba dopasować do portu HTTP aplikacji. |
| Stan w RAM | Sesje panelu i limitery żądań | Restart lub uśpienie zakończy sesję panelu i wyzeruje lokalny stan limiterów. |

Podstawa: `backend/pom.xml`, `backend/Dockerfile`, `compose.yaml`,
`backend/src/main/resources/application.properties`, `PushOutboxWorker.java`,
`PushOutboxRepository.java`, `SecurityConfiguration.java` i `PushyClient.java`.
Sprawdzono aktualne pliki robocze, także jeszcze niezatwierdzone zmiany integracji push.

## Porównanie hostingu kontenera

| Dostawca | Darmowa oferta i karta | Ograniczenie istotne dla nas | Ocena |
|---|---|---|---|
| **Render Free** | Bez karty; 512 MB RAM, 0,1 CPU | Usypia po 15 min bez ruchu; PostgreSQL jako osobna usługa na tym samym koncie | **Wybrany do próby**. [Zasoby](https://render.com/docs/compute-plans), [uśpienie](https://render.com/docs/free). |
| **Railway Free** | Kredyt 5 USD na maks. 30 dni, następnie 1 USD/mies. | Budżet zasobów, a nie cały miesiąc bezpłatnego backendu i bazy | Wygodny na krótkie eksperymenty. [Trial](https://docs.railway.com/pricing/free-trial). |
| **Back4app Containers** | Bez karty; 256 MB RAM, 0,25 CPU, 100 GB transferu | Mniej RAM niż Render; darmowy region USA | Słabe dopasowanie do obecnego Springa. [Cennik](https://www.back4app.com/pricing/container-as-a-service). |
| **SnapDeploy** | Bez karty; 512 MB RAM, 0,25 vCPU; do 4 kontenerów | 100 h/mies., 10 wdrożeń/dzień, sen po 15 min; baza osobno | Rezerwa do sporadycznych demonstracji. [Oferta](https://snapdeploy.dev/docker-hosting). |
| **Northflank Sandbox** | 2 usługi, 1 baza, 2 zadania; bez usypiania | Metoda płatności wymagana przed tworzeniem zasobów | Dobre dopasowanie do workera, ale odpada przy warunku bez karty. [Plan](https://northflank.com/pricing), [wymóg płatności](https://northflank.com/docs/v1/application/billing/pricing-on-northflank). |
| **Koyeb** | Istnieje instancja Free: 512 MB, 0,1 vCPU | Karta; blokada weryfikacyjna 29 USD; rejestracja domyślnie wybiera płatny Pro | Odpada przy naszym budżecie i sposobie rejestracji. [Instancje](https://www.koyeb.com/docs/reference/instances), [rozliczenia](https://www.koyeb.com/docs/faqs/pricing). |
| **Google Cloud Run** | Darmowy limit wykorzystania w systemie rozliczeń Google Cloud | Domyślnie CPU jest przydzielane tylko podczas żądania; nie pasuje do obecnego workera po odpowiedzi HTTP | Wymaga zmiany sposobu uruchamiania zadań lub innego rozliczenia. [CPU i tło](https://docs.cloud.google.com/run/docs/configuring/billing-settings), [konto rozliczeń](https://docs.cloud.google.com/free/docs/free-cloud-features). |
| **Oracle Always Free** | Darmowa VM; rejestracja z kartą | Własny Linux, możliwy brak pojemności i odzyskiwanie nieaktywnych VM | Najbliższe uruchomieniu całego Compose, ale poza naszym warunkiem. [Zasoby](https://docs.oracle.com/en-us/iaas/Content/FreeTier/freetier_topic-Always_Free_Resources.htm), [rejestracja](https://www.oracle.com/cloud/free/faq/). |
| **Fly.io / Heroku** | Fly.io: ograniczony trial; Heroku usunęło zwykłe darmowe zasoby | Brak docelowego darmowego utrzymania naszego zestawu | Pomijamy. [Fly.io](https://fly.io/docs/about/free-trial/), [Heroku](https://devcenter.heroku.com/changelog-items/2461). |

Railway liczy RAM po 10 USD/GB/mies. Przy hipotetycznym średnim zużyciu 512 MB
sama pamięć kosztowałaby około 5 USD/mies., przed CPU i bazą. To obliczenie
ilustracyjne, nie pomiar naszego procesu.
[Stawki Railway](https://docs.railway.com/pricing).

SnapDeploy ma dodatkowo limit **100 żądań/min na IP** na wspólnej domenie;
przekroczenie powoduje blokadę na 10 minut. Telefony w jednej szkolnej sieci mogą
dzielić publiczny IP. To kolejny powód, żeby nie wybierać go jako pierwszego.
[FAQ dostawcy](https://snapdeploy.dev/docs/faq).

Publiczne materiały Northflank potwierdzają liczbę darmowych usług i bazy, lecz
nie ustalają jednoznacznie wszystkich parametrów RAM, dysku i transferu Sandbox.
Nie przenoszę parametrów ich płatnych planów na plan darmowy.

Oracle podaje obecnie dla kont Always Free **2 OCPU i 12 GB RAM ARM**,
odpowiadające 1500 OCPU-h i 9000 GB-h miesięcznie. Nie należy opierać wyboru
na starych poradnikach obiecujących każdemu 4 OCPU i 24 GB. Na ARM trzeba też
zbudować obraz właściwej architektury.
[Aktualna dokumentacja Oracle](https://docs.oracle.com/en-us/iaas/Content/FreeTier/freetier_topic-Always_Free_Resources.htm).

## Porównanie baz danych

| Baza | Darmowy plan | Dopasowanie do aktualnej aplikacji |
|---|---|---|
| **Aiven PostgreSQL Free** | Bez karty; 1 GB RAM, 1 CPU, 1 GB dysku; do 20 połączeń; backupy; bez terminu końcowego | Alternatywa wymagająca drugiego dostawcy. [Limity](https://aiven.io/docs/products/postgresql/concepts/pg-free-tier). |
| **Neon Free** | Bez karty; 1 GB danych/projekt, 100 CU-h/mies./projekt | Możliwa alternatywa do krótkich sesji; trzeba kontrolować czas aktywności bazy. [Oferta z 2.10.2026](https://neon.com/blog/neon-free-plan-1-gb-per-project). |
| **Render Postgres Free** | 1 GB danych; ważność 30 dni | Wybrany wariant: jeden dostawca i prywatne połączenie z backendem. [Zasady](https://render.com/docs/free). |
| **Supabase Free** | 500 MB bazy; projekt może być pauzowany po tygodniu małej aktywności | Możliwy wariant zapasowy; dodatkowe funkcje nie są nam teraz potrzebne. [Limity](https://supabase.com/docs/guides/platform/billing-on-supabase), [pauzowanie](https://supabase.com/docs/guides/platform/free-project-pausing). |

Aiven ma istotny kompromis: **w Free nie wybieramy regionu ani chmury**.
Dostawca może je zmienić. Może również wyłączyć bazę bez ciągłej aktywności,
uprzedzając o tym; dokumentacja nie podaje stałego czasu tej bezczynności.
Nie jest to gwarancja nieprzerwanej pracy.
[Tworzenie bazy](https://aiven.io/docs/products/postgresql/get-started),
[warunki Free](https://aiven.io/docs/products/postgresql/concepts/pg-free-tier).

PostgreSQL 18 jest domyślną wersją nowych usług Aiven, co odpowiada lokalnej
wersji projektu. Dostępny wybór wersji trzeba sprawdzić podczas tworzenia usługi.
[Informacja Aiven](https://aiven.io/changelog/d5a0877d-f713-44e6-acc2-42e90ccc982a).

### Zużycie zasobów przy kolejce zdarzeniowej

Obecna implementacja nie odpytuje pustej kolejki co sekundę:

- Zapis zlecenia publikuje zdarzenie, które budzi dispatcher dopiero po commicie.
- Ponowienia, wygaśnięcia i dzierżawy mają konkretne terminy zapisane w bazie;
  dispatcher ustawia jednorazowy timer na najbliższy znany termin.
- Start backendu i błędy uruchamiają odzyskiwanie. Healthcheck nadzoruje stan
  workera w pamięci; samo sprawdzanie stanu dispatchera nie odczytuje kolejki.
- Pozostałe mechanizmy, np. kontrola połączeń z bazą i healthcheck datasource,
  również mogą wpływać na aktywność zarządzanej bazy. Brak pollingu outbox nie
  oznacza automatycznie braku wszystkich zapytań aplikacji.
- W Neon 100 CU-h przy rozmiarze 0,25 CU daje 400 aktywnych godzin. Trzeba mierzyć
  rzeczywistą aktywność bazy, zamiast zakładać ciągłą pracę z powodu workera.

Parametry Neona: [aktualna oferta](https://neon.com/pricing).

## Co dokładnie ogranicza Render Free

- **750 godzin aktywności na workspace miesięcznie**; to wspólna pula.
- Sen po **15 minutach bez ruchu przychodzącego**; wybudzenie według Render trwa
  około minuty. Nie jest to zmierzony czas startu naszego Springa.
- Brak trwałego dysku kontenera. Oddzielny Render Postgres zachowuje dane przy
  restarcie backendu, lecz jego darmowy plan wygasa po 30 dniach.

Źródło: [Render Free](https://render.com/docs/free).

Ponadto workspace Hobby ma **5 GB transferu wychodzącego/mies.**; zalicza się
również komunikacja inicjowana do zewnętrznej bazy i API Pushy. Bez metody
płatności przekroczenie zatrzymuje usługi do kolejnego miesiąca.
[Transfer i zachowanie po przekroczeniu](https://render.com/docs/outbound-bandwidth).

Buildy mają osobną pulę **500 minut/mies.** Po wyczerpaniu bez karty nowe buildy
są zatrzymane; dotychczas wdrożony obraz może dalej działać. Budowanie odbywa się
na osobnych zasobach, więc limit 512 MB uruchomionej aplikacji nie ogranicza
pamięci procesu kompilacji Maven.
[Build pipeline](https://render.com/docs/build-pipeline).

Nie ma tu prostego przelicznika „X requestów za darmo”. W praktyce pilnujemy
RAM, CPU, godzin, transferu i minut budowania. Nie zalecam sztucznego
podtrzymywania aktywności: dla naszych testów sen ogranicza zużycie backendu
oraz odpytywanie zewnętrznej bazy.

## Konfiguracja wdrożenia na Render

1. **Render Postgres Free**, PostgreSQL 18, Frankfurt. Backend używa wewnętrznego
   hosta i dokładnej nazwy z pola **Database**, wraz z użytkownikiem i hasłem.
2. **Render Web Service / Docker / Free**, repozytorium projektu, gałąź `main`.
   Root Directory: `backend`; Dockerfile Path: `./Dockerfile`; Docker Build Context: `.`.
3. Region **Frankfurt**, ten sam co baza, umożliwia połączenie wewnętrzne.
4. Konfiguracja i sekrety są ustawione w Environment backendu, według tabeli poniżej.
   Render uruchamia kontener backendu i obsługuje publiczne HTTPS; PostgreSQL jest
   osobną usługą. Compose pozostaje opisem środowiska lokalnego.
5. Aplikacja nasłuchuje na `0.0.0.0:10000`. Wstępny Health Check Path to `/login`;
   Actuator pozostaje na osobnym porcie `8081`. Start i logowanie z 2FA są potwierdzone;
   testy obciążenia, restartu, wybudzania i całej drogi push pozostają do wykonania.

Podstawa konfiguracji: [Dockerfile i kontekst](https://render.com/docs/blueprint-spec),
[regiony](https://render.com/docs/regions),
[połączenia z Render Postgres](https://render.com/docs/postgresql-creating-connecting).

| Ustawienie | Wartość lub sposób wyboru |
|---|---|
| `DB_URL` | Adres **JDBC** `jdbc:postgresql://HOST_WEWNETRZNY:5432/NAZWA_BAZY_Z_RENDER?sslmode=require`; nie zwykły URI `postgres://`. Nazwę skopiować z pola **Database**, nie Name; może zawierać dopisek. Wewnętrzne certyfikaty Render nie obsługują `verify-full`. |
| `DB_USERNAME`, `DB_PASSWORD` | Dane bazy Render; jako sekrety. |
| `APP_USER`, `APP_PASSWORD` | Osobne dane panelu testowego. |
| `ADMIN_MFA_ENCRYPTION_KEY` | Stały klucz wdrożenia; przy przenoszeniu istniejącej bazy zachować odpowiadający jej klucz. |
| `PUSHY_SECRET_API_KEY` | Sekret Pushy, gdy sprawdzamy wysyłkę. Jego koszty i limity są oddzielne od hostingu. |
| `SERVER_PORT` | Np. `10000`, zgodnie z domyślnym portem Render. |
| `ADMIN_COOKIE_SECURE` | `true` dla publicznego HTTPS. |
| `SERVER_FORWARD_HEADERS_STRATEGY` | `framework`, po sprawdzeniu zaufanych nagłówków proxy i działania limitera IP. |
| `JAVA_TOOL_OPTIONS` | Do próby 512 MB rozważyć `-Xms64m -Xmx256m -XX:+ExitOnOutOfMemoryError`; to punkt startowy do pomiarów. |
| `SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE` | Rozważyć `3`–`5`, aby ograniczyć pamięć i liczbę połączeń przy małym obciążeniu. |
| `PUSH_OUTBOX_RECOVERY_BACKOFF` | Domyślnie `5s`; timer odzyskiwania uruchamia się po błędzie, bez cyklicznego pollingu pustej kolejki. |

Na Render ustawiamy bezpośrednio `JAVA_TOOL_OPTIONS`; nazwa
`BACKEND_JAVA_TOOL_OPTIONS` jest jedynie zmienną naszego Compose.
Analogicznie `BACKEND_MEMORY_LIMIT` nie zmienia zasobów planu Render.

### Sprawdzenia rozstrzygające, czy wariant pasuje

- Start w 512 MB, migracje Flyway i stabilność pamięci po logowaniu, MFA,
  utworzeniu szkoły, dołączeniu urządzenia oraz teście push.
- Platformowy healthcheck: obecny Actuator jest na 8081, a Render sprawdza port
  HTTP aplikacji. Najprostszy wstępny wariant to TCP albo `/login`; docelowo
  ograniczony endpoint gotowości na porcie aplikacji.
- Cykl testu push z LTE: zapis zadania, przyjęcie przez Pushy i odczyt stanu.
  Przyjęcie przez dostawcę nie dowodzi dostarczenia na telefon.
- Wybudzenie po ponad 15 minutach: czas odpowiedzi, ponowne logowanie do panelu,
  trwałość danych i ponowna praca workera.
- Zużycie transferu przy włączonym workerze. Render może ograniczać także
  nietypowo intensywną komunikację inicjowaną do usług zewnętrznych.
- Prywatne połączenie z bazą we Frankfurcie oraz procedura eksportu danych
  i dalszego utrzymania przed końcem 30-dniowego planu bazy.

Źródła platformy: [healthcheck](https://render.com/docs/health-checks),
[wychodzące adresy IP](https://render.com/docs/outbound-ip-addresses).

Żądanie testowe może obudzić Render, po czym backend zapisze zadanie i worker
je obsłuży. Sama obecność zadania w bazie nie wybudza kontenera. To wystarczy
do ręcznych prób API/push, ale pomiar obejmujący sen nie odzwierciedla opóźnień
przyszłego stale działającego systemu alarmowego.

## Decyzja na dziś

**Render Free + Render Postgres Free** jest wybranym wariantem pierwszych testów
przy jednym dostawcy. **Render + Aiven/Neon** pozostaje alternatywą, jeżeli zmieni
się priorytet dotyczący wspólnego konta lub terminu ważności bazy. Jeżeli backend nie zmieści się
w 512 MB, nie ma potwierdzonego w tym porównaniu równie prostego wariantu
bez karty, który dawałby więcej RAM na stały kontener naszej aplikacji.

Backend, baza i panel z 2FA są uruchomione. Przed szerszymi testami pozostają
pomiary oraz sprawdzenia wymienione powyżej. Starsze porównania VPS zachowano
jako research; konfiguracja samodzielnego hostowania nie jest częścią projektu.
