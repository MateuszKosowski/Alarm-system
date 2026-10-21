package pl.schoolalarm.backend.controller;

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
import org.springframework.transaction.annotation.Transactional;
import pl.schoolalarm.backend.service.TotpService;
import pl.schoolalarm.backend.config.TestDatabaseConfiguration;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.security.user.name=integration-admin",
        "spring.security.user.password=test-only-admin-password",
        "alarm.admin.mfa.encryption-key=AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8="
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestDatabaseConfiguration.class)
@Transactional
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class SystemAdminPanelIntegrationTests {

    private static final String USERNAME = "integration-admin";
    private static final String PASSWORD = "test-only-admin-password";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TotpService totp;

    @BeforeEach
    void requireAnIsolatedTestDatabaseAndResetEnrollment() {
        String database = jdbc.queryForObject("SELECT current_database()", String.class);
        assertThat(database)
                .as("Run integration tests against a separate PostgreSQL database whose name contains 'test'")
                .containsIgnoringCase("test");
        jdbc.update("DELETE FROM system_admin_mfa WHERE username = ?", USERNAME);
    }

    @Test
    void anonymousAndBasicAuthenticationCannotReadOrCreateSchools() throws Exception {
        long initialCount = schoolCount();

        mvc.perform(get("/admin"))
                .andExpect(status().is3xxRedirection());
        mvc.perform(get("/admin/records/schools").with(httpBasic(USERNAME, PASSWORD)))
                .andExpect(status().is3xxRedirection());
        mvc.perform(post("/admin/schools").with(csrf()).param("name", "Anonymous school"))
                .andExpect(status().is3xxRedirection());

        assertThat(schoolCount()).isEqualTo(initialCount);
    }

    @Test
    void passwordAuthenticationAloneCannotReadOrWriteAdminData() throws Exception {
        MockHttpSession session = passwordLogin();
        long initialCount = schoolCount();

        mvc.perform(get("/admin").session(session))
                .andExpect(redirectedUrl("/mfa"));
        mvc.perform(get("/admin/records/schools").session(session))
                .andExpect(redirectedUrl("/mfa"));
        mvc.perform(post("/admin/schools").session(session).with(csrf()).param("name", "Password-only school"))
                .andExpect(redirectedUrl("/mfa"));

        assertThat(schoolCount()).isEqualTo(initialCount);
    }

    @Test
    void enrollmentRequiresACodeThenAllowsAdminAccessWithoutExposingTheSecretAgain() throws Exception {
        MfaEnrollment enrollment = enroll();

        mvc.perform(get("/admin").session(enrollment.session()))
                .andExpect(status().isOk())
                .andExpect(model().attribute("adminRefreshSeconds", 15))
                .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                        .contains("data-refresh-seconds=\"15\"", "/admin/static/panel.js"));
        for (String table : new String[]{"schools", "school_join_codes", "persons", "devices", "platforms", "roles",
                "push_providers", "push_endpoints", "alarm_categories", "alarm_history", "notification_outbox", "mobile_state_outbox",
                "system_admin_mfa", "flyway_schema_history"}) {
            mvc.perform(get("/admin/records/{slug}", table).session(enrollment.session()))
                    .andExpect(status().isOk());
        }

        String encrypted = jdbc.queryForObject(
                "SELECT encrypted_secret FROM system_admin_mfa WHERE username = ?", String.class, USERNAME);
        assertThat(encrypted).isNotBlank().doesNotContain(enrollment.secret());

        MockHttpSession nextLogin = passwordLogin();
        mvc.perform(get("/admin").session(nextLogin))
                .andExpect(redirectedUrl("/mfa"));
        mvc.perform(get("/mfa").session(nextLogin))
                .andExpect(status().isOk())
                .andExpect(model().attributeDoesNotExist("setupSecret", "qrSvg"))
                .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                        .doesNotContain(enrollment.secret()));
    }

    @Test
    void consumedAuthenticatorCodeCannotAuthenticateANewSession() throws Exception {
        MfaEnrollment enrollment = enroll();
        long consumedStep = jdbc.queryForObject(
                "SELECT last_used_step FROM system_admin_mfa WHERE username = ?", Long.class, USERNAME);
        String consumedCode = totp.codeAt(Base32TestDecoder.decode(enrollment.secret()), consumedStep);
        MockHttpSession session = passwordLogin();

        mvc.perform(post("/mfa").session(session).with(csrf()).param("code", consumedCode))
                .andExpect(status().isOk())
                .andExpect(model().attributeExists("error"));
        mvc.perform(get("/admin").session(session))
                .andExpect(redirectedUrl("/mfa"));
        assertThat(jdbc.queryForObject("SELECT last_used_step FROM system_admin_mfa WHERE username = ?",
                Long.class, USERNAME)).isEqualTo(consumedStep);
    }

    @Test
    void creatingASchoolRequiresCsrfAndAValidName() throws Exception {
        MockHttpSession session = enroll().session();
        long initialCount = schoolCount();

        mvc.perform(post("/admin/schools").session(session).param("name", "Without CSRF"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/admin/schools").session(session).with(csrf()).param("name", "   "))
                .andExpect(status().isOk());
        mvc.perform(post("/admin/schools").session(session).with(csrf()).param("name", "x".repeat(256)))
                .andExpect(status().isOk());
        assertThat(schoolCount()).isEqualTo(initialCount);

        String uniqueName = "Integration school " + UUID.randomUUID();
        mvc.perform(post("/admin/schools").session(session).with(csrf()).param("name", "  " + uniqueName + "  "))
                .andExpect(status().is3xxRedirection());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM schools WHERE name = ?", Long.class, uniqueName))
                .isEqualTo(1L);
        assertThat(schoolCount()).isEqualTo(initialCount + 1);
    }

    @Test
    void savedNamesAreEscapedAndRecordBrowserRejectsUnknownTablesAndInvalidPagination() throws Exception {
        MockHttpSession session = enroll().session();
        String payload = "<script>alert(1)</script>";
        jdbc.update("INSERT INTO schools (name) VALUES (?)", payload);

        mvc.perform(get("/admin/schools").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("&lt;script&gt;alert(1)&lt;/script&gt;")))
                .andExpect(result -> assertThat(result.getResponse().getContentAsString()).doesNotContain(payload));
        mvc.perform(get("/admin/records/{slug}", "schools--").session(session))
                .andExpect(status().isNotFound());
        String encrypted = jdbc.queryForObject(
                "SELECT encrypted_secret FROM system_admin_mfa WHERE username = ?", String.class, USERNAME);
        mvc.perform(get("/admin/records/system_admin_mfa").session(session))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString()).doesNotContain(encrypted));
        mvc.perform(get("/admin/records/schools").session(session).param("page", "-1"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/admin/records/schools").session(session).param("size", "10000"))
                .andExpect(status().isBadRequest());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM schools WHERE name = ?", Long.class, payload))
                .isEqualTo(1L);
    }

    @Test
    void recordBrowserDoesNotExposeDeviceCredentialsOrPushTokens() throws Exception {
        MockHttpSession session = enroll().session();
        UUID schoolId = jdbc.queryForObject("INSERT INTO schools (name) VALUES (?) RETURNING id", UUID.class,
                "Secret masking school");
        String hash = "0123456789abcdef".repeat(4);
        UUID deviceId = jdbc.queryForObject(
                "INSERT INTO devices (school_id, platform_id, role_id, api_token_hash) VALUES (?, 1, 1, ?) RETURNING id",
                UUID.class, schoolId, hash);
        jdbc.update("INSERT INTO push_providers (id, name) VALUES (32000, 'Integration test provider')");
        String pushToken = "private-push-token-" + UUID.randomUUID();
        jdbc.update("INSERT INTO push_endpoints (device_id, provider_id, token) VALUES (?, 32000, ?)",
                deviceId, pushToken);
        String encryptedRoute = "v1:private-routing-ciphertext-" + UUID.randomUUID();
        UUID stateLock = UUID.randomUUID();
        UUID stateEvent = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO mobile_state_outbox(id,device_id,school_id,encrypted_token,created_at,expires_at,
                    status,locked_until,lock_token)
                VALUES (?,?,?,?,clock_timestamp(),clock_timestamp()+INTERVAL '5 minutes',
                    'PROCESSING',clock_timestamp()+INTERVAL '30 seconds',?)
                """, stateEvent, deviceId, schoolId, encryptedRoute, stateLock);

        mvc.perform(get("/admin/records/devices").session(session))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                        .contains(deviceId.toString(), "Urządzenia", "ID urządzenia", "Usuń urządzenie")
                        .doesNotContain(hash, "Instalacje aplikacji", "Instalacja"));
        mvc.perform(get("/admin/records/push_endpoints").session(session))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                        .contains(deviceId.toString()).doesNotContain(pushToken));
        mvc.perform(get("/admin/records/mobile_state_outbox").session(session))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                        .contains(stateEvent.toString(), "Synchronizacja urządzeń", "Ukryte")
                        .doesNotContain(encryptedRoute, stateLock.toString()));
    }

    private MockHttpSession passwordLogin() throws Exception {
        MvcResult result = mvc.perform(post("/login").with(csrf())
                        .param("username", USERNAME).param("password", PASSWORD))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/mfa"))
                .andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    private MfaEnrollment enroll() throws Exception {
        MockHttpSession session = passwordLogin();
        MvcResult setup = mvc.perform(get("/mfa").session(session))
                .andExpect(status().isOk())
                .andExpect(model().attribute("setup", true))
                .andExpect(model().attributeExists("setupSecret"))
                .andReturn();
        String secret = (String) setup.getModelAndView().getModel().get("setupSecret");
        String code = totp.codeAt(Base32TestDecoder.decode(secret), Instant.now().getEpochSecond() / 30);
        MvcResult verification = mvc.perform(post("/mfa").session(session).with(csrf()).param("code", code))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin"))
                .andReturn();
        return new MfaEnrollment((MockHttpSession) verification.getRequest().getSession(false), secret);
    }

    private long schoolCount() {
        return jdbc.queryForObject("SELECT count(*) FROM schools", Long.class);
    }

}
