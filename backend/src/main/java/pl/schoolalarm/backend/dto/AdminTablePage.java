package pl.schoolalarm.backend.dto;

import java.util.List;
import java.util.Map;

import pl.schoolalarm.backend.model.AdminTableDefinition;

public record AdminTablePage(AdminTableDefinition table, List<Map<String, Object>> rows,
                             int page, int size, long totalRows, long totalPages) {
}
