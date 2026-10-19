package pl.schoolalarm.backend.model;

/** Provider acceptance is not a confirmation of delivery to the phone. */
public record PushySendResult(String providerMessageId) {
}
