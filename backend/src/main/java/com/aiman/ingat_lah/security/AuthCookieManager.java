package com.aiman.ingat_lah.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Writes and clears the JWT cookie. HttpOnly, so JavaScript (and XSS) cannot read it.
 * SameSite=Strict, so other sites cannot make the browser send it. Path=/api, so it is only sent to the API.
 * <p>
 * Login and logout also issue a fresh CSRF token, so a token obtained before login is useless after it.
 */
@Component
@RequiredArgsConstructor
public class AuthCookieManager {

    public static final String ACCESS_TOKEN_COOKIE = "access_token";

    private static final String COOKIE_PATH = "/api";
    private static final String SAME_SITE = "Strict";

    private final CookieProperties cookieProperties;
    private final CsrfTokenRepository csrfTokenRepository;

    public void writeLoginCookies(String accessToken, Duration maxAge,
                                  HttpServletRequest request, HttpServletResponse response) {
        response.addHeader(HttpHeaders.SET_COOKIE, accessTokenCookie(accessToken, maxAge).toString());
        rotateCsrfToken(request, response);
    }

    public void clearLoginCookies(HttpServletRequest request, HttpServletResponse response) {
        response.addHeader(HttpHeaders.SET_COOKIE, accessTokenCookie("", Duration.ZERO).toString());
        rotateCsrfToken(request, response);
    }

    private ResponseCookie accessTokenCookie(String value, Duration maxAge) {
        return ResponseCookie.from(ACCESS_TOKEN_COOKIE, value)
                .httpOnly(true)
                .secure(cookieProperties.secure())
                .sameSite(SAME_SITE)
                .path(COOKIE_PATH)
                .maxAge(maxAge)
                .build();
    }

    private void rotateCsrfToken(HttpServletRequest request, HttpServletResponse response) {
        csrfTokenRepository.saveToken(csrfTokenRepository.generateToken(request), request, response);
    }
}
