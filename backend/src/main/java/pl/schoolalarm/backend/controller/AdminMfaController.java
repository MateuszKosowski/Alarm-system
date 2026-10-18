package pl.schoolalarm.backend.controller;

import java.time.Instant;
import java.util.Arrays;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import pl.schoolalarm.backend.config.AdminMfaProperties;
import pl.schoolalarm.backend.security.AdminAttemptLimiter;
import pl.schoolalarm.backend.security.MfaSession;
import pl.schoolalarm.backend.security.PendingMfaEnrollment;
import pl.schoolalarm.backend.security.RateLimitDecision;
import pl.schoolalarm.backend.service.MfaQrCode;
import pl.schoolalarm.backend.service.MfaService;
import pl.schoolalarm.backend.service.TotpService;

@Controller
public class AdminMfaController {
    private final MfaService mfa;
    private final TotpService totp;
    private final MfaQrCode qr;
    private final AdminAttemptLimiter limiter;
    private final AdminMfaProperties properties;
    private final MfaSession mfaSession;

    public AdminMfaController(MfaService mfa, TotpService totp, MfaQrCode qr, AdminAttemptLimiter limiter,
            AdminMfaProperties properties, MfaSession mfaSession) {
        this.mfa = mfa;
        this.totp = totp;
        this.qr = qr;
        this.limiter = limiter;
        this.properties = properties;
        this.mfaSession = mfaSession;
    }

    @GetMapping("/login")
    public String login() {
        return "security/login";
    }

    @GetMapping("/mfa")
    public String challenge(Authentication authentication, HttpServletRequest request, Model model) {
        if (mfaSession.verified(authentication, request)) {
            return "redirect:/admin";
        }
        return render(authentication.getName(), request.getSession(), model, null);
    }

    @PostMapping("/mfa")
    public String verify(Authentication authentication, HttpServletRequest request, HttpServletResponse response,
            @RequestParam(defaultValue = "") String code, Model model) {
        String username = authentication.getName();
        HttpSession session = request.getSession();
        if (mfaSession.verified(authentication, request)) {
            return "redirect:/admin";
        }
        RateLimitDecision decision = limiter.reserveMfaAttempt(username);
        if (!decision.allowed()) {
            long retryAfterSeconds = decision.retryAfterSeconds();
            response.setHeader("Retry-After", Long.toString(retryAfterSeconds));
            return render(username, session, model,
                    "Za dużo prób. Spróbuj ponownie za " + retryAfterSeconds + " s.");
        }
        Instant now = Instant.now();
        boolean accepted;
        if (mfa.isEnrolled(username)) {
            accepted = mfa.verify(username, code, now);
        } else {
            PendingMfaEnrollment pending = existingPending(username, session, now);
            if (pending == null) {
                return render(username, session, model,
                        "Konfiguracja wygasła. Zeskanuj nowy kod QR i wpisz kod z aplikacji.");
            }
            byte[] secret = pending.secret();
            try {
                accepted = mfa.enroll(username, secret, code, now);
            } finally {
                Arrays.fill(secret, (byte) 0);
            }
        }
        if (!accepted) {
            return render(username, session, model,
                    "Nieprawidłowy lub już wykorzystany kod. Użyj kolejnego kodu z aplikacji Authenticator.");
        }
        mfaSession.confirm(username, request);
        return "redirect:/admin";
    }

    private String render(String username, HttpSession session, Model model, String error) {
        boolean setup = !mfa.isEnrolled(username);
        model.addAttribute("setup", setup);
        model.addAttribute("username", username);
        model.addAttribute("error", error);
        if (setup) {
            Instant now = Instant.now();
            PendingMfaEnrollment pending = existingPending(username, session, now);
            if (pending == null) {
                byte[] secret = totp.newSecret();
                try {
                    pending = new PendingMfaEnrollment(username, secret, now.plus(properties.getEnrollmentTtl()));
                } finally {
                    Arrays.fill(secret, (byte) 0);
                }
                session.setAttribute(MfaSession.PENDING_ENROLLMENT, pending);
            }
            byte[] enrollmentSecret = pending.secret();
            try {
                String secret = totp.base32(enrollmentSecret);
                model.addAttribute("setupSecret", secret);
                model.addAttribute("qrSvg", qr.svg(username, secret));
            } finally {
                Arrays.fill(enrollmentSecret, (byte) 0);
            }
        } else {
            session.removeAttribute(MfaSession.PENDING_ENROLLMENT);
        }
        return "security/mfa";
    }

    private PendingMfaEnrollment existingPending(String username, HttpSession session, Instant now) {
        Object pending = session.getAttribute(MfaSession.PENDING_ENROLLMENT);
        if (pending instanceof PendingMfaEnrollment enrollment && enrollment.username().equals(username)
                && enrollment.expiresAt().isAfter(now)) {
            return enrollment;
        }
        return null;
    }
}
