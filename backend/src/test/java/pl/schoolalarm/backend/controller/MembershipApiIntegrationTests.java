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
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import pl.schoolalarm.backend.config.TestDatabaseConfiguration;
import pl.schoolalarm.backend.security.DeviceApiTokenService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestDatabaseConfiguration.class)
@Transactional
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class MembershipApiIntegrationTests {
    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private DeviceApiTokenService tokens;

    @BeforeEach
    void requireIsolatedDatabase() {
        assertThat(jdbc.queryForObject("SELECT current_database()", String.class)).containsIgnoringCase("test");
    }

    @Test
    void previewShowsAuthoritativeSchoolAndRoleWithoutCreatingAnInstallation() throws Exception {
        UUID school = school();
        String code = invitation(school, 2);
        long count = count("devices");
        mvc.perform(post("/api/join-invitations/preview").header("Authorization", "Bearer invalid")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"" + code + "\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(header().doesNotExist("Set-Cookie"))
                .andExpect(jsonPath("$.schoolId").value(school.toString()))
                .andExpect(jsonPath("$.schoolName").value("Membership integration school"))
                .andExpect(jsonPath("$.role").value("TEACHER"))
                .andExpect(jsonPath("$.expiresAt").isString())
                .andExpect(jsonPath("$.code").doesNotExist());
        assertThat(count("devices")).isEqualTo(count);
        jdbc.update("UPDATE school_join_codes SET created_at = CURRENT_TIMESTAMP - INTERVAL '1 hour', expires_at = CURRENT_TIMESTAMP - INTERVAL '1 second' WHERE code = ?", code);
        mvc.perform(post("/api/join-invitations/preview").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\"}"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_JOIN_CODE"));
    }

    @Test
    void aLostTeacherJoinResponseCanBeRecoveredAfterTheInvitationExpiresWithoutDuplicatePersonOrDevice() throws Exception {
        String code = invitation(school(), 2);
        UUID requestId = UUID.randomUUID();
        String secret = tokens.generate();
        String body = joinBody(code, requestId, secret, "Anna", "Nowak");
        long devices = count("devices");
        long persons = count("persons");
        Map<String, Object> first = body(join(body));
        jdbc.update("UPDATE school_join_codes SET created_at = CURRENT_TIMESTAMP - INTERVAL '1 hour', expires_at = CURRENT_TIMESTAMP - INTERVAL '1 second' WHERE code = ?", code);
        assertThat(body(join(body))).isEqualTo(first);
        assertThat(count("devices")).isEqualTo(devices + 1);
        assertThat(count("persons")).isEqualTo(persons + 1);
        Map<String, Object> saved = jdbc.queryForMap("SELECT * FROM membership_join_attempts WHERE request_id = ?", requestId);
        assertThat(saved.values().toString()).doesNotContain(secret, (String) first.get("apiToken"), code, "Anna", "Nowak");
        assertThat(saved.get("device_id").toString()).isEqualTo(first.get("deviceId"));
        assertThat(saved.get("recovery_token_hash").toString()).matches("[0-9a-f]{64}");
        mvc.perform(get("/api/devices/me").header("Authorization", "Bearer " + first.get("apiToken")))
                .andExpect(status().isOk());
    }

    @Test
    void knowingTheAttemptIdDoesNotRecoverCredentialsAndDifferentBodiesCannotReuseIt() throws Exception {
        String code = invitation(school(), 2);
        UUID requestId = UUID.randomUUID();
        String secret = tokens.generate();
        join(joinBody(code, requestId, secret, "Anna", "Nowak"));
        for (String changed : new String[]{joinBody(code, requestId, tokens.generate(), "Anna", "Nowak"),
                joinBody(code, requestId, secret, "Maria", "Nowak")}) {
            mvc.perform(post("/api/devices/join").contentType(MediaType.APPLICATION_JSON).content(changed))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("JOIN_ATTEMPT_CONFLICT"))
                    .andExpect(jsonPath("$.apiToken").doesNotExist());
        }
        mvc.perform(post("/api/devices/join").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\",\"platform\":\"ANDROID\",\"requestId\":\"" + requestId + "\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_JOIN_RECOVERY"));
    }

    @Test
    void invalidTeacherDetailsLeaveNoAttemptAndCanBeCorrectedForTheSameRequestId() throws Exception {
        String code = invitation(school(), 2);
        UUID requestId = UUID.randomUUID();
        String secret = tokens.generate();
        mvc.perform(post("/api/devices/join").contentType(MediaType.APPLICATION_JSON)
                        .content(joinBody(code, requestId, secret, "Anna123", "Nowak")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_TEACHER_DETAILS"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM membership_join_attempts WHERE request_id = ?", Long.class, requestId))
                .isZero();
        join(joinBody(code, requestId, secret, "Anna", "Nowak"));
    }

    @Test
    void leavingRevokesCredentialSkipsAllPendingEventTypesAndCannotBeRecoveredAsAnActiveJoin() throws Exception {
        UUID school = school();
        String code = invitation(school, 1);
        String joinBody = joinBody(code, UUID.randomUUID(), tokens.generate(), null, null);
        Map<String, Object> installation = body(join(joinBody));
        UUID device = UUID.fromString((String) installation.get("deviceId"));
        String token = (String) installation.get("apiToken");
        UUID endpoint = register(token, tokens.generate());
        short category = 30000;
        jdbc.update("INSERT INTO alarm_categories (id,name,message,threat_level) VALUES (?,'Membership leave test','Test',0)", category);
        UUID alarm = jdbc.queryForObject("INSERT INTO alarm_history (school_id,alarm_category_id,message,triggered_by_device_id,expires_at) VALUES (?,?,'Test',?,CURRENT_TIMESTAMP + INTERVAL '5 minutes') RETURNING id", UUID.class, school, category, device);
        for (String type : new String[]{"START", "CANCEL"}) {
            UUID event = "START".equals(type)
                    ? jdbc.queryForObject("SELECT start_event_id FROM alarm_history WHERE id = ?", UUID.class, alarm)
                    : UUID.randomUUID();
            jdbc.update("INSERT INTO notification_outbox (alarm_history_id,push_endpoint_id,event_type,message,event_id,alarm_revision,expires_at) VALUES (?,?,?,'Test',?,?,CURRENT_TIMESTAMP + INTERVAL '1 minute')",
                    alarm, endpoint, type, event, "START".equals(type) ? 1 : 2);
        }
        jdbc.update("INSERT INTO notification_outbox (push_endpoint_id,event_type,request_id,message,status,lock_token,locked_until,expires_at) VALUES (?,'TEST',?,'Test','PROCESSING',?,CURRENT_TIMESTAMP + INTERVAL '30 seconds',CURRENT_TIMESTAMP + INTERVAL '1 minute')", endpoint, UUID.randomUUID(), UUID.randomUUID());

        mvc.perform(delete("/api/devices/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT api_token_hash FROM devices WHERE id = ?", String.class, device)).isNull();
        assertThat(jdbc.queryForObject("SELECT active FROM push_endpoints WHERE id = ?", Boolean.class, endpoint)).isFalse();
        assertThat(jdbc.queryForList("SELECT status FROM notification_outbox WHERE push_endpoint_id = ?", String.class, endpoint))
                .containsExactlyInAnyOrder("SKIPPED", "SKIPPED", "SKIPPED");
        mvc.perform(delete("/api/devices/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/devices/join").contentType(MediaType.APPLICATION_JSON).content(joinBody))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("JOIN_ATTEMPT_REVOKED"));
    }

    @Test
    void reinstallCannotClaimInactiveHistoricalPushRouteUntilAdministratorExplicitlyReleasesIt() throws Exception {
        UUID school = school();
        String code = invitation(school, 1);
        Map<String, Object> old = body(join(joinBody(code, UUID.randomUUID(), tokens.generate(), null, null)));
        Map<String, Object> replacement = body(join(joinBody(code, UUID.randomUUID(), tokens.generate(), null, null)));
        String pushToken = tokens.generate();
        UUID oldEndpoint = register((String) old.get("apiToken"), pushToken);
        mvc.perform(delete("/api/devices/me").header("Authorization", "Bearer " + old.get("apiToken")))
                .andExpect(status().isNoContent());
        mvc.perform(put("/api/devices/me/push-endpoint").header("Authorization", "Bearer " + replacement.get("apiToken"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"token\":\"" + pushToken + "\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PUSH_ENDPOINT_CONFLICT"));

        MockHttpSession verified = administratorSession();
        mvc.perform(get("/admin/device-recovery").param("deviceId", (String) old.get("deviceId"))
                        .with(user("recovery-admin").roles("SYSTEM_ADMIN")).session(verified))
                .andExpect(status().isOk()).andExpect(model().attributeExists("installation"));
        mvc.perform(post("/admin/devices/" + old.get("deviceId") + "/release-push-route")
                        .with(user("recovery-admin").roles("SYSTEM_ADMIN")).session(verified).with(csrf())
                        .param("confirmation", "RELEASE"))
                .andExpect(status().is3xxRedirection());
        UUID newEndpoint = register((String) replacement.get("apiToken"), pushToken);
        assertThat(newEndpoint).isNotEqualTo(oldEndpoint);
        assertThat(jdbc.queryForObject("SELECT device_id FROM push_endpoints WHERE id = ?", UUID.class, oldEndpoint).toString())
                .isEqualTo(old.get("deviceId"));
        assertThat(jdbc.queryForObject("SELECT device_id FROM push_endpoints WHERE id = ?", UUID.class, newEndpoint).toString())
                .isEqualTo(replacement.get("deviceId"));
        assertThat(jdbc.queryForObject("SELECT released_for_reassignment FROM push_endpoints WHERE id = ?", Boolean.class, oldEndpoint)).isTrue();
        assertThat(jdbc.queryForObject("SELECT administrator_username FROM membership_push_route_releases WHERE device_id = ?", String.class, UUID.fromString((String) old.get("deviceId"))))
                .isEqualTo("recovery-admin");
    }

    @Test
    void manualRecoveryRequiresMfaCsrfAndExplicitConfirmation() throws Exception {
        UUID device = UUID.fromString((String) body(join(joinBody(invitation(school(), 1), UUID.randomUUID(), tokens.generate(), null, null))).get("deviceId"));
        String path = "/admin/devices/" + device + "/release-push-route";
        mvc.perform(post(path).with(user("recovery-admin").roles("SYSTEM_ADMIN")).with(csrf())
                        .param("confirmation", "RELEASE"))
                .andExpect(redirectedUrl("/mfa"));
        mvc.perform(post(path).with(user("recovery-admin").roles("SYSTEM_ADMIN")).session(administratorSession())
                        .param("confirmation", "RELEASE"))
                .andExpect(status().isForbidden());
        mvc.perform(post(path).with(user("recovery-admin").roles("SYSTEM_ADMIN")).session(administratorSession())
                        .with(csrf()).param("confirmation", "wrong"))
                .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT api_token_hash FROM devices WHERE id = ?", String.class, device)).isNotNull();
    }

    @Test
    void previewAndJoinShareTheSameTokenBucketEvenForMalformedBodies() throws Exception {
        MvcResult limited = null;
        for (int attempt = 0; attempt < 120; attempt++) {
            String path = attempt % 2 == 0 ? "/api/devices/join" : "/api/join-invitations/preview";
            MvcResult response = mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andReturn();
            if (response.getResponse().getStatus() == 429) {
                limited = response;
                break;
            }
            assertThat(response.getResponse().getStatus()).isEqualTo(400);
        }
        assertThat(limited).isNotNull();
        assertThat(limited.getResponse().getHeader("Retry-After")).isNotBlank();
        mvc.perform(post("/api/join-invitations/preview").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isTooManyRequests());
        mvc.perform(post("/api/devices/join").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isTooManyRequests());
    }

    private MvcResult join(String body) throws Exception {
        return mvc.perform(post("/api/devices/join").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn();
    }

    private UUID register(String apiToken, String pushToken) throws Exception {
        mvc.perform(put("/api/devices/me/push-endpoint").header("Authorization", "Bearer " + apiToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"token\":\"" + pushToken + "\"}"))
                .andExpect(status().isOk());
        return jdbc.queryForObject("SELECT id FROM push_endpoints WHERE token = ? AND active", UUID.class, pushToken);
    }

    private UUID school() {
        return jdbc.queryForObject("INSERT INTO schools (name) VALUES ('Membership integration school') RETURNING id", UUID.class);
    }

    private String invitation(UUID school, int role) {
        String code = tokens.generate();
        jdbc.update("INSERT INTO school_join_codes (school_id,role_id,code,expires_at) VALUES (?,?,?,CURRENT_TIMESTAMP + INTERVAL '1 hour')", school, role, code);
        return code;
    }

    private long count(String table) {
        if (!java.util.Set.of("devices", "persons").contains(table)) throw new IllegalArgumentException();
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    private String joinBody(String code, UUID requestId, String recovery, String firstName, String lastName) {
        return "{\"code\":\"" + code + "\",\"platform\":\"ANDROID\",\"requestId\":\"" + requestId
                + "\",\"recoveryToken\":\"" + recovery + "\",\"firstName\":"
                + (firstName == null ? "null" : "\"" + firstName + "\"") + ",\"lastName\":"
                + (lastName == null ? "null" : "\"" + lastName + "\"") + "}";
    }

    private static Map<String, Object> body(MvcResult result) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(StandardCharsets.UTF_8), "$");
    }

    private static MockHttpSession administratorSession() {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("admin.mfa.verified-user", "recovery-admin");
        session.setAttribute("admin.mfa.verified-at", Instant.now());
        return session;
    }
}
