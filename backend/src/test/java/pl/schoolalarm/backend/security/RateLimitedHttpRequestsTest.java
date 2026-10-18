package pl.schoolalarm.backend.security;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import pl.schoolalarm.backend.config.AdminAttemptProperties;
import pl.schoolalarm.backend.config.AdminMfaProperties;
import pl.schoolalarm.backend.config.DeviceJoinAttemptProperties;
import pl.schoolalarm.backend.controller.AdminMfaController;
import pl.schoolalarm.backend.service.MfaQrCode;
import pl.schoolalarm.backend.service.MfaService;
import pl.schoolalarm.backend.service.TotpService;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

class RateLimitedHttpRequestsTest {

    @Test
    void rejectedJoinReturnsJsonAndWaitsForOneTokenInsteadOfTheWholeWindow() throws Exception {
        MutableClock clock = new MutableClock();
        DeviceJoinAttemptProperties properties = new DeviceJoinAttemptProperties();
        properties.setMaxAttempts(2);
        properties.setWindow(Duration.ofSeconds(10));
        DeviceJoinAttemptFilter filter = new DeviceJoinAttemptFilter(
                request -> "POST".equals(request.getMethod()) && "/api/devices/join".equals(request.getRequestURI()),
                new DeviceJoinAttemptLimiter(clock, properties),
                new DeviceApiErrorWriter(JsonMapper.builder().build()));

        assertJoinPassed(filter);
        assertJoinPassed(filter);

        MockHttpServletResponse blocked = join(filter, new MockFilterChain());
        assertThat(blocked.getStatus()).isEqualTo(429);
        assertThat(blocked.getHeader("Retry-After")).isEqualTo("5");
        assertThat(blocked.getHeader("Cache-Control")).isEqualTo("no-store");
        assertThat(blocked.getContentType()).startsWith("application/json");
        assertThat(blocked.getContentAsString()).contains("RATE_LIMITED", "5 s.");

        clock.advanceSeconds(4);
        MockFilterChain stillBlockedChain = new MockFilterChain();
        MockHttpServletResponse stillBlocked = join(filter, stillBlockedChain);
        assertThat(stillBlocked.getStatus()).isEqualTo(429);
        assertThat(stillBlocked.getHeader("Retry-After")).isEqualTo("1");
        assertThat(stillBlockedChain.getRequest()).isNull();

        clock.advanceSeconds(1);
        assertJoinPassed(filter);
        MockHttpServletResponse exhaustedAgain = join(filter, new MockFilterChain());
        assertThat(exhaustedAgain.getStatus()).isEqualTo(429);
        assertThat(exhaustedAgain.getHeader("Retry-After")).isEqualTo("5");
    }

    @Test
    void passwordRejectionKeepsTheLoginRedirectAndReturnsTheActualWait() throws Exception {
        MutableClock clock = new MutableClock();
        AdminAttemptProperties properties = new AdminAttemptProperties();
        properties.setWindow(Duration.ofSeconds(10));
        properties.setPasswordIpLimit(2);
        properties.setPasswordPairLimit(2);
        properties.setPasswordAccountLimit(2);
        PasswordAttemptFilter filter = new PasswordAttemptFilter(new AdminAttemptLimiter(clock, properties));

        assertPasswordPassed(filter);
        assertPasswordPassed(filter);
        MockFilterChain blockedChain = new MockFilterChain();
        MockHttpServletResponse blocked = password(filter, blockedChain);
        assertThat(blocked.getStatus()).isEqualTo(302);
        assertThat(blocked.getRedirectedUrl()).isEqualTo("/login?error=rate");
        assertThat(blocked.getHeader("Retry-After")).isEqualTo("5");
        assertThat(blockedChain.getRequest()).isNull();

        clock.advanceSeconds(4);
        assertThat(password(filter, new MockFilterChain()).getHeader("Retry-After")).isEqualTo("1");
        clock.advanceSeconds(1);
        assertPasswordPassed(filter);
    }

    @Test
    void mfaShowsTheSameErrorViewWithADecliningWaitAndResumesAfterOneToken() throws Exception {
        MutableClock clock = new MutableClock();
        MfaService mfa = mock(MfaService.class);
        when(mfa.isEnrolled("administrator")).thenReturn(true);
        AdminMfaController controller = new AdminMfaController(
                mfa, mock(TotpService.class), mock(MfaQrCode.class),
                new AdminAttemptLimiter(clock, new AdminAttemptProperties()),
                new AdminMfaProperties(), mock(MfaSession.class));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(controller).build();
        var authentication = UsernamePasswordAuthenticationToken.authenticated(
                "administrator", "unused", List.of());

        for (int attempt = 0; attempt < 5; attempt++) {
            mvc.perform(post("/mfa").principal(authentication).param("code", "000000"))
                    .andExpect(status().isOk())
                    .andExpect(view().name("security/mfa"))
                    .andExpect(header().doesNotExist("Retry-After"));
        }
        mvc.perform(post("/mfa").principal(authentication).param("code", "000000"))
                .andExpect(status().isOk())
                .andExpect(view().name("security/mfa"))
                .andExpect(header().string("Retry-After", "60"))
                .andExpect(model().attribute("error", containsString("60 s.")));
        verify(mfa, times(5)).verify(eq("administrator"), eq("000000"), any());

        clock.advanceSeconds(59);
        mvc.perform(post("/mfa").principal(authentication).param("code", "000000"))
                .andExpect(header().string("Retry-After", "1"))
                .andExpect(model().attribute("error", containsString("1 s.")));
        clock.advanceSeconds(1);
        mvc.perform(post("/mfa").principal(authentication).param("code", "000000"))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Retry-After"));
        verify(mfa, times(6)).verify(eq("administrator"), eq("000000"), any());
    }

    private static void assertJoinPassed(DeviceJoinAttemptFilter filter) throws Exception {
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = join(filter, chain);
        assertThat(chain.getRequest()).isNotNull();
        assertThat(response.getHeader("Retry-After")).isNull();
    }

    private static MockHttpServletResponse join(DeviceJoinAttemptFilter filter, MockFilterChain chain) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/devices/join");
        request.setRemoteAddr("192.0.2.1");
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, chain);
        return response;
    }

    private static void assertPasswordPassed(PasswordAttemptFilter filter) throws Exception {
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = password(filter, chain);
        assertThat(chain.getRequest()).isNotNull();
        assertThat(response.getHeader("Retry-After")).isNull();
    }

    private static MockHttpServletResponse password(PasswordAttemptFilter filter, MockFilterChain chain) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/login");
        request.setRemoteAddr("192.0.2.1");
        request.setParameter("username", "administrator");
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, chain);
        return response;
    }
}
