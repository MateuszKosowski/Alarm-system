package pl.schoolalarm.backend.security;

import java.io.IOException;
import java.util.List;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import pl.schoolalarm.backend.model.DeviceRecord;
import pl.schoolalarm.backend.security.DevicePushAttemptLimiter.Operation;

/** Runs after bearer authentication and before MVC reads or validates the request body. */
public final class DevicePushAttemptFilter extends OncePerRequestFilter {
    private static final List<Route> ROUTES = List.of(
            route(HttpMethod.PUT, "/api/devices/me/push-endpoint", Operation.ENDPOINT),
            route(HttpMethod.POST, "/api/devices/me/push-endpoint/confirm", Operation.ENDPOINT),
            route(HttpMethod.DELETE, "/api/devices/me/push-endpoint", Operation.ENDPOINT),
            route(HttpMethod.POST, "/api/devices/me/push-tests", Operation.TEST),
            route(HttpMethod.GET, "/api/devices/me/push-tests/{eventId}", Operation.STATUS),
            route(HttpMethod.GET, "/api/alarms/status", Operation.ALARM_STATUS),
            route(HttpMethod.GET, "/api/alarms/commands/{requestId}", Operation.ALARM_STATUS),
            route(HttpMethod.POST, "/api/devices/me/notification-receipts", Operation.ALARM_RECEIPT),
            route(HttpMethod.POST, "/api/alarms/test", Operation.ALARM_COMMAND),
            route(HttpMethod.POST, "/api/alarms/{id}/cancel", Operation.ALARM_COMMAND));

    private final DevicePushAttemptLimiter limiter;
    private final DeviceApiErrorWriter errors;

    public DevicePushAttemptFilter(DevicePushAttemptLimiter limiter, DeviceApiErrorWriter errors) {
        this.limiter = limiter;
        this.errors = errors;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return operation(request) == null;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof DeviceRecord device)) {
            chain.doFilter(request, response);
            return;
        }
        RateLimitDecision decision = limiter.reserve(operation(request), device.id(), request.getRemoteAddr());
        if (!decision.allowed()) {
            response.setHeader("Retry-After", Long.toString(decision.retryAfterSeconds()));
            errors.write(response, HttpStatus.TOO_MANY_REQUESTS.value(), "PUSH_RATE_LIMITED",
                    "Zbyt wiele żądań. Spróbuj ponownie później.");
            return;
        }
        chain.doFilter(request, response);
    }

    private Operation operation(HttpServletRequest request) {
        return ROUTES.stream().filter(route -> route.matcher().matches(request))
                .map(Route::operation).findFirst().orElse(null);
    }

    private static Route route(HttpMethod method, String path, Operation operation) {
        return new Route(PathPatternRequestMatcher.withDefaults().matcher(method, path), operation);
    }

    private record Route(RequestMatcher matcher, Operation operation) { }
}
