package com.aiman.ingat_lah.auth;

import com.aiman.ingat_lah.common.exception.ForbiddenException;
import com.aiman.ingat_lah.common.exception.ResourceNotFoundException;
import com.aiman.ingat_lah.common.exception.TooManyRequestsException;
import com.aiman.ingat_lah.common.exception.UnauthorizedException;
import com.aiman.ingat_lah.security.AuthCookieManager;
import com.aiman.ingat_lah.security.WebMvcSecurityTestConfig;
import com.aiman.ingat_lah.user.UserResponse;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AuthController.class)
@Import({WebMvcSecurityTestConfig.class, AuthCookieManager.class})
class AuthControllerTest {

    private static final String LOGIN_BODY = """
            {"email": "aiman@example.com", "password": "supersecret1"}
            """;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private AddressRateLimiter addressRateLimiter;

    @Test
    void login_setsTwoHttpOnlyCookies_andNeverPutsATokenInTheBody() throws Exception {
        when(authService.login(any(LoginRequest.class), any())).thenReturn(loginResult());

        MvcResult result = mockMvc.perform(post("/api/auth/login").with(validCsrf())
                        .contentType(MediaType.APPLICATION_JSON).content(LOGIN_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.email").value("aiman@example.com"))
                .andExpect(jsonPath("$.data.expiresIn").value(900))
                .andExpect(content().string(not(containsString("access-jwt"))))
                .andExpect(content().string(not(containsString("refresh-raw"))))
                .andReturn();

        String access = cookie(result, "access_token=access-jwt");
        assertThat(access).contains("Path=/api;", "Max-Age=900", "HttpOnly", "Secure", "SameSite=Strict");
        String refresh = cookie(result, "refresh_token=refresh-raw");
        assertThat(refresh).contains("Path=/api/auth;", "Max-Age=604800", "HttpOnly", "Secure", "SameSite=Strict");
        // a new CSRF token on login, readable by JavaScript
        assertThat(result.getResponse().getCookie("XSRF-TOKEN")).isNotNull()
                .satisfies(csrf -> assertThat(csrf.isHttpOnly()).isFalse());
    }

    @Test
    void login_passesThePreviousRefreshCookieToTheService() throws Exception {
        when(authService.login(any(LoginRequest.class), any())).thenReturn(loginResult());

        mockMvc.perform(post("/api/auth/login").with(validCsrf()).cookie(new Cookie("refresh_token", "old-refresh"))
                        .contentType(MediaType.APPLICATION_JSON).content(LOGIN_BODY))
                .andExpect(status().isOk());

        verify(authService).login(any(LoginRequest.class), eq("old-refresh"));
    }

    @Test
    void login_withoutACsrfToken_returns403() throws Exception {
        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(LOGIN_BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.msg").value("Invalid or missing CSRF token"));
        verifyNoInteractions(authService);
    }

    @Test
    void login_withWrongCredentials_returns401_withoutCookies() throws Exception {
        when(authService.login(any(LoginRequest.class), any())).thenThrow(new BadCredentialsException("bad"));

        MvcResult result = mockMvc.perform(post("/api/auth/login").with(validCsrf())
                        .contentType(MediaType.APPLICATION_JSON).content(LOGIN_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.msg").value("Invalid email or password"))
                .andReturn();

        assertThat(result.getResponse().getHeaders(HttpHeaders.SET_COOKIE)).noneMatch(c -> c.startsWith("access_token"));
    }

    @Test
    void login_overTheLimit_returns429_withRetryAfterInWholeSeconds_andNoCookies() throws Exception {
        when(authService.login(any(LoginRequest.class), any()))
                .thenThrow(new TooManyRequestsException("Too many attempts, try again later", Duration.ofMillis(899_200)));

        MvcResult result = mockMvc.perform(post("/api/auth/login").with(validCsrf())
                        .contentType(MediaType.APPLICATION_JSON).content(LOGIN_BODY))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "900"))
                .andExpect(jsonPath("$.result").value(false))
                .andExpect(jsonPath("$.msg").value("Too many attempts, try again later"))
                .andReturn();

        assertThat(result.getResponse().getHeaders(HttpHeaders.SET_COOKIE)).noneMatch(c -> c.startsWith("access_token"));
    }

    @Test
    void login_checksTheAddressBeforeTheEmail_andCountsTheCallersAddress() throws Exception {
        when(authService.login(any(LoginRequest.class), any())).thenReturn(loginResult());

        mockMvc.perform(post("/api/auth/login").with(validCsrf())
                        .with(request -> {
                            request.setRemoteAddr("203.0.113.7");
                            return request;
                        })
                        .contentType(MediaType.APPLICATION_JSON).content(LOGIN_BODY))
                .andExpect(status().isOk());

        InOrder order = inOrder(addressRateLimiter, authService);
        order.verify(addressRateLimiter).consume(AddressRateLimiter.Endpoint.LOGIN, "203.0.113.7");
        order.verify(authService).login(any(LoginRequest.class), any());
    }

    @Test
    void login_succeeding_refundsOneAttemptToTheAddress() throws Exception {
        when(authService.login(any(LoginRequest.class), any())).thenReturn(loginResult());

        mockMvc.perform(post("/api/auth/login").with(validCsrf())
                        .with(request -> {
                            request.setRemoteAddr("203.0.113.7");
                            return request;
                        })
                        .contentType(MediaType.APPLICATION_JSON).content(LOGIN_BODY))
                .andExpect(status().isOk());

        verify(addressRateLimiter).refund(AddressRateLimiter.Endpoint.LOGIN, "203.0.113.7");
    }

    @Test
    void login_failing_refundsNothing() throws Exception {
        when(authService.login(any(LoginRequest.class), any())).thenThrow(new BadCredentialsException("bad"));

        mockMvc.perform(post("/api/auth/login").with(validCsrf())
                        .contentType(MediaType.APPLICATION_JSON).content(LOGIN_BODY))
                .andExpect(status().isUnauthorized());

        verify(addressRateLimiter, never()).refund(any(), any());
    }

    @Test
    void login_blockedByTheEmailLimit_refundsNothing() throws Exception {
        when(authService.login(any(LoginRequest.class), any()))
                .thenThrow(new TooManyRequestsException("Too many attempts, try again later", Duration.ofSeconds(30)));

        mockMvc.perform(post("/api/auth/login").with(validCsrf())
                        .contentType(MediaType.APPLICATION_JSON).content(LOGIN_BODY))
                .andExpect(status().isTooManyRequests());

        verify(addressRateLimiter, never()).refund(any(), any());
    }

    @Test
    void register_succeeding_refundsNothing() throws Exception {
        mockMvc.perform(post("/api/auth/register").with(validCsrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"aiman@example.com\", \"password\": \"supersecret1\", \"fullName\": \"Aiman\"}"))
                .andExpect(status().isAccepted());

        verify(addressRateLimiter).consume(eq(AddressRateLimiter.Endpoint.REGISTER), any());
        verify(addressRateLimiter, never()).refund(any(), any());
    }

    @Test
    void login_fromAnAddressOverTheLimit_returns429_andNeverReachesTheService() throws Exception {
        doThrow(new TooManyRequestsException("Too many attempts, try again later", Duration.ofSeconds(30)))
                .when(addressRateLimiter).consume(eq(AddressRateLimiter.Endpoint.LOGIN), any());

        mockMvc.perform(post("/api/auth/login").with(validCsrf())
                        .contentType(MediaType.APPLICATION_JSON).content(LOGIN_BODY))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "30"))
                .andExpect(jsonPath("$.msg").value("Too many attempts, try again later"));
        verifyNoInteractions(authService);
    }

    @Test
    void register_fromAnAddressOverTheLimit_returns429_andNeverReachesTheService() throws Exception {
        doThrow(new TooManyRequestsException("Too many attempts, try again later", Duration.ofSeconds(30)))
                .when(addressRateLimiter).consume(eq(AddressRateLimiter.Endpoint.REGISTER), any());

        mockMvc.perform(post("/api/auth/register").with(validCsrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"aiman@example.com\", \"password\": \"supersecret1\", \"fullName\": \"Aiman\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "30"));
        verifyNoInteractions(authService);
    }

    @Test
    void login_withInvalidInput_returns400_withFieldErrors() throws Exception {
        mockMvc.perform(post("/api/auth/login").with(validCsrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"email\": \"nope\", \"password\": \"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.email").exists())
                .andExpect(jsonPath("$.data.password").exists());
        verifyNoInteractions(authService);
    }

    @Test
    void login_withAnEmailOver255Characters_returns400_beforeTheLimiterCouldKeepIt() throws Exception {
        // a valid address by @Email (local part 64, domain under 255), but over 255 characters in all
        String longEmail = "a".repeat(64) + "@" + ("b".repeat(60) + ".").repeat(4) + "com";
        mockMvc.perform(post("/api/auth/login").with(validCsrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"" + longEmail + "\", \"password\": \"supersecret1\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.email").exists());
        verifyNoInteractions(authService);
    }

    @Test
    void register_returns202_andNothingAboutTheAccount() throws Exception {
        mockMvc.perform(post("/api/auth/register").with(validCsrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "aiman@example.com", "password": "supersecret1", "fullName": "Aiman"}
                                """))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data").doesNotExist())
                .andExpect(content().string(not(containsString("aiman@example.com"))))
                .andExpect(content().string(not(containsString("supersecret1"))));
    }

    @Test
    void login_withAnUnverifiedEmail_returns403() throws Exception {
        when(authService.login(any(LoginRequest.class), any()))
                .thenThrow(new ForbiddenException("Verify your email first. We sent you a link"));

        mockMvc.perform(post("/api/auth/login").with(validCsrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "aiman@example.com", "password": "supersecret1"}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.msg").value("Verify your email first. We sent you a link"));
        verify(addressRateLimiter, never()).refund(any(), any());
    }

    @Test
    void verify_withAGoodToken_returns200_andPublic() throws Exception {
        mockMvc.perform(post("/api/auth/verify").with(validCsrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\": \"abc\", \"password\": \"supersecret1\"}"))
                .andExpect(status().isOk());
        verify(addressRateLimiter).consume(eq(AddressRateLimiter.Endpoint.VERIFY), any());
        verify(authService).verifyEmail("abc", "supersecret1");
    }

    @Test
    void verify_withABadLink_returns404() throws Exception {
        doThrow(new ResourceNotFoundException("This link is not valid")).when(authService).verifyEmail("bad", "supersecret1");

        mockMvc.perform(post("/api/auth/verify").with(validCsrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\": \"bad\", \"password\": \"supersecret1\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void verify_withoutATokenOrAPassword_returns400() throws Exception {
        mockMvc.perform(post("/api/auth/verify").with(validCsrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\": \"abc\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/auth/verify").with(validCsrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\": \"supersecret1\"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(authService);
    }

    @Test
    void resend_alwaysAnswers200_andUsesItsOwnAddressLimit() throws Exception {
        mockMvc.perform(post("/api/auth/verify/resend").with(validCsrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"nobody@example.com\"}"))
                .andExpect(status().isOk());

        verify(addressRateLimiter).consume(eq(AddressRateLimiter.Endpoint.RESEND), any());
        verify(authService).resendVerification("nobody@example.com");
    }

    @Test
    void refresh_setsNewCookies_withoutRotatingTheCsrfToken() throws Exception {
        when(authService.refresh("old-refresh")).thenReturn(loginResult());

        MvcResult result = mockMvc.perform(post("/api/auth/refresh").with(validCsrf())
                        .cookie(new Cookie("refresh_token", "old-refresh")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.expiresIn").value(900))
                .andReturn();

        assertThat(cookie(result, "access_token=access-jwt")).contains("HttpOnly");
        assertThat(cookie(result, "refresh_token=refresh-raw")).contains("HttpOnly");
        assertThat(result.getResponse().getCookie("XSRF-TOKEN")).isNull();
    }

    @Test
    void refresh_thatFails_returns401_andClearsBothCookies() throws Exception {
        when(authService.refresh(any())).thenThrow(new UnauthorizedException("Invalid refresh token"));

        MvcResult result = mockMvc.perform(post("/api/auth/refresh").with(validCsrf())
                        .cookie(new Cookie("refresh_token", "stale")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.msg").value("Invalid refresh token"))
                .andReturn();

        assertThat(cookie(result, "access_token=;")).contains("Max-Age=0");
        assertThat(cookie(result, "refresh_token=;")).contains("Max-Age=0");
    }

    @Test
    void refresh_withoutACsrfToken_returns403() throws Exception {
        mockMvc.perform(post("/api/auth/refresh").cookie(new Cookie("refresh_token", "old-refresh")))
                .andExpect(status().isForbidden());
        verifyNoInteractions(authService);
    }

    @Test
    void logout_revokesTheSession_clearsTheCookies_andIssuesANewCsrfToken() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/logout").with(validCsrf())
                        .cookie(new Cookie("refresh_token", "refresh-raw")))
                .andExpect(status().isOk())
                .andReturn();

        verify(authService).logout("refresh-raw");
        assertThat(cookie(result, "access_token=;")).contains("Max-Age=0");
        assertThat(cookie(result, "refresh_token=;")).contains("Max-Age=0");
        assertThat(result.getResponse().getCookie("XSRF-TOKEN")).isNotNull();
    }

    @Test
    void logout_worksWithoutAnyCookie_soAnExpiredSessionCanStillLogOut() throws Exception {
        mockMvc.perform(post("/api/auth/logout").with(validCsrf()))
                .andExpect(status().isOk());
        verify(authService).logout(null);
    }

    @Test
    void csrf_endpointHandsOutTheTokenCookie() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/auth/csrf")).andExpect(status().isOk()).andReturn();

        // The MockMvc response does not render SameSite for this cookie (a mock limitation: Tomcat does, checked by hand).
        assertThat(result.getResponse().getCookie("XSRF-TOKEN")).isNotNull().satisfies(csrf -> {
            assertThat(csrf.getPath()).isEqualTo("/");
            assertThat(csrf.getSecure()).isTrue();
            assertThat(csrf.isHttpOnly()).isFalse();
        });
    }

    /**
     * A valid double-submit pair, as a browser sends it: the XSRF-TOKEN cookie and the X-XSRF-TOKEN header carry the same
     * value. Deliberately not spring-security-test's csrf(): that swaps the CSRF repository on the shared filter chain
     * and the swap leaks into later tests, which then no longer see the real cookie being written.
     */
    private static RequestPostProcessor validCsrf() {
        return request -> {
            List<Cookie> cookies = new ArrayList<>();
            if (request.getCookies() != null) {
                cookies.addAll(List.of(request.getCookies()));
            }
            cookies.add(new Cookie("XSRF-TOKEN", "test-csrf-token"));
            request.setCookies(cookies.toArray(new Cookie[0]));
            request.addHeader("X-XSRF-TOKEN", "test-csrf-token");
            return request;
        };
    }

    private static String cookie(MvcResult result, String startsWith) {
        List<String> cookies = result.getResponse().getHeaders(HttpHeaders.SET_COOKIE);
        return cookies.stream().filter(c -> c.startsWith(startsWith)).findFirst()
                .orElseThrow(() -> new AssertionError("No Set-Cookie starting with '" + startsWith + "' in " + cookies));
    }

    private static LoginResult loginResult() {
        return new LoginResult("access-jwt", Duration.ofMinutes(15), "refresh-raw", Duration.ofDays(7), userResponse());
    }

    private static UserResponse userResponse() {
        return new UserResponse(UUID.randomUUID(), "aiman@example.com", "Aiman", Instant.now());
    }
}
