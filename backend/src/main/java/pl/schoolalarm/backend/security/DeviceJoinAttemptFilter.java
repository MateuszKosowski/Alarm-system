package pl.schoolalarm.backend.security;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.security.web.util.matcher.RequestMatcher;

public final class DeviceJoinAttemptFilter extends OncePerRequestFilter {
    private final RequestMatcher joinRequests;
    private final DeviceJoinAttemptLimiter limiter;
    private final DeviceApiErrorWriter errors;

    public DeviceJoinAttemptFilter(RequestMatcher joinRequests, DeviceJoinAttemptLimiter limiter,
            DeviceApiErrorWriter errors) {
        this.joinRequests = joinRequests;
        this.limiter = limiter;
        this.errors = errors;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !joinRequests.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain chain) throws ServletException, IOException {
        RateLimitDecision decision = limiter.reserve(request.getRemoteAddr());
        if (!decision.allowed()) {
            long retryAfterSeconds = decision.retryAfterSeconds();
            response.setHeader("Retry-After", Long.toString(retryAfterSeconds));
            errors.write(response, HttpStatus.TOO_MANY_REQUESTS.value(),
                    "RATE_LIMITED", "Zbyt wiele prób dołączenia. Spróbuj ponownie za " + retryAfterSeconds + " s.");
            return;
        }
        chain.doFilter(request, response);
    }
}
