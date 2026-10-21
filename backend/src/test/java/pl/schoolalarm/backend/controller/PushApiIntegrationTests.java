package pl.schoolalarm.backend.controller;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import pl.schoolalarm.backend.config.TestDatabaseConfiguration;
import pl.schoolalarm.backend.security.DeviceApiTokenService;
import pl.schoolalarm.backend.security.PushBindingSecrets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.security.user.name=push-api-test-admin",
        "spring.security.user.password=test-only-admin-password",
        "alarm.pushy.secret-api-key=test-only-pushy-secret",
        "alarm.push-outbox.enabled=false",
        "alarm.push-api.endpoint-device-limit=1000",
        "alarm.push-api.endpoint-ip-limit=1000",
        "alarm.push-api.test-device-limit=1000",
        "alarm.push-api.test-ip-limit=1000"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestDatabaseConfiguration.class)
@Transactional
class PushApiIntegrationTests {

    private static final String ENDPOINT = "/api/devices/me/push-endpoint";
    private static final String TESTS = "/api/devices/me/push-tests";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DeviceApiTokenService apiTokens;

    @Autowired private PushBindingSecrets bindingSecrets;

    private UUID school;

    @BeforeEach
    void requireAnIsolatedDatabaseBeforeCreatingFixtures() {
        assertThat(jdbc.queryForObject("SELECT current_database()", String.class))
                .containsIgnoringCase("test");
        school = jdbc.queryForObject("INSERT INTO schools (name) VALUES (?) RETURNING id", UUID.class,
                "Push API test school " + UUID.randomUUID());
    }

    @Test
    void registrationUsesTheBearerOwnerAndNeverReturnsItsTokens() throws Exception {
        Installation owner = installation(1);
        Installation other = installation(1);
        String pushToken = pushToken();
        UUID requestId=UUID.randomUUID();

        MvcResult result = mvc.perform(put(ENDPOINT).header("Authorization", owner.authorization())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"token":"%s","deviceId":"%s","schoolId":"%s","provider":"OTHER","requestId":"%s"}
                                """.formatted(pushToken, other.id(), UUID.randomUUID(),requestId)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.provider").value("PUSHY"))
                .andExpect(jsonPath("$.active").value(false))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andReturn();

        confirm(owner,requestId);

        assertThat(jdbc.queryForObject("SELECT device_id FROM push_endpoints WHERE token = ?", UUID.class,
                pushToken)).isEqualTo(owner.id());
        assertThat(jdbc.queryForObject("SELECT p.name FROM push_providers p JOIN push_endpoints e "
                + "ON e.provider_id = p.id WHERE e.token = ?", String.class, pushToken)).isEqualTo("PUSHY");
        assertThat(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .doesNotContain(pushToken, owner.apiToken(), other.apiToken());
        assertThat(result.getRequest().getSession(false)).isNull();
        assertThat(result.getResponse().getHeader("Set-Cookie")).isNull();
    }

    @Test
    void repeatedRegistrationIsIdempotentAndRotationRetiresThePreviousEndpoint() throws Exception {
        Installation owner = installation(1);
        String first = pushToken();
        String second = pushToken();
        register(owner, first);
        register(owner, first);
        assertThat(endpointCount(owner, false)).isEqualTo(1);

        register(owner, second);

        assertThat(endpointCount(owner, true)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT active FROM push_endpoints WHERE token = ?", Boolean.class,
                first)).isFalse();
        assertThat(jdbc.queryForObject("SELECT active FROM push_endpoints WHERE token = ?", Boolean.class,
                second)).isTrue();
    }

    @Test
    void aRoutingTokenCannotBeTakenOverByAnotherInstallation() throws Exception {
        Installation owner = installation(1);
        Installation stranger = installation(1);
        String pushToken = pushToken();
        register(owner, pushToken);

        mvc.perform(put(ENDPOINT).header("Authorization", stranger.authorization())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + pushToken + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                        .doesNotContain(pushToken, owner.id().toString()));
        assertThat(jdbc.queryForObject("SELECT device_id FROM push_endpoints WHERE token = ?", UUID.class,
                pushToken)).isEqualTo(owner.id());
        assertThat(endpointCount(stranger, false)).isZero();
    }

    @Test
    void unregisteringARouteDoesNotAllowAnotherDeviceToTakeItsHistoricalOwnership() throws Exception {
        Installation owner = installation(1);
        Installation stranger = installation(1);
        String routingToken = pushToken();
        register(owner, routingToken);
        mvc.perform(delete(ENDPOINT).header("Authorization", owner.authorization()))
                .andExpect(status().isNoContent());

        mvc.perform(put(ENDPOINT).header("Authorization", stranger.authorization())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + routingToken + "\"}"))
                .andExpect(status().isConflict());

        assertThat(jdbc.queryForObject("SELECT device_id FROM push_endpoints WHERE token = ?", UUID.class,
                routingToken)).isEqualTo(owner.id());
        assertThat(endpointCount(stranger, false)).isZero();
    }

    @Test
    void unregisterIsIdempotentAndPreservesExistingQueueHistory() throws Exception {
        Installation owner = installation(1);
        String pushToken = pushToken();
        register(owner, pushToken);
        String eventId = (String) queue(owner, UUID.randomUUID()).get("eventId");

        for (int call = 0; call < 2; call++) {
            mvc.perform(delete(ENDPOINT).header("Authorization", owner.authorization()))
                    .andExpect(status().isNoContent());
        }

        assertThat(jdbc.queryForObject("SELECT active FROM push_endpoints WHERE token = ?", Boolean.class,
                pushToken)).isFalse();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification_outbox WHERE id = ?", Long.class,
                UUID.fromString(eventId))).isEqualTo(1);
    }

    @Test
    void onlyAndroidEndpointsAreAcceptedUntilIosSupportIsImplemented() throws Exception {
        Installation iphone = installation(2);

        mvc.perform(put(ENDPOINT).header("Authorization", iphone.authorization())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + pushToken() + "\"}"))
                .andExpect(status().isUnprocessableEntity());
        assertThat(endpointCount(iphone, false)).isZero();
    }

    @Test
    void malformedRoutingTokensAreRejectedWithoutPersistingOrEchoingTheirValues() throws Exception {
        Installation owner = installation(1);
        String[] invalidRequests = {
                "{}", "{\"token\":null}", "{\"token\":\"\"}", "{\"token\":\"   \"}",
                "{\"token\":123}", "{\"token\":true}", "{\"token\":[]}",
                "{\"token\":\"invalid token with spaces\"}",
                "{\"token\":\"bad\\ntoken\"}", "{\"token\":\"" + "a".repeat(4097) + "\"}"
        };
        for (String request : invalidRequests) {
            mvc.perform(put(ENDPOINT).header("Authorization", owner.authorization())
                            .contentType(MediaType.APPLICATION_JSON).content(request))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                    .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                            .doesNotContain("invalid token with spaces", "bad\\ntoken", owner.apiToken()));
        }
        assertThat(endpointCount(owner, false)).isZero();
    }

    @Test
    void testsQueueOnlyForTheCurrentDeviceAndRequestIdsPreventDuplicateDelivery() throws Exception {
        Installation owner = installation(1);
        Installation stranger = installation(1);
        register(owner, pushToken());
        register(stranger, pushToken());
        UUID requestId = UUID.randomUUID();

        Map<String, Object> first = queue(owner, requestId);
        Map<String, Object> repeated = queue(owner, requestId);
        assertThat(repeated).isEqualTo(first);
        UUID eventId = UUID.fromString((String) first.get("eventId"));
        assertThat(first.get("status")).isEqualTo("PENDING");
        Instant createdAt = Instant.parse((String) first.get("createdAt"));
        Instant expiresAt = Instant.parse((String) first.get("expiresAt"));
        assertThat(expiresAt).isAfter(createdAt).isBeforeOrEqualTo(createdAt.plusSeconds(300));
        assertThat(jdbc.queryForObject("""
                SELECT e.device_id FROM notification_outbox n
                JOIN push_endpoints e ON e.id = n.push_endpoint_id WHERE n.id = ?
                """, UUID.class, eventId)).isEqualTo(owner.id());
        assertThat(jdbc.queryForObject("SELECT alarm_history_id FROM notification_outbox WHERE id = ?",
                UUID.class, eventId)).isNull();
        assertThat(jdbc.queryForObject("SELECT event_type FROM notification_outbox WHERE id = ?",
                String.class, eventId)).isEqualTo("TEST");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification_outbox WHERE request_id = ?",
                Long.class, requestId)).isEqualTo(1);

        mvc.perform(get(TESTS + "/{id}", eventId).header("Authorization", owner.authorization()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.eventId").value(eventId.toString()))
                .andExpect(jsonPath("$.status").value("PENDING"));
        mvc.perform(get(TESTS + "/{id}", eventId).header("Authorization", stranger.authorization()))
                .andExpect(status().isNotFound());
        mvc.perform(get(TESTS + "/{id}", UUID.randomUUID()).header("Authorization", stranger.authorization()))
                .andExpect(status().isNotFound());
    }

    @Test
    void callersCannotChooseAnotherRecipientOrTheAlarmMessage() throws Exception {
        Installation owner = installation(1);
        Installation stranger = installation(1);
        String ownerPushToken = pushToken();
        String otherPushToken = pushToken();
        register(owner, ownerPushToken);
        register(stranger, otherPushToken);

        MvcResult result = mvc.perform(post(TESTS).header("Authorization", owner.authorization())
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"requestId":"%s","deviceId":"%s","token":"%s","to":"%s",
                                 "message":"attacker selected message","type":"alarm_start"}
                                """.formatted(UUID.randomUUID(), stranger.id(), otherPushToken, otherPushToken)))
                .andExpect(status().isAccepted()).andReturn();
        UUID eventId = UUID.fromString((String) body(result).get("eventId"));

        assertThat(jdbc.queryForObject("""
                SELECT e.device_id FROM notification_outbox n
                JOIN push_endpoints e ON e.id = n.push_endpoint_id WHERE n.id = ?
                """, UUID.class, eventId)).isEqualTo(owner.id());
        assertThat(jdbc.queryForObject("SELECT message FROM notification_outbox WHERE id = ?", String.class,
                eventId)).isNotEqualTo("attacker selected message");
        assertThat(result.getResponse().getContentAsString())
                .doesNotContain(ownerPushToken, otherPushToken, "attacker selected message");
    }

    @Test
    void theSameRequestRemainsIdempotentAcrossRoutingTokenRotation() throws Exception {
        Installation owner = installation(1);
        register(owner, pushToken());
        UUID requestId = UUID.randomUUID();
        Map<String, Object> original = queue(owner, requestId);

        register(owner, pushToken());
        Map<String, Object> repeated = queue(owner, requestId);

        assertThat(repeated.get("eventId")).isEqualTo(original.get("eventId"));
        assertThat(repeated.get("createdAt")).isEqualTo(original.get("createdAt"));
        assertThat(repeated.get("expiresAt")).isEqualTo(original.get("expiresAt"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification_outbox WHERE request_id = ?",
                Long.class, requestId)).isEqualTo(1);
    }

    @Test
    void requestIdsAreScopedToTheirDeviceAndDoNotExposeAnotherInstallationsEvents() throws Exception {
        Installation first = installation(1);
        Installation second = installation(1);
        register(first, pushToken());
        register(second, pushToken());
        UUID requestId = UUID.randomUUID();

        Map<String, Object> firstEvent = queue(first, requestId);
        Map<String, Object> secondEvent = queue(second, requestId);

        assertThat(secondEvent.get("eventId")).isNotEqualTo(firstEvent.get("eventId"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification_outbox WHERE request_id = ?",
                Long.class, requestId)).isEqualTo(2);
    }

    @Test
    void aTestCannotBeQueuedUntilAnActiveEndpointExists() throws Exception {
        Installation owner = installation(1);

        mvc.perform(post(TESTS).header("Authorization", owner.authorization())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PUSH_ENDPOINT_REQUIRED"));
        register(owner, pushToken());
        mvc.perform(delete(ENDPOINT).header("Authorization", owner.authorization()))
                .andExpect(status().isNoContent());
        mvc.perform(post(TESTS).header("Authorization", owner.authorization())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PUSH_ENDPOINT_REQUIRED"));

        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM notification_outbox n
                JOIN push_endpoints e ON e.id = n.push_endpoint_id WHERE e.device_id = ?
                """, Long.class, owner.id())).isZero();
    }

    @Test
    void nullOrMalformedTestRequestIdsCannotCreateEvents() throws Exception {
        Installation owner = installation(1);
        register(owner, pushToken());
        long before = jdbc.queryForObject("SELECT COUNT(*) FROM notification_outbox", Long.class);

        for (String request : new String[]{"{}", "{\"requestId\":null}", "{\"requestId\":\"not-a-uuid\"}",
                "{\"requestId\":123}", "{\"requestId\":[]}"}) {
            mvc.perform(post(TESTS).header("Authorization", owner.authorization())
                            .contentType(MediaType.APPLICATION_JSON).content(request))
                    .andExpect(status().isBadRequest());
        }

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification_outbox", Long.class)).isEqualTo(before);
    }

    @Test
    void allPushRoutesRequireADeviceBearerEvenWithAnAdminBrowserSession() throws Exception {
        MockHttpSession administrator = (MockHttpSession) mvc.perform(post("/login").with(csrf())
                        .param("username", "push-api-test-admin").param("password", "test-only-admin-password"))
                .andExpect(redirectedUrl("/mfa")).andReturn().getRequest().getSession(false);

        for (MockHttpSession session : new MockHttpSession[]{null, administrator}) {
            var register = put(ENDPOINT).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"token\":\"" + pushToken() + "\"}");
            var remove = delete(ENDPOINT);
            var queue = post(TESTS).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"requestId\":\"" + UUID.randomUUID() + "\"}");
            var read = get(TESTS + "/{id}", UUID.randomUUID());
            if (session != null) {
                register.session(session);
                remove.session(session);
                queue.session(session);
                read.session(session);
            }
            mvc.perform(register).andExpect(status().isUnauthorized());
            mvc.perform(remove).andExpect(status().isUnauthorized());
            mvc.perform(queue).andExpect(status().isUnauthorized());
            mvc.perform(read).andExpect(status().isUnauthorized());
        }
    }

    @Test
    void aRevokedDeviceCredentialCannotReadOrMutateItsPushConfiguration() throws Exception {
        Installation owner = installation(1);
        register(owner, pushToken());
        String eventId = (String) queue(owner, UUID.randomUUID()).get("eventId");
        jdbc.update("UPDATE devices SET api_token_hash = NULL WHERE id = ?", owner.id());

        mvc.perform(delete(ENDPOINT).header("Authorization", owner.authorization()))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(TESTS + "/{id}", eventId).header("Authorization", owner.authorization()))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(TESTS).header("Authorization", owner.authorization())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isUnauthorized());
    }

    private Installation installation(int platformId) {
        String apiToken = apiTokens.generate();
        UUID id = jdbc.queryForObject("""
                INSERT INTO devices (school_id, platform_id, role_id, api_token_hash)
                VALUES (?, ?, 1, ?) RETURNING id
                """, UUID.class, school, platformId, apiTokens.hash(apiToken));
        return new Installation(id, apiToken);
    }

    private void register(Installation installation, String token) throws Exception {
        UUID requestId=UUID.randomUUID();
        MvcResult result=mvc.perform(put(ENDPOINT).header("Authorization", installation.authorization())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"token\":\"" + token + "\",\"requestId\":\""+requestId+"\"}"))
                .andExpect(status().isOk()).andReturn();
        if (!Boolean.TRUE.equals(body(result).get("active"))) confirm(installation,requestId);
    }

    private void confirm(Installation installation, UUID requestId) throws Exception {
        Map<String,Object> stored=jdbc.queryForMap("SELECT token_hash,encrypted_nonce FROM push_binding_challenges WHERE device_id=? AND request_id=?",installation.id(),requestId);
        String nonce=bindingSecrets.decrypt(installation.id(),requestId,(String)stored.get("token_hash"),(String)stored.get("encrypted_nonce"));
        mvc.perform(post(ENDPOINT+"/confirm").header("Authorization",installation.authorization())
                .contentType(MediaType.APPLICATION_JSON).content("{\"requestId\":\""+requestId+"\",\"nonce\":\""+nonce+"\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    private Map<String, Object> queue(Installation installation, UUID requestId) throws Exception {
        MvcResult result = mvc.perform(post(TESTS).header("Authorization", installation.authorization())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\":\"" + requestId + "\"}"))
                .andExpect(status().isAccepted())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn();
        assertThat(result.getResponse().getContentAsString()).doesNotContain(installation.apiToken());
        return body(result);
    }

    private long endpointCount(Installation installation, boolean activeOnly) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM push_endpoints WHERE device_id = ?"
                + (activeOnly ? " AND active" : ""), Long.class, installation.id());
    }

    private static String pushToken() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    private static Map<String, Object> body(MvcResult result) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(StandardCharsets.UTF_8), "$");
    }

    private record Installation(UUID id, String apiToken) {
        String authorization() {
            return "Bearer " + apiToken;
        }
    }
}

@SpringBootTest(properties = {
        "alarm.pushy.secret-api-key=",
        "alarm.push-outbox.enabled=false"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestDatabaseConfiguration.class)
@Transactional
class PushApiWithoutKeyIntegrationTests {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DeviceApiTokenService apiTokens;

    @Test
    void aMissingServerSecretRejectsTestRequestsWithoutCreatingAQueueEntry() throws Exception {
        assertThat(jdbc.queryForObject("SELECT current_database()", String.class))
                .containsIgnoringCase("test");
        UUID school = jdbc.queryForObject("INSERT INTO schools (name) VALUES (?) RETURNING id", UUID.class,
                "Push missing secret test school " + UUID.randomUUID());
        String apiToken = apiTokens.generate();
        UUID device = jdbc.queryForObject("""
                INSERT INTO devices (school_id, platform_id, role_id, api_token_hash)
                VALUES (?, 1, 1, ?) RETURNING id
                """, UUID.class, school, apiTokens.hash(apiToken));
        jdbc.update("""
                INSERT INTO push_endpoints (device_id, provider_id, token)
                VALUES (?, (SELECT id FROM push_providers WHERE name = 'PUSHY'), ?)
                """, device, UUID.randomUUID().toString().replace("-", ""));
        long before = jdbc.queryForObject("SELECT COUNT(*) FROM notification_outbox", Long.class);

        mvc.perform(post("/api/devices/me/push-tests").header("Authorization", "Bearer " + apiToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("PUSH_NOT_CONFIGURED"));

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification_outbox", Long.class)).isEqualTo(before);
    }
}
