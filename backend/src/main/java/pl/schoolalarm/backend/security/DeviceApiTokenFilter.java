package pl.schoolalarm.backend.security;

import java.io.IOException;
import java.util.Collections;
import java.util.List;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import pl.schoolalarm.backend.model.DeviceRecord;
import pl.schoolalarm.backend.repository.DeviceRepository;

public final class DeviceApiTokenFilter extends OncePerRequestFilter {
    private final RequestMatcher joinRequests;
    private final DeviceApiTokenService tokens;
    private final DeviceRepository devices;
    private final DeviceApiErrorWriter errors;

    public DeviceApiTokenFilter(RequestMatcher joinRequests, DeviceApiTokenService tokens,
            DeviceRepository devices, DeviceApiErrorWriter errors) {
        this.joinRequests = joinRequests;
        this.tokens = tokens;
        this.devices = devices;
        this.errors = errors;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return joinRequests.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain chain) throws ServletException, IOException {
        List<String> headers = Collections.list(request.getHeaders(HttpHeaders.AUTHORIZATION));
        if (headers.isEmpty()) {
            chain.doFilter(request, response);
            return;
        }
        String header = headers.getFirst();
        if (headers.size() != 1 || !header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            errors.unauthorized(response);
            return;
        }
        String token = header.substring(7);
        if (!tokens.isValid(token)) {
            errors.unauthorized(response);
            return;
        }
        DeviceRecord device = devices.findByTokenHash(tokens.hash(token)).orElse(null);
        if (device == null || !("STUDENT".equals(device.roleCode()) || "TEACHER".equals(device.roleCode()))) {
            errors.unauthorized(response);
            return;
        }
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(device, null,
                List.of(new SimpleGrantedAuthority("ROLE_" + device.roleCode()))));
        SecurityContextHolder.setContext(context);
        chain.doFilter(request, response);
    }
}
