package pl.schoolalarm.backend.model;

public record MfaRecord(String encryptedSecret, long lastUsedStep) {
}
