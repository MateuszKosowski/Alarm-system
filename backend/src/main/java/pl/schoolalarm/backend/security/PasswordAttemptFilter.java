package pl.schoolalarm.backend.security;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.web.filter.OncePerRequestFilter;

public final class PasswordAttemptFilter extends OncePerRequestFilter {
    private final AdminAttemptLimiter limiter;

    public PasswordAttemptFilter(AdminAttemptLimiter limiter) {
        this.limiter = limiter;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain chain) throws ServletException, IOException {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if ("POST".equals(request.getMethod()) && "/login".equals(path)) {
            RateLimitDecision decision = limiter.reservePasswordAttempt(
                    request.getRemoteAddr(), request.getParameter("username"));
            if (!decision.allowed()) {
                response.setHeader("Retry-After", Long.toString(decision.retryAfterSeconds()));
                response.sendRedirect(request.getContextPath() + "/login?error=rate");
                return;
            }
        }
        chain.doFilter(request, response);
    }
}
