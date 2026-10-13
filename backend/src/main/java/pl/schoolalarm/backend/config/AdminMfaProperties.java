package pl.schoolalarm.backend.config;

import java.time.Duration;

import jakarta.annotation.PostConstruct;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "alarm.admin.mfa")
public class AdminMfaProperties {
    private String issuer = "AlarmSystem";
    private Duration enrollmentTtl = Duration.ofMinutes(10);
    private Duration verificationTtl = Duration.ofHours(12);

    public String getIssuer() {
        return issuer;
    }

    public void setIssuer(String issuer) {
        this.issuer = issuer;
    }

    public Duration getEnrollmentTtl() {
        return enrollmentTtl;
    }

    public void setEnrollmentTtl(Duration enrollmentTtl) {
        this.enrollmentTtl = enrollmentTtl;
    }

    public Duration getVerificationTtl() {
        return verificationTtl;
    }

    public void setVerificationTtl(Duration verificationTtl) {
        this.verificationTtl = verificationTtl;
    }

    @PostConstruct
    void validate() {
        if (issuer == null || issuer.isBlank() || issuer.length() > 100
                || issuer.contains(":") || issuer.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalStateException("ADMIN_MFA_ISSUER must contain 1 to 100 characters without colons or control characters");
        }
        validateDuration(enrollmentTtl, Duration.ofHours(1), "ADMIN_MFA_ENROLLMENT_TTL", "1h");
        validateDuration(verificationTtl, Duration.ofDays(7), "ADMIN_MFA_VERIFICATION_TTL", "7d");
    }

    private void validateDuration(Duration duration, Duration maximum, String name, String maximumText) {
        if (duration == null || duration.compareTo(Duration.ofSeconds(1)) < 0
                || duration.compareTo(maximum) > 0) {
            throw new IllegalStateException(name + " must be between 1s and " + maximumText);
        }
    }
}
