package com.aiman.ingat_lah.auth;

import com.aiman.ingat_lah.common.ResponseUtil;
import com.aiman.ingat_lah.common.openapi.ApiData;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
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

@Tag(name = "Auth", description = "Register, log in, refresh and log out. The tokens travel in cookies.")
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final AuthCookieManager authCookieManager;
    private final AddressRateLimiter addressRateLimiter;

    /**
     * Call once on app start-up, before any POST. The response carries the {@code XSRF-TOKEN} cookie
     * (set by {@code CsrfCookieFilter}). Any other GET does the same; this one exists so clients have an obvious place to get it.
     */
    @Operation(summary = "Get the CSRF cookie", description = "Call once before any POST. The response sets the `XSRF-TOKEN` cookie; "
            + "send its value back in the `X-XSRF-TOKEN` header.")
    @SecurityRequirements
    @ApiData
    @GetMapping("/csrf")
    public ResponseEntity<ResponseUtil> csrf() {
        return ResponseEntity.ok(ResponseUtil.success());
    }

    @Operation(summary = "Create an account", description = "Always answers the same, whether the email is new, waiting "
            + "for its link or taken, so it cannot be used to find out who has an account. A new email gets a verification "
            + "link by email, and the account can log in only after it is used.")
    @SecurityRequirements
    @ApiData(status = 202)
    @ApiResponse(responseCode = "429", description = "Too many sign-ups from this address. Wait the `Retry-After` seconds.")
    @PostMapping("/register")
    public ResponseEntity<ResponseUtil> register(@Valid @RequestBody RegisterRequest request,
                                                 HttpServletRequest httpRequest) {
        addressRateLimiter.consume(AddressRateLimiter.Endpoint.REGISTER, httpRequest.getRemoteAddr());
        authService.register(request);
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(ResponseUtil.success());
    }

    @Operation(summary = "Send the verification link again", description = "Always answers the same, for any email. "
            + "Only an account that is not verified gets a mail, and not more often than once a minute.")
    @SecurityRequirements
    @ApiData
    @ApiResponse(responseCode = "429", description = "Too many requests from this address. Wait the `Retry-After` seconds.")
    @PostMapping("/verify/resend")
    public ResponseEntity<ResponseUtil> resendVerification(@Valid @RequestBody ResendVerificationRequest request,
                                                           HttpServletRequest httpRequest) {
        addressRateLimiter.consume(AddressRateLimiter.Endpoint.RESEND, httpRequest.getRemoteAddr());
        authService.resendVerification(request.email());
        return ResponseEntity.ok(ResponseUtil.success());
    }

    @Operation(summary = "Verify an email", description = "Uses the link from the email, with the password of the account. "
            + "It works once. The account can log in after this.")
    @SecurityRequirements
    @ApiData
    @ApiResponse(responseCode = "404", description = "The link is unknown, expired or already used, or the password is not the account's.")
    @ApiResponse(responseCode = "429", description = "Too many requests from this address. Wait the `Retry-After` seconds.")
    @PostMapping("/verify")
    public ResponseEntity<ResponseUtil> verifyEmail(@Valid @RequestBody VerifyEmailRequest request,
                                                    HttpServletRequest httpRequest) {
        addressRateLimiter.consume(AddressRateLimiter.Endpoint.VERIFY, httpRequest.getRemoteAddr());
        authService.verifyEmail(request.token(), request.password());
        return ResponseEntity.ok(ResponseUtil.success());
    }

    @Operation(summary = "Log in", description = "Sets the `access_token` and `refresh_token` cookies. If the browser still sends a "
            + "`refresh_token` from an earlier login, that session ends.")
    @SecurityRequirements
    @ApiData(LoginResponse.class)
    @ApiResponse(responseCode = "401", description = "Wrong email or password.")
    @ApiResponse(responseCode = "403", description = "The password is right but the email is not verified yet.")
    @ApiResponse(responseCode = "429", description = "Too many attempts for this email or from this address. Wait the `Retry-After` seconds.")
    @PostMapping("/login")
    public ResponseEntity<ResponseUtil> login(
            @Valid @RequestBody LoginRequest request,
            @CookieValue(name = AuthCookieManager.REFRESH_TOKEN_COOKIE, required = false) String previousRefreshToken,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        // The address first: a blocked address must not use up the attempts of the email it is guessing.
        addressRateLimiter.consume(AddressRateLimiter.Endpoint.LOGIN, httpRequest.getRemoteAddr());
        LoginResult result = authService.login(request, previousRefreshToken);
        addressRateLimiter.refund(AddressRateLimiter.Endpoint.LOGIN, httpRequest.getRemoteAddr());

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
    @Operation(summary = "Get a new access token", description = "Uses the `refresh_token` cookie and replaces it. "
            + "The old one stops working after a 10 second grace window.")
    @SecurityRequirements
    @ApiData(LoginResponse.class)
    @ApiResponse(responseCode = "401", description = "The refresh token is missing, expired, revoked or reused. Both cookies are cleared: send the user to the login page.")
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
    @Operation(summary = "Log out", description = "Revokes the refresh token and clears both cookies. Works with an expired access token.")
    @SecurityRequirements
    @ApiData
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
