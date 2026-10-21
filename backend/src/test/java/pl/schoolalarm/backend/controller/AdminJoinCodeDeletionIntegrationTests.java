package pl.schoolalarm.backend.controller;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import pl.schoolalarm.backend.config.TestDatabaseConfiguration;
import pl.schoolalarm.backend.dto.AdminDeletionPreview;
import pl.schoolalarm.backend.dto.DeviceJoinRequest;
import pl.schoolalarm.backend.dto.DeviceJoinResponse;
import pl.schoolalarm.backend.model.PlatformCode;
import pl.schoolalarm.backend.repository.DeviceRepository;
import pl.schoolalarm.backend.security.DeviceApiTokenService;
import pl.schoolalarm.backend.service.AdminDeletionService;
import pl.schoolalarm.backend.service.DeviceService;
import pl.schoolalarm.backend.service.TotpService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.security.user.name=join-code-deletion-test-admin",
        "spring.security.user.password=test-only-admin-password",
        "alarm.admin.mfa.encryption-key=AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8="
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestDatabaseConfiguration.class)
@Transactional
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class AdminJoinCodeDeletionIntegrationTests {
    private static final String ADMIN = "join-code-deletion-test-admin";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired TotpService totp;
    @Autowired DeviceApiTokenService tokens;
    @Autowired AdminDeletionService deletion;
    @Autowired DeviceService memberships;
    @Autowired DeviceRepository devices;
    @Autowired PlatformTransactionManager transactionManager;

    @BeforeEach
    void requireIsolatedDatabaseAndResetMfa() {
        assertThat(jdbc.queryForObject("SELECT current_database()", String.class)).containsIgnoringCase("test");
        jdbc.update("DELETE FROM system_admin_mfa WHERE username = ?", ADMIN);
    }

    @Test
    void removalRequiresPasswordMfaCsrfAndExactConfirmation() throws Exception {
        Fixture fixture = fixture("Protected QR code");
        String path = deletePath(fixture.codeId());

        mvc.perform(get(path)).andExpect(status().is3xxRedirection());
        mvc.perform(post(path).with(csrf()).param("confirmation", "USUŃ"))
                .andExpect(status().is3xxRedirection());
        MockHttpSession passwordOnly = passwordLogin();
        mvc.perform(get(path).session(passwordOnly)).andExpect(redirectedUrl("/mfa"));
        mvc.perform(post(path).session(passwordOnly).with(csrf()).param("confirmation", "USUŃ"))
                .andExpect(redirectedUrl("/mfa"));

        MockHttpSession admin = administrator();
        mvc.perform(post(path).session(admin).param("confirmation", "USUŃ"))
                .andExpect(status().isForbidden());
        for (String wrong : new String[]{"DELETE", "USUN", "usuń", "USUŃ "}) {
            mvc.perform(post(path).session(admin).with(csrf()).param("confirmation", wrong))
                    .andExpect(redirectedUrl(path));
        }
        assertThat(count("school_join_codes", fixture.codeId())).isEqualTo(1);
        assertFixtureRetained(fixture);
    }

    @Test
    void previewEscapesSchoolNameShowsInvitationDetailsAndLinksFromAllRelevantViews() throws Exception {
        Fixture fixture = fixture("<script>alert(42)</script>");
        jdbc.update("UPDATE school_join_codes SET created_at = TIMESTAMPTZ '2026-10-20 18:12:54Z' WHERE id = ?",
                fixture.codeId());
        MockHttpSession admin = administrator();
        String path = deletePath(fixture.codeId());

        mvc.perform(get(path).session(admin)).andExpect(status().isOk())
                .andExpect(model().attribute("selectedTable", "school_join_codes"))
                .andExpect(content().string(containsString("&lt;script&gt;alert(42)&lt;/script&gt;")))
                .andExpect(result -> {
                    AdminDeletionPreview preview = (AdminDeletionPreview) result.getModelAndView().getModel().get("deletion");
                    assertThat(preview.kind()).isEqualTo("join-code");
                    assertThat(preview.id()).isEqualTo(fixture.codeId());
                    assertThat(preview.schoolName()).isEqualTo(fixture.name());
                    assertThat(preview.confirmation()).isEqualTo("USUŃ");
                    assertThat(preview.counts()).isEmpty();
                    assertThat(preview.roleName()).isEqualTo("Uczeń");
                    assertThat(preview.createdAt()).isEqualTo("20.10.2026 20:12:54");
                    assertThat(result.getResponse().getContentAsString())
                            .contains("name=\"_csrf\"", "name=\"confirmation\"", "action=\"" + path + "\"")
                            .contains("<dt>Rola</dt><dd>Uczeń</dd>", "<dt>Utworzono</dt><dd>20.10.2026 20:12:54</dd>")
                            .doesNotContain(fixture.code(), fixture.studentToken(), fixture.teacherToken(),
                                    fixture.name(), "data-admin-refresh", "confirmation-value", "deletion-counts",
                                    "Usuniesz tylko wybrane zaproszenie.", "Kod QR: Uczeń");
                });
        for (String view : new String[]{"/admin/join-codes", "/admin/join-codes/" + fixture.codeId(),
                "/admin/records/school_join_codes"}) {
            mvc.perform(get(view).session(admin).param("size", "100")).andExpect(status().isOk())
                    .andExpect(content().string(containsString("href=\"" + path + "\"")));
        }
        assertThat(count("school_join_codes", fixture.codeId())).isEqualTo(1);
    }

    @Test
    void deletingOneCodeRejectsFutureJoinsButPreservesMembersHistoryAndOtherCodes() throws Exception {
        Fixture removedCode = fixture("Remove only this invitation");
        Fixture neighboringSchool = fixture("Other school remains usable");
        MockHttpSession admin = administrator();
        UUID requestId = UUID.randomUUID();
        String recoveryToken = tokens.generate();
        DeviceJoinResponse recoveredJoin = memberships.join(new DeviceJoinRequest(removedCode.code(),
                PlatformCode.ANDROID, null, null, requestId, recoveryToken));
        long devicesBefore = jdbc.queryForObject("SELECT count(*) FROM devices", Long.class);
        long personsBefore = jdbc.queryForObject("SELECT count(*) FROM persons", Long.class);

        mvc.perform(post(deletePath(removedCode.codeId())).session(admin).with(csrf()).param("confirmation", "USUŃ"))
                .andExpect(redirectedUrl("/admin/join-codes"));

        assertThat(count("school_join_codes", removedCode.codeId())).isZero();
        assertThat(count("school_join_codes", removedCode.otherCodeId())).isEqualTo(1);
        assertThat(count("school_join_codes", neighboringSchool.codeId())).isEqualTo(1);
        assertFixtureRetained(removedCode);
        assertFixtureRetained(neighboringSchool);
        mvc.perform(get("/admin/join-codes/{id}", removedCode.codeId()).session(admin)).andExpect(status().isNotFound());
        mvc.perform(get("/admin/join-codes/{id}/qr.svg", removedCode.codeId()).session(admin)).andExpect(status().isNotFound());
        mvc.perform(post("/api/join-invitations/preview").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + removedCode.code() + "\"}"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_JOIN_CODE"));
        mvc.perform(post("/api/devices/join").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + removedCode.code() + "\",\"platform\":\"ANDROID\","
                                + "\"requestId\":\"" + UUID.randomUUID() + "\",\"recoveryToken\":\"" + tokens.generate() + "\"}"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_JOIN_CODE"));
        // A retry can still recover a membership committed before deletion; it cannot create another device.
        mvc.perform(post("/api/devices/join").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + removedCode.code() + "\",\"platform\":\"ANDROID\","
                                + "\"requestId\":\"" + requestId + "\",\"recoveryToken\":\"" + recoveryToken + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.deviceId").value(recoveredJoin.deviceId().toString()))
                .andExpect(jsonPath("$.apiToken").value(recoveredJoin.apiToken()));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM devices", Long.class)).isEqualTo(devicesBefore);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM persons", Long.class)).isEqualTo(personsBefore);
        mvc.perform(get("/api/devices/me").header("Authorization", "Bearer " + removedCode.studentToken()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.deviceId").value(removedCode.student().toString()));
        mvc.perform(get("/api/devices/me").header("Authorization", "Bearer " + removedCode.teacherToken()))
                .andExpect(status().isOk());
        mvc.perform(post("/api/join-invitations/preview").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + removedCode.otherCode() + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.schoolId").value(removedCode.school().toString()));
        mvc.perform(post("/api/devices/join").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + neighboringSchool.code() + "\",\"platform\":\"ANDROID\"}"))
                .andExpect(status().isCreated());
    }

    @Test
    void expiredInvitationCanBeRemovedWithoutAffectingExistingMembership() throws Exception {
        Fixture fixture = fixture("Remove expired invitation");
        jdbc.update("UPDATE school_join_codes SET created_at = CURRENT_TIMESTAMP - INTERVAL '3 hours', "
                + "expires_at = CURRENT_TIMESTAMP - INTERVAL '1 hour' WHERE id = ?", fixture.codeId());
        MockHttpSession admin = administrator();

        mvc.perform(get(deletePath(fixture.codeId())).session(admin)).andExpect(status().isOk());
        mvc.perform(post(deletePath(fixture.codeId())).session(admin).with(csrf()).param("confirmation", "USUŃ"))
                .andExpect(redirectedUrl("/admin/join-codes"));

        assertThat(count("school_join_codes", fixture.codeId())).isZero();
        assertFixtureRetained(fixture);
        mvc.perform(get("/api/devices/me").header("Authorization", "Bearer " + fixture.studentToken()))
                .andExpect(status().isOk());
    }

    @Test
    void missingAndMalformedTargetsReturnClientErrorsWithoutDeletingOtherInvitations() throws Exception {
        Fixture fixture = fixture("Unchanged invitation");
        MockHttpSession admin = administrator();
        UUID missing = UUID.randomUUID();

        mvc.perform(get(deletePath(missing)).session(admin)).andExpect(status().isNotFound());
        mvc.perform(post(deletePath(missing)).session(admin).with(csrf()).param("confirmation", "USUŃ"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/admin/join-codes/not-a-uuid/delete").session(admin)).andExpect(status().isBadRequest());
        mvc.perform(post("/admin/join-codes/not-a-uuid/delete").session(admin).with(csrf()).param("confirmation", "USUŃ"))
                .andExpect(status().isBadRequest());
        assertThat(count("school_join_codes", fixture.codeId())).isEqualTo(1);
        assertThat(count("school_join_codes", fixture.otherCodeId())).isEqualTo(1);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void invitationDeletionWaitsForAnAlreadyStartedJoinAndKeepsItsNewMembership() throws Exception {
        Fixture fixture = fixture("Join before code deletion");
        CountDownLatch invitationLocked = new CountDownLatch(1);
        CountDownLatch completeJoin = new CountDownLatch(1);
        CountDownLatch deletionComplete = new CountDownLatch(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var joining = executor.submit(() -> new TransactionTemplate(transactionManager).execute(status -> {
                devices.findJoinInvitation(fixture.code()).orElseThrow();
                invitationLocked.countDown();
                await(completeJoin);
                return memberships.join(new DeviceJoinRequest(fixture.code(), PlatformCode.ANDROID, null, null));
            }));
            assertThat(invitationLocked.await(10, TimeUnit.SECONDS)).isTrue();
            var removing = executor.submit(() -> {
                deletion.deleteJoinCode(fixture.codeId(), "USUŃ", ADMIN);
                deletionComplete.countDown();
            });
            assertThat(deletionComplete.await(150, TimeUnit.MILLISECONDS)).isFalse();
            completeJoin.countDown();
            DeviceJoinResponse joined = joining.get(10, TimeUnit.SECONDS);
            removing.get(10, TimeUnit.SECONDS);

            assertThat(count("school_join_codes", fixture.codeId())).isZero();
            assertThat(count("devices", joined.deviceId())).isEqualTo(1);
            assertFixtureRetained(fixture);
            mvc.perform(get("/api/devices/me").header("Authorization", "Bearer " + joined.apiToken()))
                    .andExpect(status().isOk());
        } finally {
            completeJoin.countDown();
            deletion.deleteSchool(fixture.school(), fixture.name(), ADMIN);
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void joinStartedDuringCodeDeletionFindsNoInvitationWithoutDeadlock() throws Exception {
        Fixture fixture = fixture("Code deletion before join");
        CountDownLatch schoolLocked = new CountDownLatch(1);
        CountDownLatch continueDeletion = new CountDownLatch(1);
        CountDownLatch joinStarted = new CountDownLatch(1);
        CountDownLatch joinComplete = new CountDownLatch(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var removing = executor.submit(() -> new TransactionTemplate(transactionManager).execute(status -> {
                jdbc.query("SELECT id FROM schools WHERE id = ? FOR UPDATE", (row, index) -> row.getObject(1), fixture.school());
                schoolLocked.countDown();
                await(continueDeletion);
                deletion.deleteJoinCode(fixture.codeId(), "USUŃ", ADMIN);
                return null;
            }));
            assertThat(schoolLocked.await(10, TimeUnit.SECONDS)).isTrue();
            var joining = executor.submit(() -> new TransactionTemplate(transactionManager).execute(status -> {
                joinStarted.countDown();
                var invitation = devices.findJoinInvitation(fixture.code());
                joinComplete.countDown();
                return invitation;
            }));
            assertThat(joinStarted.await(10, TimeUnit.SECONDS)).isTrue();
            assertThat(joinComplete.await(150, TimeUnit.MILLISECONDS)).isFalse();
            continueDeletion.countDown();
            removing.get(10, TimeUnit.SECONDS);
            assertThat(joining.get(10, TimeUnit.SECONDS)).isEmpty();
            assertThat(count("school_join_codes", fixture.codeId())).isZero();
            assertFixtureRetained(fixture);
        } finally {
            continueDeletion.countDown();
            deletion.deleteSchool(fixture.school(), fixture.name(), ADMIN);
        }
    }

    private Fixture fixture(String name) {
        UUID school = jdbc.queryForObject("INSERT INTO schools(name) VALUES (?) RETURNING id", UUID.class, name);
        String code = tokens.generate();
        String otherCode = tokens.generate();
        UUID codeId = jdbc.queryForObject("INSERT INTO school_join_codes(school_id,role_id,code) VALUES (?,1,?) RETURNING id",
                UUID.class, school, code);
        UUID otherCodeId = jdbc.queryForObject("INSERT INTO school_join_codes(school_id,role_id,code) VALUES (?,1,?) RETURNING id",
                UUID.class, school, otherCode);
        DeviceJoinResponse student = memberships.join(new DeviceJoinRequest(code, PlatformCode.ANDROID, null, null));
        UUID person = jdbc.queryForObject("INSERT INTO persons(school_id,first_name,last_name) VALUES (?,'Anna','Kowalska') RETURNING id",
                UUID.class, school);
        String teacherToken = tokens.generate();
        UUID teacher = jdbc.queryForObject("""
                INSERT INTO devices(school_id,platform_id,role_id,person_id,api_token_hash)
                VALUES (?,1,2,?,?) RETURNING id
                """, UUID.class, school, person, tokens.hash(teacherToken));
        UUID endpoint = jdbc.queryForObject("""
                INSERT INTO push_endpoints(device_id,provider_id,token)
                SELECT ?,id,? FROM push_providers WHERE name='PUSHY' RETURNING id
                """, UUID.class, student.deviceId(), "test-only-route-" + UUID.randomUUID());
        UUID alarm = jdbc.queryForObject("""
                INSERT INTO alarm_history(school_id,alarm_category_id,message,triggered_by_device_id,started_at,expires_at,
                    triggered_by_name)
                SELECT ?,id,'Test fixture',?,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP+INTERVAL '10 minutes','Anna Kowalska'
                FROM alarm_categories WHERE system_code='SCHOOL_TEST' RETURNING alarm_history.id
                """, UUID.class, school, teacher);
        UUID delivery = jdbc.queryForObject("""
                INSERT INTO notification_outbox(alarm_history_id,push_endpoint_id,event_type,event_id,alarm_revision,message,expires_at)
                SELECT id,?,'START',start_event_id,1,'Test fixture',CURRENT_TIMESTAMP+INTERVAL '2 minutes'
                FROM alarm_history WHERE id=? RETURNING notification_outbox.id
                """, UUID.class, endpoint, alarm);
        jdbc.update("""
                INSERT INTO notification_receipts(device_id,event_id,source,stage)
                SELECT ?,start_event_id,'PUSH','RECEIVED' FROM alarm_history WHERE id=?
                """, student.deviceId(), alarm);
        return new Fixture(school, name, codeId, code, otherCodeId, otherCode, person, teacher, teacherToken,
                student.deviceId(), student.apiToken(), endpoint, alarm, delivery);
    }

    private void assertFixtureRetained(Fixture fixture) {
        assertThat(count("schools", fixture.school())).isEqualTo(1);
        assertThat(count("persons", fixture.person())).isEqualTo(1);
        assertThat(count("devices", fixture.teacher())).isEqualTo(1);
        assertThat(count("devices", fixture.student())).isEqualTo(1);
        assertThat(count("push_endpoints", fixture.endpoint())).isEqualTo(1);
        assertThat(count("alarm_history", fixture.alarm())).isEqualTo(1);
        assertThat(count("notification_outbox", fixture.delivery())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification_receipts WHERE device_id=?", Long.class,
                fixture.student())).isEqualTo(1);
    }

    private long count(String table, UUID id) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE id=?", Long.class, id);
    }

    private String deletePath(UUID id) {
        return "/admin/join-codes/" + id + "/delete";
    }

    private void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Test synchronization timed out");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }

    private MockHttpSession passwordLogin() throws Exception {
        MvcResult login = mvc.perform(post("/login").with(csrf()).param("username", ADMIN)
                        .param("password", "test-only-admin-password"))
                .andExpect(redirectedUrl("/mfa")).andReturn();
        return (MockHttpSession) login.getRequest().getSession(false);
    }

    private MockHttpSession administrator() throws Exception {
        MockHttpSession session = passwordLogin();
        MvcResult setup = mvc.perform(get("/mfa").session(session))
                .andExpect(status().isOk()).andExpect(model().attributeExists("setupSecret")).andReturn();
        String secret = (String) setup.getModelAndView().getModel().get("setupSecret");
        String code = totp.codeAt(Base32TestDecoder.decode(secret), Instant.now().getEpochSecond() / 30);
        MvcResult confirmation = mvc.perform(post("/mfa").session(session).with(csrf()).param("code", code))
                .andExpect(redirectedUrl("/admin")).andReturn();
        return (MockHttpSession) confirmation.getRequest().getSession(false);
    }

    private record Fixture(UUID school, String name, UUID codeId, String code, UUID otherCodeId, String otherCode,
            UUID person, UUID teacher, String teacherToken, UUID student, String studentToken,
            UUID endpoint, UUID alarm, UUID delivery) { }
}
