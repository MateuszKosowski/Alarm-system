# Hosting, push i pierwsze wdrożenie AlarmSystem

Research sprawdzony **17.10.2026**. Ceny i dostępność trzeba ponownie sprawdzić
w koszyku przed płatnością. To instrukcja pierwszego środowiska testowego;
gotowość do prawdziwych alarmów opisuje [lista produkcyjna](produkcja-i-hosting.md).

Uzupełnienie **18.10.2026**: systemowe kanały push Androida i zakres ich dostępności.

## Rekomendacja hostingu

Na pierwszy miesiąc wybrałbym **RapidDC, VPS NVMe Rapid**: 2 vCPU, 4 GB RAM,
50 GB NVMe, publiczny IPv4. Cena regularna: **49,19 zł brutto/mies.**;
z kodem `PROMONVME20` pierwszy miesięczny okres kosztuje **39,35 zł brutto**.
Promocja dotyczy pierwszego wybranego okresu, potem wraca cena regularna.
Wybieramy rozliczenie miesięczne. Dostawca deklaruje dane w Polsce.
[Oferta i promocja](https://rapiddc.pl/serwery-vps-nvme),
[cennik](https://rapiddc.pl/templates/HostHub_PL/regulaminy/Cennik_i_Warunki_swiadczenia_uslugi_VPS_NVMe_04_03_2026.pdf),
[lokalizacja](https://rapiddc.pl/o-nas).

To mój dobór parametrów do testów, nie wynik benchmarku. Budujemy obraz na naszym
komputerze, żeby kompilacja nie konkurowała z bazą o RAM serwera. Dopiero pomiary
alarmu dla docelowej liczby telefonów pozwolą dobrać środowisko szkolne.

Publiczna oferta RapidDC pokazuje Ubuntu, ale nie jego wersję. Przed płatnością
potwierdzamy **Ubuntu 24.04 LTS, x86_64** i dostępność maszyny. Jest też instalacja
z ISO przez obsługę. VPS wymaga własnej konfiguracji firewalla. Nie potwierdziłem
darmowego okresu próbnego tej usługi. [FAQ dostawcy](https://rapiddc.pl/serwery-vps-nvme).

Jeśli priorytetem jest próba bez wydawania środków: **OVH Public Cloud** oferuje
1000 zł kredytu na 30 dni dla pierwszego projektu. Potrzebna jest metoda płatności,
a po próbie działające zasoby są płatne. W Warszawie dostępna jest rodzina
Discovery; konkretną instancję i pełny koszt sprawdzamy w panelu. To bardziej
złożone rozliczenie od miesięcznego VPS. Voucher nie dotyczy zwykłego OVH VPS.
[Warunki próby](https://www.ovhcloud.com/pl/public-cloud/free-trial/),
[regiony](https://www.ovhcloud.com/pl/public-cloud/regions-availability/).

Tańszy OVH VPS ma cenę „od” z płatnością za rok z góry; podczas researchu Linux
w Warszawie był niedostępny dla modeli 1–3. NODEA ma atrakcyjną ofertę i deklaruje
24 h próby, ale jej przycisk zamówienia prowadził do hostingu DirectAdmin.
Aruba ma ofertę 4 GB, lecz nie potwierdziłem zamówienia tego planu w PL1.
Dlatego tych opcji nie wybieram jako najprostszej ścieżki dzisiaj.
[OVH VPS](https://www.ovhcloud.com/pl/vps/),
[stock VPS-1](https://eu.api.ovh.com/v1/vps/order/rule/datacenter?ovhSubsidiary=PL&planCode=vps-2027-model1),
[NODEA](https://nodea.pl/vps-kvm-nvme),
[Aruba](https://www.arubacloud.pl/oferta-virtual-private-server.aspx).

## Co działa na serwerze, a co na telefonie

Ten sam Linux VPS obsługuje Androida i iPhone'a. Uruchamiamy na nim nasz backend,
panel administracyjny, PostgreSQL oraz Caddy. Do wysyłania push backend łączy się
z usługą dostawcy. iOS korzysta z APNs Apple; backend może rozmawiać z APNs
przez HTTP/2 i TLS z Linuksa. [Połączenie z APNs](https://developer.apple.com/documentation/usernotifications/establishing-a-connection-to-apns).

```mermaid
flowchart TD
    T[Telefon nauczyciela] -->|HTTPS: uruchom alarm| B[Backend Java na VPS]
    B -->|Transakcja: zdarzenie i zadania wysyłki| D[(PostgreSQL)]
    D --> W[Worker wysyłający powiadomienia]
    W --> P[Transport Androida: do wyboru]
    P --> A[Android]
    W --> N[Apple APNs, bezpośrednio lub przez dostawcę]
    N --> I[iPhone]
```

Worker oznacza część naszej aplikacji realizującą zadania z `notification_outbox`.
Nie wymaga na tym etapie osobnej maszyny ani Kafki. Powiadomienie lokalne, które
już testujemy na realme, sprawdza sygnalizację na telefonie. Nie sprawdza drogi
przez internet, dostawcę i system telefonu.

## Ważne ustalenie: FCM i alarmy zagrożenia

FCM jest popularnym transportem Androida, ale jego dokumentacja wprost wyklucza
emergency alerts i zastosowania, w których awaria może powodować obrażenia lub
śmierć. Odsyła do zakazu w §4.a.7 warunków Google APIs. W mojej ocenie opis
„napastnik w szkole — ukryj się” wymaga rozstrzygnięcia tej przeszkody przed
wyborem FCM. Sama nazwa „dodatkowy kanał” nie jest potwierdzeniem dopuszczalności.
[FCM — Life critical use cases](https://firebase.google.com/docs/cloud-messaging/customize-messages/setting-message-priority#life_critical_use_cases),
[Google APIs Terms](https://developers.google.com/terms/).

Pośrednik korzystający dalej z FCM zachowuje tę zależność. Nie przedstawiam
Firebase jako zatwierdzonego transportu produkcyjnego naszego systemu.

W aktualnie przejrzanych postanowieniach APNs nie znalazłem analogicznego zakazu
alarmów. Apple zastrzega jednak brak gwarantowanego doręczenia i zakazuje polegania
na APNs jako na gwarantowanej lub bezpiecznej usłudze doręczeń. To nie stanowi
zatwierdzenia naszego zastosowania przez Apple. [Apple Developer Program License
Agreement, Attachment 1, §4](https://developer.apple.com/support/terms/apple-developer-program-license-agreement/).

## Czy FCM jest jedynym systemowym kanałem Androida?

**Nie.** FCM jest wspólną ścieżką powiadomień w ekosystemie Google Play Services.
Inni producenci i inne dystrybucje Androida mogą udostępniać własne kanały
zintegrowane z systemem. Nie oznacza to ich jednakowej dostępności na dowolnym
telefonie ani możliwości uzyskania takich samych uprawnień przez instalację SDK.

| Kanał | Potwierdzony zakres i ograniczenie |
|---|---|
| FCM | Wymaga Google Play Services. Android opisuje wspólne połączenie oraz czasowe dopuszczenie obsługi wiadomości high priority podczas Doze. |
| Huawei Push Kit | Kanał Huawei/HMS. Na innych markach trzeba zapewnić HMS Core i jego pracę w tle; samo doinstalowanie HMS nie dowodzi identycznej integracji systemowej. |
| HONOR Push | Wspierane urządzenia HONOR; dokumentacja obejmuje też urządzenia poza Chinami. System może pokazywać powiadomienie bez działającego procesu aplikacji; wiadomości danych mają odrębne wymagania. |
| OPPO / HeyTap Push | Producent opisuje systemowy kanał ColorOS. Zależny od obsługi urządzenia/platformy; nie potwierdzono go dla realme 9 z europejskim ROM-em w Polsce. |
| Amazon ADM | Urządzenia Amazon z Fire OS. Dokumentacja jawnie opisuje wybudzanie do dostarczenia wiadomości, ale bez gwarancji dostawy ani kolejności. |
| Xiaomi Mi Push | Kanał systemowy MIUI; oficjalnie zakończono usługę poza Chinami kontynentalnymi od 2.04.2024. Starsze instrukcje europejskie nie potwierdzają dzisiejszej dostępności. |

Źródła producentów: [FCM i Google Play Services](https://firebase.google.com/docs/android/android-play-services),
[Android Doze](https://developer.android.com/training/monitoring-device-state/doze-standby),
[Huawei Push Kit](https://developer.huawei.com/consumer/en/hms/huawei-pushkit),
[Huawei — HMS na innych markach](https://developer.huawei.com/consumer/fr/doc/HMSCore-Guides/commonerror-0000001059816656),
[HONOR Push](https://developer.honor.com/en/doc/guides/101067),
[OPPO Developers](https://developers.oppomobile.com/),
[OPPO Product Description](https://developers-eu.oppomobile.com/wiki/doc/index#id=75),
[Amazon ADM](https://developer.amazon.com/docs/adm/overview.html),
[Xiaomi — ogłoszenie zakończenia usługi](https://dev.mi.com/xiaomihyperos/documentation/detail?pId=1777).

W sprawdzonych usługach nie znalazłem pojedynczego zamiennika innej firmy,
który po instalacji zwykłego SDK zapewniałby taką samą integrację jak FCM na
różnych fabrycznych telefonach z usługami Google w Polsce. To ograniczony wynik
researchu, nie dowód nieistnienia innego rozwiązania. Dla naszego realme nie
zakładamy obsługi kanału OPPO na podstawie samego powiązania marek.

**Inne transporty też mogą działać w Doze.** Android pozwala aplikacjom z listy
wyjątków optymalizacji baterii korzystać z sieci i częściowych wakelocków;
wymienia aplikacje bezpieczeństwa jako dopuszczalny przypadek prośby o wyjątek.
To nie usuwa wszystkich ograniczeń zamrażania procesów i zachowania producenta.
Samo foreground service nie jest równoznaczne z wyjątkiem Doze.
[Android — inne przypadki użycia](https://developer.android.com/training/monitoring-device-state/doze-standby#support_for_other_use_cases).

UnifiedPush również przewiduje dystrybutora systemowego z odpowiednimi
uprawnieniami oraz dystrybutora instalowanego jak zwykła aplikacja. Niektóre
dystrybucje, np. /e/OS, dostarczają go domyślnie. Zainstalowanie dodatkowej
aplikacji na fabrycznym realme nie nadaje jej automatycznie tych uprawnień.
[Specyfikacja](https://unifiedpush.org/developers/spec/android/),
[FAQ](https://unifiedpush.org/users/faq/).

Powyższe ustalenia dotyczą integracji technicznej. Nie stanowią potwierdzenia
dopuszczalności alarmów szkolnych w warunkach wymienionych dostawców.

## Kandydat do próby: Pushy

Pushy ma SDK Flutter, na Androidzie oferuje własny transport MQTT, a na iOS
korzysta z APNs. Można więc zbadać wariant Androida bez FCM. Opcjonalny
`FCM Fallback` ponownie dodaje zależność od Google. [Opis transportu](https://pushy.me/),
[integracja Flutter i APNs](https://pushy.me/docs/additional-platforms/flutter).

Plan Trial: **do 100 urządzeń, bez limitu czasu i karty**. Pro: **15 USD/mies.
+ 0,005 USD za aktywne urządzenie/mies.**; przykładowo 1000 aktywnych urządzeń to
20 USD/mies. według wzoru, przed ewentualnymi podatkami i przewalutowaniem.
Na Androidzie dostawca zalicza do aktywnych także zarejestrowane instalacje
pozostające na telefonie, nie tylko osoby otwierające aplikację. [Cennik](https://pushy.me/pricing).

W przejrzanych warunkach nie znalazłem wprost zakazu life-critical, ale Pushy
nie gwarantuje niezawodności i deklaruje przetwarzanie danych w USA. To kandydat
do oceny, nie zaakceptowany dostawca dla rzeczywistych alarmów. Przed decyzją
produkcyjną potrzebujemy potwierdzenia dopuszczalności zastosowania i sprawdzenia
DPA oraz transferu danych. Polski VPS nie oznacza przetwarzania całej drogi push
wyłącznie w Polsce. [Terms & Privacy](https://pushy.me/terms-and-privacy).

Istotny kompromis: transport bez FCM wymaga sprawdzenia ograniczeń pracy w tle.
Pushy opisuje wyjątek od oszczędzania baterii i usługę działającą na pierwszym
planie, zwykle ze stałym powiadomieniem. Android 14+ może zamrażać aplikacje;
sam wyjątek baterii nie zawsze wystarcza. Użytkownik nadal może zatrzymać aplikację.
[Doze](https://support.pushy.me/hc/en-us/articles/360043423332-How-can-I-send-notifications-to-Android-devices-in-Doze-power-saving-mode),
[Cached Apps Freezer](https://support.pushy.me/hc/en-us/articles/44515682336653-How-can-I-receive-notifications-in-the-background-on-devices-with-the-Cached-Apps-Freezer-enabled),
[zatrzymanie usługi przez użytkownika](https://developer.android.com/develop/background-work/services/fgs/handle-user-stopping).

Przed większą integracją wykonujemy małą próbę na realme: wygaszony ekran,
kilkugodzinny bezruch, tło, restart, Wi-Fi/LTE, oszczędzanie energii i cofnięte
zgody. Rejestrujemy opóźnienia i niedoręczenia. Dopiero wynik pozwoli ocenić,
czy wymagany sposób działania i dodatkowa konfiguracja są akceptowalne.

Tę próbę można zacząć **jeszcze przed zakupem VPS**: integrujemy SDK na jednym
telefonie i wysyłamy powiadomienie z panelu Pushy. Serwer nie jest do tego
potrzebny. Pozwala to sprawdzić największą niewiadomą przed płatnym wdrożeniem.
[Wysyłka testowa](https://pushy.me/docs/additional-platforms/flutter#send-test-notification).

## Pierwsze wdrożenie krok po kroku

### 1. Konto, maszyna i adres

1. Wejdź na ofertę **VPS NVMe** RapidDC i wybierz **Rapid**, okres **1 miesiąc**.
2. Sprawdź parametry, cenę po promocji oraz dostępny Ubuntu 24.04 LTS. Nie wybieraj
   panelu DirectAdmin/cPanel ani licencji Windows do naszego zestawu.
3. Utwórz konto i zabezpiecz je dostępnym 2FA. Przygotuj osobny klucz SSH na Windows;
   do dostawcy trafia tylko klucz **publiczny**, prywatny zostaje na komputerze.
4. Po uruchomieniu zapisz publiczny IPv4 i login SSH podany przez dostawcę.
5. Zapewnij domenę albo subdomenę domeny, którą już masz. W DNS ustaw rekord `A`,
   np. `test.twojadomena.pl` → IPv4 VPS. Koszt domeny jest osobny. Rekord `AAAA`
   dodajemy dopiero przy poprawnie skonfigurowanym IPv6.

### 2. Linux i Docker

Z PowerShell połącz się z serwerem, podstawiając login i adres:

```powershell
ssh LOGIN@ADRES_IP
```

Na serwerze aktualizujemy system i instalujemy Docker Engine oraz aktualny plugin
Compose **z oficjalnego repozytorium Dockera**. Procedura obejmuje dodanie klucza
i repozytorium, następnie instalację pakietów. Na VPS nie potrzebujemy JDK,
Mavena, Fluttera ani Android Studio. [Instrukcja Docker dla Ubuntu](https://docs.docker.com/engine/install/ubuntu/).

Ustawiamy firewall: TCP 80/443 publiczne, SSH ograniczone według możliwości
operatora; UDP 443 dla HTTP/3 jest opcjonalne. Porty 5432, 8080 i 8081 nie mogą
być publiczne. Reguły Dockera mogą omijać UFW, dlatego sprawdzamy też publikację
portów i dostęp z zewnątrz. [Docker i firewall](https://docs.docker.com/engine/install/ubuntu/#firewall-limitations).

### 3. Obraz aplikacji z Windows

Po przejściu wymaganych testów budujemy obraz dla x86_64 w Docker Desktop:

```powershell
Set-Location 'E:\Java\Projects\Alarm'
docker compose build backend
docker image save -o "$env:TEMP\alarmsystem-backend.tar" school-alarm/backend:local
```

Nie uruchamia to kontenerów aplikacji. Dockerfile pomija testy podczas budowy,
dlatego testy muszą być osobnym krokiem przed wdrożeniem.

Na VPS przygotowujemy katalog wdrożenia, np. `~/alarmsystem`. Przez SCP wysyłamy
gotowy obraz i pliki, zachowując układ:

```text
alarmsystem/
  alarmsystem-backend.tar
  compose.yaml
  compose.server.yaml
  .env
  infra/
    caddy/
      Caddyfile
```

To pozwala zacząć bez publicznego rejestru obrazów. Z czasem wdrożenie można
zautomatyzować w CI. Nie przesyłamy całego dysku projektu wraz z lokalnymi sekretami.

### 4. Osobna konfiguracja serwera

Na bazie `.env.example` przygotowujemy **nowy serwerowy `.env`**. Ustalamy:

- `APP_DOMAIN` — rzeczywista nazwa DNS, bez `https://` i ścieżki;
- `ACME_EMAIL` — adres kontaktowy do certyfikatu;
- `APP_USER`, `APP_PASSWORD` — konto panelu z nowym silnym hasłem;
- `POSTGRES_PASSWORD` — nowe losowe hasło bazy;
- `ADMIN_MFA_ENCRYPTION_KEY` — 32 losowe bajty zapisane jako Base64;
- `ADMIN_COOKIE_SECURE=true` — nakładka serwerowa również to wymusza;
- pozostałe ustawienia z przykładu: limity, ważność QR, sesje i pamięć.

Na Linuksie plik powinien należeć do administratora wdrożenia i mieć uprawnienia
`600`. Hasła i klucze nie trafiają do Git ani czatu. Klucz MFA zabezpieczamy
osobno od bazy. Jeśli przenosimy istniejącą bazę z MFA, zachowujemy jej klucz;
nowy generujemy dla nowego środowiska z nową bazą.

### 5. Start kontenerów i HTTPS

W katalogu wdrożenia na VPS:

```bash
sudo docker image load -i alarmsystem-backend.tar
sudo docker compose -f compose.yaml -f compose.server.yaml config --quiet
sudo docker compose -f compose.yaml -f compose.server.yaml pull postgres caddy
sudo docker compose -f compose.yaml -f compose.server.yaml up -d --no-build --wait
sudo docker compose -f compose.yaml -f compose.server.yaml ps
```

Używamy **obu** plików Compose. Drugi usuwa publikację portów aplikacji i bazy,
dodaje Caddy i ustawia bezpieczne cookies. Backend jest obrazem załadowanym
lokalnie, dlatego pobieramy tylko obrazy PostgreSQL i Caddy. Wymagany jest
aktualny Compose obsługujący `!reset`.

Przy poprawnym DNS, dostępnych portach i trwałym katalogu danych Caddy pobierze
i będzie odnawiał certyfikat HTTPS. [Automatic HTTPS](https://caddyserver.com/docs/automatic-https).

Otwieramy `https://TWOJA_DOMENA/admin`, konfigurujemy Authenticator, tworzymy
testową szkołę i generujemy QR. Przed publicznym udostępnieniem kończymy kontrolę
limitów przez proxy, rozmiarów żądań, logów i sieci z [listy wdrożeniowej](produkcja-i-hosting.md).
Konfigurujemy backup poza VPS i monitoring, sprawdzamy odtworzenie oraz restart.

### 6. Dopiero teraz prawdziwe dołączenie z telefonu

W repo już są `POST /api/devices/join` i `GET /api/devices/me`. Do wykonania:

1. Endpoint sprawdzenia zaproszenia: kod → szkoła i rola przed formularzem.
2. Klient HTTPS we Flutterze z konfigurowalnym adresem API.
3. Zapis prywatnego tokenu instalacji w magazynie opartym na Keystore/Keychain.
4. Odtwarzanie danych z `/me`, obsługa utraty sieci i serwerowe opuszczanie szkoły.
5. Uprawnienie `INTERNET` w głównym manifeście Androida; obecnie jest tylko w
   wariantach debug/profile.

Odbiór etapu: wyłączasz Wi-Fi, skanujesz prawdziwy QR, dołączasz przez LTE,
a w panelu pojawia się urządzenie przypisane do właściwej szkoły i roli.
Samo wdrożenie serwera nie zmieni obecnego trybu offline aplikacji.

### 7. Zdalny test push

Po weryfikacji transportu dodajemy pobranie tokenu push, jego bezpieczne powiązanie
z uwierzytelnioną instalacją w `push_endpoints`, aktualizację i usuwanie nieważnych
tokenów. Następnie API alarmów i workera outbox, ważność, kolejność, odwołanie
i obsługę ponowień. Sekretny klucz dostawcy znajduje się tylko na backendzie;
nie trafia do APK. Jego konfiguracja i parametry wysyłki będą w konfiguracji
środowiska, tak jak obecne limity.

Pierwsza próba: wysyłka z serwera do Twojego telefonu z wygaszonym ekranem.
Przyjęcie przez API dostawcy nie jest potwierdzeniem odbioru na urządzeniu.

## iPhone jako następny etap

Backend zostaje na tym samym VPS. Do zbudowania i podpisania aplikacji iOS
potrzebujemy dostępu do **macOS z Xcode**, lokalnego lub w usłudze budowania,
oraz fizycznego iPhone'a do testów. W repo jest obecnie tylko projekt Android;
platformę iOS trzeba jeszcze dodać. [Flutter — iOS](https://docs.flutter.dev/deployment/ios).

Standardowe uruchomienie push i dystrybucji planujemy z kontem Apple Developer
Program: **99 USD/rok lub cena lokalna**. Niektóre kwalifikowane instytucje mają
zwolnienie z opłaty; nie zakładamy go dla prywatnego konta twórcy.
[Apple enrollment](https://developer.apple.com/programs/enroll/).

Późniejsza kolejność: App ID/Bundle ID → capability Push Notifications → klucz
APNs i konfiguracja serwera/dostawcy → token urządzenia → test przez APNs →
testy Focus, wyciszenia, tła i zablokowanego ekranu.

Pierwsza wersja pozostaje przy **Time Sensitive**: możliwość przejścia przez Focus
zależy od zgody użytkownika, bez omijania wyciszenia. **Critical Alerts** wymaga
entitlement od Apple i zgody użytkownika. **AlarmKit** dotyczy planowania alarmów;
sam nie zapewnia dostarczenia nagłego zdarzenia z naszego serwera. Pozostaje
osobnym eksperymentem. [Time Sensitive](https://developer.apple.com/documentation/usernotifications/unnotificationinterruptionlevel/timesensitive),
[Critical Alerts](https://developer.apple.com/documentation/bundleresources/entitlements/com.apple.developer.usernotifications.critical-alerts),
[AlarmKit](https://developer.apple.com/documentation/alarmkit/scheduling-an-alarm-with-alarmkit).

## Kolejny konkretny rezultat

Najpierw mała próba transportu push na realme, możliwa bez VPS.
Pierwszy cel wdrożeniowy: **panel administracyjny pod publicznym HTTPS**. Następny:
**prawdziwy QR → dołączenie przez LTE → rekord urządzenia w bazie**.
Próbę dostawcy push i jego dopuszczalności prowadzimy przed obietnicami
produkcyjnego działania alarmów.
