package pl.schoolalarm.backend.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.context.NullSecurityContextRepository;
import org.springframework.security.web.savedrequest.NullRequestCache;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

import pl.schoolalarm.backend.model.DeviceRecord;
import pl.schoolalarm.backend.repository.DeviceRepository;
import pl.schoolalarm.backend.security.DeviceApiErrorWriter;
import pl.schoolalarm.backend.security.DeviceApiTokenFilter;
import pl.schoolalarm.backend.security.DeviceApiTokenService;
import pl.schoolalarm.backend.security.DeviceJoinAttemptFilter;
import pl.schoolalarm.backend.security.DeviceJoinAttemptLimiter;
import pl.schoolalarm.backend.security.DevicePushAttemptFilter;
import pl.schoolalarm.backend.security.DevicePushAttemptLimiter;
import tools.jackson.databind.json.JsonMapper;

@Configuration
public class DeviceApiSecurityConfiguration {
    @Bean
    @Order(1)
    SecurityFilterChain deviceApiSecurity(HttpSecurity http, DeviceRepository devices,
            DeviceApiTokenService tokens, DeviceJoinAttemptLimiter limiter,
            DevicePushAttemptLimiter pushLimiter, JsonMapper json) throws Exception {
        DeviceApiErrorWriter errors = new DeviceApiErrorWriter(json);
        RequestMatcher joinRequests = new OrRequestMatcher(
                PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/devices/join"),
                PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/join-invitations/preview"));
        http.securityMatcher("/api/**")
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers(joinRequests).permitAll()
                        .requestMatchers(
                                PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/api/devices/me"),
                                PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.DELETE, "/api/devices/me"),
                                PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/api/alarms/status"),
                                PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET,
                                        "/api/alarms/commands/{requestId}"),
                                PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/alarms/test"),
                                PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/alarms/{id}/cancel"),
                                PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST,
                                        "/api/devices/me/notification-receipts"),
                                PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.PUT,
                                        "/api/devices/me/push-endpoint"),
                                PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST,
                                        "/api/devices/me/push-endpoint/confirm"),
                                PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.DELETE,
                                        "/api/devices/me/push-endpoint"),
                                PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST,
                                        "/api/devices/me/push-tests"),
                                PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET,
                                        "/api/devices/me/push-tests/{eventId}"))
                        .access((authentication, context) -> {
                            Authentication current = authentication.get();
                            return new AuthorizationDecision(current != null && current.isAuthenticated()
                                    && current.getPrincipal() instanceof DeviceRecord);
                        })
                        .anyRequest().denyAll())
                .sessionManagement(sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .securityContext(context -> context.securityContextRepository(new NullSecurityContextRepository()))
                .requestCache(cache -> cache.requestCache(new NullRequestCache()))
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .rememberMe(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint((request, response, exception) -> errors.unauthorized(response))
                        .accessDeniedHandler((request, response, exception) -> errors.write(response, 403,
                                "FORBIDDEN", "Brak uprawnień do tego zasobu.")))
                .addFilterBefore(new DeviceJoinAttemptFilter(joinRequests, limiter, errors),
                        UsernamePasswordAuthenticationFilter.class)
                .addFilterAfter(new DeviceApiTokenFilter(joinRequests, tokens, devices, errors),
                        DeviceJoinAttemptFilter.class)
                .addFilterAfter(new DevicePushAttemptFilter(pushLimiter, errors), DeviceApiTokenFilter.class);
        return http.build();
    }
}
