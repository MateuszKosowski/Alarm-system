package pl.schoolalarm.backend.controller;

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
import pl.schoolalarm.backend.service.TotpService;
import pl.schoolalarm.backend.config.TestDatabaseConfiguration;

import java.nio.charset.StandardCharsets;
import java.net.URI;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.security.user.name=device-api-test-admin",
        "spring.security.user.password=test-only-admin-password",
        "alarm.admin.mfa.encryption-key=AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8="
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestDatabaseConfiguration.class)
@Transactional
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class DeviceApiIntegrationTests {

    private static final String USERNAME = "device-api-test-admin";
    private static final String PASSWORD = "test-only-admin-password";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TotpService totp;

    @BeforeEach
    void requireAnIsolatedTestDatabaseBeforeChangingAnyRecords() {
        assertThat(jdbc.queryForObject("SELECT current_database()", String.class))
                .as("Use a separate PostgreSQL database whose name contains 'test'")
                .containsIgnoringCase("test");
        jdbc.update("DELETE FROM system_admin_mfa WHERE username = ?", USERNAME);
    }

    @Test
    void studentJoinsWithoutBrowserLoginOrCsrfAndOnlyTheCredentialHashIsStored() throws Exception {
        UUID school = school("School joined from an Android phone");
        String code = invitation(school, 1, false);
        long initialCount = deviceCount();

        MvcResult joined = join(code, "ANDROID");
        Map<String, Object> body = body(joined);
        assertThat(body.keySet()).containsExactlyInAnyOrder(
                "deviceId", "schoolId", "schoolName", "role", "platform", "createdAt", "apiToken");
        UUID device = UUID.fromString((String) body.get("deviceId"));
        String token = (String) body.get("apiToken");
        assertThat(token).matches("[A-Za-z0-9_-]{43}");
        assertThat(Base64.getUrlDecoder().decode(token)).hasSize(32);
        assertThat(body.get("schoolId")).isEqualTo(school.toString());
        assertThat(body.get("schoolName")).isEqualTo("School joined from an Android phone");
        assertThat(body.get("role")).isEqualTo("STUDENT");
        assertThat(body.get("platform")).isEqualTo("ANDROID");
        assertThat(Instant.parse((String) body.get("createdAt"))).isNotNull();
        assertThat(deviceCount()).isEqualTo(initialCount + 1);
        assertThat(jdbc.queryForObject("SELECT school_id FROM devices WHERE id = ?", UUID.class, device))
                .isEqualTo(school);
        assertThat(jdbc.queryForObject("SELECT role_id FROM devices WHERE id = ?", Short.class, device))
                .isEqualTo((short) 1);
        assertThat(jdbc.queryForObject("SELECT platform_id FROM devices WHERE id = ?", Short.class, device))
                .isEqualTo((short) 1);
        assertThat(jdbc.queryForObject("SELECT api_token_hash FROM devices WHERE id = ?", String.class, device))
                .matches("[0-9a-f]{64}").isEqualTo(sha256(token)).isNotEqualTo(token);
        assertNoSession(joined);

        MvcResult details = mvc.perform(get("/api/devices/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andReturn();
        Map<String, Object> expected = body(joined);
        expected.remove("apiToken");
        assertThat(body(details)).isEqualTo(expected);
        assertThat(details.getResponse().getContentAsString()).doesNotContain(token, sha256(token), code);
        assertNoSession(details);

        jdbc.update("""
                UPDATE school_join_codes SET created_at = CURRENT_TIMESTAMP - INTERVAL '2 hours',
                expires_at = CURRENT_TIMESTAMP - INTERVAL '1 hour' WHERE code = ?
                """, code);
        mvc.perform(get("/api/devices/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    @Test
    void teacherInvitationCanBeUsedByMultipleInstallationsWithDistinctCredentials() throws Exception {
        UUID school = school("Private teacher invitation school");
        String code = invitation(school, 2, false);
        // Earlier codes with a NULL expiry remain valid and reusable.
        jdbc.update("UPDATE school_join_codes SET expires_at = NULL WHERE code = ?", code);
        long initialCount = deviceCount();

        long initialPersons = personCount();
        Map<String, Object> first = body(joinTeacher(code, "IOS", "Jan", "Kowalski"));
        Map<String, Object> second = body(joinTeacher(code, "ANDROID", "Jan", "Kowalski"));

        assertThat(first.get("role")).isEqualTo("TEACHER");
        assertThat(second.get("role")).isEqualTo("TEACHER");
        assertThat(first.get("platform")).isEqualTo("IOS");
        assertThat(second.get("platform")).isEqualTo("ANDROID");
        assertThat(first.get("deviceId")).isNotEqualTo(second.get("deviceId"));
        assertThat(first.get("apiToken")).isNotEqualTo(second.get("apiToken"));
        assertThat(deviceCount()).isEqualTo(initialCount + 2);
        assertThat(personCount()).isEqualTo(initialPersons + 2);
        Map<String, Object> firstPerson = person(first);
        Map<String, Object> secondPerson = person(second);
        assertThat(firstPerson.get("personId")).isNotEqualTo(secondPerson.get("personId"));
        assertThat(firstPerson.get("firstName")).isEqualTo("Jan");
        assertThat(firstPerson.get("lastName")).isEqualTo("Kowalski");
        for (Map<String, Object> installation : List.of(first, second)) {
            UUID device = UUID.fromString((String) installation.get("deviceId"));
            assertThat(jdbc.queryForObject("SELECT role_id FROM devices WHERE id = ?", Short.class, device))
                    .isEqualTo((short) 2);
            assertThat(jdbc.queryForObject("SELECT api_token_hash FROM devices WHERE id = ?", String.class, device))
                    .isEqualTo(sha256((String) installation.get("apiToken")));
            UUID personId = UUID.fromString((String) person(installation).get("personId"));
            assertThat(jdbc.queryForObject("SELECT person_id FROM devices WHERE id = ?", UUID.class, device))
                    .isEqualTo(personId);
            assertThat(jdbc.queryForObject("SELECT school_id FROM persons WHERE id = ?", UUID.class, personId))
                    .isEqualTo(school);
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM school_join_codes WHERE code = ?", Long.class, code))
                .isEqualTo(1);

        MockHttpSession administrator = administrator();
        mvc.perform(get("/admin/records/devices").session(administrator))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                        .contains((String) first.get("deviceId"), (String) firstPerson.get("personId"), "Jan", "Kowalski")
                        .doesNotContain((String) first.get("apiToken"), sha256((String) first.get("apiToken"))));
        mvc.perform(get("/admin/records/persons").session(administrator))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                        .contains((String) firstPerson.get("personId"), "Jan", "Kowalski"));
    }

    @Test
    void teacherNamesAreNormalizedAndCurrentPersonIsReturnedByTheAuthenticatedEndpoint() throws Exception {
        UUID school = school("Teacher identity normalization school");
        String code = invitation(school, 2, false);
        MvcResult joined = joinTeacher(code, "ANDROID", "  Z\u0307aneta\u00a0  Maria  ", "  O’Connor-Kowalska  ");
        Map<String, Object> installation = body(joined);
        Map<String, Object> person = person(installation);
        assertThat(person.keySet()).containsExactlyInAnyOrder("personId", "firstName", "lastName");
        assertThat(person.get("firstName")).isEqualTo("Żaneta Maria");
        assertThat(person.get("lastName")).isEqualTo("O’Connor-Kowalska");
        UUID personId = UUID.fromString((String) person.get("personId"));
        assertThat(jdbc.queryForObject("SELECT first_name FROM persons WHERE id = ?", String.class, personId))
                .isEqualTo("Żaneta Maria");
        assertThat(jdbc.queryForObject("SELECT last_name FROM persons WHERE id = ?", String.class, personId))
                .isEqualTo("O’Connor-Kowalska");

        String token = (String) installation.get("apiToken");
        MvcResult details = mvc.perform(get("/api/devices/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn();
        assertThat(person(body(details))).isEqualTo(person);
        jdbc.update("UPDATE persons SET first_name = 'Anna' WHERE id = ?", personId);
        mvc.perform(get("/api/devices/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.person.personId").value(personId.toString()))
                .andExpect(jsonPath("$.person.firstName").value("Anna"));
    }

    @Test
    void teacherIdentityIsMandatoryAndInvalidDetailsCreateNeitherPersonNorDevice() throws Exception {
        String code = invitation(school("Teacher details required school"), 2, false);
        long initialDevices = deviceCount();
        long initialPersons = personCount();
        String[] invalidDetails = {
                "",
                "\"lastName\":\"Kowalski\"",
                "\"firstName\":\"Jan\"",
                "\"firstName\":null,\"lastName\":\"Kowalski\"",
                "\"firstName\":\"Jan\",\"lastName\":null",
                "\"firstName\":\"   \",\"lastName\":\"Kowalski\"",
                "\"firstName\":\"Jan\",\"lastName\":\"\"",
                "\"firstName\":\"<script>Jan</script>\",\"lastName\":\"Kowalski\"",
                "\"firstName\":\"Jan123\",\"lastName\":\"Kowalski\"",
                "\"firstName\":\"Jan\\nMaria\",\"lastName\":\"Kowalski\"",
                "\"firstName\":\"Jan\\u0000\",\"lastName\":\"Kowalski\"",
                "\"firstName\":\"Jan\",\"lastName\":\"Kowalski\\u202e\"",
                "\"firstName\":\"" + "A".repeat(101) + "\",\"lastName\":\"Kowalski\"",
                "\"firstName\":\"Jan\",\"lastName\":\"" + "A".repeat(101) + "\""
        };
        for (String details : invalidDetails) {
            String request = "{\"code\":\"" + code + "\",\"platform\":\"ANDROID\""
                    + (details.isEmpty() ? "" : "," + details) + "}";
            MvcResult result = mvc.perform(post("/api/devices/join")
                            .contentType(MediaType.APPLICATION_JSON).content(request))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                    .andExpect(jsonPath("$.code").value("INVALID_TEACHER_DETAILS"))
                    .andReturn();
            assertThat(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                    .doesNotContain(code, "Jan", "Kowalski", "<script>", "org.springframework", "stackTrace");
            assertThat(deviceCount()).isEqualTo(initialDevices);
            assertThat(personCount()).isEqualTo(initialPersons);
            assertNoSession(result);
        }
    }

    @Test
    void studentInvitationDoesNotCollectPersonalDataEvenIfNamesAreProvided() throws Exception {
        UUID school = school("Anonymous student school");
        String code = invitation(school, 1, false);
        long initialPersons = personCount();
        Map<String, Object> installation = body(joinTeacher(code, "ANDROID", "Jan", "Kowalski"));
        assertThat(installation).doesNotContainKey("person");
        assertThat(installation.get("role")).isEqualTo("STUDENT");
        UUID device = UUID.fromString((String) installation.get("deviceId"));
        assertThat(jdbc.queryForObject("SELECT person_id FROM devices WHERE id = ?", UUID.class, device)).isNull();
        assertThat(personCount()).isEqualTo(initialPersons);
        mvc.perform(get("/api/devices/me").header("Authorization", "Bearer " + installation.get("apiToken")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.person").doesNotExist())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                        .doesNotContain("Jan", "Kowalski", "firstName", "lastName"));

        mvc.perform(post("/api/devices/join").contentType(MediaType.APPLICATION_JSON).content("""
                        {"code":"%s","platform":"ANDROID","firstName":"<script>ignored</script>",
                         "lastName":"123"}
                        """.formatted(code)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.person").doesNotExist());
        assertThat(personCount()).isEqualTo(initialPersons);
    }

    @Test
    void teacherDetailsMustHaveTheDeclaredJsonTypesInsteadOfBeingSilentlyCoerced() throws Exception {
        String code = invitation(school("Typed teacher details school"), 2, false);
        long initialDevices = deviceCount();
        long initialPersons = personCount();
        String[] invalidDetails = {
                "\"firstName\":true,\"lastName\":\"Kowalski\"",
                "\"firstName\":123,\"lastName\":\"Kowalski\"",
                "\"firstName\":\"Jan\",\"lastName\":false",
                "\"firstName\":\"Jan\",\"lastName\":{}",
                "\"firstName\":[],\"lastName\":\"Kowalski\""
        };
        for (String details : invalidDetails) {
            mvc.perform(post("/api/devices/join").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"code\":\"" + code + "\",\"platform\":\"ANDROID\"," + details + "}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
            assertThat(deviceCount()).isEqualTo(initialDevices);
            assertThat(personCount()).isEqualTo(initialPersons);
        }
    }

    @Test
    void teacherInvitationCannotBypassIdentityByClaimingStudentRoleOrReuseAnExistingPerson() throws Exception {
        UUID school = school("Teacher identity role bypass school");
        String code = invitation(school, 2, false);
        UUID otherSchool = school("Another school's person");
        UUID callerSelectedPerson = jdbc.queryForObject("""
                INSERT INTO persons (school_id, first_name, last_name)
                VALUES (?, 'Jan', 'Kowalski') RETURNING id
                """, UUID.class, otherSchool);
        long initialDevices = deviceCount();
        long initialPersons = personCount();

        mvc.perform(post("/api/devices/join").contentType(MediaType.APPLICATION_JSON).content("""
                        {"code":"%s","platform":"ANDROID","role":"STUDENT","roleId":1,
                         "personId":"%s"}
                        """.formatted(code, callerSelectedPerson)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_TEACHER_DETAILS"));
        assertThat(deviceCount()).isEqualTo(initialDevices);
        assertThat(personCount()).isEqualTo(initialPersons);

        MvcResult result = mvc.perform(post("/api/devices/join").contentType(MediaType.APPLICATION_JSON).content("""
                        {"code":"%s","platform":"ANDROID","role":"STUDENT","roleId":1,
                         "schoolId":"%s","personId":"%s","firstName":"Jan",
                         "lastName":"Kowalski"}
                        """.formatted(code, otherSchool, callerSelectedPerson)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("TEACHER"))
                .andExpect(jsonPath("$.schoolId").value(school.toString()))
                .andReturn();
        UUID actualPerson = UUID.fromString((String) person(body(result)).get("personId"));
        assertThat(actualPerson).isNotEqualTo(callerSelectedPerson);
        assertThat(jdbc.queryForObject("SELECT school_id FROM persons WHERE id = ?", UUID.class, actualPerson))
                .isEqualTo(school);
    }

    @Test
    void requestCannotChooseAnotherSchoolTeacherRoleOrItsOwnCredential() throws Exception {
        UUID school = school("Student invitation school");
        UUID otherSchool = school("School the request must not select");
        String code = invitation(school, 1, false);
        long initialCount = deviceCount();
        String suppliedToken = "attacker-selected-credential";

        MvcResult result = mvc.perform(post("/api/devices/join")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"%s","platform":"ANDROID","schoolId":"%s",
                                 "role":"TEACHER","roleId":2,"platformId":2,"apiToken":"%s"}
                                """.formatted(code, otherSchool, suppliedToken)))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isIn(201, 400);
        if (result.getResponse().getStatus() == 400) {
            assertThat(deviceCount()).isEqualTo(initialCount);
            return;
        }
        Map<String, Object> response = body(result);
        assertThat(response.get("schoolId")).isEqualTo(school.toString());
        assertThat(response.get("role")).isEqualTo("STUDENT");
        assertThat(response.get("platform")).isEqualTo("ANDROID");
        assertThat(response.get("apiToken")).isNotEqualTo(suppliedToken);
        UUID device = UUID.fromString((String) response.get("deviceId"));
        assertThat(jdbc.queryForObject("SELECT school_id FROM devices WHERE id = ?", UUID.class, device))
                .isEqualTo(school);
        assertThat(jdbc.queryForObject("SELECT role_id FROM devices WHERE id = ?", Short.class, device))
                .isEqualTo((short) 1);
    }

    @Test
    void invalidExpiredAndUnsupportedRoleInvitationsCreateNoDeviceAndRevealNoCode() throws Exception {
        UUID school = school("Expired invitation school");
        String expired = invitation(school, 1, true);
        jdbc.update("INSERT INTO roles (id, code) VALUES (99, 'SYSTEM_ADMIN')");
        String forbiddenRole = invitation(school, 99, false);
        long initialCount = deviceCount();
        String expectedError = null;

        for (String code : new String[]{"unknown-invitation", expired, forbiddenRole, "' OR 1=1 --"}) {
            MvcResult result = mvc.perform(post("/api/devices/join")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"code\":\"" + code + "\",\"platform\":\"ANDROID\"}"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                    .andExpect(jsonPath("$.code").value("INVALID_JOIN_CODE"))
                    .andExpect(header().doesNotExist("Location"))
                    .andReturn();
            String error = result.getResponse().getContentAsString();
            assertThat(error).doesNotContain(code, "api_token_hash", "org.springframework", "stackTrace");
            if (expectedError == null) expectedError = error;
            else assertThat(error).isEqualTo(expectedError);
            assertNoSession(result);
        }
        assertThat(deviceCount()).isEqualTo(initialCount);
    }

    @Test
    void malformedRegistrationRequestsAreRejectedBeforeAnyInsert() throws Exception {
        long initialCount = deviceCount();
        String[] invalidBodies = {
                "{}",
                "{\"platform\":\"ANDROID\"}",
                "{\"code\":null,\"platform\":\"ANDROID\"}",
                "{\"code\":true,\"platform\":\"ANDROID\"}",
                "{\"code\":123,\"platform\":\"ANDROID\"}",
                "{\"code\":\"  \",\"platform\":\"ANDROID\"}",
                "{\"code\":\"" + "a".repeat(65) + "\",\"platform\":\"ANDROID\"}",
                "{\"code\":\"some-code\"}",
                "{\"code\":\"some-code\",\"platform\":null}",
                "{\"code\":\"some-code\",\"platform\":\"WINDOWS\"}",
                "{\"code\":\"some-code\",\"platform\":0}",
                "{\"code\":\"some-code\",\"platform\":1}",
                "{\"code\":\"some-code\",\"platform\":\"ANDROID\""
        };
        for (String invalidBody : invalidBodies) {
            MvcResult result = mvc.perform(post("/api/devices/join")
                            .contentType(MediaType.APPLICATION_JSON).content(invalidBody))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                    .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                    .andExpect(header().doesNotExist("Location"))
                    .andReturn();
            assertThat(result.getResponse().getContentAsString())
                    .doesNotContain("some-code", "org.springframework", "stackTrace", "65");
            assertNoSession(result);
        }
        assertThat(deviceCount()).isEqualTo(initialCount);
    }

    @Test
    void currentDeviceRequiresABearerTokenAndNeverAcceptsBasicOrQueryCredentials() throws Exception {
        String token = (String) body(join(invitation(school("Bearer-only school"), 1, false), "ANDROID"))
                .get("apiToken");
        String basic = Base64.getEncoder().encodeToString((USERNAME + ":" + PASSWORD)
                .getBytes(StandardCharsets.UTF_8));
        mvc.perform(get("/api/devices/me").param("apiToken", token))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        String[] invalidAuthorization = {"", "Basic " + basic, "Bearer invalid", "Bearer " + "a".repeat(43),
                "Bearer " + token + "extra"};

        for (String authorization : invalidAuthorization) {
            MvcResult result = mvc.perform(get("/api/devices/me")
                            .header("Authorization", authorization).param("apiToken", token))
                    .andExpect(status().isUnauthorized())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                    .andExpect(jsonPath("$.code").isString())
                    .andExpect(header().doesNotExist("Location"))
                    .andReturn();
            assertThat(result.getResponse().getContentAsString()).doesNotContain(token, PASSWORD, basic);
            assertNoSession(result);
        }
        mvc.perform(get("/api/devices/me").header("Authorization", "Bearer " + token, "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void eachRequestReadsCurrentSchoolAndRoleAndARevokedCredentialStopsWorking() throws Exception {
        UUID originalSchool = school("Original installation school");
        Map<String, Object> installation = body(join(invitation(originalSchool, 1, false), "ANDROID"));
        String token = (String) installation.get("apiToken");
        UUID device = UUID.fromString((String) installation.get("deviceId"));
        UUID currentSchool = school("Current installation school");

        mvc.perform(get("/api/devices/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.role").value("STUDENT"));
        UUID currentPerson = jdbc.queryForObject("""
                INSERT INTO persons (school_id, first_name, last_name)
                VALUES (?, 'Anna', 'Nowak') RETURNING id
                """, UUID.class, currentSchool);
        jdbc.update("UPDATE devices SET school_id = ?, role_id = 2, person_id = ? WHERE id = ?",
                currentSchool, currentPerson, device);
        MvcResult updated = mvc.perform(get("/api/devices/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.schoolId").value(currentSchool.toString()))
                .andExpect(jsonPath("$.schoolName").value("Current installation school"))
                .andExpect(jsonPath("$.role").value("TEACHER"))
                .andExpect(jsonPath("$.person.personId").value(currentPerson.toString()))
                .andExpect(jsonPath("$.person.firstName").value("Anna"))
                .andExpect(jsonPath("$.person.lastName").value("Nowak"))
                .andExpect(jsonPath("$.apiToken").doesNotExist())
                .andExpect(jsonPath("$.apiTokenHash").doesNotExist())
                .andReturn();
        assertThat(updated.getResponse().getContentAsString()).doesNotContain(token, sha256(token));
        jdbc.update("UPDATE devices SET api_token_hash = NULL WHERE id = ?", device);
        mvc.perform(get("/api/devices/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().doesNotExist("Location"));
    }

    @Test
    void administratorSessionsAndDeviceCredentialsStaySeparateAndAdminCsrfStillApplies() throws Exception {
        MockHttpSession administrator = administrator();
        String token = (String) body(join(invitation(school("Separate authentication school"), 1, false), "ANDROID"))
                .get("apiToken");
        long initialSchools = jdbc.queryForObject("SELECT COUNT(*) FROM schools", Long.class);

        mvc.perform(get("/admin").session(administrator)).andExpect(status().isOk());
        mvc.perform(get("/api/devices/me").session(administrator))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().doesNotExist("Location"));
        mvc.perform(get("/api/devices/me").session(administrator)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.role").value("STUDENT"));
        mvc.perform(get("/admin").session(administrator)).andExpect(status().isOk());
        mvc.perform(post("/admin/schools").session(administrator).param("name", "School without CSRF"))
                .andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM schools", Long.class)).isEqualTo(initialSchools);

        mvc.perform(get("/admin").header("Authorization", "Bearer " + token))
                .andExpect(status().is3xxRedirection());
        mvc.perform(get("/api/not-an-implemented-endpoint").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().doesNotExist("Location"));
        mvc.perform(post("/api/devices/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON));
    }

    @Test
    void joinRateLimitCountsInvalidBodiesAndCannotBeBypassedWithForwardedHeaders() throws Exception {
        MvcResult limited = null;
        for (int attempt = 0; attempt < 120; attempt++) {
            MvcResult result = mvc.perform(post("/api/devices/join")
                            .header("X-Forwarded-For", "198.51.100." + attempt)
                            .contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andReturn();
            if (result.getResponse().getStatus() == 429) {
                assertThat(attempt).isGreaterThanOrEqualTo(60);
                limited = result;
                break;
            }
            assertThat(result.getResponse().getStatus()).isEqualTo(400);
        }
        assertThat(limited).as("The initial burst must eventually exhaust the bucket even while tokens refill")
                .isNotNull();
        content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON).match(limited);
        jsonPath("$.code").value("RATE_LIMITED").match(limited);
        header().doesNotExist("Location").match(limited);
        assertThat(limited.getResponse().getHeader("Retry-After")).isEqualTo("1");
        assertNoSession(limited);
        mvc.perform(post(URI.create("/api/devices/%6aoin"))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isTooManyRequests());
        mvc.perform(post("/api/devices/join").with(request -> {
                            request.setRemoteAddr("192.0.2.10");
                            return request;
                        }).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }

    private MvcResult join(String code, String platform) throws Exception {
        return mvc.perform(post("/api/devices/join").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\",\"platform\":\"" + platform + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(header().doesNotExist("Set-Cookie"))
                .andReturn();
    }

    private MvcResult joinTeacher(String code, String platform, String firstName, String lastName) throws Exception {
        return mvc.perform(post("/api/devices/join").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"%s","platform":"%s","firstName":"%s",
                                 "lastName":"%s"}
                                """.formatted(code, platform, firstName, lastName)))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(header().doesNotExist("Set-Cookie"))
                .andReturn();
    }

    private UUID school(String name) {
        return jdbc.queryForObject("INSERT INTO schools (name) VALUES (?) RETURNING id", UUID.class, name);
    }

    private String invitation(UUID school, int role, boolean expired) {
        String code = "test-invitation-" + UUID.randomUUID();
        if (expired) {
            jdbc.update("""
                    INSERT INTO school_join_codes (school_id, role_id, code, created_at, expires_at)
                    VALUES (?, ?, ?, CURRENT_TIMESTAMP - INTERVAL '2 hours', CURRENT_TIMESTAMP - INTERVAL '1 hour')
                    """, school, role, code);
        } else {
            jdbc.update("""
                    INSERT INTO school_join_codes (school_id, role_id, code, expires_at)
                    VALUES (?, ?, ?, CURRENT_TIMESTAMP + INTERVAL '1 hour')
                    """, school, role, code);
        }
        return code;
    }

    private long deviceCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM devices", Long.class);
    }

    private long personCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM persons", Long.class);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> person(Map<String, Object> installation) {
        return (Map<String, Object>) installation.get("person");
    }

    private static Map<String, Object> body(MvcResult result) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(StandardCharsets.UTF_8), "$");
    }

    private static String sha256(String token) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(token.getBytes(StandardCharsets.UTF_8)));
    }

    private static void assertNoSession(MvcResult result) {
        assertThat(result.getRequest().getSession(false)).isNull();
        assertThat(result.getResponse().getHeader("Set-Cookie")).isNull();
    }

    private MockHttpSession administrator() throws Exception {
        MvcResult login = mvc.perform(post("/login").with(csrf())
                        .param("username", USERNAME).param("password", PASSWORD))
                .andExpect(redirectedUrl("/mfa")).andReturn();
        MockHttpSession session = (MockHttpSession) login.getRequest().getSession(false);
        MvcResult enrollment = mvc.perform(get("/mfa").session(session))
                .andExpect(status().isOk()).andExpect(model().attributeExists("setupSecret")).andReturn();
        String secret = (String) enrollment.getModelAndView().getModel().get("setupSecret");
        String code = totp.codeAt(Base32TestDecoder.decode(secret), Instant.now().getEpochSecond() / 30);
        MvcResult verified = mvc.perform(post("/mfa").session(session).with(csrf()).param("code", code))
                .andExpect(redirectedUrl("/admin")).andReturn();
        return (MockHttpSession) verified.getRequest().getSession(false);
    }

}
