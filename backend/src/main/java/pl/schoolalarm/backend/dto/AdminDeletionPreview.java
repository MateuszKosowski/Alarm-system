package pl.schoolalarm.backend.dto;

import java.util.List;
import java.util.UUID;

/** Reviewable deletion scope; routing and bearer credentials never reach this view. */
public record AdminDeletionPreview(String kind, UUID id, String label, String schoolName,
        String confirmation, List<DeletionCount> counts, String returnPath, String actionPath,
        String roleName, String createdAt) {
    public record DeletionCount(String label, long count) { }
}
