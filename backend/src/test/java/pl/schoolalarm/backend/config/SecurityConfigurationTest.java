package pl.schoolalarm.backend.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

class SecurityConfigurationTest {
    private final SecurityConfiguration configuration = new SecurityConfiguration();

    @Test
    void rejectsMissingShortAndOverlongPasswordsBeforeEncoding() {
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        for (String password : new String[] {"", "short", " ".repeat(20), "a".repeat(73), "ą".repeat(37)}) {
            assertThatThrownBy(() -> configuration.systemAdministrator("owner", password, encoder))
                    .isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void createsOnlyAdministratorAccountWithBcryptPassword() {
        String password = "secure-test-password";
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
        UserDetailsService users = configuration.systemAdministrator("owner", password, encoder);
        UserDetails user = users.loadUserByUsername("owner");
        assertThat(user.getPassword()).isNotEqualTo(password).startsWith("$2a$");
        assertThat(encoder.matches(password, user.getPassword())).isTrue();
        assertThat(user.getAuthorities()).extracting("authority").containsExactly("ROLE_SYSTEM_ADMIN");
    }
}
