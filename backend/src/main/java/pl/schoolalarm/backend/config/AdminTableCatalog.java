package pl.schoolalarm.backend.config;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import pl.schoolalarm.backend.model.AdminTableColumn;
import pl.schoolalarm.backend.model.AdminTableDefinition;

@Component
public class AdminTableCatalog {

    private final List<AdminTableDefinition> tables = List.of(
            table("schools", "Szkoły", "Szkoły zarejestrowane w systemie.", "created_at DESC, id DESC",
                    c("id", "ID"), c("name", "Nazwa"), c("created_at", "Utworzono")),
            table("school_join_codes", "Kody dołączenia", "Kody przypisujące urządzenia do szkół.", "created_at DESC, id DESC",
                    c("id", "ID"), c("school_id", "Szkoła"), c("role_id", "Rola"), c("code", "Kod"),
                    c("created_at", "Utworzono"), c("expires_at", "Ważny do")),
            table("devices", "Urządzenia", "Urządzenia przypisane do szkół i ich uprawnienia.", "created_at DESC, id DESC",
                    c("id", "ID urządzenia"), c("school_id", "Szkoła"), c("platform_id", "Platforma"), c("role_id", "Rola"),
                    c("person_id", "Osoba"), c("first_name", "Imię"), c("last_name", "Nazwisko"),
                    secret("api_token_hash", "Token dostępu"), c("created_at", "Utworzono")),
            table("persons", "Osoby", "Imienne profile nauczycieli rejestrowanych w obecności administratora.", "created_at DESC, id DESC",
                    c("id", "ID"), c("school_id", "Szkoła"), c("first_name", "Imię"), c("last_name", "Nazwisko"),
                    c("created_at", "Utworzono")),
            table("platforms", "Platformy", "Obsługiwane systemy telefonów.", "id",
                    c("id", "ID"), c("code", "Kod")),
            table("roles", "Role", "Uprawnienia urządzeń w aplikacji mobilnej.", "id",
                    c("id", "ID"), c("code", "Kod")),
            table("push_providers", "Dostawcy push", "Usługi dostarczające powiadomienia.", "id",
                    c("id", "ID"), c("name", "Nazwa")),
            table("push_endpoints", "Endpointy push", "Adresy odbiorców powiadomień.", "created_at DESC, id DESC",
                    c("id", "ID"), c("device_id", "ID urządzenia"), c("provider_id", "Dostawca"),
                    secret("token", "Token push"), c("active", "Aktywny"), c("created_at", "Utworzono")),
            table("alarm_categories", "Kategorie alarmów", "Kategorie, komunikaty i poziomy zagrożenia.", "id",
                    c("id", "ID"), c("name", "Nazwa"), c("message", "Komunikat"), c("threat_level", "Poziom zagrożenia")),
            table("alarm_history", "Historia alarmów", "Uruchomione alarmy, ich ważność i odwołania.", "started_at DESC, id DESC",
                    c("id", "ID"), c("school_id", "Szkoła"), c("alarm_category_id", "Kategoria"), c("message", "Komunikat"),
                    c("triggered_by_device_id", "Uruchomił"), c("started_at", "Uruchomiono"), c("expires_at", "Ważny do"),
                    c("cancelled_at", "Odwołano"), c("cancelled_by_device_id", "Odwołał")),
            table("notification_outbox", "Kolejka powiadomień", "Zadania wysyłki i wyniki prób przyjęcia przez dostawcę push.", "created_at DESC, id DESC",
                    c("id", "ID"), c("alarm_history_id", "Alarm"), c("push_endpoint_id", "Endpoint"), c("event_type", "Zdarzenie"),
                    c("message", "Komunikat"), c("status", "Stan"), c("attempt_count", "Liczba prób"), c("next_attempt_at", "Kolejna próba"),
                    c("locked_until", "Blokada do"), secret("lock_token", "Token blokady"), c("accepted_at", "Przyjęto"),
                    c("last_error", "Ostatni błąd"), c("request_id", "Żądanie"), c("provider_message_id", "ID u dostawcy"),
                    c("created_at", "Utworzono"), c("expires_at", "Ważne do")),
            table("mobile_state_outbox", "Synchronizacja urządzeń", "Ciche powiadomienia o zmianie danych lub dostępu urządzeń.", "created_at DESC, id DESC",
                    c("id", "ID zdarzenia"), c("device_id", "ID urządzenia"), c("school_id", "Szkoła"),
                    secret("encrypted_token", "Zaszyfrowana trasa push"), c("status", "Stan"), c("attempt_count", "Liczba prób"),
                    c("next_attempt_at", "Kolejna próba"), c("locked_until", "Blokada do"), secret("lock_token", "Token blokady"),
                    c("last_error", "Ostatni błąd"), c("created_at", "Utworzono"), c("expires_at", "Ważne do")),
            table("system_admin_mfa", "Zabezpieczenia panelu", "Konfiguracja drugiego składnika logowania właściciela systemu.", "username",
                    c("username", "Login"), secret("encrypted_secret", "Klucz Authenticatora"),
                    c("enabled_at", "Włączono 2FA"), c("last_used_step", "Ostatni użyty krok")),
            table("flyway_schema_history", "Migracje bazy", "Historia wykonania migracji schematu.", "installed_rank DESC",
                    c("installed_rank", "Kolejność"), c("version", "Wersja"), c("description", "Opis"), c("type", "Typ"),
                    c("script", "Plik"), c("checksum", "Suma kontrolna"), c("installed_by", "Wykonał"),
                    c("installed_on", "Wykonano"), c("execution_time", "Czas [ms]"), c("success", "Sukces"))
    );

    public List<AdminTableDefinition> tables() {
        return tables;
    }

    public AdminTableDefinition table(String slug) {
        return tables.stream().filter(table -> table.slug().equals(slug)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private static AdminTableDefinition table(String slug, String label, String description, String orderBy,
                                             AdminTableColumn... columns) {
        return new AdminTableDefinition(slug, label, description, orderBy, List.of(columns));
    }

    private static AdminTableColumn c(String name, String label) {
        return new AdminTableColumn(name, label, false);
    }

    private static AdminTableColumn secret(String name, String label) {
        return new AdminTableColumn(name, label, true);
    }
}
