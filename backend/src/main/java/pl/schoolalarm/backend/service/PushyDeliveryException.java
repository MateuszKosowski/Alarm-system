package pl.schoolalarm.backend.service;

/** Contains only stable, safe classifications; never an HTTP request or a provider response. */
public final class PushyDeliveryException extends RuntimeException {
    private final Code code;
    private final boolean retryable;

    public PushyDeliveryException(Code code, boolean retryable) {
        super("Push notification could not be submitted: " + code.name());
        this.code = code;
        this.retryable = retryable;
    }

    public Code code() {
        return code;
    }

    public boolean retryable() {
        return retryable;
    }

    public enum Code {
        NOT_CONFIGURED,
        INVALID_PAYLOAD,
        EXPIRED,
        INVALID_RECIPIENT,
        AUTHENTICATION_FAILED,
        PROVIDER_REJECTED,
        RATE_LIMITED,
        PROVIDER_UNAVAILABLE,
        TRANSPORT_ERROR,
        INVALID_RESPONSE,
        INTERRUPTED
    }
}
