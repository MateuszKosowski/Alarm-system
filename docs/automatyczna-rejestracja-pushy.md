# Automatyczna rejestracja i odzyskanie powiadomień Pushy

Po dołączeniu przez QR telefon otrzymuje własny token API instalacji. Szkoła i rola
pochodzą z zaproszenia. Token Pushy jest osobnym adresem doręczenia; jego znajomość
nie wystarcza do przypisania powiadomień.

## Przebieg na telefonie

1. Użytkownik włącza odbiór Pushy w ustawieniach aplikacji. SDK zwraca token telefonu.
2. Aplikacja zapisuje próbę w bezpiecznym magazynie, z losowym `requestId` oraz tokenem
   Pushy. Kod natywny wiąże ją z bieżącą instalacją, serwerem i generacją poświadczeń.
3. `PUT /api/devices/me/push-endpoint` przesyła `{token, requestId}` z Bearerem tej
   instalacji. Nowa trasa pozostaje nieaktywna do potwierdzenia odbioru.
4. Backend zapisuje próbę i wysyła cichą wiadomość `push_binding_challenge`. Losowy
   sekret trafia wyłącznie przez Pushy. Odpowiedź HTTP zawiera stan `PENDING`,
   identyfikator, termin ważności i odstęp ponowienia; nie ujawnia sekretu.
5. Odbiornik natywny przyjmuje wyłącznie wiadomość pasującą do lokalnie rozpoczętej
   próby i bieżącej instalacji. Zapisuje dowód w magazynie szyfrowanym. Wiadomość
   nie wyświetla powiadomienia ani nie uruchamia dźwięku, wibracji lub alarmu.
6. Aktywna aplikacja automatycznie wysyła `{requestId, nonce}` na
   `POST /api/devices/me/push-endpoint/confirm`, z tym samym Bearerem. Podczas
   konfiguracji należy pozostawić aplikację otwartą. Dowód przeżywa restart
   procesu; po powrocie próba jest kontynuowana, jeśli nadal jest ważna.
7. Backend sprawdza sekret, termin, aktualny dostęp instalacji i właściciela trasy.
   W jednej transakcji zatwierdza nowe przypisanie. Dopiero wtedy aplikacja pokazuje
   aktywne powiązanie i udostępnia zdalny test.

Ponowne zgłoszenie już aktywnej trasy przez jej dotychczasową instalację nie wymaga
kolejnej cichej wiadomości. Nowe przypisanie, także tokenu wcześniej nieznanego
backendowi, wymaga dowodu odbioru.

## Reinstalacja

Jeżeli ten sam token Pushy nadal należy do starej instalacji A, do potwierdzenia
nowej instalacji B backend zachowuje A bez zmian. Poprawne potwierdzenie:

- unieważnia token API A i wyłącza jej trasy;
- pomija niewysłane lub przetwarzane zadania starej instalacji;
- zachowuje historię i dawnych właścicieli endpointów;
- tworzy aktywną trasę B z uprawnieniami pochodzącymi wyłącznie z jej własnego QR.

Wiadomości przekazanej już Pushy nie można wycofać. Odbiornik nadal sprawdza szkołę,
ważność i rewizję alarmu. Przeniesienie trasy nie jest przeniesieniem roli nauczyciela,
profilu osobowego ani historycznych zdarzeń.

Ręczny ekran odzyskiwania, jego przycisk i endpoint zwalniania trasy zostały usunięte.
Historyczne wpisy dawnych ręcznych operacji pozostają w bazie dla spójności audytu.

## Błędy i bezpieczeństwo

- Utrata odpowiedzi: ten sam `requestId` pozwala kontynuować próbę lub odczytać
  zatwierdzony wynik bez kolejnego przepięcia.
- Brak dostarczenia lub błąd Pushy: serwer ponawia z ograniczeniem liczby prób.
  Bez poprawnego dowodu nie odbiera dostępu poprzedniej instalacji.
- Wygaśnięcie: klient odrzuca starą próbę i rozpoczyna nową z odstępem ponowienia.
- Zmiana tokenu, szkoły, sesji lub wyłączenie odbioru: stary lokalny dowód nie może
  zatwierdzić innej próby. Wyrejestrowanie anuluje niedokończoną rejestrację.
- Znajomość tokenu Pushy lub samego UUID próby nie pozwala odczytać sekretu.
  Potwierdzenie wymaga również Bearera właściwej instalacji.
- Sekrety i pełne tokeny nie trafiają do logów. Secret API Key Pushy pozostaje
  wyłącznie na backendzie. Szyfrowanie oczekujących sekretów używa już wymaganego
  `ADMIN_MFA_ENCRYPTION_KEY` z odrębnym kontekstem kryptograficznym.
- Zlecenia i terminy ponowień są trwałe. Pracę budzą zatwierdzone zmiany,
  jednorazowe timery i odzyskiwanie po starcie; pusta kolejka nie jest odpytywana.
- Osobny limit adresu Pushy ogranicza inicjowanie wiadomości również przy tworzeniu
  kolejnych instalacji. Obowiązują też dotychczasowe limity żądań instalacji i IP.

## Konfiguracja

Backend: `.env` lokalnie, zmienne środowiskowe usługi na Renderze. Wszystkie wartości
poniżej mają domyślne ustawienia; nowego sekretnego klucza nie trzeba dodawać.

| Zmienna | Domyślnie | Znaczenie |
| --- | --- | --- |
| `PUSH_BINDING_TTL` | `2m` | Ważność próby. |
| `PUSH_BINDING_RETRY_DELAY` | `5s` | Odstęp wysyłek/ponowień weryfikacji. |
| `PUSH_BINDING_MAX_ATTEMPTS` | `3` | Maksymalna liczba prób wysłania wiadomości technicznej. |
| `PUSH_BINDING_TOKEN_CAPACITY` | `3` | Pojemność wiadra dla adresu Pushy. |
| `PUSH_BINDING_TOKEN_REFILL` | `1m` | Odstęp dodawania jednego tokenu do tego wiadra. |
| `PUSH_BINDING_RETENTION` | `1d` | Minimalna retencja zakończonych prób i nieużywanych wiader; sprzątanie odbywa się przy pracy kolejki lub starcie serwera. |
| `PUSH_BINDING_MAX_TTL_SECONDS` | `600` | Publiczna granica ważności akceptowana przez Androida; zmiana wymaga przebudowania APK. |

`API_PUSH_RETRY_SECONDS=15` w publicznym `mobile/config/server.json` określa odstęp
ponowienia po błędzie transportu. Odpowiedź serwera może wskazać własny czas oczekiwania.

Wdrożenie wymaga aktualnego backendu oraz APK obsługującego weryfikację.
Schemat dowodów odbioru jest częścią `V1__create_schema.sql`; drugi plik,
`V2__seed_dictionaries.sql`, uzupełnia słowniki. Przejście z dawnej historii
`V1`–`V15` wymaga [resetu testowej bazy](reset-bazy-render.md) przed uruchomieniem
tej wersji. Reset usuwa również dawne przypisania: szkołę trzeba utworzyć ponownie,
a telefony muszą dołączyć przez nowe QR i potwierdzić trasę Pushy.

Podczas zwykłej pracy bez resetu istniejąca poprawnie przypisana trasa pozostaje
aktywna. Nowa rejestracja starego klienta bez `requestId` otrzyma błąd wymaganej
weryfikacji zamiast przypisania trasy bez dowodu.
