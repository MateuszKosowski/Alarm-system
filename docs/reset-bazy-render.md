# Reset testowej bazy AlarmSystem na Renderze

Stan kodu i dokumentacji sprawdzono **21 października 2026 r.**
Ten dokument opisuje procedurę; zapisanie go nie wykonuje resetu.

## Co zostanie usunięte

Reset poniżej usuwa cały schemat aplikacji `public`: szkoły, osoby, urządzenia,
kody QR, powiązania Pushy, alarmy, potwierdzenia, kolejkę, konfigurację 2FA
administratora oraz tabelę historii Flyway. Pozostają sama usługa PostgreSQL,
nazwa bazy, użytkownik i hasło. Konfiguracja Environment backendu i konto Pushy
pozostają bez zmian.

Telefony utracą dotychczasowy dostęp. Po kolejnym sprawdzeniu sesji przez
aktualną aplikację wrócą do ekranu dołączania. Trzeba ponownie utworzyć szkołę,
wygenerować QR i dołączyć. Reset bazy nie usuwa urządzeń z panelu dostawcy Pushy.

## Uporządkowany zestaw migracji

Podstawa zastępuje dawną historię `V1`–`V15`; obecny zestaw zawiera:

- `V1__create_schema.sql` tworzy 19 tabel aplikacji od razu w docelowej postaci,
  z kolumnami, ograniczeniami i indeksami;
- `V2__seed_dictionaries.sql` zapisuje role, platformy, dostawcę Pushy i kategorię
  alarmu testowego;
- `V3__mobile_state_outbox.sql` dodaje kolejkę cichych informacji o zmianie stanu.

Flyway utworzy dodatkowo swoją tabelę historii i zapisze w niej **trzy migracje**.
Na istniejącej bazie z obecnymi `V1` i `V2` wystarczy zwykłe wdrożenie: Flyway
wykona `V3` bez usuwania szkół, członkostw, alarmów i konfiguracji 2FA. Poniższy
reset służy wyłącznie świadomemu wyczyszczeniu danych lub przejściu ze starej historii.
Nie jest to aktualizacja zachowująca dane dawnych baz. **Przed uruchomieniem tej
wersji trzeba zresetować wszystkie używane bazy testowe ze starą historią**, w tym
lokalne bazy Compose, bazy testów integracyjnych oraz Render.

Backend ma pozostać zatrzymany od resetu do uruchomienia obrazu z tym zestawem.
Nie wznawiaj starego obrazu: odtworzyłby usuniętą historię `V1`–`V15`.
Nie uruchamiaj nowego `V1` przeciw istniejącej bazie: Flyway porównuje zapisane
sumy kontrolne. Nie usuwaj wyłącznie `flyway_schema_history`, pozostawiając tabele,
i nie używaj `repair` ani automatycznego baseline do omijania niezgodności.
[Wersjonowane migracje Flyway](https://documentation.red-gate.com/flyway/flyway-concepts/migrations/versioned-migrations).

Kopia starej bazy służy do powrotu do odpowiadającej jej starej wersji backendu;
jej przywrócenie nie przygotowuje bazy do nowego zestawu. Po przejściu na wdrożenie
z danymi przeznaczonymi do zachowania kolejne zmiany będą nowymi migracjami,
bez edycji zastosowanych plików początkowych.

## 1. Zatrzymaj backend

1. W Renderze otwórz **Web Service backendu**, nie usługę PostgreSQL.
2. Wyłącz automatyczne wdrożenia na czas operacji i zaczekaj na zakończenie
   ewentualnego trwającego wdrożenia.
3. W akcjach usługi, zwykle na dole **Settings**, wybierz **Suspend Service /
   Suspend Web Service** i zaczekaj, aż usługa rzeczywiście będzie zawieszona.
   Render udostępnia [operację Suspend Service](https://api-docs.render.com/reference/suspend-service-1).
4. Zatrzymaj również ewentualny lokalny backend lub dodatkowy worker, jeśli
   korzysta z tej samej bazy. Sama baza musi nadal działać.

Nie polegaj na uśpieniu po 15 minutach: zwykłe żądanie może wybudzić usługę.
Free nie udostępnia Shell/SSH ani skalowania usługi; poniższe polecenia uruchamiasz
na swoim komputerze. [Ograniczenia Free](https://render.com/docs/free).
**Maintenance Mode** jest funkcją płatnych usług i pozostawia proces aplikacji
uruchomiony, więc nie zastępuje zatrzymania naszego workera.
[Maintenance Mode](https://render.com/docs/maintenance-mode).

## 2. Przygotuj lokalne połączenie i kopię

Potrzebne są narzędzia klienta PostgreSQL **18**: `psql`, `pg_dump` i `pg_restore`.
Jeśli PowerShell ich nie znajduje, użyj pełnych ścieżek do ich plików `.exe`.
Wersję sprawdzisz przez `psql --version` i `pg_dump --version`.

W Renderze otwórz **PostgreSQL → Connect / Info**. Do połączenia z komputera
używaj **zewnętrznego hosta** z External Database URL, pola **Database** i
**Username**. Wewnętrzny host służy backendowi na Renderze. Nie wklejaj pełnego
URL z hasłem do czatu, repozytorium ani zrzutu ekranu. Zewnętrzne połączenie
wymaga TLS. [Połączenie z Render Postgres](https://render.com/docs/postgresql-creating-connecting).

W PowerShellu wpisz poniższe polecenia. Hasło zostanie podane dopiero w osobnym
monicie PostgreSQL, dzięki `-W`:

```powershell
$RenderResetHost = Read-Host 'Zewnetrzny hostname bazy z Render'
$RenderResetDatabase = Read-Host 'Dokladna nazwa z pola Database'
$RenderResetUser = Read-Host 'Username bazy, ten sam co DB_USERNAME backendu'
$env:PGSSLMODE = 'require'
$RenderResetBackupDir = Join-Path ([Environment]::GetFolderPath('MyDocuments')) 'AlarmSystem-backups'
New-Item -ItemType Directory -Path $RenderResetBackupDir -Force | Out-Null
$RenderResetBackup = Join-Path $RenderResetBackupDir ('alarm-before-reset-' + (Get-Date -Format 'yyyyMMdd-HHmmss') + '.dump')
pg_dump -h $RenderResetHost -p 5432 -U $RenderResetUser -d $RenderResetDatabase -W --format=custom --no-owner --no-acl --file=$RenderResetBackup
```

**Kontynuuj tylko, jeśli `pg_dump` zakończy się bez błędu** (`$LASTEXITCODE`
wynosi `0`). Sprawdź archiwum:

```powershell
pg_restore --list $RenderResetBackup
```

Lista powinna zawierać tabele aplikacji i `flyway_schema_history`. To kontrola
czytelności archiwum, nie pełny test odtworzenia; najpewniejszy test to odtworzenie
kopii w osobnej, pustej lokalnej bazie. Format custom obsługuje odtwarzanie przez
`pg_restore`. [Dokumentacja pg_dump](https://www.postgresql.org/docs/current/app-pgdump.html).

Zachowaj kopię poza repozytorium: zawiera dane i sekrety aplikacji. Render Free
nie zapewnia zarządzanego odzyskiwania; dokumentacja wskazuje lokalny `pg_dump`
jako sposób wykonania kopii takiej bazy.
[Backup Render Postgres](https://render.com/docs/postgresql-backups).

## 3. Zweryfikuj cel i wyczyść schemat

Połącz się z tą samą bazą:

```powershell
psql -X -h $RenderResetHost -p 5432 -U $RenderResetUser -d $RenderResetDatabase -W
```

Od tego miejsca są to polecenia **wewnątrz psql**, nie PowerShella:

```sql
\conninfo
SELECT current_database(), current_user;
SELECT nspname, pg_get_userbyid(nspowner) AS owner
FROM pg_namespace
WHERE nspname = 'public';
\dt public.*
```

Porównaj nazwę bazy, użytkownika i hosta z wybraną usługą Render. Zaloguj się
użytkownikiem właściciela bazy, którego używa backend jako `DB_USERNAME`.
Jeżeli brakuje uprawnień, nie zmieniaj losowo ról ani nie nadawaj dostępu
wszystkim; ustal właściwego właściciela.

**Następny blok trwale usuwa dane tej aplikacji po `COMMIT`.** Wykonuj go dopiero
po zatrzymaniu wszystkich korzystających z niej backendów i sprawdzeniu kopii:

```sql
\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout = '5s';
DROP SCHEMA public CASCADE;
CREATE SCHEMA public AUTHORIZATION CURRENT_USER;
REVOKE ALL ON SCHEMA public FROM PUBLIC;
COMMIT;
```

Właściciel nowego schematu zachowuje możliwość tworzenia tabel. W obecnym
wdrożeniu ten sam użytkownik wykonuje migracje i obsługuje aplikację. Przy
osobnej roli runtime trzeba przywrócić jej konkretne uprawnienia przed startem.
Nie dodawaj `GRANT ALL ... TO PUBLIC`. [CREATE SCHEMA](https://www.postgresql.org/docs/current/sql-createschema.html).

`CASCADE` usuwa tabele, sekwencje i pozostałe zależne obiekty, a zależności mogą
sięgać poza schemat. Ten wariant jest przeznaczony do naszej osobnej bazy
testowej, nie bazy współdzielonej z innymi aplikacjami. Jeśli polecenie się
nie powiedzie i sesja zostanie otwarta, wykonaj `ROLLBACK;`; bez udanego commitu
nie traktuj resetu jako zakończonego. [DROP SCHEMA](https://www.postgresql.org/docs/current/sql-dropschema.html).

Sprawdź stan przed ponownym startem:

```sql
SELECT to_regclass('public.flyway_schema_history');
SELECT tablename FROM pg_tables WHERE schemaname = 'public';
\q
```

Pierwsze zapytanie powinno zwrócić `NULL`, drugie zero wierszy. W PowerShellu
usuń zmienną TLS, jeśli nie chcesz pozostawiać jej dla innych połączeń:

```powershell
Remove-Item Env:PGSSLMODE
```

## 4. Odtwórz aplikację

1. Upewnij się, że wdrażany commit zawiera `V1__create_schema.sql`,
   `V2__seed_dictionaries.sql` i `V3__mobile_state_outbox.sql`. Nie wznawiaj starego obrazu.
   Wznów backend (**Resume Service**) i uruchom wdrożenie tego commita.
   Po resecie istniejącej usługi PostgreSQL nie zmieniaj `DB_URL`, `DB_USERNAME`
   ani `DB_PASSWORD`.
2. W logach sprawdź zakończenie Flyway i start aplikacji: powinny zostać wykonane
   **trzy migracje**, z końcową wersją **3**. Powstanie 20 tabel aplikacji oraz
   `flyway_schema_history`, a także słowniki i kategoria alarmu testowego.
   Backend nie tworzy szkół ani użytkowników testowych.
3. Zaloguj się dotychczasowym `APP_USER` i `APP_PASSWORD` z Environment.
   Konfiguracja 2FA była w bazie, więc przejdź ponowne dodanie Authenticatora.
4. Utwórz szkołę, nowe zaproszenia i dołącz telefonami. Stare QR i tokeny API
   już nie są ważne. Na koniec sprawdź powiadomienie testowe.
5. Włącz ponownie automatyczne wdrożenia, jeśli wcześniej były włączone.

## Alternatywa: usuń usługę PostgreSQL i utwórz nową

W panelu bazy Render można użyć **Delete Database**, a następnie utworzyć nową
bazę Free. To usuwa całą usługę; trzeba zaktualizować `DB_URL`, `DB_USERNAME`
i `DB_PASSWORD` backendu danymi nowej bazy. Publiczny adres samego backendu może
pozostać bez zmian. Render nie zachowuje backupów usuniętej usługi, więc kopię
trzeba pobrać wcześniej. [Usuwanie bazy](https://render.com/docs/postgresql-creating-connecting#deleting-your-database).

Do usunięcia tabel i historii obecnej aplikacji prostszy jest opisany reset
schematu: zachowuje połączenie i konfigurację usługi.
