# Dźwięk alarmu przy wyciszeniu — dalsze badanie i plan prób

Historyczny plan badań. Własne odtwarzanie jest już wdrożone; aktualny zakres
i wyniki builda 6 zawierają [testy na telefonach](android-build6-device-tests.md).

Stan: 23 października 2026. Punkt odniesienia: commit `f3f75fe`,
`codex/android-alarm-sound`. Ta notatka nie wdraża nowego odtwarzania.

Aktualizacja: build 2 dodaje opisany tutaj lokalny eksperyment z osobnym
odtwarzaczem. [Instrukcja prób i zakres implementacji](android-alarm-audio-test.md).
Poniższy plan pozostaje uzasadnieniem badań; dźwięk po Pushy nie został przeniesiony.

## Wniosek do dalszej pracy

Najbardziej rozstrzygający kolejny krok to porównanie obecnego powiadomienia
z krótkim, bezpośrednim odtwarzaniem `MediaPlayer` przy widocznej aplikacji.
Używamy tego samego pliku, `USAGE_ALARM` i tej samej głośności. Pozwoli to
oddzielić ograniczenie ścieżki powiadomień od ograniczenia całego dźwięku
alarmowego. Jest to hipoteza do sprawdzenia na Samsungu i Xiaomi, a nie
potwierdzona naprawa.

Nie znaleziono potwierdzonego wyjątku zwykłego wyciszenia dla AlarmSystem
w HyperOS 3.0.302.0. Sam dostęp do ustawień „Nie przeszkadzać” ani zapisany
wyjątek kanału nie stanowią udokumentowanej naprawy wyciszenia dzwoneczkiem.
[Wyniki telefonów](android-alarm-device-tests.md) oraz
[badanie HyperOS](xiaomi-hyperos-settings-research.md) opisują zakres prób.

## Co odróżnia ten problem od wcześniejszego realme

Na realme 9 rzeczywiście wyłączone były nadrzędne opcje dźwięku i wibracji
aplikacji. Włączenie ich naprawiło próbę. Na Xiaomi i Samsungu odczyt wskazuje
włączony dźwięk kanału, a próba ma dźwięk po wyłączeniu wyciszenia. Nie należy
więc zakładać ponownie tej samej przyczyny ani kierować bez końca do DND.

Udany eksport Pixela różni się od nieudanych eksportów także profilem:
`ringerMode=0` zamiast `1`, oraz `channelBypassesDnd=true` zamiast `false`.
Z obecnych relacji nie da się oddzielić wpływu producenta, profilu i wyjątku
kanału. Aplikacja powinna zapisać te warunki przy kolejnej próbie; tester nie
musi znać ich technicznych nazw.

## 1. Wyjątek kanału: dostępna operacja, ograniczony zakres

Publiczne `NotificationChannel.setBypassDnd(true)` dotyczy trybu
`INTERRUPTION_FILTER_PRIORITY`. Wymaga dostępu do polityki DND i kanału,
którego użytkownik nie zmodyfikował. Samo przyznanie dostępu nie zapisuje
wyjątku. [Kontrakt Androida](https://developer.android.com/reference/android/app/NotificationChannel#setBypassDnd(boolean))

W AOSP Android 16 ponowne `createNotificationChannel()` może zmienić bypass
istniejącego kanału, jeśli `hasDndAccess` i `getUserLockedFields()==0`.
Zmiana dowolnego pola przez użytkownika może zatrzymać operację. Pełna maska
blokad nie jest publicznym API aplikacji; nie należy używać refleksji.
[PreferencesHelper, aktualizacja kanału](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-release/services/core/java/com/android/server/notification/PreferencesHelper.java#1107)

Możliwa późniejsza próba w APK, po świadomym wyborze „Zezwól na alarmy podczas
Nie przeszkadzać”: pobrać istniejący kanał, zmienić wyłącznie bypass, przekazać
go do `createNotificationChannel()`, ponownie odczytać `canBypassDnd()`.
Zachować ID, dźwięk, ważność i wibracje. Nie usuwać ani nie odtwarzać kanału.
Wynik `false` opisać jako „Telefon nie zastosował wyjątku”, bez przypisywania
konkretnej przyczyny. AOSP 8.0/8.1 nie ma tej ścieżki dla aplikacji; jest
potwierdzona od Androida 9. [Android 8.1](https://android.googlesource.com/platform/frameworks/base/+/android-8.1.0_r1/services/core/java/com/android/server/notification/RankingHelper.java#532),
[Android 9](https://android.googlesource.com/platform/frameworks/base/+/android-9.0.0_r1/services/core/java/com/android/server/notification/RankingHelper.java#602)

Nie jest to obietnica obejścia zwykłego wyciszenia. W AOSP przy wyłączonym
DND filtr przepuszcza powiadomienie niezależnie od bypass. Całkowita cisza DND
(`INTERRUPTION_FILTER_NONE`, odrębna od profilu dzwonka `ringerMode=0`)
nadal blokuje zwykły alarm. Tryb „tylko alarmy” rozpoznaje kategorię lub
przeznaczenie alarmu. W trybie priorytetowym wyjątek wymaga dopuszczenia
kanałów priorytetowych w aktywnej polityce, także przy `canBypassDnd=true`.
[ZenModeFiltering](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-release/services/core/java/com/android/server/notification/ZenModeFiltering.java#159)

Eksperyment bypass przeprowadzać osobno od zmiany odtwarzacza: po przyznaniu
dostępu wykonać próbę przed zmianą flagi, następnie po potwierdzonej zmianie,
w tym samym profilu telefonu i przy wyłączonym DND. Brak zmiany flagi oznacza,
że hipotezy jej wpływu nie udało się przetestować.

## 2. Osobny odtwarzacz: najpierw lokalne porównanie

Obecny kod zleca dźwięk kanałowi powiadomień. AOSP przekazuje odtwarzanie przez
systemowego `IRingtonePlayer`, z oceną fokusu i atrybutów dźwięku. Sam poprawny
odczyt kanału nie potwierdza, co fizycznie odtworzył system producenta.
[NotificationAttentionHelper.playSound](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-release/services/core/java/com/android/server/notification/NotificationAttentionHelper.java#729)

Delegowana metoda `AudioService.shouldNotificationSoundPlay()` również sprawdza
głośność wyliczonego strumienia i wyłączny fokus z nagrywaniem, bez osobnego
warunku „profil Wibracja zawsze blokuje”. Jednak `usage=4` nie dowodzi wybrania
`STREAM_ALARM`: mapowanie uwzględnia flagi i strategie audio urządzenia przed
domyślnym przypisaniem usage do strumienia. To konkretna luka w obecnej
diagnostyce, a nie dowód błędnego mapowania na tych telefonach.
[AudioService](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-release/services/core/java/com/android/server/audio/AudioService.java#14939),
[AudioAttributes.toLegacyStreamType](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-release/media/java/android/media/AudioAttributes.java#1758)

Do kolejnej diagnostyki zaplanować publiczne `getVolumeControlStream()`,
głośność/wyciszenie wskazanego strumienia oraz publiczne flagi atrybutów,
odczytywane bezpośrednio przed próbą. To przybliżenie mapowania, które może
różnić się od faktycznej ścieżki odtwarzania; nie eksportować go jako dowodu
słyszalności. Nie korzystać z ukrytych metod.
[Publiczne API AudioAttributes](https://developer.android.com/reference/android/media/AudioAttributes#getVolumeControlStream())

Proponowany eksperyment:

1. Zachować obecny przycisk próby jako wariant A.
2. W pomocy diagnostycznej dodać osobny wariant B: „Sprawdź inny sposób
   odtwarzania”. Krótka zapowiedź „Próba dźwięku potrwa 4 sekundy” i Stop.
   Ten wariant odtwarza sam plik, bez równoległego dźwięku powiadomienia
   i bez zmieniania ustawień kanału.
3. Utworzyć `MediaPlayer`, ustawić `USAGE_ALARM` i
   `CONTENT_TYPE_SONIFICATION` przed przygotowaniem. Te same atrybuty podać
   do `AudioFocusRequest(AUDIOFOCUS_GAIN_TRANSIENT)`. Odtwarzać dopiero po
   potwierdzeniu przyznania fokusu. Wykonać próbę przy widocznej aplikacji.
   [MediaPlayer](https://developer.android.com/reference/android/media/MediaPlayer#setAudioAttributes(android.media.AudioAttributes)),
   [audio focus](https://developer.android.com/media/optimize/audio-focus)
4. Zwalniać player i fokus na końcu pliku, po błędzie, utracie fokusu, Stop,
   wyjściu z ekranu lub ponownym uruchomieniu próby. Dodać niezależny limit
   6 sekund. Nie podnosić suwaka, nie zmieniać profilu telefonu.
5. Zachować decyzje użytkownika o wyłączonych powiadomieniach/dźwięku aplikacji
   oraz o blokowaniu alarmów. Nie używać własnego playera do obchodzenia tych
   decyzji. DND może ograniczać również bezpośrednie `OP_PLAY_AUDIO` według
   usage; wyjątek kanału nie staje się automatycznie wyjątkiem playera.
   [ZenModeHelper.applyRestrictions](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-qpr2-release/services/core/java/com/android/server/notification/ZenModeHelper.java#2281)

`Ringtone` nie ma udokumentowanej przewagi w obchodzeniu wyciszenia: korzysta
z lokalnego `MediaPlayer` albo zdalnego fallbacku i również sprawdza głośność.
Jawny player daje lepszą kontrolę przebiegu próby.
[Ringtone.play](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-qpr2-release/media/java/android/media/Ringtone.java#538)

| Wynik w tym samym wyciszeniu | Wniosek do kolejnego kroku |
| --- | --- |
| A bez dźwięku, B słyszalny | Kandydat: przenieść alarm do własnego odtwarzacza; następnie sprawdzić tło. |
| A i B bez dźwięku, fokus odmówiony | Najpierw wyjaśnić fokus i stan działania aplikacji. |
| A i B bez dźwięku, B raportuje start/koniec | Sprawdzić politykę audio, wyjście dźwięku i ograniczenia producenta. Start nie dowodzi słyszalności. |
| A i B słyszalne | Zachować eksport warunków; wcześniejszy problem nie został odtworzony. |

Próby A/B wykonać przy tych samych warunkach wyjścia audio i głośności, z odstępem
między sygnałami. Najpierw zwykły dźwięk i wyciszenie używane przez testera;
profile 0/1 aplikacja zapisuje sama. Dopiero potem porównać pozostały profil,
DND dopuszczające alarmy i DND blokujące alarmy. Nie wymaga to ADB ani trybu
programisty: wystarczy instalacja APK i eksport z aplikacji. Osobno uwzględnić
DND priorytetowe z zablokowanymi alarmami i włączonym wyjątkiem kanału:
dopuszczenie samego powiadomienia nie dowodzi dopuszczenia własnego playera.

## 3. Odtwarzanie po Pushy i przy zablokowanym ekranie

Sukces lokalnej próby B nie dowodzi działania w tle. Trzeba oddzielnie sprawdzić:

- czy odbiornik Pushy dostarczył zdarzenie do kodu;
- czy system pozwoli uruchomić lub rozszerzyć usługę foreground service (FGS);
- czy aplikacja ma prawo uzyskać fokus i rozpocząć dźwięk.

Projekt używa obecnie `PushConnectionService` jako `specialUse` FGS.
W buildzie 2 nie było zadeklarowanego `mediaPlayback` ani
`FOREGROUND_SERVICE_MEDIA_PLAYBACK`. Build 3 dodaje osobną krótką usługę:
[implementacja i testy](android-remote-alarm-audio.md). Dla własnego audio w tle kandydatem jest
usługa `mediaPlayback` działająca tylko na czas alarmu. Alternatywa: dołączenie
tego typu do działającego odbiornika przez ponowne `startForeground()` z sumą
typów, bez utraty połączenia. Wymaga poprawnej deklaracji i obsługi zakończenia
odtwarzania. [Typ mediaPlayback](https://developer.android.com/develop/background-work/services/fgs/service-types#media),
[aktualizacja typów usługi](https://developer.android.com/develop/background-work/services/fgs/launch#promote)

W AOSP Android 16 rzeczywiście działający FGS inny niż `shortService` może
zapewnić możliwość startu kolejnego FGS. To przesłanka do testu integracji,
a nie gwarancja, że usługa będzie zawsze żyła.
[OomAdjuster](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-release/services/core/java/com/android/server/am/OomAdjuster.java#2154),
[ActiveServices](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-release/services/core/java/com/android/server/am/ActiveServices.java#8757)

Wyłączenie optymalizacji baterii przez użytkownika jest osobnym udokumentowanym
wyjątkiem od zakazu startu FGS z tła. Oba problematyczne eksporty mają
`batteryOptimizationIgnored=true`. Pomaga to w prawie startu usługi, ale nie
zapewnia dostarczenia MQTT po śmierci procesu ani po wymuszonym zatrzymaniu.
Pushy nie dziedziczy wyjątku high-priority FCM. Nie dodawać uprawnień do alarmów
dokładnych jako domyślnej naprawy tego przypadku. Przy target 35+ nie uruchamiać
`mediaPlayback` bezpośrednio z `BOOT_COMPLETED`.
[Wyjątki i ograniczenia startu FGS](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start),
[ograniczenie mediaPlayback po boot](https://developer.android.com/develop/background-work/services/fgs/service-types#media)

| System | Warunek istotny dla własnego odtwarzania |
| --- | --- |
| Android 14 | Zarządzać fokusem i cyklem życia; brak dodatkowej bramki fokusu wprowadzonej w Androidzie 15. |
| Android 15–16, target 35+ | Żądanie fokusu wymaga aplikacji na wierzchu albo działającego FGS. |
| Android 17, także target 36 | Bezpośrednie audio wymaga widocznej aktywności albo FGS innego niż `shortService`. |
| Android 17, przyszły target 37 | Dodatkowo FGS w tle musi mieć uprawnienie wynikające z użycia aplikacji (WIU); osobne warunki dotyczą alarmów. |

Dokumentacja Androida 17 opisuje odstępstwo od wymogu WIU przy przyznanym
uprawnieniu dokładnych alarmów i `USAGE_ALARM`; nadal potrzebny jest FGS.
Wyjątek baterii nie oznacza automatycznie WIU. To temat przed migracją target,
nie potwierdzona przyczyna obecnego problemu na Androidzie 16. Obecny scalony
manifest debug ma target 36.
[Audio focus](https://developer.android.com/media/optimize/audio-focus),
[Android 17: background audio hardening](https://developer.android.com/about/versions/17/changes/bg-audio)

Po sukcesie B sprawdzić zdalny alarm w tle i przy blokadzie, po dłuższej
bezczynności, przy działającym odbiorniku, po restarcie i po utracie połączenia.
Odrębnie zapisać odbiór, wyświetlenie, próbę uruchomienia odtwarzacza oraz
relację testera o dźwięku. Nie zamieniać błędu startu FGS w pozorny sukces.

## 4. Diagnostyka i warunki uznania rozwiązania

Do przyszłego eksportu dodać identyfikator i czas konkretnej próby, jej wariant,
odczyt warunków tuż przed próbą, wynik fokusu, etapy playera, przyczynę
zatrzymania i stały kod błędu. Jeśli potrzebne, zapisywać typ wyjścia audio
bez nazwy urządzenia Bluetooth, oraz flagi atrybutów dźwięku. Odpowiedź
użytkownika „Słychać / Nie słychać” pozostaje osobnym faktem.

`notification_posted`, `player_started` i `completed` nie oznaczają usłyszenia
alarmu. Nie eksportować tokenów, danych osób, URI ani surowych wyjątków.
Ekran główny nadal używa krótkiego języka; techniczne etapy zostają w pomocy.

Jeżeli własny player przejdzie próby, przed wdrożeniem ustalić jednego właściciela
dźwięku, aby na Pixelu i realme nie grały jednocześnie player i kanał. Nie
wyciszać automatycznie istniejącego kanału ani nie tworzyć kolejnego ID w celu
obejścia wyboru użytkownika. Sposób konfiguracji i aktualizacji kanału wymaga
osobnej decyzji po wynikach A/B.

Nie ma obecnie podstaw do dodawania prywatnych komponentów OEM lub uprawnienia
exact alarm jako naprawy. Sprawdzony `NotificationChannelExtractor` Androida 16
weryfikuje zgodność `USAGE_ALARM` z `CATEGORY_ALARM`; wszystkie trzy ścieżki
powiadomień AlarmSystem już ustawiają tę kategorię. Nie jest to brakująca
deklaracja w obecnym kodzie.
[NotificationChannelExtractor](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-qpr2-release/services/core/java/com/android/server/notification/NotificationChannelExtractor.java#87)

Za naprawę uznać dopiero powtarzalny wynik fizycznych prób na problematycznych
Samsungu i Redmi, także po push przy zablokowanym ekranie, z kontrolą blokady
alarmów i bez regresji na realme/Pixelu. Emulatory i testy jednostkowe sprawdzą
logikę oraz cykl życia, ale nie rozstrzygną polityki audio tych producentów.
