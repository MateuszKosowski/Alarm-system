package pl.schoolalarm.backend.service;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import pl.schoolalarm.backend.config.AdminDisplayProperties;
import pl.schoolalarm.backend.config.AdminTableCatalog;
import pl.schoolalarm.backend.dto.AdminTablePage;
import pl.schoolalarm.backend.dto.AdminTableSummary;
import pl.schoolalarm.backend.model.AdminTableDefinition;
import pl.schoolalarm.backend.repository.AdminRepository;

@Service
public class AdminDataService {

    private final AdminRepository repository;
    private final AdminTableCatalog catalog;
    private final DateTimeFormatter dateFormat;

    public AdminDataService(AdminRepository repository, AdminTableCatalog catalog,
                            AdminDisplayProperties displayProperties) {
        this.repository = repository;
        this.catalog = catalog;
        this.dateFormat = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss")
                .withZone(displayProperties.getDisplayZone());
    }

    @Transactional(readOnly = true)
    public List<AdminTableSummary> summaries() {
        return catalog.tables().stream()
                .map(table -> new AdminTableSummary(table.slug(), table.label(), table.description(), repository.count(table)))
                .toList();
    }

    @Transactional(readOnly = true)
    public AdminTablePage page(String slug, int requestedPage, int size) {
        if (requestedPage < 0 || size < 1 || size > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        AdminTableDefinition table = catalog.table(slug);
        long totalRows = repository.count(table);
        long totalPages = Math.max(1, (totalRows + size - 1) / size);
        int page = (int) Math.min(requestedPage, totalPages - 1);
        List<Map<String, Object>> rawRows = repository.findPage(table, size, (long) page * size);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map<String, Object> rawRow : rawRows) {
            Map<String, Object> row = new LinkedHashMap<>();
            rawRow.forEach((column, value) -> row.put(column, format(value)));
            rows.add(row);
        }
        return new AdminTablePage(table, rows, page, size, totalRows, totalPages);
    }

    @Transactional
    public UUID createSchool(String name) {
        return repository.createSchool(name);
    }

    @Transactional(readOnly = true)
    public long activeAlarms() {
        return repository.countActiveAlarms();
    }

    @Transactional(readOnly = true)
    public long pendingNotifications() {
        return repository.countPendingNotifications();
    }

    private Object format(Object value) {
        if (value instanceof Timestamp timestamp) return dateFormat.format(timestamp.toInstant());
        if (value instanceof OffsetDateTime dateTime) return dateFormat.format(dateTime.toInstant());
        if (value instanceof Instant instant) return dateFormat.format(instant);
        return value;
    }
}
