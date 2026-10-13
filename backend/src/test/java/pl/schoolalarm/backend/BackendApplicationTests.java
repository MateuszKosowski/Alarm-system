package pl.schoolalarm.backend;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import pl.schoolalarm.backend.config.TestDatabaseConfiguration;

@SpringBootTest
@ActiveProfiles("test")
@Import(TestDatabaseConfiguration.class)
class BackendApplicationTests {

	@Test
	void contextLoads() {
	}

}
