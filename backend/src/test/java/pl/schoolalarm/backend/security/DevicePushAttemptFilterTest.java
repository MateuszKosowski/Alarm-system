package pl.schoolalarm.backend.security;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import pl.schoolalarm.backend.config.PushApiProperties;
import pl.schoolalarm.backend.controller.DevicePushController;
import pl.schoolalarm.backend.controller.DevicePushExceptionHandler;
import pl.schoolalarm.backend.controller.SchoolAlarmController;
import pl.schoolalarm.backend.model.DeviceRecord;
import pl.schoolalarm.backend.repository.DeviceRepository;
import pl.schoolalarm.backend.service.DevicePushService;
import pl.schoolalarm.backend.service.PushBindingService;
import pl.schoolalarm.backend.service.SchoolAlarmService;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DevicePushAttemptFilterTest {
    private final DevicePushService service = mock(DevicePushService.class);
    private final PushBindingService bindings = mock(PushBindingService.class);
    private final SchoolAlarmService alarms = mock(SchoolAlarmService.class);
    private final DeviceApiTokenService tokens = new DeviceApiTokenService();
    private final DeviceRepository devices = mock(DeviceRepository.class);

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void malformedJsonConsumesQuotaBeforeMvcReadsTheBody() throws Exception {
        PushApiProperties properties = new PushApiProperties();
        properties.setTestDeviceLimit(1);
        MockMvc mvc = mvc(properties);
        String bearer = installation();

        mvc.perform(authenticated(post("/api/devices/me/push-tests"), bearer).content("{invalid"))
                .andExpect(status().isBadRequest());
        mvc.perform(authenticated(post("/api/devices/me/push-tests"), bearer).content("{invalid"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "60"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("PUSH_RATE_LIMITED"));
        verifyNoInteractions(service);
    }

    @Test
    void invalidOversizeTokenAlsoConsumesRegistrationQuota() throws Exception {
        PushApiProperties properties = new PushApiProperties();
        properties.setEndpointDeviceLimit(1);
        MockMvc mvc = mvc(properties);
        String bearer = installation();
        String body = "{\"token\":\"" + "a".repeat(513) + "\"}";

        mvc.perform(authenticated(put("/api/devices/me/push-endpoint"), bearer).content(body))
                .andExpect(status().isBadRequest());
        mvc.perform(authenticated(put("/api/devices/me/push-endpoint"), bearer).content(body))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("PUSH_RATE_LIMITED"));
        verifyNoInteractions(service);
    }

    @Test
    void forgedForwardingHeadersDoNotGiveAnotherInstallationAFreshIpQuota() throws Exception {
        PushApiProperties properties = new PushApiProperties();
        properties.setTestDeviceLimit(10);
        properties.setTestIpLimit(1);
        MockMvc mvc = mvc(properties);
        String first = installation();
        String second = installation();

        mvc.perform(authenticated(post("/api/devices/me/push-tests"), first)
                        .header("X-Forwarded-For", "198.51.100.1")
                        .header("Forwarded", "for=198.51.100.1").content("{invalid"))
                .andExpect(status().isBadRequest());
        mvc.perform(authenticated(post("/api/devices/me/push-tests"), second)
                        .header("X-Forwarded-For", "198.51.100.2")
                        .header("Forwarded", "for=198.51.100.2").content("{invalid"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("PUSH_RATE_LIMITED"));
        verifyNoInteractions(service);
    }

    @Test
    void onlyAuthenticatedDevicePrincipalsCanConsumeADeviceQuota() throws Exception {
        DevicePushAttemptLimiter limiter = mock(DevicePushAttemptLimiter.class);
        DevicePushAttemptFilter filter = new DevicePushAttemptFilter(limiter, errors());
        for (Object principal : List.of("administrator", "anonymousUser")) {
            SecurityContextHolder.getContext().setAuthentication(
                    UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of()));
            MockFilterChain chain = new MockFilterChain();
            filter.doFilter(new MockHttpServletRequest("POST", "/api/devices/me/push-tests"),
                    new MockHttpServletResponse(), chain);
            assertThat(chain.getRequest()).isNotNull();
        }
        verifyNoInteractions(limiter);
    }

    @Test
    void malformedSchoolCommandsShareQuotaButReceiptsHaveAnIndependentPool() throws Exception {
        PushApiProperties properties = new PushApiProperties();
        properties.setSchoolCommandDeviceLimit(1);
        properties.setSchoolReceiptDeviceLimit(1);
        MockMvc mvc = mvc(properties);
        String bearer = installation();

        mvc.perform(authenticated(post("/api/alarms/test"), bearer).content("{invalid"))
                .andExpect(status().isBadRequest());
        mvc.perform(authenticated(post("/api/alarms/" + UUID.randomUUID() + "/cancel"), bearer).content("{invalid"))
                .andExpect(status().isTooManyRequests()).andExpect(header().string("Retry-After", "60"));
        mvc.perform(authenticated(post("/api/devices/me/notification-receipts"), bearer).content("{invalid"))
                .andExpect(status().isBadRequest());
        mvc.perform(authenticated(post("/api/devices/me/notification-receipts"), bearer).content("{invalid"))
                .andExpect(status().isTooManyRequests());
        verifyNoInteractions(alarms);
    }

    @Test
    void schoolStatusIsLimitedBeforeExecutingTheQueryAndCannotDrainCommandOrReceiptPools() throws Exception {
        PushApiProperties properties = new PushApiProperties();
        properties.setSchoolStatusDeviceLimit(1);
        MockMvc mvc = mvc(properties);
        String bearer = installation();

        mvc.perform(authenticated(get("/api/alarms/status"), bearer)).andExpect(status().isOk());
        mvc.perform(authenticated(get("/api/alarms/status"), bearer)).andExpect(status().isTooManyRequests());
        mvc.perform(authenticated(post("/api/alarms/test"), bearer).content("{invalid"))
                .andExpect(status().isBadRequest());
        mvc.perform(authenticated(post("/api/devices/me/notification-receipts"), bearer).content("{invalid"))
                .andExpect(status().isBadRequest());
        verify(alarms, times(1)).status(any());
    }

    private MockMvc mvc(PushApiProperties properties) {
        DeviceApiTokenFilter authentication = new DeviceApiTokenFilter(
                PathPatternRequestMatcher.withDefaults().matcher(POST, "/api/devices/join"),
                tokens, devices, errors());
        DevicePushAttemptFilter limiting = new DevicePushAttemptFilter(
                new DevicePushAttemptLimiter(new MutableClock(), properties), errors());
        return MockMvcBuilders.standaloneSetup(new DevicePushController(service, bindings), new SchoolAlarmController(alarms))
                .setControllerAdvice(new DevicePushExceptionHandler())
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .addFilters(authentication, limiting).build();
    }

    private String installation() {
        String token = tokens.generate();
        DeviceRecord device = new DeviceRecord(UUID.randomUUID(), UUID.randomUUID(), "Test school",
                (short) 1, "ANDROID", (short) 1, "STUDENT", Instant.parse("2026-10-19T12:00:00Z"), null);
        when(devices.findByTokenHash(tokens.hash(token))).thenReturn(Optional.of(device));
        return token;
    }

    private MockHttpServletRequestBuilder authenticated(MockHttpServletRequestBuilder request, String bearer) {
        return request.header("Authorization", "Bearer " + bearer).contentType(MediaType.APPLICATION_JSON)
                .with(value -> { value.setRemoteAddr("192.0.2.1"); return value; });
    }

    private DeviceApiErrorWriter errors() {
        return new DeviceApiErrorWriter(JsonMapper.builder().build());
    }
}
