package pl.schoolalarm.backend.controller;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import pl.schoolalarm.backend.config.TestDatabaseConfiguration;
import pl.schoolalarm.backend.repository.PushOutboxRepository;
import pl.schoolalarm.backend.security.DeviceApiTokenService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "alarm.pushy.secret-api-key=test-only-pushy-secret",
        "alarm.push-outbox.enabled=false",
        "alarm.school-alarms.start-capacity=2",
        "alarm.school-alarms.start-refill=1h",
        "alarm.school-alarms.recent-limit=1",
        "alarm.school-alarms.cancelled-display-ttl=7m"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestDatabaseConfiguration.class)
@Transactional
class SchoolAlarmApiIntegrationTests {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired DeviceApiTokenService tokens;
    @Autowired PushOutboxRepository outbox;
    private UUID school;

    @BeforeEach
    void fixturesRequireAnIsolatedDatabase() {
        assertThat(jdbc.queryForObject("SELECT current_database()", String.class)).containsIgnoringCase("test");
        school = school();
    }

    @Test
    void schoolTestUsesOneLogicalEventForEveryEligibleInstallationAndIsIdempotent() throws Exception {
        Installation teacher = installation(school, true, true);
        Installation student = installation(school, false, true);
        Installation withoutPush = installation(school, false, false);
        Installation foreign = installation(school(), false, true);
        Installation revoked = installation(school, false, true);
        Installation otherRole = installation(school, false, true);
        Short otherRoleId = jdbc.queryForObject("""
                INSERT INTO roles (id, code) SELECT max(id) + 1, 'INTEGRATION_ONLY' FROM roles RETURNING id
                """, Short.class);
        jdbc.update("UPDATE devices SET role_id = ? WHERE id = ?", otherRoleId, otherRole.id());
        jdbc.update("UPDATE devices SET api_token_hash = NULL WHERE id = ?", revoked.id());
        UUID requestId = UUID.randomUUID();

        Map<String, Object> first = start(teacher, requestId);
        Map<String, Object> repeated = start(teacher, requestId);

        assertThat(repeated).isEqualTo(first);
        assertThat(first.get("queuedRecipients")).isEqualTo(2);
        UUID alarmId = uuid(first, "alarmId");
        UUID eventId = uuid(first, "eventId");
        assertThat(eventId).isNotEqualTo(alarmId);
        assertThat(jdbc.queryForList("""
                SELECT e.device_id FROM notification_outbox o JOIN push_endpoints e ON e.id = o.push_endpoint_id
                WHERE o.alarm_history_id = ?
                """, UUID.class, alarmId)).containsExactlyInAnyOrder(teacher.id(), student.id())
                .doesNotContain(foreign.id(), withoutPush.id(), revoked.id(), otherRole.id());
        assertThat(jdbc.queryForList("SELECT DISTINCT event_id FROM notification_outbox WHERE alarm_history_id = ?",
                UUID.class, alarmId)).containsExactly(eventId);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM school_alarm_commands WHERE request_id = ?",
                Integer.class, requestId)).isEqualTo(1);

        mvc.perform(get("/api/alarms/status").header("Authorization", student.authorization()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.canManageAlarms").value(false))
                .andExpect(jsonPath("$.alarms[0].alarmId").value(alarmId.toString()))
                .andExpect(jsonPath("$.alarms[0].status").value("ACTIVE"))
                .andExpect(jsonPath("$.alarms[0].triggeredByName").value("Jan Testowy"));
        mvc.perform(get("/api/alarms/status").header("Authorization", foreign.authorization()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.alarms").isEmpty());
    }

    @Test
    void onlySchoolTeachersMayStartAndCancelAndTheClientCannotSelectRecipients() throws Exception {
        Installation teacher = installation(school, true, true);
        Installation student = installation(school, false, true);
        Installation foreignTeacher = installation(school(), true, true);
        String request = "{\"requestId\":\"" + UUID.randomUUID() + "\"}";
        mvc.perform(post("/api/alarms/test").header("Authorization", student.authorization())
                        .contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/alarms/test").contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isUnauthorized());

        Map<String, Object> created = body(mvc.perform(post("/api/alarms/test")
                        .header("Authorization", teacher.authorization()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"requestId":"%s","schoolId":"%s","message":"untrusted text","to":"all"}
                                """.formatted(UUID.randomUUID(), foreignTeacher.schoolId())))
                .andExpect(status().isAccepted()).andReturn());
        UUID alarm = uuid(created, "alarmId");
        assertThat(jdbc.queryForObject("SELECT school_id FROM alarm_history WHERE id = ?", UUID.class, alarm))
                .isEqualTo(school);
        assertThat(jdbc.queryForObject("SELECT message FROM alarm_history WHERE id = ?", String.class, alarm))
                .isEqualTo("Alarm testowy — to tylko próba.");

        mvc.perform(post("/api/alarms/{id}/cancel", alarm).header("Authorization", foreignTeacher.authorization())
                        .contentType(MediaType.APPLICATION_JSON).content(request)).andExpect(status().isNotFound());
        mvc.perform(post("/api/alarms/{id}/cancel", alarm).header("Authorization", student.authorization())
                        .contentType(MediaType.APPLICATION_JSON).content(request)).andExpect(status().isForbidden());
        mvc.perform(post("/api/alarms/test").header("Authorization", teacher.authorization())
                        .contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALARM_ALREADY_ACTIVE"));
    }

    @Test
    void cancellationStopsUnsentStartsInvalidatesTheirLeasesAndHasItsOwnStableEvent() throws Exception {
        Installation teacher = installation(school, true, true);
        installation(school, false, true);
        UUID startRequest = UUID.randomUUID();
        Map<String, Object> started = start(teacher, startRequest);
        UUID alarm = uuid(started, "alarmId");
        var oldClaim = outbox.claimNext(Duration.ofSeconds(30), 5).orElseThrow();
        assertThat(outbox.isSendable(oldClaim)).isTrue();
        UUID cancelRequest = UUID.randomUUID();

        Map<String, Object> cancelled = cancel(teacher, alarm, cancelRequest);

        assertThat(cancelled.get("status")).isEqualTo("CANCELLED");
        assertThat(cancelled.get("revision")).isEqualTo(2);
        assertThat(uuid(cancelled, "eventId")).isNotEqualTo(uuid(started, "eventId"));
        assertThat(cancel(teacher, alarm, cancelRequest)).isEqualTo(cancelled);
        assertThat(cancel(teacher, alarm, UUID.randomUUID())).isEqualTo(cancelled);
        assertThat(start(teacher, startRequest)).isEqualTo(started);
        assertThat(outbox.isSendable(oldClaim)).isFalse();
        assertThat(outbox.accept(oldClaim, "must-not-commit")).isFalse();
        assertThat(jdbc.queryForList("SELECT status FROM notification_outbox WHERE alarm_history_id = ? AND event_type = 'START'",
                String.class, alarm)).containsOnly("SKIPPED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification_outbox WHERE alarm_history_id = ? AND event_type = 'CANCEL'",
                Integer.class, alarm)).isEqualTo(2);
        var cancellation = outbox.claimNext(Duration.ofSeconds(30), 5).orElseThrow();
        assertThat(cancellation.eventType()).isEqualTo("CANCEL");
        assertThat(cancellation.eventId()).isEqualTo(uuid(cancelled, "eventId"));
        assertThat(cancellation.revision()).isEqualTo(2);
        assertThat(outbox.isSendable(cancellation)).isTrue();

        mvc.perform(get("/api/alarms/status").header("Authorization", teacher.authorization()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.alarms[0].status").value("CANCELLED"))
                .andExpect(jsonPath("$.alarms[0].eventId").value(uuid(cancelled, "eventId").toString()));
    }

    @Test
    void requestIdCannotBeReusedForAnotherActionAndInvalidPayloadsCannotCreateAlarms() throws Exception {
        Installation teacher = installation(school, true, true);
        UUID requestId = UUID.randomUUID();
        UUID alarm = uuid(start(teacher, requestId), "alarmId");
        mvc.perform(post("/api/alarms/{id}/cancel", alarm).header("Authorization", teacher.authorization())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"requestId\":\"" + requestId + "\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REQUEST_ID_CONFLICT"));
        for (String invalid : new String[]{"{}", "{\"requestId\":123}", "{\"requestId\":\"not-uuid\"}"}) {
            mvc.perform(post("/api/alarms/test").header("Authorization", teacher.authorization())
                            .contentType(MediaType.APPLICATION_JSON).content(invalid)).andExpect(status().isBadRequest());
        }
    }

    @Test
    void commandLookupReturnsOnlyTheCallingInstallationsResultWithoutReissuingIt() throws Exception {
        Installation teacher = installation(school, true, true);
        Installation anotherTeacher = installation(school, true, true);
        UUID requestId = UUID.randomUUID();
        Map<String, Object> original = start(teacher, requestId);
        UUID alarmId = uuid(original, "alarmId");
        cancel(teacher, alarmId, UUID.randomUUID());
        int historyBefore = jdbc.queryForObject("SELECT count(*) FROM alarm_history", Integer.class);
        int outboxBefore = jdbc.queryForObject("SELECT count(*) FROM notification_outbox", Integer.class);
        int commandsBefore = jdbc.queryForObject("SELECT count(*) FROM school_alarm_commands", Integer.class);

        Map<String, Object> recovered = body(mvc.perform(get("/api/alarms/commands/{id}", requestId)
                        .header("Authorization", teacher.authorization()))
                .andExpect(status().isOk()).andReturn());

        assertThat(recovered).isEqualTo(original);
        mvc.perform(get("/api/alarms/commands/{id}", requestId)
                        .header("Authorization", anotherTeacher.authorization()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("ALARM_COMMAND_NOT_FOUND"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM alarm_history", Integer.class)).isEqualTo(historyBefore);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification_outbox", Integer.class)).isEqualTo(outboxBefore);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM school_alarm_commands", Integer.class)).isEqualTo(commandsBefore);
        assertThat(jdbc.queryForObject("SELECT revision FROM alarm_history WHERE id = ?", Integer.class, alarmId))
                .isEqualTo(2);
    }

    @Test
    void schoolBucketsPersistAcrossRequestsAndCancellationHasSeparateCapacity() throws Exception {
        Installation teacher = installation(school, true, true);
        for (int index = 0; index < 2; index++) {
            UUID alarm = uuid(start(teacher, UUID.randomUUID()), "alarmId");
            cancel(teacher, alarm, UUID.randomUUID());
        }
        mvc.perform(post("/api/alarms/test").header("Authorization", teacher.authorization())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("ALARM_RATE_LIMITED"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM alarm_history WHERE school_id = ?", Integer.class, school))
                .isEqualTo(2);
    }

    @Test
    void syncKeepsEveryFreshTombstoneEvenWhenTheRecentHistoryLimitIsOne() throws Exception {
        Installation teacher = installation(school, true, true);
        for (int index = 0; index < 2; index++) {
            cancel(teacher, uuid(start(teacher, UUID.randomUUID()), "alarmId"), UUID.randomUUID());
        }
        mvc.perform(get("/api/alarms/status").header("Authorization", teacher.authorization()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.alarms.length()").value(2));
    }

    @Test
    void statusPublishesConfiguredDisplayTimeoutWithoutRemovingAnOlderCancellation() throws Exception {
        Installation teacher = installation(school, true, true);
        Installation student = installation(school, false, true);
        UUID alarmId = uuid(start(teacher, UUID.randomUUID()), "alarmId");
        UUID cancellationEvent = uuid(cancel(teacher, alarmId, UUID.randomUUID()), "eventId");
        jdbc.update("""
                UPDATE alarm_history SET started_at = clock_timestamp() - INTERVAL '9 minutes',
                    cancelled_at = clock_timestamp() - INTERVAL '8 minutes' WHERE id = ?
                """, alarmId);
        int outboxBefore = jdbc.queryForObject("SELECT count(*) FROM notification_outbox", Integer.class);

        for (Installation actor : new Installation[]{teacher, student}) {
            mvc.perform(get("/api/alarms/status").header("Authorization", actor.authorization()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.cancelledDisplaySeconds").value(420))
                    .andExpect(jsonPath("$.alarms[0].alarmId").value(alarmId.toString()))
                    .andExpect(jsonPath("$.alarms[0].status").value("CANCELLED"))
                    .andExpect(jsonPath("$.alarms[0].eventId").value(cancellationEvent.toString()))
                    .andExpect(jsonPath("$.alarms[0].cancelledAt").isNotEmpty());
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification_outbox", Integer.class))
                .isEqualTo(outboxBefore);
        assertThat(jdbc.queryForObject("SELECT revision FROM alarm_history WHERE id = ?", Integer.class, alarmId))
                .isEqualTo(2);
    }

    @Test
    void receiptsAreIdempotentAndDoNotDependOnAnOutboxAcceptanceRace() throws Exception {
        Installation teacher = installation(school, true, true);
        Installation student = installation(school, false, true);
        Installation syncOnly = installation(school, false, false);
        Installation foreign = installation(school(), false, true);
        UUID event = uuid(start(teacher, UUID.randomUUID()), "eventId");
        for (int index = 0; index < 2; index++) {
            receipt(student, event, "PUSH", "RECEIVED", 204);
        }
        receipt(syncOnly, event, "SYNC", "RECEIVED", 204);
        receipt(syncOnly, event, "PUSH", "RECEIVED", 404);
        receipt(foreign, event, "SYNC", "POSTED", 404);
        receipt(student, UUID.randomUUID(), "PUSH", "RECEIVED", 404);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification_receipts WHERE event_id = ?",
                Integer.class, event)).isEqualTo(2);
        assertThat(jdbc.queryForList("SELECT status FROM notification_outbox WHERE event_id = ?", String.class, event))
                .containsOnly("PENDING");
    }

    @Test
    void revocationPreventsFurtherCommandsAndAnExpiredAlarmCannotBeCancelled() throws Exception {
        Installation teacher = installation(school, true, true);
        UUID alarm = uuid(start(teacher, UUID.randomUUID()), "alarmId");
        jdbc.update("""
                UPDATE alarm_history SET started_at = clock_timestamp() - INTERVAL '2 hours',
                    expires_at = clock_timestamp() - INTERVAL '1 hour' WHERE id = ?
                """, alarm);
        mvc.perform(get("/api/alarms/status").header("Authorization", teacher.authorization()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.alarms[0].status").value("EXPIRED"));
        mvc.perform(post("/api/alarms/{id}/cancel", alarm).header("Authorization", teacher.authorization())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALARM_EXPIRED"));
        outbox.recoverExpiredJobs(5);
        assertThat(outbox.claimNext(Duration.ofSeconds(30), 5)).isEmpty();
        jdbc.update("UPDATE devices SET api_token_hash = NULL WHERE id = ?", teacher.id());
        mvc.perform(get("/api/alarms/status").header("Authorization", teacher.authorization()))
                .andExpect(status().isUnauthorized());
    }

    private Map<String, Object> start(Installation actor, UUID requestId) throws Exception {
        return body(mvc.perform(post("/api/alarms/test").header("Authorization", actor.authorization())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"requestId\":\"" + requestId + "\"}"))
                .andExpect(status().isAccepted()).andReturn());
    }

    private Map<String, Object> cancel(Installation actor, UUID alarmId, UUID requestId) throws Exception {
        return body(mvc.perform(post("/api/alarms/{id}/cancel", alarmId).header("Authorization", actor.authorization())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"requestId\":\"" + requestId + "\"}"))
                .andExpect(status().isAccepted()).andReturn());
    }

    private void receipt(Installation actor, UUID eventId, String source, String stage, int expected) throws Exception {
        mvc.perform(post("/api/devices/me/notification-receipts").header("Authorization", actor.authorization())
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"eventId":"%s","source":"%s","stage":"%s"}
                                """.formatted(eventId, source, stage)))
                .andExpect(status().is(expected));
    }

    private UUID school() {
        return jdbc.queryForObject("INSERT INTO schools (name) VALUES (?) RETURNING id", UUID.class,
                "School alarm fixture " + UUID.randomUUID());
    }

    private Installation installation(UUID schoolId, boolean teacher, boolean push) {
        UUID person = teacher ? jdbc.queryForObject("""
                INSERT INTO persons (school_id, first_name, last_name) VALUES (?, 'Jan', 'Testowy') RETURNING id
                """, UUID.class, schoolId) : null;
        String secret = tokens.generate();
        UUID id = jdbc.queryForObject("""
                INSERT INTO devices (school_id, platform_id, role_id, person_id, api_token_hash)
                VALUES (?, 1, ?, ?, ?) RETURNING id
                """, UUID.class, schoolId, teacher ? 2 : 1, person, tokens.hash(secret));
        if (push) jdbc.update("""
                INSERT INTO push_endpoints (device_id, provider_id, token)
                VALUES (?, (SELECT id FROM push_providers WHERE name = 'PUSHY'), ?)
                """, id, UUID.randomUUID().toString().replace("-", ""));
        return new Installation(id, schoolId, secret);
    }

    private static Map<String, Object> body(MvcResult result) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(StandardCharsets.UTF_8), "$");
    }

    private static UUID uuid(Map<String, Object> body, String key) { return UUID.fromString((String) body.get(key)); }

    private record Installation(UUID id, UUID schoolId, String secret) {
        String authorization() { return "Bearer " + secret; }
    }
}
