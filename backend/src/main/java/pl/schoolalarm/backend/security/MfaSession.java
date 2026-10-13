package pl.schoolalarm.backend.security;

import java.time.Clock;
import java.time.Instant;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import pl.schoolalarm.backend.config.AdminMfaProperties;

@Component
public final class MfaSession {
    private static final String VERIFIED_USER = "admin.mfa.verified-user";
    private static final String VERIFIED_AT = "admin.mfa.verified-at";
    public static final String PENDING_ENROLLMENT = "admin.mfa.pending-enrollment";

    private final AdminMfaProperties properties;
    private final Clock clock;

    @Autowired
    public MfaSession(AdminMfaProperties properties) {
        this(properties, Clock.systemUTC());
    }

    MfaSession(AdminMfaProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    public boolean verified(Authentication authentication, HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session == null || authentication == null || !authentication.isAuthenticated()) {
            return false;
        }
        Object verifiedAt = session.getAttribute(VERIFIED_AT);
        Instant now = clock.instant();
        return authentication.getName().equals(session.getAttribute(VERIFIED_USER))
                && verifiedAt instanceof Instant time && !time.isAfter(now)
                && time.plus(properties.getVerificationTtl()).isAfter(now);
    }

    public void clear(HttpSession session) {
        session.removeAttribute(VERIFIED_USER);
        session.removeAttribute(VERIFIED_AT);
        session.removeAttribute(PENDING_ENROLLMENT);
    }

    public void confirm(String username, HttpServletRequest request) {
        request.changeSessionId();
        HttpSession session = request.getSession(false);
        session.removeAttribute(PENDING_ENROLLMENT);
        session.setAttribute(VERIFIED_USER, username);
        session.setAttribute(VERIFIED_AT, clock.instant());
    }
}
