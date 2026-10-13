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
import org.w3c.dom.Document;
import pl.schoolalarm.backend.dto.SchoolJoinCodeView;
import pl.schoolalarm.backend.model.AdminTableColumn;
import pl.schoolalarm.backend.model.AdminTableDefinition;
import pl.schoolalarm.backend.service.TotpService;
import pl.schoolalarm.backend.config.TestDatabaseConfiguration;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.security.user.name=join-code-test-admin",
        "spring.security.user.password=test-only-admin-password",
        "alarm.admin.mfa.encryption-key=AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=",
        "alarm.join-codes.ttl=2h"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestDatabaseConfiguration.class)
@Transactional
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class SchoolJoinCodeIntegrationTests {

    private static final String USERNAME = "join-code-test-admin";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TotpService totp;

    @BeforeEach
    void requireAnIsolatedTestDatabaseAndResetEnrollment() {
        assertThat(jdbc.queryForObject("SELECT current_database()", String.class))
                .as("Use a separate PostgreSQL database whose name contains 'test'")
                .containsIgnoringCase("test");
        jdbc.update("DELETE FROM system_admin_mfa WHERE username = ?", USERNAME);
    }

    @Test
    void listingCreatingAndDownloadingCodesRequireCompletedMfa() throws Exception {
        UUID school = school("Private enrollment school");
        UUID code = jdbc.queryForObject(
                "INSERT INTO school_join_codes (school_id, role_id, code) VALUES (?, 1, ?) RETURNING id",
                UUID.class, school, "private-fixture-" + UUID.randomUUID());
        long initialCount = codeCount();

        mvc.perform(get("/admin/join-codes")).andExpect(status().is3xxRedirection());
        mvc.perform(get("/admin/join-codes/{id}", code)).andExpect(status().is3xxRedirection());
        mvc.perform(get("/admin/join-codes/{id}/qr.svg", code)).andExpect(status().is3xxRedirection());
        mvc.perform(post("/admin/join-codes").with(csrf())
                        .param("schoolId", school.toString()).param("roleId", "2"))
                .andExpect(status().is3xxRedirection());

        MockHttpSession passwordOnly = passwordLogin();
        mvc.perform(get("/admin/join-codes").session(passwordOnly)).andExpect(redirectedUrl("/mfa"));
        mvc.perform(get("/admin/join-codes/{id}", code).session(passwordOnly)).andExpect(redirectedUrl("/mfa"));
        mvc.perform(get("/admin/join-codes/{id}/qr.svg", code).session(passwordOnly))
                .andExpect(redirectedUrl("/mfa"));
        mvc.perform(post("/admin/join-codes").session(passwordOnly).with(csrf())
                        .param("schoolId", school.toString()).param("roleId", "2"))
                .andExpect(redirectedUrl("/mfa"));

        assertThat(codeCount()).isEqualTo(initialCount);
    }

    @Test
    void administratorCreatesSeparateStudentAndTeacherCodesWithConfiguredExpiry() throws Exception {
        MockHttpSession session = administrator();
        UUID school = school("School with student and teacher invitations");

        UUID student = createCode(session, school, 1);
        UUID teacher = createCode(session, school, 2);
        String studentCode = storedCode(student);
        String teacherCode = storedCode(teacher);

        assertThat(studentCode).matches("[A-Za-z0-9_-]{43}");
        assertThat(teacherCode).matches("[A-Za-z0-9_-]{43}").isNotEqualTo(studentCode);
        for (UUID id : new UUID[]{student, teacher}) {
            assertThat(jdbc.queryForObject("SELECT school_id FROM school_join_codes WHERE id = ?", UUID.class, id))
                    .isEqualTo(school);
            assertThat(jdbc.queryForObject(
                    "SELECT EXTRACT(EPOCH FROM (expires_at - created_at)) FROM school_join_codes WHERE id = ?",
                    BigDecimal.class, id)).isEqualByComparingTo(BigDecimal.valueOf(7200));
            mvc.perform(get("/admin/join-codes/{id}", id).session(session))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString(storedCode(id))));
        }
        assertThat(jdbc.queryForObject("SELECT role_id FROM school_join_codes WHERE id = ?", Short.class, student))
                .isEqualTo((short) 1);
        assertThat(jdbc.queryForObject("SELECT role_id FROM school_join_codes WHERE id = ?", Short.class, teacher))
                .isEqualTo((short) 2);
        mvc.perform(get("/admin/join-codes").session(session)).andExpect(status().isOk());
        mvc.perform(get("/admin/records/school_join_codes").session(session))
                .andExpect(status().isOk())
                .andExpect(result -> {
                    AdminTableDefinition table = (AdminTableDefinition) result.getModelAndView().getModel().get("table");
                    assertThat(table.columns()).extracting(AdminTableColumn::name).contains("role_id");
                });
    }

    @Test
    void creationRequiresCsrfAndRejectsMissingOrMalformedFieldsWithoutInserts() throws Exception {
        MockHttpSession session = administrator();
        UUID school = school("Validation school");
        long initialCount = codeCount();

        mvc.perform(post("/admin/join-codes").session(session)
                        .param("schoolId", school.toString()).param("roleId", "1"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/admin/join-codes").session(session).with(csrf()).param("roleId", "1"))
                .andExpect(status().isOk()).andExpect(model().attributeHasFieldErrors("joinCodeForm", "schoolId"));
        mvc.perform(post("/admin/join-codes").session(session).with(csrf()).param("schoolId", school.toString()))
                .andExpect(status().isOk()).andExpect(model().attributeHasFieldErrors("joinCodeForm", "roleId"));
        mvc.perform(post("/admin/join-codes").session(session).with(csrf())
                        .param("schoolId", "not-a-uuid").param("roleId", "1"))
                .andExpect(status().isOk()).andExpect(model().attributeHasFieldErrors("joinCodeForm", "schoolId"));
        mvc.perform(post("/admin/join-codes").session(session).with(csrf())
                        .param("schoolId", school.toString()).param("roleId", "TEACHER"))
                .andExpect(status().isOk()).andExpect(model().attributeHasFieldErrors("joinCodeForm", "roleId"));

        assertThat(codeCount()).isEqualTo(initialCount);
    }

    @Test
    void unknownSchoolsAndRolesCannotBecomeInvitations() throws Exception {
        MockHttpSession session = administrator();
        UUID school = school("Known school");
        long initialCount = codeCount();

        mvc.perform(post("/admin/join-codes").session(session).with(csrf())
                        .param("schoolId", UUID.randomUUID().toString()).param("roleId", "1"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/admin/join-codes").session(session).with(csrf())
                        .param("schoolId", school.toString()).param("roleId", "32000"))
                .andExpect(status().isBadRequest());

        assertThat(codeCount()).isEqualTo(initialCount);
    }

    @Test
    void qrDownloadIsLocalValidSvgWithPrivateDownloadHeaders() throws Exception {
        MockHttpSession session = administrator();
        UUID code = createCode(session, school("QR download school"), 2);

        MvcResult download = mvc.perform(get("/admin/join-codes/{id}/qr.svg", code).session(session))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("image/svg+xml"))
                .andExpect(header().string("Content-Disposition", containsString("attachment")))
                .andExpect(header().string("Content-Disposition", containsString(".svg")))
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andReturn();

        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        Document document = factory.newDocumentBuilder().parse(
                new ByteArrayInputStream(download.getResponse().getContentAsByteArray()));
        assertThat(document.getDocumentElement().getLocalName()).isEqualTo("svg");
        assertThat(document.getDocumentElement().getNamespaceURI()).isEqualTo("http://www.w3.org/2000/svg");
        assertThat(document.getElementsByTagName("script").getLength()).isZero();
        assertThat(document.getElementsByTagName("foreignObject").getLength()).isZero();
        assertThat(document.getElementsByTagName("image").getLength()).isZero();
        assertThat(download.getResponse().getContentAsString()).doesNotContain("href=", "otpauth:");
    }

    @Test
    void detailEscapesSchoolNamesAndShowsExpiredInvitationsWithoutChangingThem() throws Exception {
        MockHttpSession session = administrator();
        String maliciousName = "<script>alert(42)</script>";
        UUID school = school(maliciousName);
        UUID code = jdbc.queryForObject("""
                INSERT INTO school_join_codes (school_id, role_id, code, created_at, expires_at)
                VALUES (?, 1, ?, CURRENT_TIMESTAMP - INTERVAL '3 hours', CURRENT_TIMESTAMP - INTERVAL '1 hour')
                RETURNING id
                """, UUID.class, school, "expired-fixture-" + UUID.randomUUID());

        mvc.perform(get("/admin/join-codes/{id}", code).session(session))
                .andExpect(status().isOk())
                .andExpect(model().attributeExists("joinCode", "qrSvg"))
                .andExpect(content().string(containsString("&lt;script&gt;alert(42)&lt;/script&gt;")))
                .andExpect(result -> {
                    assertThat(result.getResponse().getContentAsString()).doesNotContain(maliciousName);
                    SchoolJoinCodeView view = (SchoolJoinCodeView) result.getModelAndView().getModel().get("joinCode");
                    assertThat(view.expired()).isTrue();
                });
        mvc.perform(get("/admin/join-codes/{id}/qr.svg", code).session(session)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT expires_at < CURRENT_TIMESTAMP FROM school_join_codes WHERE id = ?",
                Boolean.class, code)).isTrue();
    }

    @Test
    void missingDetailsAndInvalidPaginationReturnClientErrors() throws Exception {
        MockHttpSession session = administrator();
        UUID missing = UUID.randomUUID();

        mvc.perform(get("/admin/join-codes/{id}", missing).session(session)).andExpect(status().isNotFound());
        mvc.perform(get("/admin/join-codes/{id}/qr.svg", missing).session(session)).andExpect(status().isNotFound());
        mvc.perform(get("/admin/join-codes/not-a-uuid").session(session)).andExpect(status().isBadRequest());
        mvc.perform(get("/admin/join-codes").session(session).param("page", "-1"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/admin/join-codes").session(session).param("size", "101"))
                .andExpect(status().isBadRequest());
    }

    private UUID createCode(MockHttpSession session, UUID school, int role) throws Exception {
        MvcResult result = mvc.perform(post("/admin/join-codes").session(session).with(csrf())
                        .param("schoolId", school.toString()).param("roleId", Integer.toString(role))
                        .param("code", "attacker-controlled-code").param("expiresAt", "2099-01-01T00:00:00Z"))
                .andExpect(status().is3xxRedirection()).andReturn();
        String location = result.getResponse().getRedirectedUrl();
        assertThat(location).startsWith("/admin/join-codes/");
        UUID id = UUID.fromString(location.substring("/admin/join-codes/".length()));
        assertThat(storedCode(id)).isNotEqualTo("attacker-controlled-code");
        return id;
    }

    private MockHttpSession passwordLogin() throws Exception {
        MvcResult result = mvc.perform(post("/login").with(csrf())
                        .param("username", USERNAME).param("password", "test-only-admin-password"))
                .andExpect(redirectedUrl("/mfa")).andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    private MockHttpSession administrator() throws Exception {
        MockHttpSession session = passwordLogin();
        MvcResult setup = mvc.perform(get("/mfa").session(session))
                .andExpect(status().isOk()).andExpect(model().attributeExists("setupSecret")).andReturn();
        String secret = (String) setup.getModelAndView().getModel().get("setupSecret");
        String code = totp.codeAt(Base32TestDecoder.decode(secret), Instant.now().getEpochSecond() / 30);
        MvcResult result = mvc.perform(post("/mfa").session(session).with(csrf()).param("code", code))
                .andExpect(redirectedUrl("/admin")).andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    private UUID school(String name) {
        return jdbc.queryForObject("INSERT INTO schools (name) VALUES (?) RETURNING id", UUID.class, name);
    }

    private String storedCode(UUID id) {
        return jdbc.queryForObject("SELECT code FROM school_join_codes WHERE id = ?", String.class, id);
    }

    private long codeCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM school_join_codes", Long.class);
    }

}
