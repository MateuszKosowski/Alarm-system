package pl.schoolalarm.backend.dto;

import java.util.List;

public record SchoolJoinCodePage(List<SchoolJoinCodeView> rows, int page, int size,
                                 long totalRows, long totalPages) {
}
