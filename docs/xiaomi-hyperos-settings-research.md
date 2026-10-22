# Xiaomi / HyperOS — ustawienia alarmów

Stan badania: 22 października 2026. Urządzenie użytkownika: REDMI Note 15,
model 2510DRA23E, Android 16 / API 36, HyperOS 3.0.302.0 (wersja podana przez użytkownika).

## Potwierdzony wynik na telefonie

- Użytkownik wykonał lokalne próby: z włączonym dźwiękiem wszystko działa;
  po wyciszeniu pozostają powiadomienie i wibracje.
- API zwraca włączony dźwięk i wibracje kanału, ważność 4, USAGE_ALARM,
  głośność alarmów 15/15, brak wyciszenia strumienia i brak błędów odczytu.
- W eksportowanym stanie ringerMode=1, interruptionFilter=1: tryb wibracyjny,
  „Nie przeszkadzać” wyłączone. channelBypassesDnd=false.
- Późniejszy zrzut ekranu potwierdza przyznanie dostępu do ustawień DND;
  wyjątek kanału nadal jest wyłączony. Przyznanie dostępu nie ustanowiło wyjątku.
- Obecne ścieżki aplikacji nie doprowadziły użytkownika do potrzebnej opcji.
  Nie ustalono jeszcze, czy odpowiedni przełącznik jest dostępny w tej wersji.
- Zrzut „Dźwięk i wibracje” potwierdza włączony „Tryb cichy”, wyłączone
  „Nie przeszkadzać” i maksymalną głośność alarmów. Wyciszanie multimediów
  w trybie cichym jest wyłączone, wibracje w trybie cichym włączone.
- Na pokazanym ekranie „Nie przeszkadzać” są opcje połączeń, powtarzanych
  połączeń, działania przy blokadzie i harmonogramu; nie widać wyjątków aplikacji.
  Nie jest to dowód braku takiego ustawienia w całym systemie ani przyczyny
  niedziałania dźwięku w zwykłym trybie cichym.
- Na pokazanym ekranie „Dodatkowe ustawienia” jest wyłączony przełącznik
  „Steruj dźwiękami powiadomienia”, opisany jako osobna regulacja głośności.
  Pozostałe pokazane opcje dotyczą multimediów i dźwięków systemowych;
  na tym ekranie nie widać wyjątku aplikacji dla trybu cichego.
- Ekran powiadomień całej aplikacji AlarmSystem potwierdza włączone dźwięk,
  wibracje, powiadomienia pływające i na ekranie blokady. Nie widać wyjątku
  trybu cichego. Oznacza to inny przypadek niż wyłączony dzwonek aplikacji realme.
- Ekran kategorii „Alarmy szkolne” potwierdza włączone powiadomienia,
  powiadomienia pływające i wibracje oraz przypisany dźwięk `school_alarm_test`.
  Widoczna jest jeszcze konfiguracja ekranu blokady. Na tym ekranie nie ma
  widocznego przełącznika wyjątku trybu cichego ani wyjątku DND.

## Co wynika ze źródeł

1. Xiaomi opisuje zwykłe wyciszenie i „Nie przeszkadzać” oddzielnie.
   Wyciszenie obejmuje połączenia i powiadomienia. Nie można traktować samego
   wyjątku DND jako potwierdzonej naprawy próby wykonanej przy wyłączonym DND.
   [Xiaomi: Sound & vibration](https://www.mi.com/uk/support/article/KA-33157/)
2. „Control notification sounds” w dodatkowych ustawieniach dźwięku służy
   do osobnej regulacji głośności powiadomień. Opis dotyczy Redmi 13C 5G;
   obecność opcji na badanym Note 15 potwierdza już zrzut użytkownika.
   Ani opis, ani źródło nie potwierdzają omijania wyciszenia.
   [Xiaomi KA-497612](https://www.mi.com/global/support/faq/details/KA-497612/)
3. Dokumentacja SolarWinds Incident Response wskazuje globalne wyjątki DND
   dla urządzeń Samsung i Redmi. Nie podaje wersji HyperOS ani dokładnego
   modelu Redmi, więc jest to trop do sprawdzenia na telefonie.
   [Instrukcja producenta aplikacji](https://documentation.solarwinds.com/en/success_center/incident-response/content/notifications/understanding-incident-notifications.htm)
4. Android udostępnia `NotificationChannel.setBypassDnd()`: aplikacja z dostępem
   DND może ustawić wyjątek własnego kanału, o ile użytkownik nie zmodyfikował
   kanału od jego utworzenia. Ta ścieżka nie wymaga znalezienia przełącznika OEM,
   ale wymaga sprawdzenia warunków i ponownego odczytu wyniku. Dotyczy trybu
   priorytetowego DND; dokumentacja nie obiecuje obejścia zwykłego wyciszenia.
   [NotificationChannel](https://developer.android.com/reference/android/app/NotificationChannel#setBypassDnd(boolean))
5. Publiczne wejście do ustawień kanału nie gwarantuje obecności przełącznika
   producenta. `EXTRA_CHANNEL_FILTER_LIST` jedynie ogranicza widoczne pola,
   a nie wymusza pokazania ukrytej opcji. Obecny fallback reaguje na błąd
   otwarcia ekranu; brak potrzebnej opcji na otwartym ekranie go nie uruchamia.
   [Settings](https://developer.android.com/reference/android/provider/Settings#EXTRA_CHANNEL_FILTER_LIST)

## Dodatkowe badanie internetowe po utracie dostępu do telefonu

Przeszukano materiały dla HyperOS 3 / 3.0.302.0 i instrukcje aplikacji
alarmowych. Użytkownik nie ma już badanego Redmi przy sobie; kolejne
czynności nie mogą wymagać dostępu do tego telefonu.

- Pobrano i odczytano cały oficjalny podręcznik **Generic User Guide for
  HyperOS 3.0** z CDN Xiaomi (151 stron, dokument z czerwca/lipca 2026).
  Drukowana strona 23 / strona PDF 27 definiuje tryb cichy jako wyciszający
  połączenia i powiadomienia. Kolejna strona opisuje osobno tryb cichy i DND.
  Nie znaleziono w nim opisanej listy wyjątków aplikacji od trybu cichego.
  Podręcznik jest ogólny; nie dowodzi braku podobnej funkcji w każdej kompilacji
  ani nie stanowi osobnej specyfikacji REDMI Note 15 / 3.0.302.0.
  [Oficjalny podręcznik HyperOS 3.0, strona PDF 27](https://gl123.alsgp0.mi-fds.com/gl123/Generic%20User%20Guide%20for%20HyperOS%203/Generic%20User%20Guide%20for%20HyperOS%203.0_update.pdf#page=27)
- Oficjalna instrukcja Xiaomi wyboru dźwięku aplikacji prowadzi do tych samych
  ustawień, które użytkownik pokazał: powiadomienia aplikacji, dźwięk i kategoria.
  Nie opisuje wyjątku od trybu cichego.
  [Xiaomi KA-492686](https://www.mi.com/global/support/faq/details/KA-492686/)
- PagerDuty dokumentuje osobno **Override System Volume** i **Override Do Not
  Disturb**. W trybie Override System Volume dźwięk alarmowy jest odtwarzany
  dodatkowym mechanizmem aplikacji; instrukcja wymaga ustawienia dźwięku kanału
  na None, aby uniknąć podwójnego sygnału. Dokumentacja potwierdza wzorzec
  oddzielenia odtwarzania alarmowego od dźwięku kanału, a nie istnienie ukrytego
  przełącznika HyperOS. Nie potwierdza działania AlarmSystem na badanym Redmi.
  [PagerDuty: ustawienia aplikacji](https://docs.pagerduty.com/get-started/mobile-app-settings)
  [PagerDuty: Sound / Override System Volume](https://docs.pagerduty.com/incident-management/notifications/notification-troubleshooting/push-notification-troubleshooting)
- NERV opisuje ogólne zgody do alertów krytycznych, bez potwierdzonej ścieżki
  dla HyperOS 3.0.302.0. Instrukcja Callgoose kieruje urządzenia Xiaomi do
  specjalnego dostępu DND, który na badanym telefonie już przyznano.
  Nie traktować tych ogólnych instrukcji jako dowodu naprawy zwykłego wyciszenia.
  [NERV](https://nerv.app/en/support.html)
  [Callgoose](https://docs.callgoose.com/sqibs/android-mobile-app)

Wynik badania: nadal brak wiarygodnej, potwierdzonej ścieżki do wyjątku
od trybu cichego na tej kompilacji. Nie ma podstaw do deklarowania, że poprawa
samego przekierowania do ustawień naprawi ten problem. Oddzielne odtwarzanie
alarmowe ma udokumentowany wzorzec w aplikacji alarmowej, ale jego skuteczność
w AlarmSystem wymaga osobnej implementacji i późniejszego testu na Redmi.

## Dalsza weryfikacja bez trybu programisty

Numer HyperOS, globalne ekrany dźwięku, ekran DND, powiadomienia aplikacji
i kategoria „Alarmy szkolne” zostały już sprawdzone. Nie znaleziono na nich
wyjątku trybu cichego. Badanie nie potwierdza ścieżki systemowej, którą można
dodać do aplikacji jako rozwiązanie tego przypadku. Nie dowodzi też, że żaden
inny ekran systemu nie zawiera podobnej opcji. Nie wracać do wyjątków DND
jako domyślnej diagnozy problemu przy wyłączonym DND.

Hipoteza po próbach i zrzutach: HyperOS tłumi dźwięk powiadomienia w trybie
cichym mimo poprawnej konfiguracji kanału. Obecny kod powierza dźwięk systemowi
powiadomień; nie uruchamia własnego odtwarzacza. Najbardziej rozstrzygającym
następnym eksperymentem byłaby oddzielna, jawnie uruchamiana próba bezpośredniego
odtwarzania z USAGE_ALARM, z zachowaniem wybranej głośności i polityki DND.
Wynik trzeba potwierdzić na tym Redmi; nie jest to jeszcze potwierdzona naprawa.

Sam kabel USB nie udostępnia zdalnego sterowania ani odczytu ustawień przez ADB;
do tego wymagane jest debugowanie. Przy wymaganiu użytkownika, aby nie włączać
trybu programisty, używać ręcznych prób, zrzutów i diagnostyki z APK.
[Android: połączenie z urządzeniem](https://developer.android.com/studio/run/device#setting-up)

Zmiany odtwarzacza pozostają wstrzymane na prośbę użytkownika. Przeprowadzono
badanie i weryfikację ekranów, bez wdrażania nowego mechanizmu audio.
Badanie nie potwierdza jeszcze naprawy ani potrzeby dodania prywatnych komponentów OEM.
