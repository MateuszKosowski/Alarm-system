package pl.schoolalarm.backend.config;

import java.nio.charset.StandardCharsets;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.web.savedrequest.NullRequestCache;

import pl.schoolalarm.backend.security.AdminAttemptLimiter;
import pl.schoolalarm.backend.security.MfaSession;
import pl.schoolalarm.backend.security.PasswordAttemptFilter;

@Configuration
public class SecurityConfiguration {
    @Bean
    PasswordEncoder adminPasswordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    @Bean
    UserDetailsService systemAdministrator(
            @Value("${spring.security.user.name:developer}") String username,
            @Value("${spring.security.user.password:}") String password,
            PasswordEncoder passwordEncoder) {
        if (username.isBlank() || username.length() > 255) {
            throw new IllegalStateException("APP_USER must be configured and contain at most 255 characters");
        }
        if (password.isBlank() || password.length() < 12
                || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalStateException("APP_PASSWORD must contain at least 12 characters and at most 72 UTF-8 bytes");
        }
        return new InMemoryUserDetailsManager(User.withUsername(username)
                .password(passwordEncoder.encode(password)).roles("SYSTEM_ADMIN").build());
    }

    @Bean
    @Order(2)
    SecurityFilterChain administratorSecurity(HttpSecurity http, AdminAttemptLimiter limiter, MfaSession mfaSession,
            @Value("${server.servlet.session.cookie.name:ALARM_ADMIN_SESSION}") String sessionCookieName)
            throws Exception {
        http
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers("/login", "/error", "/admin/static/**", "/favicon.ico",
                                "/actuator/health", "/actuator/health/**").permitAll()
                        .requestMatchers("/mfa").hasRole("SYSTEM_ADMIN")
                        .requestMatchers("/", "/admin", "/admin/**").access((authentication, context) -> {
                            Authentication current = authentication.get();
                            boolean administrator = current != null && current.isAuthenticated()
                                    && current.getAuthorities().stream()
                                            .anyMatch(authority -> "ROLE_SYSTEM_ADMIN".equals(authority.getAuthority()));
                            return new AuthorizationDecision(administrator
                                    && mfaSession.verified(current, context.getRequest()));
                        })
                        .anyRequest().denyAll())
                .formLogin(login -> login.loginPage("/login")
                        .successHandler((request, response, authentication) -> {
                            mfaSession.clear(request.getSession());
                            response.sendRedirect(request.getContextPath() + "/mfa");
                        })
                        .failureUrl("/login?error")
                        .permitAll())
                .httpBasic(AbstractHttpConfigurer::disable)
                .rememberMe(AbstractHttpConfigurer::disable)
                .requestCache(cache -> cache.requestCache(new NullRequestCache()))
                .logout(logout -> logout.logoutUrl("/logout").logoutSuccessUrl("/login?logout")
                        .invalidateHttpSession(true).clearAuthentication(true).deleteCookies(sessionCookieName))
                .exceptionHandling(exceptions -> exceptions.accessDeniedHandler((request, response, exception) -> {
                    Authentication authentication = org.springframework.security.core.context.SecurityContextHolder
                            .getContext().getAuthentication();
                    boolean administrator = authentication != null && authentication.isAuthenticated()
                            && authentication.getAuthorities().stream()
                                    .anyMatch(authority -> "ROLE_SYSTEM_ADMIN".equals(authority.getAuthority()));
                    if (!(exception instanceof CsrfException) && administrator
                            && !mfaSession.verified(authentication, request)) {
                        response.sendRedirect(request.getContextPath() + "/mfa");
                    } else {
                        response.sendError(403);
                    }
                }))
                .headers(headers -> headers
                        .contentSecurityPolicy(csp -> csp.policyDirectives(
                                "default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' data:; "
                                        + "font-src 'self'; connect-src 'self'; frame-ancestors 'none'; "
                                        + "form-action 'self'; base-uri 'none'; object-src 'none'"))
                        .referrerPolicy(policy -> policy.policy(ReferrerPolicy.NO_REFERRER)))
                .addFilterBefore(new PasswordAttemptFilter(limiter), UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }
}
