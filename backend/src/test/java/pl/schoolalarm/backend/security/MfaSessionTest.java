package pl.schoolalarm.backend.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;

import pl.schoolalarm.backend.config.AdminMfaProperties;

class MfaSessionTest {
    private final MutableClock clock = new MutableClock();
    private final AdminMfaProperties properties = new AdminMfaProperties();
    private final MfaSession mfa = new MfaSession(properties, clock);
    private final MockHttpServletRequest request = new MockHttpServletRequest();

    @Test
    void confirmationRotatesSessionIdAndExpiresAtConfiguredTtl() {
        properties.setVerificationTtl(Duration.ofSeconds(90));
        MockHttpSession session = (MockHttpSession) request.getSession();
        String initialId = session.getId();
        session.setAttribute(MfaSession.PENDING_ENROLLMENT, "pending-secret");

        mfa.confirm("owner", request);

        assertThat(session.getId()).isNotEqualTo(initialId);
        assertThat(session.getAttribute(MfaSession.PENDING_ENROLLMENT)).isNull();
        assertThat(mfa.verified(authenticated("owner"), request)).isTrue();
        clock.advanceSeconds(89);
        assertThat(mfa.verified(authenticated("owner"), request)).isTrue();
        clock.advanceSeconds(1);
        assertThat(mfa.verified(authenticated("owner"), request)).isFalse();
    }

    @Test
    void rejectsOtherAccountsUnauthenticatedAccountsAndMissingSessions() {
        assertThat(mfa.verified(authenticated("owner"), request)).isFalse();
        request.getSession();
        mfa.confirm("owner", request);

        assertThat(mfa.verified(authenticated("another-owner"), request)).isFalse();
        assertThat(mfa.verified(UsernamePasswordAuthenticationToken.unauthenticated("owner", "password"), request))
                .isFalse();
        assertThat(mfa.verified(null, request)).isFalse();
    }

    @Test
    void rejectsConfirmationFromTheFutureAndClearsAllMfaSessionState() {
        MockHttpSession session = (MockHttpSession) request.getSession();
        mfa.confirm("owner", request);
        clock.advanceSeconds(-1);
        assertThat(mfa.verified(authenticated("owner"), request)).isFalse();
        clock.advanceSeconds(1);
        assertThat(mfa.verified(authenticated("owner"), request)).isTrue();
        session.setAttribute(MfaSession.PENDING_ENROLLMENT, "pending-secret");

        mfa.clear(session);

        assertThat(mfa.verified(authenticated("owner"), request)).isFalse();
        assertThat(session.getAttribute(MfaSession.PENDING_ENROLLMENT)).isNull();
    }

    private Authentication authenticated(String username) {
        return UsernamePasswordAuthenticationToken.authenticated(username, "password",
                AuthorityUtils.createAuthorityList("ROLE_SYSTEM_ADMIN"));
    }
}
