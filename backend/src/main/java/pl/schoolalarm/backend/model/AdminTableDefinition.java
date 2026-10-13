package pl.schoolalarm.backend.model;

import java.util.List;

public record AdminTableDefinition(String slug, String label, String description, String orderBy,
                                   List<AdminTableColumn> columns) {
}
