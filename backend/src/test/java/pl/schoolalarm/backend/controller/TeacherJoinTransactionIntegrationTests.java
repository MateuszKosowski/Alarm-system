package pl.schoolalarm.backend.controller;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import pl.schoolalarm.backend.security.DeviceApiTokenService;
import pl.schoolalarm.backend.config.TestDatabaseConfiguration;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.security.user.name=teacher-transaction-test-admin",
        "spring.security.user.password=test-only-admin-password",
        "alarm.admin.mfa.encryption-key=AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8="
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestDatabaseConfiguration.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class TeacherJoinTransactionIntegrationTests {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoSpyBean
    private DeviceApiTokenService tokens;

    private UUID fixtureSchool;

    @BeforeEach
    void requireAnIsolatedTestDatabaseBeforeCommittingFixtures() {
        assertThat(jdbc.queryForObject("SELECT current_database()", String.class))
                .as("This rollback test commits fixtures and must only use a separate test database")
                .containsIgnoringCase("test");
    }

    @AfterEach
    void removeOnlyRecordsBelongingToThisTestsSchool() {
        if (fixtureSchool != null) {
            jdbc.update("DELETE FROM devices WHERE school_id = ?", fixtureSchool);
            jdbc.update("DELETE FROM persons WHERE school_id = ?", fixtureSchool);
            jdbc.update("DELETE FROM school_join_codes WHERE school_id = ?", fixtureSchool);
            jdbc.update("DELETE FROM schools WHERE id = ?", fixtureSchool);
        }
    }

    @Test
    void aDatabaseFailureCreatingTheDeviceRollsBackThePreviouslyInsertedTeacherPerson() throws Exception {
        // No test-managed transaction: the request must roll back its own real transaction.
        fixtureSchool = jdbc.queryForObject("INSERT INTO schools (name) VALUES (?) RETURNING id", UUID.class,
                "Teacher transaction rollback test school");
        String studentCode = "student-rollback-" + UUID.randomUUID();
        String teacherCode = "teacher-rollback-" + UUID.randomUUID();
        jdbc.update("INSERT INTO school_join_codes (school_id, role_id, code) VALUES (?, 1, ?), (?, 2, ?)",
                fixtureSchool, studentCode, fixtureSchool, teacherCode);
        String repeatedToken = tokens.generate();
        doReturn(repeatedToken).when(tokens).generate();
        mvc.perform(post("/api/devices/join").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + studentCode + "\",\"platform\":\"ANDROID\"}"))
                .andExpect(status().isCreated());
        long initialDevices = jdbc.queryForObject("SELECT COUNT(*) FROM devices", Long.class);
        long initialPersons = jdbc.queryForObject("SELECT COUNT(*) FROM persons", Long.class);

        // The repeated credential hash violates a real unique constraint after the person insert.
        mvc.perform(post("/api/devices/join").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"%s","platform":"ANDROID","firstName":"Anna",
                                 "lastName":"Nowak"}
                                """.formatted(teacherCode)))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("SERVER_ERROR"))
                .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                        .doesNotContain(repeatedToken, teacherCode, "Anna", "Nowak", "duplicate", "api_token_hash"));

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM devices", Long.class)).isEqualTo(initialDevices);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM persons", Long.class)).isEqualTo(initialPersons);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM persons WHERE school_id = ?", Long.class, fixtureSchool))
                .isZero();
    }
}
