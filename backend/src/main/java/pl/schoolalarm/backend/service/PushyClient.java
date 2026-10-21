package pl.schoolalarm.backend.service;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;

import jakarta.annotation.PreDestroy;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import pl.schoolalarm.backend.config.PushyProperties;
import pl.schoolalarm.backend.model.PushySendResult;
import pl.schoolalarm.backend.model.PushOutboxJob;
import pl.schoolalarm.backend.service.PushyDeliveryException.Code;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Service
public class PushyClient implements AutoCloseable {
    private static final URI ENDPOINT = URI.create("https://api.pushy.me/push");
    private static final int MAX_RESPONSE_BYTES = 16 * 1024;
    private static final Pattern SINGLE_TOKEN = Pattern.compile("[A-Za-z0-9_-]{1,512}");
    private static final Pattern PROVIDER_ID = Pattern.compile("[A-Za-z0-9_-]{1,128}");

    private final PushyProperties properties;
    private final JsonMapper json;
    private final Clock clock;
    private final URI endpoint;
    private final HttpClient http;

    @Autowired
    public PushyClient(PushyProperties properties, JsonMapper json) {
        this(properties, json, Clock.systemUTC(), ENDPOINT);
    }

    // A loopback-only seam permits real HTTP tests without exposing configurable production hosts.
    PushyClient(PushyProperties properties, JsonMapper json, Clock clock, URI endpoint) {
        properties.validate();
        if (!ENDPOINT.equals(endpoint) && !isLoopbackTestEndpoint(endpoint)) {
            throw new IllegalArgumentException("Invalid push provider endpoint");
        }
        this.properties = properties;
        this.json = json;
        this.clock = clock;
        this.endpoint = endpoint;
        this.http = HttpClient.newBuilder()
                .connectTimeout(properties.getConnectTimeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    public boolean isConfigured() {
        return properties.isConfigured();
    }

    public PushySendResult sendTest(String deviceToken, UUID eventId, String message,
            Instant issuedAt, Instant expiresAt) {
        if (!isConfigured()) {
            throw new PushyDeliveryException(Code.NOT_CONFIGURED, false);
        }
        long remainingSeconds = validateTest(deviceToken, eventId, message, issuedAt, expiresAt);
        Map<String, Object> data = Map.of(
                "type", "alarm_test",
                "event_id", eventId.toString(),
                "issued_at", issuedAt.getEpochSecond(),
                "expires_at", expiresAt.getEpochSecond(),
                "message", message);
        return send(deviceToken, data, remainingSeconds);
    }

    public PushySendResult sendAlarm(PushOutboxJob job) {
        if (!isConfigured()) throw new PushyDeliveryException(Code.NOT_CONFIGURED, false);
        long remainingSeconds = validateTest(job.token(), job.eventId(), job.message(), job.createdAt(), job.expiresAt());
        boolean start = "START".equals(job.eventType());
        if ((!start && !"CANCEL".equals(job.eventType())) || job.alarmId() == null || job.schoolId() == null
                || job.alarmExpiresAt() == null || job.alarmExpiresAt().getEpochSecond() <= 0
                || job.revision() != (start ? 1 : 2)) {
            throw new PushyDeliveryException(Code.INVALID_PAYLOAD, false);
        }
        Map<String, Object> data = Map.of(
                "type", start ? "alarm_start" : "alarm_cancel",
                "event_id", job.eventId().toString(),
                "alarm_id", job.alarmId().toString(),
                "school_id", job.schoolId().toString(),
                "revision", job.revision(),
                "issued_at", job.createdAt().getEpochSecond(),
                "expires_at", job.expiresAt().getEpochSecond(),
                "alarm_expires_at", job.alarmExpiresAt().getEpochSecond(),
                "message", job.message());
        return send(job.token(), data, remainingSeconds);
    }

    public PushySendResult sendBindingChallenge(String token, UUID requestId, UUID deviceId, String nonce,
            Instant issuedAt, Instant expiresAt) {
        if (!isConfigured()) throw new PushyDeliveryException(Code.NOT_CONFIGURED, false);
        if (token==null || !SINGLE_TOKEN.matcher(token).matches())
            throw new PushyDeliveryException(Code.INVALID_RECIPIENT,false);
        if (requestId==null || deviceId==null || nonce==null || !nonce.matches("[A-Za-z0-9_-]{43}")
                || issuedAt==null || expiresAt==null || issuedAt.getEpochSecond()<0
                || !expiresAt.isAfter(issuedAt) || expiresAt.getEpochSecond()-issuedAt.getEpochSecond()>600
                || issuedAt.isAfter(clock.instant().plusSeconds(properties.getClockSkewSeconds())))
            throw new PushyDeliveryException(Code.INVALID_PAYLOAD,false);
        long remaining=expiresAt.getEpochSecond()-clock.instant().getEpochSecond();
        if (remaining<=0) throw new PushyDeliveryException(Code.EXPIRED,false);
        return send(token,Map.of("type","push_binding_challenge","request_id",requestId.toString(),
                "device_id",deviceId.toString(),"nonce",nonce,"issued_at",issuedAt.getEpochSecond(),
                "expires_at",expiresAt.getEpochSecond()),remaining);
    }

    /** A silent, scoped hint. The receiver verifies actual access/state through its authenticated API. */
    public PushySendResult sendStateChanged(String token, UUID eventId, UUID deviceId, UUID schoolId,
            Instant issuedAt, Instant expiresAt) {
        if (!isConfigured()) throw new PushyDeliveryException(Code.NOT_CONFIGURED, false);
        if (deviceId == null || schoolId == null) throw new PushyDeliveryException(Code.INVALID_PAYLOAD, false);
        long remaining = validateTest(token, eventId, "state_changed", issuedAt, expiresAt);
        if (expiresAt.getEpochSecond() - issuedAt.getEpochSecond() > 300) {
            throw new PushyDeliveryException(Code.INVALID_PAYLOAD, false);
        }
        return send(token, Map.of("type", "state_changed", "event_id", eventId.toString(),
                "device_id", deviceId.toString(), "school_id", schoolId.toString(),
                "issued_at", issuedAt.getEpochSecond(), "expires_at", expiresAt.getEpochSecond()), remaining);
    }

    private PushySendResult send(String deviceToken, Map<String, Object> data, long remainingSeconds) {
        if (json.writeValueAsBytes(data).length > 4096) {
            throw new PushyDeliveryException(Code.INVALID_PAYLOAD, false);
        }
        byte[] body = json.writeValueAsBytes(Map.of(
                "to", deviceToken,
                "data", data,
                "time_to_live", remainingSeconds));

        // Pushy's API requires the secret in the query. Do not log requests, URLs or HTTP causes.
        URI requestUri = URI.create(endpoint.toASCIIString() + "?api_key="
                + URLEncoder.encode(properties.getSecretApiKey(), StandardCharsets.UTF_8));
        HttpRequest request = HttpRequest.newBuilder(requestUri)
                .timeout(properties.getRequestTimeout())
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                .build();

        CompletableFuture<HttpResponse<byte[]>> pending = null;
        try {
            pending = http.sendAsync(request, ignored -> new LimitedBodySubscriber(MAX_RESPONSE_BYTES));
            // The outer deadline also bounds a response that stalls after sending headers.
            HttpResponse<byte[]> response = pending.get(properties.getRequestTimeout().toNanos(),
                    TimeUnit.NANOSECONDS);
            return parseResponse(response.statusCode(), response.body());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new PushyDeliveryException(Code.INTERRUPTED, true);
        } catch (TimeoutException timeout) {
            throw new PushyDeliveryException(Code.TRANSPORT_ERROR, true);
        } catch (ExecutionException failure) {
            Code code = causedByOversizedResponse(failure) ? Code.INVALID_RESPONSE : Code.TRANSPORT_ERROR;
            throw new PushyDeliveryException(code, true);
        } finally {
            if (pending != null && !pending.isDone()) {
                pending.cancel(true);
            }
        }
    }

    @Override
    @PreDestroy
    public void close() {
        http.shutdownNow();
    }

    private long validateTest(String token, UUID eventId, String message, Instant issuedAt, Instant expiresAt) {
        if (token == null || !SINGLE_TOKEN.matcher(token).matches()) {
            throw new PushyDeliveryException(Code.INVALID_RECIPIENT, false);
        }
        if (eventId == null || message == null || !validMessage(message) || issuedAt == null || expiresAt == null) {
            throw new PushyDeliveryException(Code.INVALID_PAYLOAD, false);
        }
        long issued = issuedAt.getEpochSecond();
        long expires = expiresAt.getEpochSecond();
        long now = clock.instant().getEpochSecond();
        if (issued < 0 || expires <= issued || expires - issued > properties.getMaxTestTtlSeconds()
                || (issued > now && issued - now > properties.getClockSkewSeconds())) {
            throw new PushyDeliveryException(Code.INVALID_PAYLOAD, false);
        }
        if (expires <= now) {
            throw new PushyDeliveryException(Code.EXPIRED, false);
        }
        return expires - now;
    }

    private boolean validMessage(String message) {
        if (message.isEmpty() || message.codePointCount(0, message.length()) > properties.getMaxMessageLength()) {
            return false;
        }
        boolean hasText = false;
        for (int offset = 0; offset < message.length();) {
            int point = message.codePointAt(offset);
            if (Character.isISOControl(point)
                    || (point >= Character.MIN_SURROGATE && point <= Character.MAX_SURROGATE)) {
                return false;
            }
            hasText |= !Character.isWhitespace(point) && !Character.isSpaceChar(point);
            offset += Character.charCount(point);
        }
        return hasText;
    }

    private PushySendResult parseResponse(int status, byte[] bytes) {
        if (status == 401 || status == 403) {
            throw new PushyDeliveryException(Code.AUTHENTICATION_FAILED, false);
        }
        if (status == 429) {
            throw new PushyDeliveryException(Code.RATE_LIMITED, true);
        }
        if (status >= 500 && status <= 599) {
            throw new PushyDeliveryException(Code.PROVIDER_UNAVAILABLE, true);
        }
        JsonNode response = null;
        try {
            response = json.readTree(bytes);
        } catch (RuntimeException ignored) {
            // Parser errors may contain provider data; expose only the stable classification below.
        }
        if (status < 200 || status >= 300) {
            JsonNode code = response == null ? null : response.get("code");
            if (status == 400 && code != null && code.isString() && "NO_RECIPIENTS".equals(code.asString())) {
                throw new PushyDeliveryException(Code.INVALID_RECIPIENT, false);
            }
            throw new PushyDeliveryException(Code.PROVIDER_REJECTED, false);
        }
        if (response == null || !response.isObject()) {
            throw new PushyDeliveryException(Code.INVALID_RESPONSE, true);
        }
        JsonNode success = response.get("success");
        JsonNode id = response.get("id");
        JsonNode info = response.get("info");
        if (success == null || !success.isBoolean() || !success.booleanValue()
                || id == null || !id.isString() || !PROVIDER_ID.matcher(id.asString()).matches()
                || info == null || !info.isObject()) {
            throw new PushyDeliveryException(Code.INVALID_RESPONSE, true);
        }
        JsonNode devices = info.get("devices");
        JsonNode failed = info.get("failed");
        if ((devices != null && devices.isIntegralNumber() && devices.canConvertToLong() && devices.asLong() == 0)
                || (failed != null && failed.isArray() && !failed.isEmpty())) {
            throw new PushyDeliveryException(Code.INVALID_RECIPIENT, false);
        }
        if (devices == null || !devices.isIntegralNumber() || !devices.canConvertToLong() || devices.asLong() != 1
                || (failed != null && !failed.isArray())) {
            throw new PushyDeliveryException(Code.INVALID_RESPONSE, true);
        }
        return new PushySendResult(id.asString());
    }

    private static boolean isLoopbackTestEndpoint(URI endpoint) {
        return endpoint != null && "http".equals(endpoint.getScheme())
                && ("127.0.0.1".equals(endpoint.getHost()) || "[::1]".equals(endpoint.getHost()))
                && endpoint.getPort() > 0 && "/push".equals(endpoint.getPath())
                && endpoint.getUserInfo() == null && endpoint.getQuery() == null && endpoint.getFragment() == null;
    }

    private static boolean causedByOversizedResponse(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof ResponseTooLargeException) {
                return true;
            }
        }
        return false;
    }

    private static final class ResponseTooLargeException extends RuntimeException {
        private ResponseTooLargeException() {
            super("Push provider response exceeded the size limit");
        }
    }

    private static final class LimitedBodySubscriber implements HttpResponse.BodySubscriber<byte[]> {
        private final int limit;
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private final CompletableFuture<byte[]> result = new CompletableFuture<>();
        private Flow.Subscription subscription;

        private LimitedBodySubscriber(int limit) {
            this.limit = limit;
        }

        @Override
        public CompletionStage<byte[]> getBody() {
            return result;
        }

        @Override
        public void onSubscribe(Flow.Subscription subscription) {
            if (this.subscription != null) {
                subscription.cancel();
                return;
            }
            this.subscription = subscription;
            subscription.request(1);
        }

        @Override
        public void onNext(List<ByteBuffer> buffers) {
            for (ByteBuffer buffer : buffers) {
                int count = buffer.remaining();
                if (count > limit - bytes.size()) {
                    subscription.cancel();
                    result.completeExceptionally(new ResponseTooLargeException());
                    return;
                }
                byte[] chunk = new byte[count];
                buffer.get(chunk);
                bytes.writeBytes(chunk);
            }
            subscription.request(1);
        }

        @Override
        public void onError(Throwable failure) {
            result.completeExceptionally(failure);
        }

        @Override
        public void onComplete() {
            result.complete(bytes.toByteArray());
        }
    }
}
