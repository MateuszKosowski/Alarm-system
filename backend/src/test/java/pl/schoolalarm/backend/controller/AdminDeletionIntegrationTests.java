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
import pl.schoolalarm.backend.repository.DeviceRepository;
import pl.schoolalarm.backend.security.DeviceApiTokenService;
import pl.schoolalarm.backend.service.AdminDeletionService;
import pl.schoolalarm.backend.service.TotpService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.security.user.name=deletion-test-admin",
        "spring.security.user.password=test-only-admin-password",
        "alarm.admin.mfa.encryption-key=AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8="
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestDatabaseConfiguration.class)
@Transactional
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class AdminDeletionIntegrationTests {
    private static final String ADMIN = "deletion-test-admin";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired TotpService totp;
    @Autowired DeviceApiTokenService tokens;
    @Autowired AdminDeletionService deletion;
    @Autowired DeviceRepository devices;
    @Autowired PlatformTransactionManager transactionManager;

    @BeforeEach
    void requireIsolatedDatabaseAndResetMfa() {
        assertThat(jdbc.queryForObject("SELECT current_database()", String.class)).containsIgnoringCase("test");
        jdbc.update("DELETE FROM system_admin_mfa WHERE username = ?", ADMIN);
    }

    @Test
    void previewsAndDestructivePostsRequirePasswordMfaCsrfAndExactConfirmation() throws Exception {
        Fixture fixture = fixture("Deletion authorization school");
        String schoolPath = "/admin/schools/" + fixture.school() + "/delete";
        String devicePath = "/admin/devices/" + fixture.teacher() + "/delete";

        mvc.perform(get(schoolPath)).andExpect(status().is3xxRedirection());
        mvc.perform(post(devicePath).with(csrf()).param("confirmation", fixture.teacher().toString()))
                .andExpect(status().is3xxRedirection());
        MockHttpSession passwordOnly = passwordLogin();
        mvc.perform(get(schoolPath).session(passwordOnly)).andExpect(redirectedUrl("/mfa"));
        mvc.perform(post(schoolPath).session(passwordOnly).with(csrf()).param("confirmation", fixture.name()))
                .andExpect(redirectedUrl("/mfa"));

        MockHttpSession admin = administrator();
        mvc.perform(post(schoolPath).session(admin).param("confirmation", fixture.name()))
                .andExpect(status().isForbidden());
        mvc.perform(post(devicePath).session(admin).param("confirmation", fixture.teacher().toString()))
                .andExpect(status().isForbidden());
        mvc.perform(post(schoolPath).session(admin).with(csrf()).param("confirmation", fixture.name() + " "))
                .andExpect(redirectedUrl(schoolPath));
        mvc.perform(post(devicePath).session(admin).with(csrf()).param("confirmation", "DELETE"))
                .andExpect(redirectedUrl(devicePath));
        assertThat(count("schools", fixture.school())).isEqualTo(1);
        assertThat(count("devices", fixture.teacher())).isEqualTo(1);
        assertThat(count("notification_outbox", fixture.delivery())).isEqualTo(1);
    }

    @Test
    void previewShowsActualScopeEscapesLabelsAndDoesNotExposeCredentialsOrDelete() throws Exception {
        Fixture fixture = fixture("<script>alert(7)</script>");
        MockHttpSession admin = administrator();

        mvc.perform(get("/admin/schools/{id}/delete", fixture.school()).session(admin))
                .andExpect(status().isOk()).andExpect(model().attributeExists("deletion"))
                .andExpect(content().string(containsString("&lt;script&gt;alert(7)&lt;/script&gt;")))
                .andExpect(result -> {
                    AdminDeletionPreview preview = (AdminDeletionPreview) result.getModelAndView().getModel().get("deletion");
                    assertThat(preview.confirmation()).isEqualTo(fixture.name());
                    assertThat(preview.counts()).anySatisfy(row -> {
                        assertThat(row.label()).isEqualTo("Urządzenia");
                        assertThat(row.count()).isEqualTo(2);
                    });
                    assertThat(result.getResponse().getContentAsString())
                            .doesNotContain(fixture.teacherToken(), fixture.studentToken(), fixture.route(), fixture.code(),
                                    "data-admin-refresh")
                            .contains("name=\"_csrf\"", "name=\"confirmation\"");
                });
        mvc.perform(get("/admin/devices/{id}/delete", fixture.student()).session(admin))
                .andExpect(status().isOk()).andExpect(result -> {
                    AdminDeletionPreview preview = (AdminDeletionPreview) result.getModelAndView().getModel().get("deletion");
                    assertThat(preview.confirmation()).isEqualTo(fixture.student().toString());
                    assertThat(preview.schoolName()).isEqualTo(fixture.name());
                });
        assertThat(count("schools", fixture.school())).isEqualTo(1);
        assertThat(count("devices", fixture.teacher())).isEqualTo(1);
    }

    @Test
    void deletingSchoolRemovesEveryScopedTableRevokesBearersAndPreservesOtherSchoolAndAdmin() throws Exception {
        Fixture removed = fixture("Remove entire school");
        Fixture retained = fixture("Retain neighboring school");
        MockHttpSession admin = administrator();
        long categories = jdbc.queryForObject("SELECT count(*) FROM alarm_categories", Long.class);
        long providers = jdbc.queryForObject("SELECT count(*) FROM push_providers", Long.class);

        mvc.perform(post("/admin/schools/{id}/delete", removed.school()).session(admin).with(csrf())
                        .param("confirmation", removed.name()))
                .andExpect(redirectedUrl("/admin/schools"));

        assertFixtureAbsent(removed);
        assertFixturePresent(retained);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM alarm_categories", Long.class)).isEqualTo(categories);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM push_providers", Long.class)).isEqualTo(providers);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM system_admin_mfa WHERE username = ?", Long.class, ADMIN)).isEqualTo(1);
        mvc.perform(get("/api/devices/me").header("Authorization", "Bearer " + removed.teacherToken()))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/devices/me").header("Authorization", "Bearer " + removed.studentToken()))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/devices/me").header("Authorization", "Bearer " + retained.studentToken()))
                .andExpect(status().isOk());
    }

    @Test
    void deletingTeacherRemovesOwnedDataButRetainsAlarmHistoryAndOtherRecipients() throws Exception {
        Fixture fixture = fixture("Preserve historical school alarms");
        MockHttpSession admin = administrator();
        UUID sharedTeacher = jdbc.queryForObject("""
                INSERT INTO devices(school_id, platform_id, role_id, person_id, api_token_hash)
                VALUES (?,1,2,?,?) RETURNING id
                """, UUID.class, fixture.school(), fixture.person(), tokens.hash(tokens.generate()));

        mvc.perform(post("/admin/devices/{id}/delete", fixture.teacher()).session(admin).with(csrf())
                        .param("confirmation", fixture.teacher().toString()))
                .andExpect(redirectedUrl("/admin/records/devices"));

        assertThat(count("devices", fixture.teacher())).isZero();
        assertThat(count("persons", fixture.person())).isEqualTo(1); // Another installation still uses the person.
        assertThat(count("devices", sharedTeacher)).isEqualTo(1);
        assertThat(count("devices", fixture.student())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM push_binding_challenges WHERE device_id = ?", Long.class,
                fixture.teacher())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM push_binding_challenges WHERE device_id = ?", Long.class,
                fixture.student())).isEqualTo(1);
        assertThat(count("push_endpoints", fixture.teacherEndpoint())).isZero();
        assertThat(count("notification_outbox", fixture.teacherTest())).isZero();
        assertThat(count("notification_outbox", fixture.delivery())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM school_alarm_commands WHERE device_id = ?", Long.class,
                fixture.teacher())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM school_alarm_rate_limits WHERE device_id = ?", Long.class,
                fixture.teacher())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM membership_join_attempts WHERE device_id = ?", Long.class,
                fixture.teacher())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM membership_push_route_releases WHERE device_id = ?", Long.class,
                fixture.teacher())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification_receipts WHERE device_id = ?", Long.class,
                fixture.teacher())).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT triggered_by_device_id IS NULL AND cancelled_by_device_id IS NULL
                    AND triggered_by_name = 'Anna Kowalska' AND cancelled_at IS NOT NULL AND revision = 2
                FROM alarm_history WHERE id = ?
                """, Boolean.class, fixture.alarm())).isTrue();
        mvc.perform(get("/api/devices/me").header("Authorization", "Bearer " + fixture.teacherToken()))
                .andExpect(status().isUnauthorized());

        deletion.deleteDevice(sharedTeacher, sharedTeacher.toString(), ADMIN);
        assertThat(count("persons", fixture.person())).isZero();
        assertThat(count("alarm_history", fixture.alarm())).isEqualTo(1);
    }

    @Test
    void missingTargetsAndMalformedIdentifiersCannotDeleteAnyRecord() throws Exception {
        MockHttpSession admin = administrator();
        UUID missing = UUID.randomUUID();
        mvc.perform(get("/admin/schools/{id}/delete", missing).session(admin)).andExpect(status().isNotFound());
        mvc.perform(get("/admin/devices/{id}/delete", missing).session(admin)).andExpect(status().isNotFound());
        mvc.perform(post("/admin/schools/{id}/delete", missing).session(admin).with(csrf()).param("confirmation", "anything"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/admin/devices/{id}/delete", missing).session(admin).with(csrf()).param("confirmation", missing.toString()))
                .andExpect(status().isNotFound());
        mvc.perform(get("/admin/schools/not-a-uuid/delete").session(admin)).andExpect(status().isBadRequest());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void failureAtFinalSchoolDeleteRollsBackAlreadyDeletedChildren() {
        Fixture fixture = fixture("Atomic school removal");
        String guard = "deletion_test_" + UUID.randomUUID().toString().replace("-", "");
        try {
            jdbc.execute("CREATE FUNCTION " + guard + "() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN "
                    + "IF OLD.id = '" + fixture.school() + "'::uuid THEN RAISE EXCEPTION 'test deletion failure'; END IF; "
                    + "RETURN OLD; END $$");
            jdbc.execute("CREATE TRIGGER " + guard + " BEFORE DELETE ON schools FOR EACH ROW EXECUTE FUNCTION " + guard + "()");

            assertThatThrownBy(() -> deletion.deleteSchool(fixture.school(), fixture.name(), ADMIN))
                    .isInstanceOf(org.springframework.dao.DataAccessException.class);
            assertFixturePresent(fixture);
        } finally {
            jdbc.execute("DROP TRIGGER IF EXISTS " + guard + " ON schools");
            jdbc.execute("DROP FUNCTION IF EXISTS " + guard + "()");
            deletion.deleteSchool(fixture.school(), fixture.name(), ADMIN);
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void schoolDeletionWaitsForJoiningTransactionAndAlsoRemovesItsNewDevice() throws Exception {
        Fixture fixture = fixture("Concurrent school membership");
        CountDownLatch invitationLocked = new CountDownLatch(1);
        CountDownLatch completeJoin = new CountDownLatch(1);
        CountDownLatch deletionComplete = new CountDownLatch(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var joining = executor.submit(() -> new TransactionTemplate(transactionManager).execute(status -> {
                var invitation = devices.findJoinInvitation(fixture.code()).orElseThrow();
                invitationLocked.countDown();
                try {
                    if (!completeJoin.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Test join timed out");
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(exception);
                }
                return devices.create(invitation.schoolId(), (short) 1, (short) 1,
                        tokens.hash(tokens.generate()), null).id();
            }));
            assertThat(invitationLocked.await(10, TimeUnit.SECONDS)).isTrue();
            var removing = executor.submit(() -> {
                deletion.deleteSchool(fixture.school(), fixture.name(), ADMIN);
                deletionComplete.countDown();
            });
            assertThat(deletionComplete.await(150, TimeUnit.MILLISECONDS)).isFalse();
            completeJoin.countDown();
            UUID joinedDevice = joining.get(10, TimeUnit.SECONDS);
            removing.get(10, TimeUnit.SECONDS);
            assertThat(count("devices", joinedDevice)).isZero();
            assertFixtureAbsent(fixture);
        } finally {
            completeJoin.countDown();
            if (count("schools", fixture.school()) > 0) deletion.deleteSchool(fixture.school(), fixture.name(), ADMIN);
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void joinStartedDuringSchoolDeletionBecomesInvalidWithoutDeadlock() throws Exception {
        Fixture fixture = fixture("Join after school removal starts");
        CountDownLatch schoolLocked = new CountDownLatch(1);
        CountDownLatch continueDeletion = new CountDownLatch(1);
        CountDownLatch joinStarted = new CountDownLatch(1);
        CountDownLatch joinComplete = new CountDownLatch(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var removing = executor.submit(() -> new TransactionTemplate(transactionManager).execute(status -> {
                jdbc.query("SELECT id FROM schools WHERE id = ? FOR UPDATE", (row, index) -> row.getObject(1), fixture.school());
                schoolLocked.countDown();
                try {
                    if (!continueDeletion.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Test deletion timed out");
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(exception);
                }
                deletion.deleteSchool(fixture.school(), fixture.name(), ADMIN);
                return null;
            }));
            assertThat(schoolLocked.await(10, TimeUnit.SECONDS)).isTrue();
            var joining = executor.submit(() -> new TransactionTemplate(transactionManager).execute(status -> {
                joinStarted.countDown();
                var result = devices.findJoinInvitation(fixture.code());
                joinComplete.countDown();
                return result;
            }));
            assertThat(joinStarted.await(10, TimeUnit.SECONDS)).isTrue();
            assertThat(joinComplete.await(150, TimeUnit.MILLISECONDS)).isFalse();
            continueDeletion.countDown();
            removing.get(10, TimeUnit.SECONDS);
            assertThat(joining.get(10, TimeUnit.SECONDS)).isEmpty();
            assertFixtureAbsent(fixture);
        } finally {
            continueDeletion.countDown();
            if (count("schools", fixture.school()) > 0) deletion.deleteSchool(fixture.school(), fixture.name(), ADMIN);
        }
    }

    private Fixture fixture(String name) {
        UUID school = jdbc.queryForObject("INSERT INTO schools(name) VALUES (?) RETURNING id", UUID.class, name);
        UUID person = jdbc.queryForObject("INSERT INTO persons(school_id,first_name,last_name) VALUES (?,'Anna','Kowalska') RETURNING id",
                UUID.class, school);
        String teacherToken = tokens.generate();
        String studentToken = tokens.generate();
        UUID teacher = jdbc.queryForObject("""
                INSERT INTO devices(school_id,platform_id,role_id,person_id,api_token_hash)
                VALUES (?,1,2,?,?) RETURNING id
                """, UUID.class, school, person, tokens.hash(teacherToken));
        UUID student = jdbc.queryForObject("INSERT INTO devices(school_id,platform_id,role_id,api_token_hash) VALUES (?,1,1,?) RETURNING id",
                UUID.class, school, tokens.hash(studentToken));
        String route = "test-route-" + UUID.randomUUID();
        UUID teacherEndpoint = endpoint(teacher, route + "-teacher");
        UUID studentEndpoint = endpoint(student, route);
        String code = tokens.generate();
        UUID joinCode = jdbc.queryForObject("INSERT INTO school_join_codes(school_id,role_id,code) VALUES (?,1,?) RETURNING id",
                UUID.class, school, code);
        UUID alarm = jdbc.queryForObject("""
                INSERT INTO alarm_history(school_id,alarm_category_id,message,triggered_by_device_id,started_at,expires_at,
                    cancelled_at,cancelled_by_device_id,cancel_event_id,revision,triggered_by_name)
                SELECT ?,id,'Test fixture',?,CURRENT_TIMESTAMP-INTERVAL '1 minute',CURRENT_TIMESTAMP+INTERVAL '10 minutes',
                    CURRENT_TIMESTAMP,?,gen_random_uuid(),2,'Anna Kowalska' FROM alarm_categories WHERE system_code='SCHOOL_TEST'
                RETURNING alarm_history.id
                """, UUID.class, school, teacher, teacher);
        UUID event = jdbc.queryForObject("SELECT start_event_id FROM alarm_history WHERE id = ?", UUID.class, alarm);
        UUID delivery = jdbc.queryForObject("""
                INSERT INTO notification_outbox(alarm_history_id,push_endpoint_id,event_type,event_id,alarm_revision,message,expires_at)
                VALUES (?,?,'START',?,1,'Test fixture',CURRENT_TIMESTAMP+INTERVAL '2 minutes') RETURNING id
                """, UUID.class, alarm, studentEndpoint, event);
        UUID teacherTest = jdbc.queryForObject("""
                INSERT INTO notification_outbox(push_endpoint_id,event_type,request_id,message,expires_at)
                VALUES (?,'TEST',gen_random_uuid(),'Test fixture',CURRENT_TIMESTAMP+INTERVAL '2 minutes') RETURNING id
                """, UUID.class, teacherEndpoint);
        jdbc.update("""
                INSERT INTO school_alarm_commands(device_id,request_id,action,alarm_id,event_id,status,revision,queued_recipients,expires_at)
                VALUES (?,gen_random_uuid(),'START',?,?,'ACTIVE',1,2,CURRENT_TIMESTAMP+INTERVAL '10 minutes')
                """, teacher, alarm, event);
        jdbc.update("INSERT INTO school_alarm_rate_limits(device_id,action,tokens,refilled_at) VALUES (?,'START',1,CURRENT_TIMESTAMP)", teacher);
        for (UUID device : new UUID[]{teacher, student}) {
            jdbc.update("""
                    INSERT INTO push_binding_challenges(device_id,request_id,token,token_hash,nonce_hash,
                        encrypted_nonce,created_at,expires_at)
                    VALUES (?,gen_random_uuid(),? ,?,?,'test-only-ciphertext',CURRENT_TIMESTAMP,
                        CURRENT_TIMESTAMP+INTERVAL '2 minutes')
                    """, device, "test-only-binding-" + device, "a".repeat(64), "b".repeat(64));
            jdbc.update("INSERT INTO membership_join_attempts(request_id,recovery_token_hash,request_hash,device_id) VALUES (gen_random_uuid(),?,?,?)",
                    "a".repeat(64), "b".repeat(64), device);
            jdbc.update("INSERT INTO notification_receipts(device_id,event_id,source,stage) VALUES (?,?,'PUSH','RECEIVED')", device, event);
        }
        jdbc.update("INSERT INTO membership_push_route_releases(device_id,administrator_username) VALUES (?,?)", teacher, ADMIN);
        return new Fixture(school, name, person, teacher, student, teacherToken, studentToken, teacherEndpoint,
                studentEndpoint, route, code, joinCode, alarm, delivery, teacherTest);
    }

    private UUID endpoint(UUID device, String route) {
        return jdbc.queryForObject("""
                INSERT INTO push_endpoints(device_id,provider_id,token)
                SELECT ?,id,? FROM push_providers WHERE name='PUSHY' RETURNING id
                """, UUID.class, device, route);
    }

    private void assertFixturePresent(Fixture fixture) {
        assertThat(count("schools", fixture.school())).isEqualTo(1);
        assertThat(count("persons", fixture.person())).isEqualTo(1);
        assertThat(count("devices", fixture.teacher())).isEqualTo(1);
        assertThat(count("devices", fixture.student())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM push_binding_challenges WHERE device_id IN (?, ?)", Long.class,
                fixture.teacher(), fixture.student())).isEqualTo(2);
        assertThat(count("push_endpoints", fixture.teacherEndpoint())).isEqualTo(1);
        assertThat(count("push_endpoints", fixture.studentEndpoint())).isEqualTo(1);
        assertThat(count("school_join_codes", fixture.joinCode())).isEqualTo(1);
        assertThat(count("alarm_history", fixture.alarm())).isEqualTo(1);
        assertThat(count("notification_outbox", fixture.delivery())).isEqualTo(1);
        assertThat(count("notification_outbox", fixture.teacherTest())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM school_alarm_commands WHERE device_id=?", Long.class, fixture.teacher())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM school_alarm_rate_limits WHERE device_id=?", Long.class, fixture.teacher())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM membership_join_attempts WHERE device_id IN (?,?)", Long.class,
                fixture.teacher(), fixture.student())).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification_receipts WHERE device_id IN (?,?)", Long.class,
                fixture.teacher(), fixture.student())).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM membership_push_route_releases WHERE device_id=?", Long.class, fixture.teacher())).isEqualTo(1);
    }

    private void assertFixtureAbsent(Fixture fixture) {
        assertThat(count("schools", fixture.school())).isZero();
        assertThat(count("persons", fixture.person())).isZero();
        assertThat(count("devices", fixture.teacher())).isZero();
        assertThat(count("devices", fixture.student())).isZero();
        assertThat(count("push_endpoints", fixture.teacherEndpoint())).isZero();
        assertThat(count("push_endpoints", fixture.studentEndpoint())).isZero();
        assertThat(count("school_join_codes", fixture.joinCode())).isZero();
        assertThat(count("alarm_history", fixture.alarm())).isZero();
        assertThat(count("notification_outbox", fixture.delivery())).isZero();
        assertThat(count("notification_outbox", fixture.teacherTest())).isZero();
        for (String table : new String[]{"school_alarm_commands", "school_alarm_rate_limits", "membership_join_attempts",
                "notification_receipts", "membership_push_route_releases", "push_binding_challenges"}) {
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE device_id IN (?,?)", Long.class,
                    fixture.teacher(), fixture.student())).as(table).isZero();
        }
    }

    private long count(String table, UUID id) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE id = ?", Long.class, id);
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

    private record Fixture(UUID school, String name, UUID person, UUID teacher, UUID student,
            String teacherToken, String studentToken, UUID teacherEndpoint, UUID studentEndpoint, String route,
            String code, UUID joinCode, UUID alarm, UUID delivery, UUID teacherTest) { }
}
