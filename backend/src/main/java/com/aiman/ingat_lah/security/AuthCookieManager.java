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
 * Writes and clears the two auth cookies. Both are HttpOnly (JavaScript and XSS cannot read them)
 * and SameSite=Strict (other sites cannot make the browser send them).
 * <ul>
 *   <li>{@value #ACCESS_TOKEN_COOKIE}: short-lived JWT, Path=/api, sent with every API call.</li>
 *   <li>{@value #REFRESH_TOKEN_COOKIE}: long-lived opaque token, Path=/api/auth, so the browser only sends it
 *       to the auth endpoints (refresh, logout) and not with every request.</li>
 * </ul>
 * Login and logout also issue a fresh CSRF token, so a token obtained before login is useless after it.
 */
@Component
@RequiredArgsConstructor
public class AuthCookieManager {

    public static final String ACCESS_TOKEN_COOKIE = "access_token";
    public static final String REFRESH_TOKEN_COOKIE = "refresh_token";

    private static final String ACCESS_TOKEN_PATH = "/api";
    private static final String REFRESH_TOKEN_PATH = "/api/auth";
    private static final String SAME_SITE = "Strict";

    private final CookieProperties cookieProperties;
    private final CsrfTokenRepository csrfTokenRepository;

    public void writeLoginCookies(AuthTokens tokens, HttpServletRequest request, HttpServletResponse response) {
        writeTokenCookies(tokens, response);
        rotateCsrfToken(request, response);
    }

    /** A refresh is not a new login, so the CSRF token is kept. */
    public void writeRefreshedCookies(AuthTokens tokens, HttpServletResponse response) {
        writeTokenCookies(tokens, response);
    }

    public void clearLoginCookies(HttpServletRequest request, HttpServletResponse response) {
        clearTokenCookies(response);
        rotateCsrfToken(request, response);
    }

    /** After a failed refresh: the browser should drop cookies that will never work again. */
    public void clearTokenCookies(HttpServletResponse response) {
        addCookie(response, cookie(ACCESS_TOKEN_COOKIE, "", ACCESS_TOKEN_PATH, Duration.ZERO));
        addCookie(response, cookie(REFRESH_TOKEN_COOKIE, "", REFRESH_TOKEN_PATH, Duration.ZERO));
    }

    private void writeTokenCookies(AuthTokens tokens, HttpServletResponse response) {
        addCookie(response, cookie(ACCESS_TOKEN_COOKIE, tokens.accessToken(), ACCESS_TOKEN_PATH,
                tokens.accessTokenExpiresIn()));
        addCookie(response, cookie(REFRESH_TOKEN_COOKIE, tokens.refreshToken(), REFRESH_TOKEN_PATH,
                tokens.refreshTokenExpiresIn()));
    }

    private ResponseCookie cookie(String name, String value, String path, Duration maxAge) {
        return ResponseCookie.from(name, value)
                .httpOnly(true)
                .secure(cookieProperties.secure())
                .sameSite(SAME_SITE)
                .path(path)
                .maxAge(maxAge)
                .build();
    }

    private static void addCookie(HttpServletResponse response, ResponseCookie cookie) {
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    private void rotateCsrfToken(HttpServletRequest request, HttpServletResponse response) {
        csrfTokenRepository.saveToken(csrfTokenRepository.generateToken(request), request, response);
    }
}
