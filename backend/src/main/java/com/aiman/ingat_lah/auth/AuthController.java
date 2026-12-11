package com.aiman.ingat_lah.auth;

import com.aiman.ingat_lah.common.ResponseUtil;
import com.aiman.ingat_lah.common.exception.UnauthorizedException;
import com.aiman.ingat_lah.security.AuthCookieManager;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final AuthCookieManager authCookieManager;

    /**
     * Call once on app start-up, before any POST. The response carries the {@code XSRF-TOKEN} cookie
     * (set by {@code CsrfCookieFilter}). Any other GET does the same; this one exists so clients have an obvious place to get it.
     */
    @GetMapping("/csrf")
    public ResponseEntity<ResponseUtil> csrf() {
        return ResponseEntity.ok(ResponseUtil.success());
    }

    @PostMapping("/register")
    public ResponseEntity<ResponseUtil> register(@Valid @RequestBody RegisterRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ResponseUtil.success(authService.register(request)));
    }

    @PostMapping("/login")
    public ResponseEntity<ResponseUtil> login(
            @Valid @RequestBody LoginRequest request,
            @CookieValue(name = AuthCookieManager.REFRESH_TOKEN_COOKIE, required = false) String previousRefreshToken,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        LoginResult result = authService.login(request, previousRefreshToken);

        authCookieManager.writeLoginCookies(result, httpRequest, httpResponse);

        return ResponseEntity.ok(ResponseUtil.success(toResponse(result)));
    }

    /**
     * Call when an API request returns 401, then retry that request once. The browser stops sending the access
     * cookie as soon as the token expires, so the 401 says "Authentication required", not "Token has expired":
     * do not depend on the message. Uses the refresh_token cookie and sets new access and refresh cookies.
     * On failure the cookies are cleared (the exception still goes to the global handler) and the client
     * should send the user to the login page.
     */
    @PostMapping("/refresh")
    public ResponseEntity<ResponseUtil> refresh(
            @CookieValue(name = AuthCookieManager.REFRESH_TOKEN_COOKIE, required = false) String refreshToken,
            HttpServletResponse httpResponse
    ) {
        LoginResult result;
        try {
            result = authService.refresh(refreshToken);
        } catch (UnauthorizedException ex) {
            authCookieManager.clearTokenCookies(httpResponse);
            throw ex;
        }

        authCookieManager.writeRefreshedCookies(result, httpResponse);

        return ResponseEntity.ok(ResponseUtil.success(toResponse(result)));
    }

    /** Public on purpose: a user with an expired access token must still be able to log out. Still CSRF-protected. */
    @PostMapping("/logout")
    public ResponseEntity<ResponseUtil> logout(
            @CookieValue(name = AuthCookieManager.REFRESH_TOKEN_COOKIE, required = false) String refreshToken,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        authService.logout(refreshToken);
        authCookieManager.clearLoginCookies(httpRequest, httpResponse);
        return ResponseEntity.ok(ResponseUtil.success());
    }

    private static LoginResponse toResponse(LoginResult result) {
        return new LoginResponse(result.user(), result.accessTokenExpiresIn().toSeconds());
    }
}
