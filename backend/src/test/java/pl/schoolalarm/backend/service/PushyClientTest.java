package pl.schoolalarm.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import pl.schoolalarm.backend.config.PushyProperties;
import pl.schoolalarm.backend.model.PushOutboxJob;
import pl.schoolalarm.backend.service.PushyDeliveryException.Code;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class PushyClientTest {
    private static final String DUMMY_KEY = "only-a-unit-test-key";
    private static final String TOKEN = "test_device_token_0001";
    private static final String PROVIDER_ID = "5ea9b214b47cad768a35f13a";
    private static final String SUCCESS = """
            {"success":true,"id":"5ea9b214b47cad768a35f13a","info":{"devices":1}}
            """;
    private static final Instant NOW = Instant.parse("2026-10-19T10:00:00Z");
    private static final UUID EVENT_ID = UUID.fromString("c4bf6ff0-cf73-496b-845d-ccf7b5e816ba");
    private final JsonMapper json = JsonMapper.builder().build();
    private final PushyProperties properties = new PushyProperties();
    private final AtomicInteger requests = new AtomicInteger();
    private final AtomicReference<JsonNode> requestBody = new AtomicReference<>();
    private final AtomicReference<String> requestQuery = new AtomicReference<>();
    private final List<PushyClient> clients = new ArrayList<>();
    private HttpServer server;
    private ExecutorService serverExecutor;
    private URI endpoint;
    private volatile int status = 200;
    private volatile String response = SUCCESS;
    private volatile boolean slowBody;
    private CountDownLatch releaseBody;

    @BeforeEach
    void startServer() throws IOException {
        properties.setSecretApiKey(DUMMY_KEY);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        serverExecutor = Executors.newVirtualThreadPerTaskExecutor();
        server.setExecutor(serverExecutor);
        server.createContext("/push", this::reply);
        server.createContext("/redirect", exchange -> {
            requests.incrementAndGet();
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();
        endpoint = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/push");
    }

    @AfterEach
    void stopServer() {
        if (releaseBody != null) {
            releaseBody.countDown();
        }
        server.stop(0);
        serverExecutor.shutdownNow();
        clients.forEach(PushyClient::close);
    }

    @Test
    void sendsPhoneCompatiblePayloadAndOnlyTheRemainingLifetime() {
        Instant issuedAt = NOW.minusSeconds(20);
        var result = client().sendTest(TOKEN, EVENT_ID, "Alarm testowy — to tylko próba.",
                issuedAt, issuedAt.plusSeconds(120));

        assertThat(result.providerMessageId()).isEqualTo(PROVIDER_ID);
        assertThat(requests).hasValue(1);
        assertThat(requestQuery.get()).isEqualTo("api_key=" + DUMMY_KEY);
        JsonNode body = requestBody.get();
        assertThat(body.get("to").asString()).isEqualTo(TOKEN);
        assertThat(body.get("time_to_live").asLong()).isEqualTo(100);
        assertThat(body.has("notification")).isFalse();
        JsonNode data = body.get("data");
        assertThat(data.get("type").asString()).isEqualTo("alarm_test");
        assertThat(data.get("event_id").asString()).isEqualTo(EVENT_ID.toString());
        assertThat(data.get("issued_at").isIntegralNumber()).isTrue();
        assertThat(data.get("issued_at").asLong()).isEqualTo(issuedAt.getEpochSecond());
        assertThat(data.get("expires_at").asLong()).isEqualTo(issuedAt.plusSeconds(120).getEpochSecond());
        assertThat(data.get("message").asString()).isEqualTo("Alarm testowy — to tylko próba.");
    }

    @Test
    void schoolStartAndCancellationCarryTheSameAlarmAndIncreasingRevisionWithoutExtendingExpiry() {
        UUID alarm = UUID.randomUUID();
        UUID school = UUID.randomUUID();
        Instant logicalExpiry = NOW.plusSeconds(600);
        PushOutboxJob start = new PushOutboxJob(UUID.randomUUID(), UUID.randomUUID(), TOKEN,
                "Alarm testowy — to tylko próba.", NOW.minusSeconds(10), NOW.plusSeconds(110),
                UUID.randomUUID(), 1, "START", EVENT_ID, alarm, school, 1, logicalExpiry);

        client().sendAlarm(start);

        JsonNode startData = requestBody.get().get("data");
        assertThat(startData.get("type").asString()).isEqualTo("alarm_start");
        assertThat(startData.get("event_id").asString()).isEqualTo(EVENT_ID.toString());
        assertThat(startData.get("alarm_id").asString()).isEqualTo(alarm.toString());
        assertThat(startData.get("school_id").asString()).isEqualTo(school.toString());
        assertThat(startData.get("revision").asInt()).isEqualTo(1);
        assertThat(startData.get("alarm_expires_at").asLong()).isEqualTo(logicalExpiry.getEpochSecond());
        assertThat(requestBody.get().get("time_to_live").asLong()).isEqualTo(110);

        UUID cancelEvent = UUID.randomUUID();
        PushOutboxJob cancel = new PushOutboxJob(UUID.randomUUID(), start.endpointId(), TOKEN,
                "Alarm testowy został odwołany.", NOW, NOW.plusSeconds(120), UUID.randomUUID(), 1,
                "CANCEL", cancelEvent, alarm, school, 2, logicalExpiry);
        client().sendAlarm(cancel);

        JsonNode cancelData = requestBody.get().get("data");
        assertThat(cancelData.get("type").asString()).isEqualTo("alarm_cancel");
        assertThat(cancelData.get("event_id").asString()).isEqualTo(cancelEvent.toString());
        assertThat(cancelData.get("revision").asInt()).isEqualTo(2);
        assertThat(cancelData.get("alarm_expires_at").asLong()).isEqualTo(logicalExpiry.getEpochSecond());
    }

    @Test
    void malformedSchoolEventIsRejectedBeforeOpeningAnyConnection() {
        PushOutboxJob inconsistent = new PushOutboxJob(UUID.randomUUID(), UUID.randomUUID(), TOKEN,
                "Alarm testowy — to tylko próba.", NOW, NOW.plusSeconds(120), UUID.randomUUID(), 1,
                "START", EVENT_ID, UUID.randomUUID(), UUID.randomUUID(), 2, NOW.plusSeconds(600));

        assertDeliveryFailure(Code.INVALID_PAYLOAD, false, () -> client().sendAlarm(inconsistent));
        assertThat(requests).hasValue(0);
    }

    @Test
    void bindingChallengeCarriesOnlyTheBoundControlPayloadWithoutNotificationsOrCredentials() {
        UUID device=UUID.randomUUID();
        String nonce="A".repeat(43);
        client().sendBindingChallenge(TOKEN,EVENT_ID,device,nonce,NOW.minusSeconds(10),NOW.plusSeconds(110));
        JsonNode body=requestBody.get();
        assertThat(body.has("notification")).isFalse();
        assertThat(body.get("time_to_live").asLong()).isEqualTo(110);
        JsonNode data=body.get("data");
        assertThat(data.size()).isEqualTo(6);
        assertThat(data.get("type").asString()).isEqualTo("push_binding_challenge");
        assertThat(data.get("device_id").asString()).isEqualTo(device.toString());
        assertThat(data.get("request_id").asString()).isEqualTo(EVENT_ID.toString());
        assertThat(data.get("nonce").asString()).isEqualTo(nonce);
        assertThat(data.toString()).doesNotContain(TOKEN,DUMMY_KEY,"http");
    }

    @Test
    void invalidOrExpiredBindingProofNeverOpensAConnection() {
        assertDeliveryFailure(Code.INVALID_PAYLOAD,false,()->client().sendBindingChallenge(TOKEN,EVENT_ID,
                UUID.randomUUID(),"wrong",NOW,NOW.plusSeconds(120)));
        assertDeliveryFailure(Code.INVALID_PAYLOAD,false,()->client().sendBindingChallenge(TOKEN,EVENT_ID,
                UUID.randomUUID(),"A".repeat(43),NOW,NOW.plusSeconds(601)));
        assertDeliveryFailure(Code.EXPIRED,false,()->client().sendBindingChallenge(TOKEN,EVENT_ID,
                UUID.randomUUID(),"A".repeat(43),NOW.minusSeconds(120),NOW));
        assertThat(requests).hasValue(0);
    }

    @Test
    void stateChangedIsASilentScopedHintWithBoundedRemainingLifetimeAndNoSecrets() {
        UUID device = UUID.randomUUID();
        UUID school = UUID.randomUUID();
        client().sendStateChanged(TOKEN, EVENT_ID, device, school, NOW.minusSeconds(20), NOW.plusSeconds(280));
        JsonNode body = requestBody.get();
        JsonNode data = body.get("data");
        assertThat(body.has("notification")).isFalse();
        assertThat(body.get("time_to_live").asLong()).isEqualTo(280);
        assertThat(data.size()).isEqualTo(6);
        assertThat(data.get("type").asString()).isEqualTo("state_changed");
        assertThat(data.get("event_id").asString()).isEqualTo(EVENT_ID.toString());
        assertThat(data.get("device_id").asString()).isEqualTo(device.toString());
        assertThat(data.get("school_id").asString()).isEqualTo(school.toString());
        assertThat(data.get("issued_at").asLong()).isEqualTo(NOW.minusSeconds(20).getEpochSecond());
        assertThat(data.get("expires_at").asLong()).isEqualTo(NOW.plusSeconds(280).getEpochSecond());
        assertThat(data.toString()).doesNotContain(TOKEN, DUMMY_KEY, "http", "revoke", "message");
    }

    @Test
    void invalidOrExpiredStateHintNeverOpensAConnection() {
        UUID device = UUID.randomUUID();
        UUID school = UUID.randomUUID();
        assertDeliveryFailure(Code.INVALID_PAYLOAD, false, () -> client().sendStateChanged(TOKEN, EVENT_ID,
                null, school, NOW, NOW.plusSeconds(120)));
        assertDeliveryFailure(Code.INVALID_PAYLOAD, false, () -> client().sendStateChanged(TOKEN, EVENT_ID,
                device, school, NOW, NOW.plusSeconds(301)));
        assertDeliveryFailure(Code.EXPIRED, false, () -> client().sendStateChanged(TOKEN, EVENT_ID,
                device, school, NOW.minusSeconds(120), NOW));
        assertThat(requests).hasValue(0);
    }

    @Test
    void missingSecretDisablesSendingBeforeOpeningAnyConnection() {
        properties.setSecretApiKey("  ");
        PushyClient client = client();

        assertThat(client.isConfigured()).isFalse();
        assertDeliveryFailure(Code.NOT_CONFIGURED, false, () -> send(client));
        assertThat(requests).hasValue(0);
    }

    @Test
    void encodesSecretAsOneQueryValue() {
        properties.setSecretApiKey("unit-test+value&only=example");

        send(client());

        assertThat(requestQuery.get()).isEqualTo("api_key=unit-test%2Bvalue%26only%3Dexample");
    }

    @Test
    void expiredAndFutureTestsNeverReachTheProvider() {
        PushyClient client = client();
        assertDeliveryFailure(Code.EXPIRED, false,
                () -> client.sendTest(TOKEN, EVENT_ID, "Test", NOW.minusSeconds(120), NOW));
        assertDeliveryFailure(Code.INVALID_PAYLOAD, false,
                () -> client.sendTest(TOKEN, EVENT_ID, "Test", NOW.plusSeconds(31), NOW.plusSeconds(120)));
        assertDeliveryFailure(Code.INVALID_PAYLOAD, false,
                () -> client.sendTest(TOKEN, EVENT_ID, "Test", NOW, NOW.plusSeconds(301)));
        assertThat(requests).hasValue(0);
    }

    @Test
    void rejectsTopicRoutingMissingIdsAndUnsafeMessagesBeforeNetwork() {
        PushyClient client = client();
        assertDeliveryFailure(Code.INVALID_RECIPIENT, false,
                () -> client.sendTest("/topics/all-schools", EVENT_ID, "Test", NOW, NOW.plusSeconds(120)));
        assertDeliveryFailure(Code.INVALID_RECIPIENT, false,
                () -> client.sendTest("one,two", EVENT_ID, "Test", NOW, NOW.plusSeconds(120)));
        assertDeliveryFailure(Code.INVALID_PAYLOAD, false,
                () -> client.sendTest(TOKEN, null, "Test", NOW, NOW.plusSeconds(120)));
        for (String message : new String[]{"", "\u2003\u00a0", "Test\nmessage", "\uD800", "x".repeat(241)}) {
            assertDeliveryFailure(Code.INVALID_PAYLOAD, false,
                    () -> client.sendTest(TOKEN, EVENT_ID, message, NOW, NOW.plusSeconds(120)));
        }
        assertThat(requests).hasValue(0);
    }

    @Test
    void messageLimitCountsUnicodeCodePoints() {
        properties.setMaxMessageLength(32);
        PushyClient client = client();

        assertThatCode(() -> client.sendTest(TOKEN, EVENT_ID, "\uD83D\uDE00".repeat(32), NOW,
                NOW.plusSeconds(120))).doesNotThrowAnyException();
        assertDeliveryFailure(Code.INVALID_PAYLOAD, false,
                () -> client.sendTest(TOKEN, EVENT_ID, "\uD83D\uDE00".repeat(33), NOW,
                        NOW.plusSeconds(120)));
        assertThat(requests).hasValue(1);
    }

    @Test
    void honorsTheConfiguredPhoneLifetimeAndClockSkewLimits() {
        properties.setMaxTestTtlSeconds(180);
        properties.setClockSkewSeconds(0);
        PushyClient client = client();

        assertDeliveryFailure(Code.INVALID_PAYLOAD, false,
                () -> client.sendTest(TOKEN, EVENT_ID, "Test", NOW.plusSeconds(1), NOW.plusSeconds(120)));
        assertDeliveryFailure(Code.INVALID_PAYLOAD, false,
                () -> client.sendTest(TOKEN, EVENT_ID, "Test", NOW, NOW.plusSeconds(181)));
        assertThatCode(() -> client.sendTest(TOKEN, EVENT_ID, "Test", NOW,
                NOW.plusSeconds(180))).doesNotThrowAnyException();
        assertThat(requests).hasValue(1);
    }

    @ParameterizedTest
    @MethodSource("httpFailures")
    void classifiesFailuresWithoutExposingProviderDetails(int responseStatus, String responseBody,
            Code code, boolean retryable) {
        status = responseStatus;
        response = responseBody;

        assertDeliveryFailure(code, retryable, () -> send(client()));
        assertThat(requests).hasValue(1);
    }

    private static Stream<Arguments> httpFailures() {
        return Stream.of(
                Arguments.of(400, "{\"code\":\"NO_RECIPIENTS\",\"error\":\"private provider error\"}",
                        Code.INVALID_RECIPIENT, false),
                Arguments.of(400, "{\"code\":\"PAYLOAD_LIMIT_EXCEEDED\"}", Code.PROVIDER_REJECTED, false),
                Arguments.of(401, "private provider error", Code.AUTHENTICATION_FAILED, false),
                Arguments.of(403, "private provider error", Code.AUTHENTICATION_FAILED, false),
                Arguments.of(429, "private provider error", Code.RATE_LIMITED, true),
                Arguments.of(500, "private provider error", Code.PROVIDER_UNAVAILABLE, true),
                Arguments.of(503, "private provider error", Code.PROVIDER_UNAVAILABLE, true));
    }

    @ParameterizedTest
    @MethodSource("invalidSuccesses")
    void neverMistakesAnUnacceptedOrMalformedResponseForAcceptance(String responseBody, Code code) {
        response = responseBody;

        assertDeliveryFailure(code, code == Code.INVALID_RESPONSE, () -> send(client()));
    }

    private static Stream<Arguments> invalidSuccesses() {
        return Stream.of(
                Arguments.of("not JSON", Code.INVALID_RESPONSE),
                Arguments.of("null", Code.INVALID_RESPONSE),
                Arguments.of("{\"success\":true}", Code.INVALID_RESPONSE),
                Arguments.of("{\"success\":\"true\",\"id\":\"ok\",\"info\":{\"devices\":1}}", Code.INVALID_RESPONSE),
                Arguments.of("{\"success\":true,\"id\":\"ok\",\"info\":{\"devices\":0}}", Code.INVALID_RECIPIENT),
                Arguments.of("{\"success\":true,\"id\":\"ok\",\"info\":{\"devices\":2}}", Code.INVALID_RESPONSE),
                Arguments.of("{\"success\":true,\"id\":\"ok\",\"info\":{\"devices\":18446744073709551617}}",
                        Code.INVALID_RESPONSE),
                Arguments.of("{\"success\":true,\"id\":\"ok\",\"info\":{\"devices\":\"1\"}}", Code.INVALID_RESPONSE),
                Arguments.of("{\"success\":true,\"id\":\"ok\",\"info\":{\"devices\":1,\"failed\":[\"secret-token\"]}}",
                        Code.INVALID_RECIPIENT),
                Arguments.of("{\"success\":true,\"id\":\"ok\",\"info\":{\"devices\":1,\"failed\":false}}",
                        Code.INVALID_RESPONSE),
                Arguments.of("{\"success\":true,\"id\":\"invalid/id\",\"info\":{\"devices\":1}}", Code.INVALID_RESPONSE));
    }

    @Test
    void acceptsAnExplicitEmptyFailedList() {
        response = "{\"success\":true,\"id\":\"ok\",\"info\":{\"devices\":1,\"failed\":[]}}";

        assertThat(send(client()).providerMessageId()).isEqualTo("ok");
    }

    @Test
    void refusesRedirectsInsteadOfSendingTheSecretToAnotherLocation() {
        status = 302;
        response = "";

        assertDeliveryFailure(Code.PROVIDER_REJECTED, false, () -> send(client()));
        assertThat(requests).hasValue(1);
    }

    @Test
    void boundsResponseSizeBeforeAllocatingTheEntireBody() {
        response = "sensitive data".repeat(3000);

        assertDeliveryFailure(Code.INVALID_RESPONSE, true, () -> send(client()));
    }

    @Test
    void deadlineCoversABodyThatStallsAfterHeaders() {
        properties.setRequestTimeout(Duration.ofMillis(300));
        releaseBody = new CountDownLatch(1);
        slowBody = true;

        long start = System.nanoTime();
        assertDeliveryFailure(Code.TRANSPORT_ERROR, true, () -> send(client()));
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(3));
    }

    @Test
    void failureStackTraceContainsNeitherSecretNorTokenNorRawResponse() {
        response = "private provider error " + TOKEN + " " + DUMMY_KEY;
        try {
            send(client());
            throw new AssertionError("Expected a safe provider failure");
        } catch (PushyDeliveryException failure) {
            StringWriter text = new StringWriter();
            failure.printStackTrace(new PrintWriter(text));
            assertThat(text.toString()).doesNotContain(DUMMY_KEY, TOKEN, "api_key", "private provider error");
            assertThat(failure.getCause()).isNull();
        }
    }

    @Test
    void doesNotAllowArbitraryProviderUrlsEvenThroughTheTestSeam() {
        assertThatThrownBy(() -> new PushyClient(properties, json, Clock.fixed(NOW, ZoneOffset.UTC),
                URI.create("https://example.com/push")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Invalid push provider endpoint");
    }

    private PushyClient client() {
        PushyClient client = new PushyClient(properties, json, Clock.fixed(NOW, ZoneOffset.UTC), endpoint);
        clients.add(client);
        return client;
    }

    private pl.schoolalarm.backend.model.PushySendResult send(PushyClient client) {
        return client.sendTest(TOKEN, EVENT_ID, "Alarm testowy — to tylko próba.", NOW, NOW.plusSeconds(120));
    }

    private static void assertDeliveryFailure(Code code, boolean retryable, Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(PushyDeliveryException.class, failure -> {
            assertThat(failure.code()).isEqualTo(code);
            assertThat(failure.retryable()).isEqualTo(retryable);
            assertThat(failure.getCause()).isNull();
        });
    }

    private void reply(HttpExchange exchange) throws IOException {
        requests.incrementAndGet();
        requestQuery.set(exchange.getRequestURI().getRawQuery());
        requestBody.set(json.readTree(exchange.getRequestBody().readAllBytes()));
        assertThat(exchange.getRequestMethod()).isEqualTo("POST");
        assertThat(exchange.getRequestHeaders().getFirst("Content-Type")).isEqualTo("application/json");
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        if (status == 302) {
            exchange.getResponseHeaders().set("Location", endpoint.resolve("/redirect").toString());
        }
        byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
        try {
            exchange.sendResponseHeaders(status, Math.max(bytes.length, 1));
            if (slowBody) {
                exchange.getResponseBody().write('{');
                exchange.getResponseBody().flush();
                releaseBody.await();
            } else {
                exchange.getResponseBody().write(bytes.length == 0 ? new byte[]{' '} : bytes);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } finally {
            exchange.close();
        }
    }
}
